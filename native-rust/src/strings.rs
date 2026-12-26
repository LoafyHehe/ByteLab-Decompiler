use serde::Serialize;
use std::collections::BTreeSet;
use std::fs::File;
use std::io::{BufReader, Read};
use zip::ZipArchive;

const MAX_SCAN_BYTES: usize = 32 * 1024 * 1024;
const MAX_ARCHIVE_ENTRIES: usize = 512;

#[derive(Serialize, Clone, Debug)]
pub struct ExtractedEndpoint {
    pub value: String,
    pub kind: String,
    pub source_file: String,
}

#[derive(Serialize, Clone, Debug)]
pub struct DecodedBase64Hint {
    pub encoded: String,
    pub decoded: String,
    pub source_file: String,
}

#[derive(Serialize, Clone, Debug)]
pub struct StringsExtractReport {
    pub ok: bool,
    pub bytes_scanned: u64,
    pub endpoints: Vec<ExtractedEndpoint>,
    pub godot_paths: Vec<String>,
    pub base64_hints: Vec<DecodedBase64Hint>,
    pub strings_sample: Vec<String>,
    pub error: Option<String>,
}

fn b64_val(b: u8) -> Option<u8> {
    match b {
        b'A'..=b'Z' => Some(b - b'A'),
        b'a'..=b'z' => Some(b - b'a' + 26),
        b'0'..=b'9' => Some(b - b'0' + 52),
        b'+' | b'-' => Some(62),
        b'/' | b'_' => Some(63),
        _ => None,
    }
}

fn decode_base64_ascii(token: &str) -> Option<String> {
    let bytes = token.as_bytes();
    if bytes.len() < 20 || bytes.len() > 256 || bytes.len() % 4 != 0 {
        return None;
    }
    let mut out = Vec::with_capacity((bytes.len() / 4) * 3);
    let mut i = 0;
    while i < bytes.len() {
        let a = b64_val(bytes[i])?;
        let b = b64_val(bytes[i + 1])?;
        let c = if bytes[i + 2] == b'=' {
            None
        } else {
            Some(b64_val(bytes[i + 2])?)
        };
        let d = if bytes[i + 3] == b'=' {
            None
        } else {
            Some(b64_val(bytes[i + 3])?)
        };
        out.push((a << 2) | (b >> 4));
        if let Some(cv) = c {
            out.push((b << 4) | (cv >> 2));
            if let Some(dv) = d {
                out.push((cv << 6) | dv);
            }
        }
        i += 4;
    }
    if out.len() < 10 {
        return None;
    }
    let printable = out
        .iter()
        .filter(|&&c| (0x20..=0x7e).contains(&c) || c == b'\n' || c == b'\t')
        .count();
    if printable * 10 < out.len() * 9 {
        return None;
    }
    let decoded = String::from_utf8(out).ok()?;
    if decoded.chars().any(|c| c.is_ascii_alphanumeric()) {
        Some(decoded)
    } else {
        None
    }
}

fn is_ipv4_candidate(s: &str) -> Option<&'static str> {
    let mut parts = s.split('.');
    let mut octets = [0u8; 4];
    for slot in &mut octets {
        let p = parts.next()?;
        if p.is_empty() || p.len() > 3 || !p.bytes().all(|b| b.is_ascii_digit()) {
            return None;
        }
        *slot = p.parse::<u8>().ok()?;
    }
    if parts.next().is_some() {
        return None;
    }
    let [a, b, _, _] = octets;
    if a == 0 || a == 127 || (a == 169 && b == 254) {
        return Some("PRIVATE_IP");
    }
    if a == 10 || (a == 192 && b == 168) || (a == 172 && (16..=31).contains(&b)) {
        return Some("PRIVATE_IP");
    }
    if a >= 224 {
        return None;
    }
    Some("PUBLIC_IP")
}

fn trim_url_end(s: &str) -> &str {
    s.trim_end_matches(|c: char| {
        matches!(
            c,
            '"' | '\'' | ')' | ']' | '}' | '>' | ',' | ';' | ' ' | '\\'
        )
    })
}

fn scan_run(
    run: &str,
    source_file: &str,
    endpoints_seen: &mut BTreeSet<String>,
    endpoints: &mut Vec<ExtractedEndpoint>,
    godot_paths: &mut BTreeSet<String>,
    b64_seen: &mut BTreeSet<String>,
    base64_hints: &mut Vec<DecodedBase64Hint>,
    strings_sample: &mut Vec<String>,
    max_results: usize,
) {
    let lower = run.to_ascii_lowercase();

    // Godot resource paths
    for needle in ["res://", "user://"] {
        if let Some(pos) = lower.find(needle) {
            let tail = &run[pos..];
            let end = tail
                .find(|c: char| c.is_whitespace() || matches!(c, '"' | '\'' | ')' | ']' | ','))
                .unwrap_or(tail.len());
            let path = &tail[..end];
            if path.len() > needle.len() && godot_paths.len() < max_results {
                godot_paths.insert(path.to_string());
            }
        }
    }

    // URLs / WebSockets / Webhooks
    for scheme in ["https://", "http://", "wss://", "ws://"] {
        if let Some(pos) = lower.find(scheme) {
            if endpoints.len() < max_results {
                let tail = &run[pos..];
                let end = tail
                    .find(|c: char| c.is_whitespace() || matches!(c, '"' | '\'' | ')' | ']' | '<' | '>'))
                    .unwrap_or(tail.len());
                let url = trim_url_end(&tail[..end]);
                if url.len() > scheme.len() + 3 && endpoints_seen.insert(url.to_string()) {
                    let ulow = url.to_ascii_lowercase();
                    let kind = if ulow.contains("discord.com/api/webhooks")
                        || ulow.contains("discordapp.com/api/webhooks")
                        || ulow.contains("hooks.slack.com")
                        || ulow.contains("api.telegram.org/bot")
                    {
                        "WEBHOOK"
                    } else if scheme.starts_with("ws") {
                        "WEBSOCKET"
                    } else {
                        "URL"
                    };
                    endpoints.push(ExtractedEndpoint {
                        value: url.to_string(),
                        kind: kind.to_string(),
                        source_file: source_file.to_string(),
                    });
                }
            }
        }
    }

    // Standalone or embedded IPv4 and Base64 tokens
    for tok in run.split(|c: char| {
        c.is_whitespace() || matches!(c, '"' | '\'' | ',' | ';' | '=' | '(' | ')' | '[' | ']' | '{' | '}')
    }) {
        if tok.len() >= 7 && tok.len() <= 15 && endpoints.len() < max_results {
            if let Some(kind) = is_ipv4_candidate(tok) {
                if endpoints_seen.insert(tok.to_string()) {
                    endpoints.push(ExtractedEndpoint {
                        value: tok.to_string(),
                        kind: kind.to_string(),
                        source_file: source_file.to_string(),
                    });
                }
            }
        } else if tok.len() >= 20
            && tok.len() <= 256
            && base64_hints.len() < (max_results / 2).max(20)
            && !tok.contains("://")
            && !b64_seen.contains(tok)
        {
            if let Some(decoded) = decode_base64_ascii(tok) {
                b64_seen.insert(tok.to_string());
                base64_hints.push(DecodedBase64Hint {
                    encoded: tok.to_string(),
                    decoded,
                    source_file: source_file.to_string(),
                });
            }
        }
    }

    if strings_sample.len() < 80 && run.len() >= 6 && run.len() <= 120 {
        if run.bytes().any(|b| b.is_ascii_alphabetic()) {
            strings_sample.push(run.to_string());
        }
    }
}

fn scan_bytes_for_strings(
    data: &[u8],
    source_file: &str,
    endpoints_seen: &mut BTreeSet<String>,
    endpoints: &mut Vec<ExtractedEndpoint>,
    godot_paths: &mut BTreeSet<String>,
    b64_seen: &mut BTreeSet<String>,
    base64_hints: &mut Vec<DecodedBase64Hint>,
    strings_sample: &mut Vec<String>,
    max_results: usize,
) {
    let mut start: Option<usize> = None;
    for (i, &b) in data.iter().enumerate() {
        let printable = (0x20..=0x7e).contains(&b);
        if printable {
            if start.is_none() {
                start = Some(i);
            }
        } else if let Some(s) = start.take() {
            if i - s >= 6 {
                if let Ok(run) = std::str::from_utf8(&data[s..i]) {
                    scan_run(
                        run,
                        source_file,
                        endpoints_seen,
                        endpoints,
                        godot_paths,
                        b64_seen,
                        base64_hints,
                        strings_sample,
                        max_results,
                    );
                }
            }
        }
    }
    if let Some(s) = start {
        if data.len() - s >= 6 {
            if let Ok(run) = std::str::from_utf8(&data[s..]) {
                scan_run(
                    run,
                    source_file,
                    endpoints_seen,
                    endpoints,
                    godot_paths,
                    b64_seen,
                    base64_hints,
                    strings_sample,
                    max_results,
                );
            }
        }
    }
}

/// Extracts URLs, webhooks, WebSockets, IPv4 addresses, Godot `res://`/`user://` paths,
/// and valid Base64 hints in a single fast native pass across files or ZIP/APK archives.
pub fn extract_strings_and_endpoints(path: &str, max_results: usize) -> StringsExtractReport {
    let cap = max_results.clamp(10, 1000);
    let mut endpoints_seen = BTreeSet::new();
    let mut endpoints = Vec::new();
    let mut godot_paths = BTreeSet::new();
    let mut b64_seen = BTreeSet::new();
    let mut base64_hints = Vec::new();
    let mut strings_sample = Vec::new();
    let mut bytes_scanned = 0u64;

    if let Ok(file) = File::open(path) {
        if let Ok(mut zip) = ZipArchive::new(BufReader::with_capacity(64 * 1024, file)) {
            let total = zip.len().min(MAX_ARCHIVE_ENTRIES);
            let mut buf = Vec::<u8>::new();
            for i in 0..total {
                if bytes_scanned as usize >= MAX_SCAN_BYTES {
                    break;
                }
                if let Ok(mut entry) = zip.by_index(i) {
                    if entry.is_dir() || entry.size() > 8 * 1024 * 1024 {
                        continue;
                    }
                    let name = entry.name().to_string();
                    let lower = name.to_ascii_lowercase();
                    let ok_ext = lower.ends_with(".dex")
                        || lower.ends_with(".xml")
                        || lower.ends_with(".js")
                        || lower.ends_with(".json")
                        || lower.ends_with(".txt")
                        || lower.ends_with(".cfg")
                        || lower.ends_with(".gd")
                        || lower.ends_with(".gdc")
                        || lower.ends_with(".tscn")
                        || lower.ends_with(".tres")
                        || lower.ends_with(".remap")
                        || lower.ends_with(".import")
                        || lower.ends_with(".so")
                        || lower.ends_with(".dll");
                    if !ok_ext {
                        continue;
                    }
                    buf.clear();
                    let limit = (MAX_SCAN_BYTES - bytes_scanned as usize).min(4 * 1024 * 1024);
                    if entry.take(limit as u64).read_to_end(&mut buf).is_ok() {
                        bytes_scanned = bytes_scanned.saturating_add(buf.len() as u64);
                        scan_bytes_for_strings(
                            &buf,
                            &name,
                            &mut endpoints_seen,
                            &mut endpoints,
                            &mut godot_paths,
                            &mut b64_seen,
                            &mut base64_hints,
                            &mut strings_sample,
                            cap,
                        );
                    }
                }
            }
            return StringsExtractReport {
                ok: true,
                bytes_scanned,
                endpoints,
                godot_paths: godot_paths.into_iter().collect(),
                base64_hints,
                strings_sample,
                error: None,
            };
        }
    }

    let file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return StringsExtractReport {
                ok: false,
                bytes_scanned: 0,
                endpoints: Vec::new(),
                godot_paths: Vec::new(),
                base64_hints: Vec::new(),
                strings_sample: Vec::new(),
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let mut buf = Vec::new();
    if let Err(e) = file.take(MAX_SCAN_BYTES as u64).read_to_end(&mut buf) {
        return StringsExtractReport {
            ok: false,
            bytes_scanned: 0,
            endpoints: Vec::new(),
            godot_paths: Vec::new(),
            base64_hints: Vec::new(),
            strings_sample: Vec::new(),
            error: Some(format!("read error: {e}")),
        };
    }
    bytes_scanned = buf.len() as u64;
    let source = std::path::Path::new(path)
        .file_name()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| path.to_string());
    scan_bytes_for_strings(
        &buf,
        &source,
        &mut endpoints_seen,
        &mut endpoints,
        &mut godot_paths,
        &mut b64_seen,
        &mut base64_hints,
        &mut strings_sample,
        cap,
    );

    StringsExtractReport {
        ok: true,
        bytes_scanned,
        endpoints,
        godot_paths: godot_paths.into_iter().collect(),
        base64_hints,
        strings_sample,
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn extracts_endpoints_godot_paths_and_base64() {
        let dir = std::env::temp_dir().join(format!("bytelab_rust_str_{}", std::process::id()));
        let _ = std::fs::create_dir_all(&dir);
        let f = dir.join("sample.bin");
        // "https://secret.example.org/api" base64
        let sample = b"hdr\0https://discord.com/api/webhooks/123/abc\0wss://live.example.com\0res://scripts/autoload/save_manager.gdc\0aHR0cHM6Ly9zZWNyZXQuZXhhbXBsZS5vcmcvYXBp\045.33.32.156\0192.168.1.5\0";
        std::fs::write(&f, sample).unwrap();
        let rep = extract_strings_and_endpoints(f.to_str().unwrap(), 100);
        let _ = std::fs::remove_dir_all(&dir);
        assert!(rep.ok);
        assert!(rep.endpoints.iter().any(|e| e.kind == "WEBHOOK"));
        assert!(rep.endpoints.iter().any(|e| e.kind == "WEBSOCKET"));
        assert!(rep.endpoints.iter().any(|e| e.kind == "PUBLIC_IP" && e.value == "45.33.32.156"));
        assert!(rep.endpoints.iter().any(|e| e.kind == "PRIVATE_IP" && e.value == "192.168.1.5"));
        assert!(rep.godot_paths.iter().any(|p| p.contains("save_manager.gdc")));
        assert!(rep.base64_hints.iter().any(|h| h.decoded.contains("secret.example.org")));
    }
}
