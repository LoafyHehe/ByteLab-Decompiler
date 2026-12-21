use serde::Serialize;

#[derive(Serialize)]
pub struct AxmlHeaderInfo {
    pub is_axml: bool,
    pub chunk_type: u16,
    pub header_size: u16,
    pub declared_size: u32,
    pub string_pool_count: u32,
    pub error: Option<String>,
}

pub fn inspect_axml_header(bytes: &[u8]) -> AxmlHeaderInfo {
    if bytes.len() < 8 {
        return AxmlHeaderInfo {
            is_axml: false,
            chunk_type: 0,
            header_size: 0,
            declared_size: 0,
            string_pool_count: 0,
            error: Some("buffer smaller than 8 bytes".to_string()),
        };
    }

    let chunk_type = u16::from_le_bytes([bytes[0], bytes[1]]);
    let header_size = u16::from_le_bytes([bytes[2], bytes[3]]);
    let declared_size = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
    let is_axml = chunk_type == 0x0003;

    let mut string_count = 0u32;
    let pool_off = header_size as usize;
    if is_axml && pool_off + 12 <= bytes.len() {
        let ptype = u16::from_le_bytes([bytes[pool_off], bytes[pool_off + 1]]);
        if ptype == 0x0001 {
            string_count = u32::from_le_bytes([
                bytes[pool_off + 8],
                bytes[pool_off + 9],
                bytes[pool_off + 10],
                bytes[pool_off + 11],
            ]);
        }
    }

    AxmlHeaderInfo {
        is_axml,
        chunk_type,
        header_size,
        declared_size,
        string_pool_count: string_count,
        error: None,
    }
}
