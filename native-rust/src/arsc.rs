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

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_valid_arsc_header() {
        let mut buf = [0u8; 12];
        buf[0..2].copy_from_slice(&0x0002u16.to_le_bytes());
        buf[2..4].copy_from_slice(&12u16.to_le_bytes());
        buf[4..8].copy_from_slice(&4096u32.to_le_bytes());
        buf[8..12].copy_from_slice(&1u32.to_le_bytes());
        let info = inspect_arsc_header(&buf);
        assert!(info.is_arsc);
        assert_eq!(info.header_size, 12);
        assert_eq!(info.declared_size, 4096);
        assert_eq!(info.package_count, 1);
    }

    #[test]
    fn rejects_short_or_wrong_magic_arsc() {
        assert!(!inspect_arsc_header(&[0u8; 4]).is_arsc);
        assert!(inspect_arsc_header(&[0u8; 4]).error.is_some());
        let mut wrong = [0u8; 12];
        wrong[0..2].copy_from_slice(&0x0003u16.to_le_bytes());
        assert!(!inspect_arsc_header(&wrong).is_arsc);
    }
}
