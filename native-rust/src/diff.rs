use crate::archive::sanitize_zip_path;
use serde::Serialize;
use std::collections::HashMap;
use std::fs::File;
use std::io::BufReader;
use zip::ZipArchive;

const MAX_DIFF_ENTRIES: usize = 50_000;
const IO_BUF_SIZE: usize = 128 * 1024;

#[derive(Serialize, Clone, Debug)]
pub struct DiffEntryItem {
    pub path: String,
    pub status: String,
    pub old_size: u64,
    pub new_size: u64,
    pub delta_bytes: i64,
}

#[derive(Serialize, Clone, Debug)]
pub struct ArchiveDiffReport {
    pub ok: bool,
    pub left_size_bytes: u64,
    pub right_size_bytes: u64,
    pub unchanged_count: usize,
    pub added_entries: Vec<DiffEntryItem>,
    pub removed_entries: Vec<DiffEntryItem>,
    pub modified_entries: Vec<DiffEntryItem>,
    pub error: Option<String>,
}

struct EntryMeta {
    size: u64,
    crc32: u32,
}

fn read_zip_index(path: &str) -> Result<(u64, HashMap<String, EntryMeta>), String> {
    let file = File::open(path).map_err(|e| format!("open failed: {e}"))?;
    let file_size = file.metadata().map(|m| m.len()).unwrap_or(0);
    let mut archive = ZipArchive::new(BufReader::with_capacity(IO_BUF_SIZE, file))
        .map_err(|e| format!("zip error: {e}"))?;
    let limit = archive.len().min(MAX_DIFF_ENTRIES);
    let mut map = HashMap::with_capacity(limit);
    for i in 0..limit {
        if let Ok(entry) = archive.by_index_raw(i) {
            if entry.is_dir() {
                continue;
            }
            if let Some(safe) = sanitize_zip_path(entry.name()) {
                map.insert(
                    safe,
                    EntryMeta {
                        size: entry.size(),
                        crc32: entry.crc32(),
                    },
                );
            }
        }
    }
    Ok((file_size, map))
}

/// Fast zero-decompression central-directory diff between two APK/ZIP archives.
pub fn diff_archives(left_zip: &str, right_zip: &str) -> ArchiveDiffReport {
    let (left_size, left_map) = match read_zip_index(left_zip) {
        Ok(v) => v,
        Err(e) => {
            return ArchiveDiffReport {
                ok: false,
                left_size_bytes: 0,
                right_size_bytes: 0,
                unchanged_count: 0,
                added_entries: Vec::new(),
                removed_entries: Vec::new(),
                modified_entries: Vec::new(),
                error: Some(format!("left: {e}")),
            }
        }
    };
    let (right_size, right_map) = match read_zip_index(right_zip) {
        Ok(v) => v,
        Err(e) => {
            return ArchiveDiffReport {
                ok: false,
                left_size_bytes: left_size,
                right_size_bytes: 0,
                unchanged_count: 0,
                added_entries: Vec::new(),
                removed_entries: Vec::new(),
                modified_entries: Vec::new(),
                error: Some(format!("right: {e}")),
            }
        }
    };

    let mut added = Vec::new();
    let mut removed = Vec::new();
    let mut modified = Vec::new();
    let mut unchanged = 0usize;

    for (path, r) in &right_map {
        match left_map.get(path) {
            None => added.push(DiffEntryItem {
                path: path.clone(),
                status: "ADDED".to_string(),
                old_size: 0,
                new_size: r.size,
                delta_bytes: r.size.min(i64::MAX as u64) as i64,
            }),
            Some(l) if l.crc32 != r.crc32 || l.size != r.size => modified.push(DiffEntryItem {
                path: path.clone(),
                status: "MODIFIED".to_string(),
                old_size: l.size,
                new_size: r.size,
                delta_bytes: (r.size as i128 - l.size as i128)
                    .clamp(i64::MIN as i128, i64::MAX as i128) as i64,
            }),
            Some(_) => unchanged += 1,
        }
    }
    for (path, l) in &left_map {
        if !right_map.contains_key(path) {
            removed.push(DiffEntryItem {
                path: path.clone(),
                status: "REMOVED".to_string(),
                old_size: l.size,
                new_size: 0,
                delta_bytes: -(l.size.min(i64::MAX as u64) as i64),
            });
        }
    }

    added.sort_by(|a, b| b.new_size.cmp(&a.new_size).then_with(|| a.path.cmp(&b.path)));
    removed.sort_by(|a, b| b.old_size.cmp(&a.old_size).then_with(|| a.path.cmp(&b.path)));
    modified.sort_by(|a, b| {
        b.delta_bytes
            .unsigned_abs()
            .cmp(&a.delta_bytes.unsigned_abs())
            .then_with(|| a.path.cmp(&b.path))
    });

    ArchiveDiffReport {
        ok: true,
        left_size_bytes: left_size,
        right_size_bytes: right_size,
        unchanged_count: unchanged,
        added_entries: added,
        removed_entries: removed,
        modified_entries: modified,
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    fn tmp(name: &str) -> std::path::PathBuf {
        std::env::temp_dir().join(format!("bytelab_diff_{}_{}", std::process::id(), name))
    }

    #[test]
    fn diffs_two_zip_archives_by_crc_and_size() {
        let left = tmp("left.apk");
        let right = tmp("right.apk");
        let opts = SimpleFileOptions::default();
        {
            let mut zw = ZipWriter::new(File::create(&left).unwrap());
            zw.start_file("same.txt", opts).unwrap();
            zw.write_all(b"same").unwrap();
            zw.start_file("mod.txt", opts).unwrap();
            zw.write_all(b"old_val").unwrap();
            zw.start_file("gone.txt", opts).unwrap();
            zw.write_all(b"bye").unwrap();
            zw.finish().unwrap();
        }
        {
            let mut zw = ZipWriter::new(File::create(&right).unwrap());
            zw.start_file("same.txt", opts).unwrap();
            zw.write_all(b"same").unwrap();
            zw.start_file("mod.txt", opts).unwrap();
            zw.write_all(b"new_value_longer").unwrap();
            zw.start_file("new.txt", opts).unwrap();
            zw.write_all(b"hi").unwrap();
            zw.finish().unwrap();
        }
        let rep = diff_archives(left.to_str().unwrap(), right.to_str().unwrap());
        let _ = std::fs::remove_file(&left);
        let _ = std::fs::remove_file(&right);
        assert!(rep.ok);
        assert_eq!(rep.unchanged_count, 1);
        assert_eq!(rep.added_entries.len(), 1);
        assert_eq!(rep.removed_entries.len(), 1);
        assert_eq!(rep.modified_entries.len(), 1);
    }
}
