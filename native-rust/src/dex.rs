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
    let declared_size = read_u32_le(&hdr, 32);
    let actual_size = file.metadata().map(|m| m.len()).unwrap_or(0);
    if declared_size < 112 || (declared_size as u64) > actual_size {
        return DexHeaderReport {
            valid: false,
            version,
            file_size: declared_size,
            string_ids_size: 0,
            type_ids_size: 0,
            proto_ids_size: 0,
            field_ids_size: 0,
            method_ids_size: 0,
            class_defs_size: 0,
            error: Some(format!(
                "invalid DEX file_size ({declared_size}) for actual size ({actual_size})"
            )),
        };
    }

    DexHeaderReport {
        valid: true,
        version,
        file_size: declared_size,
        string_ids_size: read_u32_le(&hdr, 56),
        type_ids_size: read_u32_le(&hdr, 64),
        proto_ids_size: read_u32_le(&hdr, 72),
        field_ids_size: read_u32_le(&hdr, 80),
        method_ids_size: read_u32_le(&hdr, 88),
        class_defs_size: read_u32_le(&hdr, 96),
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dex(name: &str, bytes: &[u8]) -> std::path::PathBuf {
        let p = std::env::temp_dir().join(format!("bytelab_rust_dex_{}_{}", std::process::id(), name));
        std::fs::write(&p, bytes).unwrap();
        p
    }

    #[test]
    fn parses_valid_dex_header() {
        let mut hdr = [0u8; 112];
        hdr[..8].copy_from_slice(b"dex\n039\0");
        hdr[32..36].copy_from_slice(&112u32.to_le_bytes());
        hdr[56..60].copy_from_slice(&12u32.to_le_bytes());
        hdr[64..68].copy_from_slice(&6u32.to_le_bytes());
        hdr[96..100].copy_from_slice(&3u32.to_le_bytes());
        let p = temp_dex("ok.dex", &hdr);
        let r = inspect_dex_header(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(r.valid);
        assert_eq!(r.version, "039");
        assert_eq!(r.file_size, 112);
        assert_eq!(r.string_ids_size, 12);
        assert_eq!(r.class_defs_size, 3);
    }

    #[test]
    fn rejects_bad_magic_and_invalid_sizes() {
        let bad_magic = [0u8; 112];
        let p1 = temp_dex("bad_magic.dex", &bad_magic);
        assert!(!inspect_dex_header(p1.to_str().unwrap()).valid);
        let _ = std::fs::remove_file(&p1);

        let mut too_large = [0u8; 112];
        too_large[..8].copy_from_slice(b"dex\n039\0");
        too_large[32..36].copy_from_slice(&9999u32.to_le_bytes());
        let p2 = temp_dex("bad_size.dex", &too_large);
        let r2 = inspect_dex_header(p2.to_str().unwrap());
        let _ = std::fs::remove_file(&p2);
        assert!(!r2.valid);
        assert!(r2.error.unwrap_or_default().contains("invalid DEX file_size"));

        let p3 = temp_dex("truncated.dex", b"dex\n039");
        assert!(!inspect_dex_header(p3.to_str().unwrap()).valid);
        let _ = std::fs::remove_file(&p3);
    }
}
