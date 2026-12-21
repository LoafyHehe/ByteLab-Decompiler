use std::fs::File;
use std::io::{BufReader, Read};
use zip::ZipArchive;

const CHUNK_SIZE: usize = 64 * 1024;
const MAX_SCAN_PER_ENTRY: u64 = 48 * 1024 * 1024;

pub fn bytes_contain_marker(haystack: &[u8], needle: &[u8]) -> bool {
    if needle.is_empty() || haystack.len() < needle.len() {
        return false;
    }
    haystack.windows(needle.len()).any(|w| w == needle)
}

fn stream_contains_marker<R: Read>(mut reader: R, needle: &[u8]) -> bool {
    if needle.is_empty() {
        return false;
    }
    let overlap = needle.len() - 1;
    let mut buf = vec![0u8; CHUNK_SIZE + overlap];
    let mut carry = 0usize;
    let mut total = 0u64;

    while total < MAX_SCAN_PER_ENTRY {
        let read = match reader.read(&mut buf[carry..carry + CHUNK_SIZE]) {
            Ok(0) => break,
            Ok(n) => n,
            Err(_) => break,
        };
        total += read as u64;
        let valid_len = carry + read;
        if bytes_contain_marker(&buf[..valid_len], needle) {
            return true;
        }
        if valid_len >= overlap {
            buf.copy_within(valid_len - overlap..valid_len, 0);
            carry = overlap;
        } else {
            carry = valid_len;
        }
    }
    false
}

/// Scans raw files or multidex APK/ZIP archives for the ByteLab self-decompilation sentinel.
pub fn scan_file_for_sentinel(path: &str, marker: &str) -> bool {
    let needle = marker.as_bytes();
    if let Ok(file) = File::open(path) {
        if let Ok(mut zip) = ZipArchive::new(BufReader::with_capacity(8192, file)) {
            for i in 0..zip.len() {
                if let Ok(entry) = zip.by_index(i) {
                    if entry.is_dir() {
                        continue;
                    }
                    let name = entry.name();
                    let scan = name.ends_with(".dex")
                        || name.ends_with(".marker")
                        || name == "AndroidManifest.xml"
                        || (name.starts_with("assets/") && entry.size() <= 2 * 1024 * 1024);
                    if scan && stream_contains_marker(entry, needle) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    match File::open(path) {
        Ok(f) => stream_contains_marker(BufReader::with_capacity(CHUNK_SIZE, f), needle),
        Err(_) => false,
    }
}
