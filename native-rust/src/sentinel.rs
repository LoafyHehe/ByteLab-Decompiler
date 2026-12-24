use std::fs::File;
use std::io::{BufReader, Read};
use zip::ZipArchive;

const CHUNK_SIZE: usize = 256 * 1024;
const MAX_SCAN_PER_ENTRY: u64 = 48 * 1024 * 1024;

/// Fast anchored byte search that skips non-matching prefixes before full comparison.
pub fn bytes_contain_marker(haystack: &[u8], needle: &[u8]) -> bool {
    let nlen = needle.len();
    if nlen == 0 || haystack.len() < nlen {
        return false;
    }
    let first = needle[0];
    let last_start = haystack.len() - nlen;
    let mut offset = 0usize;
    while offset <= last_start {
        match haystack[offset..=last_start]
            .iter()
            .position(|&b| b == first)
        {
            Some(rel) => {
                let idx = offset + rel;
                if &haystack[idx..idx + nlen] == needle {
                    return true;
                }
                offset = idx + 1;
            }
            None => return false,
        }
    }
    false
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
    if needle.is_empty() {
        return false;
    }
    if let Ok(file) = File::open(path) {
        if let Ok(mut zip) = ZipArchive::new(BufReader::with_capacity(64 * 1024, file)) {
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
        Ok(f) => stream_contains_marker(f, needle),
        Err(_) => false,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    const MARKER: &str = "BYTELAB_SENTINEL_V1::7c9e2b4a8f10d63e5a9b1c4f8e2d7a05b3c6e9f1a4d8b2c7";

    #[test]
    fn detects_marker_in_slice_and_empty_is_false() {
        assert!(bytes_contain_marker(
            format!("pre{MARKER}post").as_bytes(),
            MARKER.as_bytes()
        ));
        assert!(!bytes_contain_marker(b"clean bytes", MARKER.as_bytes()));
        assert!(!bytes_contain_marker(b"anything", b""));
    }

    #[test]
    fn detects_marker_across_chunk_boundary() {
        let p = std::env::temp_dir().join(format!(
            "bytelab_rust_sent_split_{}.bin",
            std::process::id()
        ));
        let mut data = vec![b'A'; CHUNK_SIZE - 12];
        data.extend_from_slice(MARKER.as_bytes());
        data.extend_from_slice(b"tail");
        std::fs::write(&p, &data).unwrap();
        let hit = scan_file_for_sentinel(p.to_str().unwrap(), MARKER);
        let _ = std::fs::remove_file(&p);
        assert!(hit);
    }

    #[test]
    fn detects_marker_in_multidex_zip_and_passes_clean_zip() {
        let p_hit = std::env::temp_dir().join(format!(
            "bytelab_rust_sent_hit_{}.apk",
            std::process::id()
        ));
        {
            let f = File::create(&p_hit).unwrap();
            let mut zw = ZipWriter::new(f);
            let opts = SimpleFileOptions::default();
            zw.start_file("classes.dex", opts).unwrap();
            zw.write_all(b"clean primary").unwrap();
            zw.start_file("classes2.dex", opts).unwrap();
            zw.write_all(format!("x{MARKER}y").as_bytes()).unwrap();
            zw.finish().unwrap();
        }
        assert!(scan_file_for_sentinel(p_hit.to_str().unwrap(), MARKER));
        let _ = std::fs::remove_file(&p_hit);

        let p_clean = std::env::temp_dir().join(format!(
            "bytelab_rust_sent_clean_{}.apk",
            std::process::id()
        ));
        {
            let f = File::create(&p_clean).unwrap();
            let mut zw = ZipWriter::new(f);
            zw.start_file("classes.dex", SimpleFileOptions::default())
                .unwrap();
            zw.write_all(b"ordinary dex").unwrap();
            zw.finish().unwrap();
        }
        assert!(!scan_file_for_sentinel(p_clean.to_str().unwrap(), MARKER));
        let _ = std::fs::remove_file(&p_clean);
    }
}
