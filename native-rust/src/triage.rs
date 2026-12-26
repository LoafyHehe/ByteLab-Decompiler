use crate::entropy::compute_slice_entropy;
use serde::Serialize;
use std::fs::File;
use std::io::{Read, Seek, SeekFrom};

const MAX_SECTIONS: usize = 96;
const MAX_SECTION_SAMPLE: usize = 4 * 1024 * 1024;
const HEADER_READ_LEN: usize = 4096;

#[derive(Serialize)]
pub struct BinarySectionHint {
    pub name: String,
    pub virtual_size: u32,
    pub raw_size: u32,
    pub is_executable: bool,
    pub is_writable: bool,
    pub is_rwx: bool,
    pub entropy: f64,
}

#[derive(Serialize)]
pub struct BinaryTriageReport {
    pub ok: bool,
    pub format: String,
    pub arch: String,
    pub is_64bit: bool,
    pub is_library: bool,
    pub has_clr_header: bool,
    pub file_size: u64,
    pub section_count: usize,
    pub rwx_section_count: usize,
    pub high_entropy_sections: usize,
    pub max_section_entropy: f64,
    pub overlay_bytes: u64,
    pub suspected_packer: bool,
    pub sections: Vec<BinarySectionHint>,
    pub error: Option<String>,
}

impl BinaryTriageReport {
    fn err(msg: String) -> Self {
        Self {
            ok: false,
            format: "unknown".to_string(),
            arch: "unknown".to_string(),
            is_64bit: false,
            is_library: false,
            has_clr_header: false,
            file_size: 0,
            section_count: 0,
            rwx_section_count: 0,
            high_entropy_sections: 0,
            max_section_entropy: 0.0,
            overlay_bytes: 0,
            suspected_packer: false,
            sections: Vec::new(),
            error: Some(msg),
        }
    }

    fn simple(format: &str, arch: &str, is_64bit: bool, file_size: u64) -> Self {
        Self {
            ok: true,
            format: format.to_string(),
            arch: arch.to_string(),
            is_64bit,
            is_library: false,
            has_clr_header: false,
            file_size,
            section_count: 0,
            rwx_section_count: 0,
            high_entropy_sections: 0,
            max_section_entropy: 0.0,
            overlay_bytes: 0,
            suspected_packer: false,
            sections: Vec::new(),
            error: None,
        }
    }
}

#[inline]
fn read_u16_le(b: &[u8], off: usize) -> Option<u16> {
    let s = b.get(off..off + 2)?;
    Some(u16::from_le_bytes([s[0], s[1]]))
}

#[inline]
fn read_u32_le(b: &[u8], off: usize) -> Option<u32> {
    let s = b.get(off..off + 4)?;
    Some(u32::from_le_bytes([s[0], s[1], s[2], s[3]]))
}

#[inline]
fn read_u16_be(b: &[u8], off: usize) -> Option<u16> {
    let s = b.get(off..off + 2)?;
    Some(u16::from_be_bytes([s[0], s[1]]))
}

fn pe_machine_label(machine: u16) -> &'static str {
    match machine {
        0x014c => "x86",
        0x8664 => "x86_64",
        0x01c0 | 0x01c4 => "arm",
        0xaa64 => "arm64",
        _ => "unknown",
    }
}

fn elf_machine_label(machine: u16) -> &'static str {
    match machine {
        3 => "x86",
        40 => "arm",
        62 => "x86_64",
        183 => "arm64",
        243 => "riscv",
        _ => "unknown",
    }
}

fn triage_pe(file: &mut File, header: &[u8], file_size: u64) -> BinaryTriageReport {
    let pe_off = match read_u32_le(header, 0x3c) {
        Some(v) => v as u64,
        None => return BinaryTriageReport::simple("pe_invalid", "unknown", false, file_size),
    };
    if pe_off.saturating_add(24) > file_size {
        return BinaryTriageReport::simple("dos_mz", "x86", false, file_size);
    }

    // Read PE signature + COFF header + optional header + section table window
    let pe_window_len = ((file_size - pe_off).min(8192)) as usize;
    let mut pe_buf = vec![0u8; pe_window_len];
    if file.seek(SeekFrom::Start(pe_off)).is_err() || file.read_exact(&mut pe_buf).is_err() {
        return BinaryTriageReport::simple("dos_mz", "x86", false, file_size);
    }
    if pe_buf.len() < 24 || &pe_buf[0..4] != b"PE\0\0" {
        return BinaryTriageReport::simple("dos_mz", "x86", false, file_size);
    }

    let machine = read_u16_le(&pe_buf, 4).unwrap_or(0);
    let num_sections = read_u16_le(&pe_buf, 6).unwrap_or(0) as usize;
    let opt_size = read_u16_le(&pe_buf, 20).unwrap_or(0) as usize;
    let characteristics = read_u16_le(&pe_buf, 22).unwrap_or(0);
    let is_dll = (characteristics & 0x2000) != 0;

    let opt_off = 24usize;
    let opt_magic = read_u16_le(&pe_buf, opt_off).unwrap_or(0);
    let is_64bit = opt_magic == 0x020b;

    let dd_off = if is_64bit {
        opt_off + 112
    } else if opt_magic == 0x010b {
        opt_off + 96
    } else {
        usize::MAX
    };
    let num_rva_off = if is_64bit {
        opt_off + 108
    } else if opt_magic == 0x010b {
        opt_off + 92
    } else {
        usize::MAX
    };
    let has_clr = if dd_off != usize::MAX && num_rva_off != usize::MAX {
        let num_dirs = read_u32_le(&pe_buf, num_rva_off).unwrap_or(0);
        if num_dirs > 14 {
            let clr_rva = read_u32_le(&pe_buf, dd_off + 14 * 8).unwrap_or(0);
            let clr_size = read_u32_le(&pe_buf, dd_off + 14 * 8 + 4).unwrap_or(0);
            clr_rva != 0 && clr_size != 0
        } else {
            false
        }
    } else {
        false
    };

    let sec_table_off = opt_off.saturating_add(opt_size);
    let capped_sections = num_sections.min(MAX_SECTIONS);
    let mut sections = Vec::with_capacity(capped_sections);
    let mut rwx_count = 0usize;
    let mut high_ent_count = 0usize;
    let mut max_ent = 0.0f64;
    let mut max_raw_end = 0u64;
    let mut sample_buf = Vec::<u8>::new();
    let mut suspected_packer = false;

    for i in 0..capped_sections {
        let off = sec_table_off.saturating_add(i * 40);
        if off.saturating_add(40) > pe_buf.len() {
            break;
        }
        let raw_name = &pe_buf[off..off + 8];
        let name_end = raw_name.iter().position(|&b| b == 0).unwrap_or(8);
        let name = String::from_utf8_lossy(&raw_name[..name_end]).to_string();
        let lower = name.to_ascii_lowercase();
        if lower.contains("upx")
            || lower.contains("vmp")
            || lower.contains("themida")
            || lower.contains("mpress")
            || lower.contains("enigma")
        {
            suspected_packer = true;
        }

        let virtual_size = read_u32_le(&pe_buf, off + 8).unwrap_or(0);
        let raw_size = read_u32_le(&pe_buf, off + 16).unwrap_or(0);
        let raw_ptr = read_u32_le(&pe_buf, off + 20).unwrap_or(0);
        let sec_chars = read_u32_le(&pe_buf, off + 36).unwrap_or(0);

        let is_exec = (sec_chars & 0x2000_0000) != 0;
        let is_write = (sec_chars & 0x8000_0000) != 0;
        let is_rwx = is_exec && is_write;
        if is_rwx {
            rwx_count += 1;
        }

        let raw_end = (raw_ptr as u64).saturating_add(raw_size as u64);
        if raw_size > 0 && raw_end <= file_size && raw_end > max_raw_end {
            max_raw_end = raw_end;
        }

        let mut entropy = 0.0f64;
        if raw_size > 0 && (raw_ptr as u64) < file_size {
            let read_len = ((raw_size as usize).min(MAX_SECTION_SAMPLE))
                .min((file_size - raw_ptr as u64) as usize);
            if read_len > 0 {
                sample_buf.resize(read_len, 0);
                if file.seek(SeekFrom::Start(raw_ptr as u64)).is_ok()
                    && file.read_exact(&mut sample_buf).is_ok()
                {
                    entropy = compute_slice_entropy(&sample_buf);
                }
            }
        }
        if entropy > max_ent {
            max_ent = entropy;
        }
        if raw_size >= 4096 && entropy >= 7.2 {
            high_ent_count += 1;
        }

        sections.push(BinarySectionHint {
            name,
            virtual_size,
            raw_size,
            is_executable: is_exec,
            is_writable: is_write,
            is_rwx,
            entropy,
        });
    }

    if high_ent_count > 0 && rwx_count > 0 {
        suspected_packer = true;
    }
    let overlay_bytes = if max_raw_end > 0 && file_size > max_raw_end {
        file_size - max_raw_end
    } else {
        0
    };

    BinaryTriageReport {
        ok: true,
        format: if is_64bit { "pe32+" } else { "pe32" }.to_string(),
        arch: pe_machine_label(machine).to_string(),
        is_64bit,
        is_library: is_dll,
        has_clr_header: has_clr,
        file_size,
        section_count: num_sections,
        rwx_section_count: rwx_count,
        high_entropy_sections: high_ent_count,
        max_section_entropy: max_ent,
        overlay_bytes,
        suspected_packer,
        sections,
        error: None,
    }
}

/// Fast native triage of PE/ELF/Mach-O/DEX/ZIP/AXML/ARSC/PDF/SQLite binaries.
pub fn triage_binary_file(path: &str) -> BinaryTriageReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => return BinaryTriageReport::err(format!("open error: {e}")),
    };
    let file_size = match file.metadata() {
        Ok(m) => m.len(),
        Err(e) => return BinaryTriageReport::err(format!("stat error: {e}")),
    };
    if file_size == 0 {
        return BinaryTriageReport::simple("empty", "none", false, 0);
    }

    let read_len = (file_size as usize).min(HEADER_READ_LEN);
    let mut hdr = vec![0u8; read_len];
    if let Err(e) = file.read_exact(&mut hdr) {
        return BinaryTriageReport::err(format!("read error: {e}"));
    }

    // PE32 / PE32+
    if hdr.len() >= 64 && hdr[0] == b'M' && hdr[1] == b'Z' {
        return triage_pe(&mut file, &hdr, file_size);
    }

    // ELF
    if hdr.len() >= 20 && &hdr[0..4] == b"\x7fELF" {
        let is_64 = hdr[4] == 2;
        let is_le = hdr[5] != 2;
        let machine = if is_le {
            read_u16_le(&hdr, 18).unwrap_or(0)
        } else {
            read_u16_be(&hdr, 18).unwrap_or(0)
        };
        let mut rep = BinaryTriageReport::simple("elf", elf_machine_label(machine), is_64, file_size);
        let e_type = if is_le {
            read_u16_le(&hdr, 16).unwrap_or(0)
        } else {
            read_u16_be(&hdr, 16).unwrap_or(0)
        };
        rep.is_library = e_type == 3;
        return rep;
    }

    // Mach-O / Fat Mach-O
    if hdr.len() >= 8 {
        let magic = u32::from_be_bytes([hdr[0], hdr[1], hdr[2], hdr[3]]);
        match magic {
            0xfeedface | 0xcefaedfe => {
                return BinaryTriageReport::simple("macho32", "arm", false, file_size);
            }
            0xfeedfacf | 0xcffaedfe => {
                let is_le = magic == 0xcffaedfe;
                let cpu = if is_le {
                    read_u32_le(&hdr, 4).unwrap_or(0)
                } else {
                    u32::from_be_bytes([hdr[4], hdr[5], hdr[6], hdr[7]])
                };
                let arch = match cpu {
                    0x0100_000c => "arm64",
                    0x0100_0007 => "x86_64",
                    _ => "unknown",
                };
                return BinaryTriageReport::simple("macho64", arch, true, file_size);
            }
            0xcafebabe | 0xbebafeca => {
                return BinaryTriageReport::simple("macho_fat_or_class", "multi", true, file_size);
            }
            _ => {}
        }
    }

    // DEX / ZIP / AXML / ARSC / PDF / SQLite
    if hdr.starts_with(b"dex\n") {
        return BinaryTriageReport::simple("dex", "dalvik", false, file_size);
    }
    if hdr.len() >= 4
        && hdr[0] == b'P'
        && hdr[1] == b'K'
        && (hdr[2] == 0x03 || hdr[2] == 0x05)
        && (hdr[3] == 0x04 || hdr[3] == 0x06)
    {
        return BinaryTriageReport::simple("zip", "archive", false, file_size);
    }
    if hdr.starts_with(b"%PDF-") {
        return BinaryTriageReport::simple("pdf", "document", false, file_size);
    }
    if hdr.starts_with(b"SQLite format 3\0") {
        return BinaryTriageReport::simple("sqlite", "database", false, file_size);
    }
    if hdr.starts_with(b"GDPC") {
        return BinaryTriageReport::simple("godot_pck", "godot", false, file_size);
    }
    if hdr.starts_with(b"GDSC") {
        return BinaryTriageReport::simple("godot_gdc", "godot", false, file_size);
    }
    if hdr.starts_with(b"RSRC") || hdr.starts_with(b"RSCC") {
        return BinaryTriageReport::simple("godot_res", "godot", false, file_size);
    }
    if hdr.starts_with(b"GST2") || hdr.starts_with(b"GDST") {
        return BinaryTriageReport::simple("godot_tex", "godot", false, file_size);
    }
    if hdr.starts_with(b"UnityFS") || hdr.starts_with(b"UnityRaw") || hdr.starts_with(b"UnityWeb") {
        return BinaryTriageReport::simple("unity_fs", "unity", false, file_size);
    }
    if hdr.len() >= 8 {
        let chunk = read_u16_le(&hdr, 0).unwrap_or(0);
        if chunk == 0x0003 {
            return BinaryTriageReport::simple("axml", "android", false, file_size);
        }
        if chunk == 0x0002 {
            return BinaryTriageReport::simple("arsc", "android", false, file_size);
        }
    }

    BinaryTriageReport::simple("unknown", "unknown", false, file_size)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_bin(name: &str, bytes: &[u8]) -> std::path::PathBuf {
        let p = std::env::temp_dir().join(format!(
            "bytelab_rust_triage_{}_{}",
            std::process::id(),
            name
        ));
        std::fs::write(&p, bytes).unwrap();
        p
    }

    #[test]
    fn triages_pe32_plus_with_rwx_section() {
        let mut img = vec![0u8; 0x600];
        img[0] = b'M';
        img[1] = b'Z';
        img[0x3c..0x40].copy_from_slice(&0x80u32.to_le_bytes());
        img[0x80..0x84].copy_from_slice(b"PE\0\0");
        img[0x84..0x86].copy_from_slice(&0x8664u16.to_le_bytes()); // x86_64
        img[0x86..0x88].copy_from_slice(&1u16.to_le_bytes()); // 1 section
        img[0x94..0x96].copy_from_slice(&240u16.to_le_bytes()); // opt header size
        img[0x96..0x98].copy_from_slice(&0x2000u16.to_le_bytes()); // DLL
        img[0x98..0x9a].copy_from_slice(&0x020bu16.to_le_bytes()); // PE32+
        let sec = 0x98 + 240;
        img[sec..sec + 4].copy_from_slice(b"UPX0");
        img[sec + 8..sec + 12].copy_from_slice(&0x1000u32.to_le_bytes());
        img[sec + 16..sec + 20].copy_from_slice(&0x200u32.to_le_bytes());
        img[sec + 20..sec + 24].copy_from_slice(&0x400u32.to_le_bytes());
        img[sec + 36..sec + 40].copy_from_slice(&0xe000_0020u32.to_le_bytes()); // RWX

        let p = temp_bin("test.dll", &img);
        let rep = triage_binary_file(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(rep.ok);
        assert_eq!(rep.format, "pe32+");
        assert_eq!(rep.arch, "x86_64");
        assert!(rep.is_64bit);
        assert!(rep.is_library);
        assert_eq!(rep.rwx_section_count, 1);
        assert!(rep.suspected_packer);
    }

    #[test]
    fn triages_elf64_and_zip() {
        let mut elf = [0u8; 64];
        elf[0..4].copy_from_slice(b"\x7fELF");
        elf[4] = 2; // 64-bit
        elf[5] = 1; // LE
        elf[16..18].copy_from_slice(&3u16.to_le_bytes()); // ET_DYN
        elf[18..20].copy_from_slice(&183u16.to_le_bytes()); // EM_AARCH64
        let p = temp_bin("lib.so", &elf);
        let rep = triage_binary_file(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(rep.ok);
        assert_eq!(rep.format, "elf");
        assert_eq!(rep.arch, "arm64");
        assert!(rep.is_64bit);
        assert!(rep.is_library);

        let pz = temp_bin("arch.zip", b"PK\x03\x04payload");
        let rz = triage_binary_file(pz.to_str().unwrap());
        let _ = std::fs::remove_file(&pz);
        assert!(rz.ok);
        assert_eq!(rz.format, "zip");
    }
}
