use serde::Serialize;

#[derive(Serialize)]
pub struct ArscHeaderInfo {
    pub is_arsc: bool,
    pub header_size: u16,
    pub declared_size: u32,
    pub package_count: u32,
    pub error: Option<String>,
}

pub fn inspect_arsc_header(bytes: &[u8]) -> ArscHeaderInfo {
    if bytes.len() < 12 {
        return ArscHeaderInfo {
            is_arsc: false,
            header_size: 0,
            declared_size: 0,
            package_count: 0,
            error: Some("buffer smaller than 12 bytes".to_string()),
        };
    }
    let chunk_type = u16::from_le_bytes([bytes[0], bytes[1]]);
    let header_size = u16::from_le_bytes([bytes[2], bytes[3]]);
    let declared_size = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
    let package_count = u32::from_le_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]);

    ArscHeaderInfo {
        is_arsc: chunk_type == 0x0002,
        header_size,
        declared_size,
        package_count,
        error: None,
    }
}
