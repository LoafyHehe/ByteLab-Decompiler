use serde::Serialize;
use std::fs;

#[derive(Debug, Clone, Serialize)]
pub struct SwfReport {
    pub ok: bool,
    pub compression: String,
    pub version: u8,
    pub file_length: u32,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct HermesReport {
    pub ok: bool,
    pub version: u32,
    pub file_length: u32,
    pub global_code_index: u32,
    pub function_count: u32,
    pub string_count: u32,
    pub error: Option<String>,
}

const HERMES_MAGIC: u64 = 0x1F19_03C1_03BC_1FC6;

pub fn parse_swf_bytes(bytes: &[u8]) -> SwfReport {
    let err = |msg: &str| SwfReport {
        ok: false,
        compression: "INVALID".to_string(),
        version: 0,
        file_length: 0,
        error: Some(msg.to_string()),
    };
    if bytes.len() < 8 || &bytes[1..3] != b"WS" {
        return err("Missing SWF signature");
    }
    let compression = match bytes[0] {
        b'F' => "FWS (Uncompressed)",
        b'C' => "CWS (Zlib)",
        b'Z' => "ZWS (LZMA)",
        _ => return err("Unknown SWF compression byte"),
    };
    SwfReport {
        ok: true,
        compression: compression.to_string(),
        version: bytes[3],
        file_length: u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]),
        error: None,
    }
}

pub fn parse_hermes_bytes(bytes: &[u8]) -> HermesReport {
    let err = |msg: &str| HermesReport {
        ok: false,
        version: 0,
        file_length: 0,
        global_code_index: 0,
        function_count: 0,
        string_count: 0,
        error: Some(msg.to_string()),
    };
    if bytes.len() < 56 {
        return err("Buffer too small for Hermes HBC header");
    }
    let magic = u64::from_le_bytes(bytes[0..8].try_into().unwrap());
    if magic != HERMES_MAGIC {
        return err("Invalid Hermes HBC magic");
    }
    let version = u32::from_le_bytes(bytes[8..12].try_into().unwrap());
    let file_length = u32::from_le_bytes(bytes[32..36].try_into().unwrap());
    let global_code_index = u32::from_le_bytes(bytes[36..40].try_into().unwrap());
    let function_count = u32::from_le_bytes(bytes[40..44].try_into().unwrap());
    let string_count = u32::from_le_bytes(bytes[48..52].try_into().unwrap());
    HermesReport {
        ok: true,
        version,
        file_length,
        global_code_index,
        function_count,
        string_count,
        error: None,
    }
}

pub fn inspect_swf_file(path: &str) -> SwfReport {
    match fs::read(path) {
        Ok(b) => parse_swf_bytes(&b),
        Err(e) => SwfReport {
            ok: false,
            compression: "INVALID".to_string(),
            version: 0,
            file_length: 0,
            error: Some(format!("Failed to read SWF: {e}")),
        },
    }
}

pub fn inspect_hermes_file(path: &str) -> HermesReport {
    match fs::read(path) {
        Ok(b) => parse_hermes_bytes(&b),
        Err(e) => HermesReport {
            ok: false,
            version: 0,
            file_length: 0,
            global_code_index: 0,
            function_count: 0,
            string_count: 0,
            error: Some(format!("Failed to read HBC: {e}")),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_swf_and_hermes() {
        let mut swf = b"CWS\x20".to_vec();
        swf.extend_from_slice(&65536u32.to_le_bytes());
        let sr = parse_swf_bytes(&swf);
        assert!(sr.ok);
        assert_eq!(sr.compression, "CWS (Zlib)");
        assert_eq!(sr.version, 32);

        let mut hbc = vec![0u8; 64];
        hbc[0..8].copy_from_slice(&HERMES_MAGIC.to_le_bytes());
        hbc[8..12].copy_from_slice(&96u32.to_le_bytes());
        hbc[40..44].copy_from_slice(&1200u32.to_le_bytes());
        let hr = parse_hermes_bytes(&hbc);
        assert!(hr.ok);
        assert_eq!(hr.version, 96);
        assert_eq!(hr.function_count, 1200);
    }
}
