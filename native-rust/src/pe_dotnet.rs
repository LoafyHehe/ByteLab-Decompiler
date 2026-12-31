use serde::Serialize;
use std::fs;

#[derive(Debug, Clone, Serialize)]
pub struct PeSectionInfo {
    pub name: String,
    pub virtual_address: u32,
    pub virtual_size: u32,
    pub raw_offset: u32,
    pub raw_size: u32,
    pub characteristics: u32,
}

#[derive(Debug, Clone, Serialize)]
pub struct DotNetBsjbInfo {
    pub valid: bool,
    pub major_version: u16,
    pub minor_version: u16,
    pub runtime_version: String,
    pub streams: Vec<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct PeDotNetReport {
    pub ok: bool,
    pub kind: String,
    pub machine: String,
    pub section_count: usize,
    pub entry_point_rva: u32,
    pub image_base: u64,
    pub has_clr_header: bool,
    pub clr_rva: u32,
    pub clr_size: u32,
    pub bsjb: Option<DotNetBsjbInfo>,
    pub sections: Vec<PeSectionInfo>,
    pub error: Option<String>,
}

fn u16_le(b: &[u8], off: usize) -> Option<u16> {
    let s = b.get(off..off + 2)?;
    Some(u16::from_le_bytes([s[0], s[1]]))
}

fn u32_le(b: &[u8], off: usize) -> Option<u32> {
    let s = b.get(off..off + 4)?;
    Some(u32::from_le_bytes([s[0], s[1], s[2], s[3]]))
}

fn u64_le(b: &[u8], off: usize) -> Option<u64> {
    let s = b.get(off..off + 8)?;
    Some(u64::from_le_bytes([s[0], s[1], s[2], s[3], s[4], s[5], s[6], s[7]]))
}

pub fn machine_label(m: u16) -> &'static str {
    match m {
        0x014C => "i386",
        0x8664 => "x86_64",
        0xAA64 => "arm64",
        0x01C4 => "armv7",
        _ => "unknown",
    }
}

fn rva_to_offset(rva: u32, sections: &[PeSectionInfo]) -> Option<usize> {
    for s in sections {
        let span = s.virtual_size.max(s.raw_size);
        if rva >= s.virtual_address && rva < s.virtual_address.saturating_add(span) {
            return Some((s.raw_offset + (rva - s.virtual_address)) as usize);
        }
    }
    None
}

pub fn parse_bsjb_at(bytes: &[u8], offset: usize) -> Option<DotNetBsjbInfo> {
    let sig = u32_le(bytes, offset)?;
    if sig != 0x424A_5342 {
        return None;
    }
    let major_version = u16_le(bytes, offset + 4)?;
    let minor_version = u16_le(bytes, offset + 6)?;
    let ver_len = u32_le(bytes, offset + 12)? as usize;
    let ver_start = offset + 16;
    let ver_end = ver_start.checked_add(ver_len)?.min(bytes.len());
    let runtime_version = String::from_utf8_lossy(&bytes[ver_start..ver_end])
        .trim_end_matches('\0')
        .to_string();

    let aligned_ver_end = ver_start + ((ver_len + 3) & !3);
    let stream_count = u16_le(bytes, aligned_ver_end + 2).unwrap_or(0) as usize;
    let mut pos = aligned_ver_end + 4;
    let mut streams = Vec::new();
    for _ in 0..stream_count.min(16) {
        if pos + 8 > bytes.len() {
            break;
        }
        pos += 8;
        let name_start = pos;
        while pos < bytes.len() && bytes[pos] != 0 && (pos - name_start) < 32 {
            pos += 1;
        }
        let name = String::from_utf8_lossy(&bytes[name_start..pos]).to_string();
        if !name.is_empty() {
            streams.push(name);
        }
        pos += 1;
        pos = (pos + 3) & !3;
    }

    Some(DotNetBsjbInfo {
        valid: true,
        major_version,
        minor_version,
        runtime_version,
        streams,
    })
}

pub fn parse_pe_dotnet_bytes(bytes: &[u8]) -> PeDotNetReport {
    let err = |msg: &str| PeDotNetReport {
        ok: false,
        kind: "INVALID".to_string(),
        machine: "unknown".to_string(),
        section_count: 0,
        entry_point_rva: 0,
        image_base: 0,
        has_clr_header: false,
        clr_rva: 0,
        clr_size: 0,
        bsjb: None,
        sections: Vec::new(),
        error: Some(msg.to_string()),
    };

    if bytes.len() < 0x40 || &bytes[0..2] != b"MZ" {
        return err("Missing MZ DOS header");
    }
    let Some(pe_off) = u32_le(bytes, 0x3C).map(|v| v as usize) else {
        return err("Invalid PE offset");
    };
    if pe_off + 24 > bytes.len() || &bytes[pe_off..pe_off + 4] != b"PE\0\0" {
        return err("Missing PE signature");
    }

    let machine_id = u16_le(bytes, pe_off + 4).unwrap_or(0);
    let num_sections = u16_le(bytes, pe_off + 6).unwrap_or(0) as usize;
    let opt_size = u16_le(bytes, pe_off + 20).unwrap_or(0) as usize;
    let opt_off = pe_off + 24;
    let opt_magic = u16_le(bytes, opt_off).unwrap_or(0);

    let (kind, entry_rva, image_base, data_dir_off) = match opt_magic {
        0x010B => (
            "PE32",
            u32_le(bytes, opt_off + 16).unwrap_or(0),
            u32_le(bytes, opt_off + 28).unwrap_or(0) as u64,
            opt_off + 96,
        ),
        0x020B => (
            "PE32+",
            u32_le(bytes, opt_off + 16).unwrap_or(0),
            u64_le(bytes, opt_off + 24).unwrap_or(0),
            opt_off + 112,
        ),
        _ => return err("Unsupported PE optional header magic"),
    };

    // Data directory index 14 is COM/CLR Runtime Header (14 * 8 = 112 bytes).
    let clr_off = data_dir_off + 14 * 8;
    let clr_rva = u32_le(bytes, clr_off).unwrap_or(0);
    let clr_size = u32_le(bytes, clr_off + 4).unwrap_or(0);

    let sec_start = opt_off + opt_size;
    let mut sections = Vec::new();
    for i in 0..num_sections.min(96) {
        let off = sec_start + i * 40;
        if off + 40 > bytes.len() {
            break;
        }
        let name = String::from_utf8_lossy(&bytes[off..off + 8])
            .trim_end_matches('\0')
            .to_string();
        sections.push(PeSectionInfo {
            name,
            virtual_size: u32_le(bytes, off + 8).unwrap_or(0),
            virtual_address: u32_le(bytes, off + 12).unwrap_or(0),
            raw_size: u32_le(bytes, off + 16).unwrap_or(0),
            raw_offset: u32_le(bytes, off + 20).unwrap_or(0),
            characteristics: u32_le(bytes, off + 36).unwrap_or(0),
        });
    }

    let bsjb = if clr_rva > 0 {
        rva_to_offset(clr_rva, &sections)
            .and_then(|cor_off| u32_le(bytes, cor_off + 8))
            .and_then(|meta_rva| rva_to_offset(meta_rva, &sections))
            .and_then(|meta_off| parse_bsjb_at(bytes, meta_off))
    } else {
        None
    };

    PeDotNetReport {
        ok: true,
        kind: kind.to_string(),
        machine: machine_label(machine_id).to_string(),
        section_count: sections.len(),
        entry_point_rva: entry_rva,
        image_base,
        has_clr_header: clr_rva > 0,
        clr_rva,
        clr_size,
        bsjb,
        sections,
        error: None,
    }
}

pub fn inspect_pe_dotnet_file(path: &str) -> PeDotNetReport {
    match fs::read(path) {
        Ok(bytes) => parse_pe_dotnet_bytes(&bytes),
        Err(e) => PeDotNetReport {
            ok: false,
            kind: "INVALID".to_string(),
            machine: "unknown".to_string(),
            section_count: 0,
            entry_point_rva: 0,
            image_base: 0,
            has_clr_header: false,
            clr_rva: 0,
            clr_size: 0,
            bsjb: None,
            sections: Vec::new(),
            error: Some(format!("Failed to read file: {e}")),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_bsjb_signature_and_streams() {
        let mut b = Vec::new();
        b.extend_from_slice(&0x424A_5342u32.to_le_bytes());
        b.extend_from_slice(&1u16.to_le_bytes());
        b.extend_from_slice(&1u16.to_le_bytes());
        b.extend_from_slice(&0u32.to_le_bytes());
        b.extend_from_slice(&12u32.to_le_bytes());
        b.extend_from_slice(b"v4.0.30319\0\0");
        b.extend_from_slice(&0u16.to_le_bytes());
        b.extend_from_slice(&1u16.to_le_bytes());
        b.extend_from_slice(&0u32.to_le_bytes());
        b.extend_from_slice(&16u32.to_le_bytes());
        b.extend_from_slice(b"#~\0\0");

        let info = parse_bsjb_at(&b, 0).expect("bsjb");
        assert!(info.valid);
        assert_eq!(info.runtime_version, "v4.0.30319");
        assert_eq!(info.streams, vec!["#~".to_string()]);
    }
}
