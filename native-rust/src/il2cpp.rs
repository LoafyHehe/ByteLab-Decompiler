use serde::Serialize;
use std::fs;

#[derive(Debug, Clone, Serialize)]
pub struct Il2CppReport {
    pub ok: bool,
    pub sanity_hex: String,
    pub version: u32,
    pub unity_hint: String,
    pub string_literal_offset: u32,
    pub string_literal_size: u32,
    pub string_offset: u32,
    pub string_size: u32,
    pub methods_offset: u32,
    pub methods_size: u32,
    pub types_offset: u32,
    pub types_size: u32,
    pub images_offset: u32,
    pub images_size: u32,
    pub sample_strings: Vec<String>,
    pub dump_cs_header: String,
    pub error: Option<String>,
}

fn u32_le(b: &[u8], off: usize) -> Option<u32> {
    let s = b.get(off..off + 4)?;
    Some(u32::from_le_bytes([s[0], s[1], s[2], s[3]]))
}

pub fn unity_version_hint(version: u32) -> &'static str {
    match version {
        24 => "Unity 2018-2020.1",
        27 => "Unity 2020.2-2021.1",
        29 => "Unity 2021.2-2022.3",
        31 => "Unity 2023+/Unity 6",
        _ => "Unity (other)",
    }
}

pub fn parse_il2cpp_bytes(bytes: &[u8]) -> Il2CppReport {
    let err = |msg: &str| Il2CppReport {
        ok: false,
        sanity_hex: "0x00000000".to_string(),
        version: 0,
        unity_hint: "unknown".to_string(),
        string_literal_offset: 0,
        string_literal_size: 0,
        string_offset: 0,
        string_size: 0,
        methods_offset: 0,
        methods_size: 0,
        types_offset: 0,
        types_size: 0,
        images_offset: 0,
        images_size: 0,
        sample_strings: Vec::new(),
        dump_cs_header: String::new(),
        error: Some(msg.to_string()),
    };

    if bytes.len() < 128 {
        return err("global-metadata.dat too small");
    }
    let sanity = u32_le(bytes, 0).unwrap_or(0);
    let version = u32_le(bytes, 4).unwrap_or(0);
    if sanity != 0xFAB1_1BAF {
        return err(&format!("Invalid IL2CPP sanity magic: 0x{sanity:08X}"));
    }
    let str_lit_off = u32_le(bytes, 8).unwrap_or(0);
    let str_lit_size = u32_le(bytes, 12).unwrap_or(0);
    let str_off = u32_le(bytes, 24).unwrap_or(0);
    let str_size = u32_le(bytes, 28).unwrap_or(0);
    let methods_off = u32_le(bytes, 48).unwrap_or(0);
    let methods_size = u32_le(bytes, 52).unwrap_or(0);
    let types_off = u32_le(bytes, 160).unwrap_or(0);
    let types_size = u32_le(bytes, 164).unwrap_or(0);
    let images_off = u32_le(bytes, 168).unwrap_or(0);
    let images_size = u32_le(bytes, 172).unwrap_or(0);

    let mut sample_strings = Vec::new();
    let start = str_off as usize;
    let end = (str_off.saturating_add(str_size) as usize).min(bytes.len());
    if start < end {
        let mut cur = start;
        while cur < end && sample_strings.len() < 64 {
            let mut stop = cur;
            while stop < end && bytes[stop] != 0 && (stop - cur) < 96 {
                stop += 1;
            }
            if stop > cur {
                if let Ok(s) = std::str::from_utf8(&bytes[cur..stop]) {
                    if s.chars().all(|c| c.is_ascii_graphic() || c == ' ') {
                        sample_strings.push(s.to_string());
                    }
                }
            }
            cur = stop + 1;
        }
    }

    let hint = unity_version_hint(version);
    let dump_cs_header = format!(
        "// ByteLab Rust IL2CPP Metadata Summary\n// Magic 0xFAB11BAF verified\n// Format Version  : {version} ({hint})\n// String Offset   : 0x{str_off:X} ({str_size} bytes)\n// Methods Offset  : 0x{methods_off:X} ({methods_size} bytes)\n"
    );

    Il2CppReport {
        ok: true,
        sanity_hex: format!("0x{sanity:08X}"),
        version,
        unity_hint: hint.to_string(),
        string_literal_offset: str_lit_off,
        string_literal_size: str_lit_size,
        string_offset: str_off,
        string_size: str_size,
        methods_offset: methods_off,
        methods_size: methods_size,
        types_offset: types_off,
        types_size: types_size,
        images_offset: images_off,
        images_size: images_size,
        sample_strings,
        dump_cs_header,
        error: None,
    }
}

pub fn inspect_il2cpp_file(path: &str) -> Il2CppReport {
    match fs::read(path) {
        Ok(b) => parse_il2cpp_bytes(&b),
        Err(e) => Il2CppReport {
            ok: false,
            sanity_hex: "0x00000000".to_string(),
            version: 0,
            unity_hint: "unknown".to_string(),
            string_literal_offset: 0,
            string_literal_size: 0,
            string_offset: 0,
            string_size: 0,
            methods_offset: 0,
            methods_size: 0,
            types_offset: 0,
            types_size: 0,
            images_offset: 0,
            images_size: 0,
            sample_strings: Vec::new(),
            dump_cs_header: String::new(),
            error: Some(format!("Failed to read metadata: {e}")),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_il2cpp_header_and_strings() {
        let mut b = vec![0u8; 256];
        b[0..4].copy_from_slice(&0xFAB1_1BAFu32.to_le_bytes());
        b[4..8].copy_from_slice(&29u32.to_le_bytes());
        b[24..28].copy_from_slice(&200u32.to_le_bytes());
        b[28..32].copy_from_slice(&32u32.to_le_bytes());
        b[200..211].copy_from_slice(b"PlayerMove\0");
        let rep = parse_il2cpp_bytes(&b);
        assert!(rep.ok);
        assert_eq!(rep.version, 29);
        assert_eq!(rep.sample_strings.first().map(|s| s.as_str()), Some("PlayerMove"));
        assert!(rep.dump_cs_header.contains("Magic 0xFAB11BAF verified"));
    }
}
