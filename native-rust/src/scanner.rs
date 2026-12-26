use serde::Serialize;
use std::fs::File;
use std::io::{BufReader, Read};
use zip::ZipArchive;

const CHUNK_SIZE: usize = 128 * 1024;
const MAX_SCAN_PER_ENTRY: u64 = 48 * 1024 * 1024;
const MAX_ARCHIVE_ENTRIES: usize = 1024;
const MAX_PATTERNS: usize = 128;
const MAX_HITS: usize = 256;

#[derive(Serialize)]
pub struct PatternHit {
    pub pattern: String,
    pub entry: String,
    pub count: u32,
}

#[derive(Serialize)]
pub struct PatternScanReport {
    pub ok: bool,
    pub is_archive: bool,
    pub entries_scanned: usize,
    pub bytes_scanned: u64,
    pub total_matches: u64,
    pub truncated: bool,
    pub hits: Vec<PatternHit>,
    pub error: Option<String>,
}

struct CompiledPattern {
    original: String,
    lower_bytes: Vec<u8>,
}

struct PatternMatcher {
    patterns: Vec<CompiledPattern>,
    buckets: Vec<Vec<usize>>,
    max_len: usize,
}

impl PatternMatcher {
    fn compile(raw_patterns: &[String]) -> Self {
        let mut patterns = Vec::new();
        let mut buckets: Vec<Vec<usize>> = (0..256).map(|_| Vec::new()).collect();
        let mut max_len = 0usize;

        for raw in raw_patterns.iter().take(MAX_PATTERNS) {
            let trimmed = raw.trim();
            if trimmed.len() < 2 {
                continue;
            }
            let lower: Vec<u8> = trimmed
                .as_bytes()
                .iter()
                .map(|b| b.to_ascii_lowercase())
                .collect();
            let p_idx = patterns.len();
            let fb = lower[0];
            buckets[fb as usize].push(p_idx);
            if fb.is_ascii_lowercase() {
                buckets[fb.to_ascii_uppercase() as usize].push(p_idx);
            }
            if lower.len() > max_len {
                max_len = lower.len();
            }
            patterns.push(CompiledPattern {
                original: trimmed.to_string(),
                lower_bytes: lower,
            });
        }

        Self {
            patterns,
            buckets,
            max_len,
        }
    }

    fn scan_slice(&self, data: &[u8], counts: &mut [u32], scan_limit: usize) {
        let len = data.len();
        if len == 0 || self.patterns.is_empty() {
            return;
        }
        let end = scan_limit.min(len);
        for i in 0..end {
            let bucket = &self.buckets[data[i] as usize];
            if bucket.is_empty() {
                continue;
            }
            for &p_idx in bucket {
                let pb = &self.patterns[p_idx].lower_bytes;
                let plen = pb.len();
                if i + plen > len {
                    continue;
                }
                let mut matched = true;
                for j in 1..plen {
                    if data[i + j].to_ascii_lowercase() != pb[j] {
                        matched = false;
                        break;
                    }
                }
                if matched {
                    counts[p_idx] = counts[p_idx].saturating_add(1);
                }
            }
        }
    }
}

fn scan_reader<R: Read>(
    mut reader: R,
    matcher: &PatternMatcher,
    entry_name: &str,
    hits: &mut Vec<PatternHit>,
    bytes_scanned: &mut u64,
    total_matches: &mut u64,
    truncated: &mut bool,
) {
    let overlap = matcher.max_len.saturating_sub(1);
    let mut buf = vec![0u8; CHUNK_SIZE + overlap];
    let mut carry = 0usize;
    let mut entry_bytes = 0u64;
    let mut counts = vec![0u32; matcher.patterns.len()];

    while entry_bytes < MAX_SCAN_PER_ENTRY {
        let n = match reader.read(&mut buf[carry..carry + CHUNK_SIZE]) {
            Ok(0) => break,
            Ok(n) => n,
            Err(_) => break,
        };
        entry_bytes += n as u64;
        *bytes_scanned = bytes_scanned.saturating_add(n as u64);
        let valid_len = carry + n;
        let scan_end = if valid_len > overlap {
            valid_len - overlap
        } else {
            0
        };
        if scan_end > 0 {
            matcher.scan_slice(&buf[..valid_len], &mut counts, scan_end);
        }
        if valid_len >= overlap {
            buf.copy_within(valid_len - overlap..valid_len, 0);
            carry = overlap;
        } else {
            carry = valid_len;
        }
    }

    if carry > 0 {
        matcher.scan_slice(&buf[..carry], &mut counts, carry);
    }

    for (idx, &cnt) in counts.iter().enumerate() {
        if cnt > 0 {
            *total_matches = total_matches.saturating_add(cnt as u64);
            if hits.len() < MAX_HITS {
                hits.push(PatternHit {
                    pattern: matcher.patterns[idx].original.clone(),
                    entry: entry_name.to_string(),
                    count: cnt,
                });
            } else {
                *truncated = true;
            }
        }
    }
}

/// Scans a raw file or ZIP/APK/IPA archive in one streaming pass for ASCII case-insensitive patterns.
pub fn scan_patterns_file(path: &str, patterns_newline: &str) -> PatternScanReport {
    let raw_list: Vec<String> = patterns_newline
        .lines()
        .map(|s| s.trim().to_string())
        .filter(|s| s.len() >= 2)
        .collect();
    let matcher = PatternMatcher::compile(&raw_list);
    if matcher.patterns.is_empty() {
        return PatternScanReport {
            ok: true,
            is_archive: false,
            entries_scanned: 0,
            bytes_scanned: 0,
            total_matches: 0,
            truncated: false,
            hits: Vec::new(),
            error: None,
        };
    }

    let mut hits = Vec::new();
    let mut bytes_scanned = 0u64;
    let mut total_matches = 0u64;
    let mut entries_scanned = 0usize;
    let mut truncated = false;

    if let Ok(file) = File::open(path) {
        if let Ok(mut zip) = ZipArchive::new(BufReader::with_capacity(64 * 1024, file)) {
            let total = zip.len();
            let limit = total.min(MAX_ARCHIVE_ENTRIES);
            if total > MAX_ARCHIVE_ENTRIES {
                truncated = true;
            }
            for i in 0..limit {
                if hits.len() >= MAX_HITS {
                    truncated = true;
                    break;
                }
                if let Ok(entry) = zip.by_index(i) {
                    if entry.is_dir() {
                        continue;
                    }
                    let entry_name = entry.name().to_string();
                    let lower = entry_name.to_ascii_lowercase();
                    let interesting = lower.ends_with(".dex")
                        || lower.ends_with(".xml")
                        || lower.ends_with(".js")
                        || lower.ends_with(".json")
                        || lower.ends_with(".txt")
                        || lower.ends_with(".cfg")
                        || lower.ends_with(".ini")
                        || lower.ends_with(".dll")
                        || lower.ends_with(".exe")
                        || lower.ends_with(".so")
                        || lower.ends_with(".cs")
                        || lower.ends_with(".kt")
                        || lower.ends_with(".java")
                        || lower.ends_with(".py")
                        || lower.ends_with(".lua")
                        || lower.ends_with(".gd")
                        || lower.ends_with(".gdc")
                        || lower.ends_with(".tscn")
                        || lower.ends_with(".tres")
                        || lower.ends_with(".remap")
                        || lower.ends_with(".import")
                        || lower.ends_with(".pck")
                        || lower.ends_with(".sparsepck")
                        || lower.ends_with(".plist")
                        || lower.starts_with("assets/");
                    if !interesting || entry.size() > MAX_SCAN_PER_ENTRY {
                        continue;
                    }
                    entries_scanned += 1;
                    scan_reader(
                        entry,
                        &matcher,
                        &entry_name,
                        &mut hits,
                        &mut bytes_scanned,
                        &mut total_matches,
                        &mut truncated,
                    );
                }
            }
            return PatternScanReport {
                ok: true,
                is_archive: true,
                entries_scanned,
                bytes_scanned,
                total_matches,
                truncated,
                hits,
                error: None,
            };
        }
    }

    let file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return PatternScanReport {
                ok: false,
                is_archive: false,
                entries_scanned: 0,
                bytes_scanned: 0,
                total_matches: 0,
                truncated: false,
                hits: Vec::new(),
                error: Some(format!("open error: {e}")),
            }
        }
    };

    entries_scanned = 1;
    scan_reader(
        file,
        &matcher,
        path,
        &mut hits,
        &mut bytes_scanned,
        &mut total_matches,
        &mut truncated,
    );

    PatternScanReport {
        ok: true,
        is_archive: false,
        entries_scanned,
        bytes_scanned,
        total_matches,
        truncated,
        hits,
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    #[test]
    fn scans_case_insensitively_across_chunk_boundary() {
        let p = std::env::temp_dir().join(format!(
            "bytelab_rust_scan_split_{}.bin",
            std::process::id()
        ));
        let mut data = vec![b'.'; CHUNK_SIZE - 5];
        data.extend_from_slice(b"DisCorD.com/api/WebHooks/123");
        data.extend_from_slice(b"---SetWindowsHookEx---");
        std::fs::write(&p, &data).unwrap();
        let rep = scan_patterns_file(
            p.to_str().unwrap(),
            "discord.com/api/webhooks\nsetwindowshookex\nnotpresent",
        );
        let _ = std::fs::remove_file(&p);
        assert!(rep.ok);
        assert_eq!(rep.total_matches, 2);
        assert_eq!(rep.hits.len(), 2);
    }

    #[test]
    fn scans_zip_archive_entries() {
        let p = std::env::temp_dir().join(format!(
            "bytelab_rust_scan_zip_{}.apk",
            std::process::id()
        ));
        {
            let f = File::create(&p).unwrap();
            let mut zw = ZipWriter::new(f);
            let opts = SimpleFileOptions::default();
            zw.start_file("classes.dex", opts).unwrap();
            zw.write_all(b"dex payload GetAsyncKeyState and GetAsyncKeyState")
                .unwrap();
            zw.finish().unwrap();
        }
        let rep = scan_patterns_file(p.to_str().unwrap(), "GetAsyncKeyState");
        let _ = std::fs::remove_file(&p);
        assert!(rep.ok);
        assert!(rep.is_archive);
        assert_eq!(rep.entries_scanned, 1);
        assert_eq!(rep.total_matches, 2);
        assert_eq!(rep.hits[0].entry, "classes.dex");
        assert_eq!(rep.hits[0].count, 2);
    }
}
