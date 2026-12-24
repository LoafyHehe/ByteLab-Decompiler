use serde::Serialize;
use std::fs::File;
use std::io::BufReader;
use zip::ZipArchive;

const MAX_ENTRIES: usize = 20_000;

#[derive(Serialize)]
pub struct ArchiveEntryReport {
    pub path: String,
    pub compressed_size: u64,
    pub uncompressed_size: u64,
    pub crc32: u32,
}

#[derive(Serialize)]
pub struct ArchiveSummary {
    pub ok: bool,
    pub entry_count: usize,
    pub total_compressed: u64,
    pub total_uncompressed: u64,
    pub truncated: bool,
    pub entries: Vec<ArchiveEntryReport>,
    pub error: Option<String>,
}

pub fn sanitize_zip_path(raw: &str) -> Option<String> {
    if raw.contains('\0') {
        return None;
    }
    let norm = raw.replace('\\', "/");
    let trimmed = norm.trim_start_matches('/');
    if trimmed.is_empty() || trimmed.split('/').any(|seg| seg == "..") {
        return None;
    }
    Some(trimmed.to_string())
}

pub fn inspect_archive(path: &str) -> ArchiveSummary {
    let file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return ArchiveSummary {
                ok: false,
                entry_count: 0,
                total_compressed: 0,
                total_uncompressed: 0,
                truncated: false,
                entries: Vec::new(),
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let mut archive = match ZipArchive::new(BufReader::with_capacity(64 * 1024, file)) {
        Ok(a) => a,
        Err(e) => {
            return ArchiveSummary {
                ok: false,
                entry_count: 0,
                total_compressed: 0,
                total_uncompressed: 0,
                truncated: false,
                entries: Vec::new(),
                error: Some(format!("zip error: {e}")),
            }
        }
    };

    let total = archive.len();
    let limit = total.min(MAX_ENTRIES);
    let mut entries = Vec::with_capacity(limit.min(512));
    let mut total_comp = 0u64;
    let mut total_uncomp = 0u64;

    for i in 0..limit {
        if let Ok(entry) = archive.by_index_raw(i) {
            if let Some(safe) = sanitize_zip_path(entry.name()) {
                total_comp = total_comp.saturating_add(entry.compressed_size());
                total_uncomp = total_uncomp.saturating_add(entry.size());
                if entries.len() < 500 {
                    entries.push(ArchiveEntryReport {
                        path: safe,
                        compressed_size: entry.compressed_size(),
                        uncompressed_size: entry.size(),
                        crc32: entry.crc32(),
                    });
                }
            }
        }
    }

    ArchiveSummary {
        ok: true,
        entry_count: total,
        total_compressed: total_comp,
        total_uncompressed: total_uncomp,
        truncated: total > entries.len(),
        entries,
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    fn temp_path(name: &str) -> std::path::PathBuf {
        std::env::temp_dir().join(format!("bytelab_rust_arch_{}_{}", std::process::id(), name))
    }

    #[test]
    fn rejects_path_traversal_and_null_bytes() {
        assert_eq!(sanitize_zip_path("../../etc/passwd"), None);
        assert_eq!(sanitize_zip_path("foo/../bar.dex"), None);
        assert_eq!(sanitize_zip_path("classes\0.dex"), None);
        assert_eq!(sanitize_zip_path(""), None);
        assert_eq!(sanitize_zip_path("/"), None);
        assert_eq!(
            sanitize_zip_path("/res\\values\\strings.xml").as_deref(),
            Some("res/values/strings.xml")
        );
    }

    #[test]
    fn rejects_malformed_archive() {
        let p = temp_path("bad.apk");
        std::fs::write(&p, b"not a zip archive payload").unwrap();
        let report = inspect_archive(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(!report.ok);
        assert!(report.error.is_some());
    }

    #[test]
    fn inspects_valid_zip_and_filters_unsafe_entries() {
        let p = temp_path("valid.apk");
        {
            let f = File::create(&p).unwrap();
            let mut zw = ZipWriter::new(f);
            let opts = SimpleFileOptions::default();
            zw.start_file("classes.dex", opts).unwrap();
            zw.write_all(b"dex\n039\0payload").unwrap();
            zw.start_file("../evil.sh", opts).unwrap();
            zw.write_all(b"echo bad").unwrap();
            zw.finish().unwrap();
        }
        let report = inspect_archive(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(report.ok);
        assert_eq!(report.entry_count, 2);
        assert_eq!(report.entries.len(), 1);
        assert_eq!(report.entries[0].path, "classes.dex");
    }

    #[test]
    fn caps_returned_entries_below_limit() {
        let p = temp_path("many.zip");
        {
            let f = File::create(&p).unwrap();
            let mut zw = ZipWriter::new(f);
            let opts = SimpleFileOptions::default();
            for i in 0..515 {
                zw.start_file(format!("a/f{i}.txt"), opts).unwrap();
                zw.write_all(b"x").unwrap();
            }
            zw.finish().unwrap();
        }
        let report = inspect_archive(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(report.ok);
        assert_eq!(report.entry_count, 515);
        assert_eq!(report.entries.len(), 500);
        assert!(report.truncated);
    }
}
