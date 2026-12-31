use serde::Serialize;
use std::fs;

#[derive(Debug, Clone, Serialize)]
pub struct MachOReport {
    pub ok: bool,
    pub kind: String,
    pub cpu_type: String,
    pub swapped_endian: bool,
    pub ncmds: u32,
    pub flags: u32,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct BplistReport {
    pub ok: bool,
    pub offset_int_size: u8,
    pub object_ref_size: u8,
    pub num_objects: u64,
    pub top_object_index: u64,
    pub offset_table_start: u64,
    pub error: Option<String>,
}

pub fn cpu_label(cpu_type: u32) -> &'static str {
    match cpu_type {
        0x0100_000C => "arm64",
        0x0100_0007 => "x86_64",
        12 => "armv7",
        7 => "i386",
        _ => "unknown",
    }
}

pub fn parse_macho_bytes(bytes: &[u8]) -> MachOReport {
    let err = |msg: &str| MachOReport {
        ok: false,
        kind: "INVALID".to_string(),
        cpu_type: "unknown".to_string(),
        swapped_endian: false,
        ncmds: 0,
        flags: 0,
        error: Some(msg.to_string()),
    };

    if bytes.len() < 28 {
        return err("Buffer too small for Mach-O header");
    }
    let magic_be = u32::from_be_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]);
    let (kind, swapped, is_le) = match magic_be {
        0xFEED_FACE => ("Mach-O 32", false, false),
        0xCEFA_EDFE => ("Mach-O 32", true, true),
        0xFEED_FACF => ("Mach-O 64", false, false),
        0xCFFA_EDFE => ("Mach-O 64", true, true),
        0xCAFE_BABE => ("Fat/Universal Mach-O", false, false),
        0xBEBA_FECA => ("Fat/Universal Mach-O", true, true),
        _ => return err("Unknown Mach-O magic"),
    };

    let read_u32 = |off: usize| -> u32 {
        let s = &bytes[off..off + 4];
        if is_le {
            u32::from_le_bytes([s[0], s[1], s[2], s[3]])
        } else {
            u32::from_be_bytes([s[0], s[1], s[2], s[3]])
        }
    };

    if kind.starts_with("Fat") {
        let arch_count = read_u32(4);
        return MachOReport {
            ok: true,
            kind: kind.to_string(),
            cpu_type: "multi-arch".to_string(),
            swapped_endian: swapped,
            ncmds: arch_count,
            flags: 0,
            error: None,
        };
    }

    let cpu_id = read_u32(4);
    let ncmds = read_u32(16);
    let flags = read_u32(24);
    MachOReport {
        ok: true,
        kind: kind.to_string(),
        cpu_type: cpu_label(cpu_id).to_string(),
        swapped_endian: swapped,
        ncmds,
        flags,
        error: None,
    }
}

pub fn parse_bplist_bytes(bytes: &[u8]) -> BplistReport {
    let err = |msg: &str| BplistReport {
        ok: false,
        offset_int_size: 0,
        object_ref_size: 0,
        num_objects: 0,
        top_object_index: 0,
        offset_table_start: 0,
        error: Some(msg.to_string()),
    };

    if bytes.len() < 40 || &bytes[0..8] != b"bplist00" {
        return err("Missing bplist00 magic or 32-byte trailer");
    }
    let tr = &bytes[bytes.len() - 32..];
    let offset_int_size = tr[6];
    let object_ref_size = tr[7];
    let num_objects = u64::from_be_bytes(tr[8..16].try_into().unwrap());
    let top_object_index = u64::from_be_bytes(tr[16..24].try_into().unwrap());
    let offset_table_start = u64::from_be_bytes(tr[24..32].try_into().unwrap());

    BplistReport {
        ok: true,
        offset_int_size,
        object_ref_size,
        num_objects,
        top_object_index,
        offset_table_start,
        error: None,
    }
}

pub fn inspect_macho_file(path: &str) -> MachOReport {
    match fs::read(path) {
        Ok(bytes) => parse_macho_bytes(&bytes),
        Err(e) => MachOReport {
            ok: false,
            kind: "INVALID".to_string(),
            cpu_type: "unknown".to_string(),
            swapped_endian: false,
            ncmds: 0,
            flags: 0,
            error: Some(format!("Failed to read Mach-O: {e}")),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_macho64_le_and_bplist() {
        let mut m = vec![0u8; 32];
        m[0..4].copy_from_slice(&0xFEED_FACFu32.to_le_bytes());
        m[4..8].copy_from_slice(&0x0100_000Cu32.to_le_bytes());
        m[16..20].copy_from_slice(&14u32.to_le_bytes());
        let r = parse_macho_bytes(&m);
        assert!(r.ok);
        assert_eq!(r.kind, "Mach-O 64");
        assert_eq!(r.cpu_type, "arm64");
        assert_eq!(r.ncmds, 14);

        let mut bp = vec![0u8; 40];
        bp[0..8].copy_from_slice(b"bplist00");
        bp[8 + 6] = 2;
        bp[8 + 7] = 1;
        bp[8 + 8..8 + 16].copy_from_slice(&5u64.to_be_bytes());
        let bpr = parse_bplist_bytes(&bp);
        assert!(bpr.ok);
        assert_eq!(bpr.num_objects, 5);
    }
}
