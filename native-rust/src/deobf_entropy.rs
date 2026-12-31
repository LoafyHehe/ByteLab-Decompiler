use crate::entropy::compute_slice_entropy;
use serde::Serialize;
use std::fs;

#[derive(Debug, Clone, Serialize)]
pub struct HeatmapBlock {
    pub offset: usize,
    pub length: usize,
    pub entropy: f64,
    pub label: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct DeobfEntropyReport {
    pub ok: bool,
    pub block_size: usize,
    pub overall_entropy: f64,
    pub has_gzip_base64_prefix: bool,
    pub blocks: Vec<HeatmapBlock>,
    pub xor_candidates: Vec<String>,
    pub error: Option<String>,
}

pub fn xor_bytes(data: &[u8], key: u8) -> Vec<u8> {
    data.iter().map(|b| b ^ key).collect()
}

pub fn rot13_bytes(data: &[u8]) -> Vec<u8> {
    data.iter()
        .map(|&b| match b {
            b'A'..=b'Z' => b'A' + ((b - b'A' + 13) % 26),
            b'a'..=b'z' => b'a' + ((b - b'a' + 13) % 26),
            _ => b,
        })
        .collect()
}

pub fn is_gzip_base64_prefix(text: &str) -> bool {
    text.contains("H4sI")
}

pub fn decode_base64(input: &str) -> Option<Vec<u8>> {
    fn val(b: u8) -> Option<u8> {
        match b {
            b'A'..=b'Z' => Some(b - b'A'),
            b'a'..=b'z' => Some(b - b'a' + 26),
            b'0'..=b'9' => Some(b - b'0' + 52),
            b'+' => Some(62),
            b'/' => Some(63),
            _ => None,
        }
    }
    let clean: Vec<u8> = input
        .bytes()
        .filter(|b| !b.is_ascii_whitespace())
        .collect();
    if clean.is_empty() || clean.len() % 4 != 0 {
        return None;
    }
    let mut out = Vec::with_capacity((clean.len() / 4) * 3);
    for chunk in clean.chunks_exact(4) {
        let a = val(chunk[0])?;
        let b = val(chunk[1])?;
        out.push((a << 2) | (b >> 4));
        if chunk[2] != b'=' {
            let c = val(chunk[2])?;
            out.push((b << 4) | (c >> 2));
            if chunk[3] != b'=' {
                let d = val(chunk[3])?;
                out.push((c << 6) | d);
            }
        }
    }
    Some(out)
}

fn classify_entropy(e: f64) -> &'static str {
    if e >= 7.2 {
        "CRITICAL_PACKED"
    } else if e >= 6.0 {
        "HIGH_COMPRESSED"
    } else if e >= 3.5 {
        "CODE_MIXED"
    } else {
        "LOW_SPARSE"
    }
}

pub fn analyze_bytes(data: &[u8], block_size: usize) -> DeobfEntropyReport {
    let bs = block_size.max(64);
    let overall_entropy = compute_slice_entropy(data);
    let mut blocks = Vec::new();
    let mut off = 0usize;
    while off < data.len() && blocks.len() < 256 {
        let end = (off + bs).min(data.len());
        let e = compute_slice_entropy(&data[off..end]);
        blocks.push(HeatmapBlock {
            offset: off,
            length: end - off,
            entropy: e,
            label: classify_entropy(e).to_string(),
        });
        off = end;
    }

    let sample = &data[..data.len().min(512)];
    let mut xor_candidates = Vec::new();
    for key in 1u8..=255 {
        let decoded = xor_bytes(sample, key);
        if decoded.windows(7).any(|w| w == b"http://" || w == b"https:/") {
            xor_candidates.push(format!("xor=0x{key:02X}"));
            if xor_candidates.len() >= 8 {
                break;
            }
        }
    }

    let lossy = String::from_utf8_lossy(sample);
    DeobfEntropyReport {
        ok: true,
        block_size: bs,
        overall_entropy,
        has_gzip_base64_prefix: is_gzip_base64_prefix(&lossy),
        blocks,
        xor_candidates,
        error: None,
    }
}

pub fn inspect_deobf_entropy_file(path: &str, block_size: usize) -> DeobfEntropyReport {
    match fs::read(path) {
        Ok(b) => analyze_bytes(&b, block_size),
        Err(e) => DeobfEntropyReport {
            ok: false,
            block_size,
            overall_entropy: 0.0,
            has_gzip_base64_prefix: false,
            blocks: Vec::new(),
            xor_candidates: Vec::new(),
            error: Some(format!("Failed to read file: {e}")),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn xor_rot13_and_base64_roundtrip() {
        assert_eq!(xor_bytes(&xor_bytes(b"ByteLab", 0x5A), 0x5A), b"ByteLab");
        assert_eq!(rot13_bytes(&rot13_bytes(b"HelloWorld")), b"HelloWorld");
        assert_eq!(decode_base64("Qnl0ZUxhYg==").unwrap(), b"ByteLab");
        assert!(is_gzip_base64_prefix("H4sIAAAAAAAAA"));
    }
}
