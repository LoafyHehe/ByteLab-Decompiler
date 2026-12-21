use serde::Serialize;
use std::fs::File;
use std::io::Read;

#[derive(Serialize)]
pub struct DexHeaderReport {
    pub valid: bool,
    pub version: String,
    pub file_size: u32,
    pub string_ids_size: u32,
    pub type_ids_size: u32,
    pub proto_ids_size: u32,
    pub field_ids_size: u32,
    pub method_ids_size: u32,
    pub class_defs_size: u32,
    pub error: Option<String>,
}

fn read_u32_le(buf: &[u8], off: usize) -> u32 {
    u32::from_le_bytes([buf[off], buf[off + 1], buf[off + 2], buf[off + 3]])
}

pub fn inspect_dex_header(path: &str) -> DexHeaderReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return DexHeaderReport {
                valid: false,
                version: String::new(),
                file_size: 0,
                string_ids_size: 0,
                type_ids_size: 0,
                proto_ids_size: 0,
                field_ids_size: 0,
                method_ids_size: 0,
                class_defs_size: 0,
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let mut hdr = [0u8; 112];
    if let Err(e) = file.read_exact(&mut hdr) {
        return DexHeaderReport {
            valid: false,
            version: String::new(),
            file_size: 0,
            string_ids_size: 0,
            type_ids_size: 0,
            proto_ids_size: 0,
            field_ids_size: 0,
            method_ids_size: 0,
            class_defs_size: 0,
            error: Some(format!("read error: {e}")),
        };
    }

    if !hdr.starts_with(b"dex\n") {
        return DexHeaderReport {
            valid: false,
            version: String::new(),
            file_size: 0,
            string_ids_size: 0,
            type_ids_size: 0,
            proto_ids_size: 0,
            field_ids_size: 0,
            method_ids_size: 0,
            class_defs_size: 0,
            error: Some("invalid DEX magic".to_string()),
        };
    }

    let version = String::from_utf8_lossy(&hdr[4..7]).to_string();
    DexHeaderReport {
        valid: true,
        version,
        file_size: read_u32_le(&hdr, 32),
        string_ids_size: read_u32_le(&hdr, 56),
        type_ids_size: read_u32_le(&hdr, 64),
        proto_ids_size: read_u32_le(&hdr, 72),
        field_ids_size: read_u32_le(&hdr, 80),
        method_ids_size: read_u32_le(&hdr, 88),
        class_defs_size: read_u32_le(&hdr, 96),
        error: None,
    }
}
