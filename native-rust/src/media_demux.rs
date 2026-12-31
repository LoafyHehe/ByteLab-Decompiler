use serde::Serialize;
use std::fs;

#[derive(Debug, Clone, Serialize)]
pub struct OggPageInfo {
    pub offset: usize,
    pub version: u8,
    pub header_type: u8,
    pub serial_no: u32,
    pub page_seq: u32,
    pub segment_count: u8,
    pub payload_size: usize,
}

#[derive(Debug, Clone, Serialize)]
pub struct MediaDemuxReport {
    pub ok: bool,
    pub format: String,
    pub payload_offset: usize,
    pub ogg_pages: Vec<OggPageInfo>,
    pub error: Option<String>,
}

pub fn gst2_payload_offset(format_flags: u32) -> usize {
    if (format_flags & 0x01) != 0 {
        56
    } else {
        52
    }
}

pub fn parse_media_demux_bytes(bytes: &[u8]) -> MediaDemuxReport {
    if bytes.len() >= 4 && &bytes[0..4] == b"GST2" {
        let flags = if bytes.len() >= 48 {
            u32::from_le_bytes(bytes[44..48].try_into().unwrap())
        } else {
            0
        };
        return MediaDemuxReport {
            ok: true,
            format: "GST2 (Godot StreamTexture2D)".to_string(),
            payload_offset: gst2_payload_offset(flags),
            ogg_pages: Vec::new(),
            error: None,
        };
    }
    if bytes.len() >= 4 && &bytes[0..4] == b"RSRC" {
        return MediaDemuxReport {
            ok: true,
            format: "RSRC (Godot Binary Resource)".to_string(),
            payload_offset: 0,
            ogg_pages: Vec::new(),
            error: None,
        };
    }
    if bytes.len() >= 27 && &bytes[0..4] == b"OggS" {
        let mut pages = Vec::new();
        let mut pos = 0usize;
        while pos + 27 <= bytes.len() && &bytes[pos..pos + 4] == b"OggS" && pages.len() < 64 {
            let version = bytes[pos + 4];
            let header_type = bytes[pos + 5];
            let serial_no = u32::from_le_bytes(bytes[pos + 14..pos + 18].try_into().unwrap());
            let page_seq = u32::from_le_bytes(bytes[pos + 18..pos + 22].try_into().unwrap());
            let segs = bytes[pos + 26] as usize;
            if pos + 27 + segs > bytes.len() {
                break;
            }
            let payload_size: usize = bytes[pos + 27..pos + 27 + segs].iter().map(|&v| v as usize).sum();
            pages.push(OggPageInfo {
                offset: pos,
                version,
                header_type,
                serial_no,
                page_seq,
                segment_count: segs as u8,
                payload_size,
            });
            pos = pos + 27 + segs + payload_size;
        }
        return MediaDemuxReport {
            ok: true,
            format: "OGG".to_string(),
            payload_offset: 0,
            ogg_pages: pages,
            error: None,
        };
    }

    MediaDemuxReport {
        ok: false,
        format: "UNKNOWN".to_string(),
        payload_offset: 0,
        ogg_pages: Vec::new(),
        error: Some("Unrecognized media container magic".to_string()),
    }
}

pub fn inspect_media_demux_file(path: &str) -> MediaDemuxReport {
    match fs::read(path) {
        Ok(b) => parse_media_demux_bytes(&b),
        Err(e) => MediaDemuxReport {
            ok: false,
            format: "UNKNOWN".to_string(),
            payload_offset: 0,
            ogg_pages: Vec::new(),
            error: Some(format!("Failed to read media file: {e}")),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_ogg_page_and_gst2() {
        let mut ogg = vec![0u8; 32];
        ogg[0..4].copy_from_slice(b"OggS");
        ogg[14..18].copy_from_slice(&42u32.to_le_bytes());
        ogg[26] = 1;
        ogg[27] = 4;
        let rep = parse_media_demux_bytes(&ogg);
        assert!(rep.ok);
        assert_eq!(rep.format, "OGG");
        assert_eq!(rep.ogg_pages[0].serial_no, 42);
        assert_eq!(rep.ogg_pages[0].payload_size, 4);

        let gst = parse_media_demux_bytes(b"GST2\0\0\0\0");
        assert!(gst.ok);
        assert_eq!(gst.payload_offset, 52);
    }
}
