use crate::archive::sanitize_zip_path;
use crate::media::{find_embedded_media_payload, EmbeddedPayload};
use serde::Serialize;
use std::collections::BTreeSet;
use std::fs::{self, File};
use std::io::{BufReader, Read, Seek, SeekFrom, Write};
use std::path::Path;

const MAX_PCK_DIRECTORY_ENTRIES: usize = 50_000;
const MAX_PATH_LEN: usize = 4096;
const COPY_BUF_SIZE: usize = 64 * 1024;
const PACK_DIR_ENCRYPTED: u32 = 1;
const PACK_REL_FILEBASE: u32 = 2;
const PCK_FILE_FLAG_ENCRYPTED: u32 = 1;
const PCK_FILE_FLAG_REMOVAL: u32 = 2;

#[derive(Serialize, Clone, Debug)]
pub struct GodotPckEntry {
    pub path: String,
    pub offset: u64,
    pub size_bytes: u64,
    pub md5_hex: String,
    pub flags: u32,
    pub is_encrypted: bool,
    pub is_removal: bool,
    pub is_sparse_external: bool,
}

#[derive(Serialize, Clone, Debug)]
pub struct GodotPckCatalog {
    pub ok: bool,
    pub pack_version: u32,
    pub engine_version: String,
    pub pack_flags: u32,
    pub dir_encrypted: bool,
    pub rel_filebase: bool,
    pub is_sparse: bool,
    pub file_base_offset: u64,
    pub total_files: usize,
    pub parsed_entries: usize,
    pub has_project_godot: bool,
    pub has_project_binary: bool,
    pub gd_count: usize,
    pub gdc_count: usize,
    pub tscn_count: usize,
    pub tres_count: usize,
    pub remap_count: usize,
    pub import_count: usize,
    pub media_count: usize,
    pub other_count: usize,
    pub entries: Vec<GodotPckEntry>,
    pub truncated: bool,
    pub error: Option<String>,
}

impl GodotPckCatalog {
    fn err(msg: String) -> Self {
        Self {
            ok: false,
            pack_version: 0,
            engine_version: "Unknown".to_string(),
            pack_flags: 0,
            dir_encrypted: false,
            rel_filebase: false,
            is_sparse: false,
            file_base_offset: 0,
            total_files: 0,
            parsed_entries: 0,
            has_project_godot: false,
            has_project_binary: false,
            gd_count: 0,
            gdc_count: 0,
            tscn_count: 0,
            tres_count: 0,
            remap_count: 0,
            import_count: 0,
            media_count: 0,
            other_count: 0,
            entries: Vec::new(),
            truncated: false,
            error: Some(msg),
        }
    }
}

#[derive(Serialize, Clone, Debug)]
pub struct GodotBatchExtractResult {
    pub ok: bool,
    pub extracted_count: usize,
    pub skipped_encrypted: usize,
    pub skipped_sparse: usize,
    pub skipped_removal: usize,
    pub failed_count: usize,
    pub bytes_written: u64,
    pub error: Option<String>,
}

#[derive(Serialize, Clone, Debug)]
pub struct GodotRemapInfo {
    pub path: Option<String>,
    pub importer: Option<String>,
    pub resource_type: Option<String>,
    pub uid: Option<String>,
}

#[derive(Serialize, Clone, Debug)]
pub struct GodotImportInfo {
    pub importer: Option<String>,
    pub resource_type: Option<String>,
    pub uid: Option<String>,
    pub source_file: Option<String>,
    pub imported_path: Option<String>,
    pub dest_files: Vec<String>,
}

#[derive(Serialize, Clone, Debug)]
pub struct GdcInspectReport {
    pub ok: bool,
    pub magic: String,
    pub format_version: u32,
    pub is_godot4: bool,
    pub is_compressed: bool,
    pub decompressed_size_hint: u32,
    pub file_size: u64,
    pub identifiers: Vec<String>,
    pub string_literals: Vec<String>,
    pub resource_paths: Vec<String>,
    pub autoload_refs: Vec<String>,
    pub likely_api_symbols: Vec<String>,
    pub reconstructed_stub: String,
    pub error: Option<String>,
}

#[derive(Serialize, Clone, Debug)]
pub struct GodotBinaryResReport {
    pub ok: bool,
    pub magic: String,
    pub engine_version: String,
    pub format_version: u32,
    pub big_endian: bool,
    pub use_real64: bool,
    pub compression_mode: u32,
    pub block_size: u32,
    pub uncompressed_size: u32,
    pub embedded_media: Option<EmbeddedPayload>,
    pub preview_strings: Vec<String>,
    pub error: Option<String>,
}

#[inline]
fn read_u32_le(b: &[u8], off: usize) -> Option<u32> {
    let s = b.get(off..off + 4)?;
    Some(u32::from_le_bytes([s[0], s[1], s[2], s[3]]))
}

#[inline]
fn read_u64_le(b: &[u8], off: usize) -> Option<u64> {
    let s = b.get(off..off + 8)?;
    Some(u64::from_le_bytes([
        s[0], s[1], s[2], s[3], s[4], s[5], s[6], s[7],
    ]))
}

fn encode_hex_lower(bytes: &[u8]) -> String {
    const HEX: &[u8; 16] = b"0123456789abcdef";
    let mut out = String::with_capacity(bytes.len() * 2);
    for &b in bytes {
        out.push(HEX[(b >> 4) as usize] as char);
        out.push(HEX[(b & 0x0f) as usize] as char);
    }
    out
}

fn is_media_ext(path_lower: &str) -> bool {
    const EXTS: &[&str] = &[
        ".png",
        ".webp",
        ".jpg",
        ".jpeg",
        ".gif",
        ".bmp",
        ".svg",
        ".ogg",
        ".oga",
        ".opus",
        ".wav",
        ".mp3",
        ".ogv",
        ".ogm",
        ".mp4",
        ".webm",
        ".ctex",
        ".stex",
        ".oggvorbisstr",
        ".oggstr",
        ".sample",
    ];
    EXTS.iter().any(|ext| path_lower.ends_with(ext))
}

fn normalize_res_path(raw: &str) -> String {
    let trimmed = raw.trim().trim_matches('\0');
    let no_scheme = trimmed
        .strip_prefix("res://")
        .or_else(|| trimmed.strip_prefix("RES://"))
        .unwrap_or(trimmed);
    no_scheme.replace('\\', "/").trim_start_matches('/').to_string()
}

/// Parses a Godot 3/4 `GDPC` `.pck` or `.sparsepck` file directory table in bounded memory.
pub fn parse_pck_catalog(path: &str, max_entries: usize) -> GodotPckCatalog {
    let file = match File::open(path) {
        Ok(f) => f,
        Err(e) => return GodotPckCatalog::err(format!("open error: {e}")),
    };
    let file_len = match file.metadata() {
        Ok(m) => m.len(),
        Err(e) => return GodotPckCatalog::err(format!("stat error: {e}")),
    };
    if file_len < 32 {
        return GodotPckCatalog::err("File too small for Godot PCK/sparsepck".to_string());
    }

    let is_sparse_name = path.to_ascii_lowercase().ends_with(".sparsepck");
    let mut reader = BufReader::with_capacity(64 * 1024, file);
    let mut magic = [0u8; 4];
    if reader.read_exact(&mut magic).is_err() {
        return GodotPckCatalog::err("Failed to read GDPC magic header".to_string());
    }
    if &magic != b"GDPC" {
        return GodotPckCatalog::err(format!(
            "Expected GDPC magic header, found {:?}",
            String::from_utf8_lossy(&magic)
        ));
    }

    let mut hdr = [0u8; 16];
    if reader.read_exact(&mut hdr).is_err() {
        return GodotPckCatalog::err("Truncated GDPC header".to_string());
    }
    let pack_version = read_u32_le(&hdr, 0).unwrap_or(0);
    let major = read_u32_le(&hdr, 4).unwrap_or(0);
    let minor = read_u32_le(&hdr, 8).unwrap_or(0);
    let patch = read_u32_le(&hdr, 12).unwrap_or(0);
    let engine_version = format!("{major}.{minor}.{patch}");

    let mut pack_flags = 0u32;
    let mut file_base = 0u64;
    if pack_version >= 2 {
        let mut v2 = [0u8; 12];
        if reader.read_exact(&mut v2).is_err() {
            return GodotPckCatalog::err("Truncated GDPC v2 header".to_string());
        }
        pack_flags = read_u32_le(&v2, 0).unwrap_or(0);
        file_base = read_u64_le(&v2, 4).unwrap_or(0);
    }

    let dir_encrypted = (pack_flags & PACK_DIR_ENCRYPTED) != 0;
    let rel_filebase = (pack_flags & PACK_REL_FILEBASE) != 0;

    // Skip 16 reserved u32 values (64 bytes)
    if reader.seek(SeekFrom::Current(64)).is_err() {
        return GodotPckCatalog::err("Truncated GDPC reserved header".to_string());
    }

    if dir_encrypted {
        return GodotPckCatalog {
            ok: true,
            pack_version,
            engine_version,
            pack_flags,
            dir_encrypted: true,
            rel_filebase,
            is_sparse: is_sparse_name,
            file_base_offset: file_base,
            total_files: 0,
            parsed_entries: 0,
            has_project_godot: false,
            has_project_binary: false,
            gd_count: 0,
            gdc_count: 0,
            tscn_count: 0,
            tres_count: 0,
            remap_count: 0,
            import_count: 0,
            media_count: 0,
            other_count: 0,
            entries: Vec::new(),
            truncated: false,
            error: Some("PCK directory is encrypted (key required)".to_string()),
        };
    }

    let mut count_buf = [0u8; 4];
    if reader.read_exact(&mut count_buf).is_err() {
        return GodotPckCatalog::err("Truncated GDPC file count".to_string());
    }
    let raw_count = u32::from_le_bytes(count_buf) as usize;
    if raw_count > MAX_PCK_DIRECTORY_ENTRIES {
        return GodotPckCatalog::err(format!(
            "Rejected out-of-bounds PCK entry count: {raw_count}"
        ));
    }

    let cap = max_entries.clamp(1, MAX_PCK_DIRECTORY_ENTRIES);
    let mut entries = Vec::with_capacity(raw_count.min(cap).min(1024));
    let mut has_project_godot = false;
    let mut has_project_binary = false;
    let mut gd_count = 0usize;
    let mut gdc_count = 0usize;
    let mut tscn_count = 0usize;
    let mut tres_count = 0usize;
    let mut remap_count = 0usize;
    let mut import_count = 0usize;
    let mut media_count = 0usize;
    let mut other_count = 0usize;
    let mut saw_sparse_external = false;
    let mut parsed = 0usize;

    let mut path_buf = Vec::<u8>::with_capacity(256);
    let meta_size = if pack_version >= 2 { 36usize } else { 32usize };
    let mut meta_buf = [0u8; 36];

    for _ in 0..raw_count {
        let mut len_buf = [0u8; 4];
        if reader.read_exact(&mut len_buf).is_err() {
            break;
        }
        let path_len = u32::from_le_bytes(len_buf) as usize;
        if path_len == 0 || path_len > MAX_PATH_LEN {
            break;
        }
        path_buf.resize(path_len, 0);
        if reader.read_exact(&mut path_buf).is_err() {
            break;
        }
        if reader.read_exact(&mut meta_buf[..meta_size]).is_err() {
            break;
        }

        let raw_path = String::from_utf8_lossy(&path_buf);
        let clean_path = raw_path.trim_end_matches('\0').to_string();
        let entry_off_raw = read_u64_le(&meta_buf, 0).unwrap_or(0);
        let entry_size = read_u64_le(&meta_buf, 8).unwrap_or(0);
        let md5_hex = encode_hex_lower(&meta_buf[16..32]);
        let entry_flags = if pack_version >= 2 {
            read_u32_le(&meta_buf, 32).unwrap_or(0)
        } else {
            0
        };
        let is_encrypted = (entry_flags & PCK_FILE_FLAG_ENCRYPTED) != 0;
        let is_removal = (entry_flags & PCK_FILE_FLAG_REMOVAL) != 0;
        let abs_offset = file_base.saturating_add(entry_off_raw);
        let is_sparse_external =
            !is_removal && entry_size > 0 && abs_offset.saturating_add(entry_size) > file_len;
        if is_sparse_external {
            saw_sparse_external = true;
        }

        let lower = clean_path.to_ascii_lowercase();
        if lower.ends_with("project.godot") {
            has_project_godot = true;
        }
        if lower.ends_with("project.binary") {
            has_project_binary = true;
        }
        if lower.ends_with(".gd") {
            gd_count += 1;
        } else if lower.ends_with(".gdc") {
            gdc_count += 1;
        } else if lower.ends_with(".tscn") || lower.ends_with(".scn") {
            tscn_count += 1;
        } else if lower.ends_with(".tres") || lower.ends_with(".res") {
            tres_count += 1;
        } else if lower.ends_with(".remap") {
            remap_count += 1;
        } else if lower.ends_with(".import") {
            import_count += 1;
        } else if is_media_ext(&lower) {
            media_count += 1;
        } else {
            other_count += 1;
        }

        parsed += 1;
        if entries.len() < cap {
            entries.push(GodotPckEntry {
                path: clean_path,
                offset: abs_offset,
                size_bytes: entry_size,
                md5_hex,
                flags: entry_flags,
                is_encrypted,
                is_removal,
                is_sparse_external,
            });
        }
    }

    GodotPckCatalog {
        ok: true,
        pack_version,
        engine_version,
        pack_flags,
        dir_encrypted: false,
        rel_filebase,
        is_sparse: is_sparse_name || saw_sparse_external,
        file_base_offset: file_base,
        total_files: raw_count,
        parsed_entries: parsed,
        has_project_godot,
        has_project_binary,
        gd_count,
        gdc_count,
        tscn_count,
        tres_count,
        remap_count,
        import_count,
        media_count,
        other_count,
        truncated: parsed > entries.len(),
        entries,
        error: None,
    }
}

fn stream_pck_slice(
    file: &mut File,
    offset: u64,
    size: u64,
    dest_path: &Path,
) -> Result<u64, String> {
    let file_len = file
        .metadata()
        .map_err(|e| format!("stat error: {e}"))?
        .len();
    if offset.saturating_add(size) > file_len {
        return Err("Entry payload lies outside PCK file (sparse external asset)".to_string());
    }
    if let Some(parent) = dest_path.parent() {
        fs::create_dir_all(parent).map_err(|e| format!("mkdir failed: {e}"))?;
    }
    file.seek(SeekFrom::Start(offset))
        .map_err(|e| format!("seek failed: {e}"))?;
    let mut out = File::create(dest_path).map_err(|e| format!("create failed: {e}"))?;
    let mut buf = vec![0u8; COPY_BUF_SIZE];
    let mut remaining = size;
    let mut written = 0u64;
    while remaining > 0 {
        let to_read = (remaining as usize).min(COPY_BUF_SIZE);
        let n = file
            .read(&mut buf[..to_read])
            .map_err(|e| format!("read failed: {e}"))?;
        if n == 0 {
            break;
        }
        out.write_all(&buf[..n])
            .map_err(|e| format!("write failed: {e}"))?;
        remaining -= n as u64;
        written += n as u64;
    }
    Ok(written)
}

/// Extracts a single entry from a Godot `.pck` / `.sparsepck` file to `dest_path`.
pub fn extract_pck_entry(pck_path: &str, entry_path: &str, dest_path: &str) -> Result<u64, String> {
    let target_norm = normalize_res_path(entry_path).to_ascii_lowercase();
    if target_norm.is_empty() {
        return Err("Empty target entry path".to_string());
    }
    let catalog = parse_pck_catalog(pck_path, MAX_PCK_DIRECTORY_ENTRIES);
    if !catalog.ok {
        return Err(catalog.error.unwrap_or_else(|| "Invalid PCK".to_string()));
    }
    let entry = catalog
        .entries
        .iter()
        .find(|e| normalize_res_path(&e.path).to_ascii_lowercase() == target_norm)
        .ok_or_else(|| format!("Entry not found in PCK: {entry_path}"))?;
    if entry.is_encrypted {
        return Err("Entry is encrypted".to_string());
    }
    if entry.is_removal {
        return Err("Entry is a sparse removal marker".to_string());
    }
    if entry.is_sparse_external {
        return Err("Entry payload is stored externally (sparse pack)".to_string());
    }
    let mut file = File::open(pck_path).map_err(|e| format!("open failed: {e}"))?;
    stream_pck_slice(&mut file, entry.offset, entry.size_bytes, Path::new(dest_path))
}

/// Batch-extracts safe non-encrypted entries from a Godot `.pck` / `.sparsepck`.
pub fn extract_pck_batch(
    pck_path: &str,
    dest_dir: &str,
    prefix_filter: &str,
    max_files: usize,
) -> GodotBatchExtractResult {
    let catalog = parse_pck_catalog(pck_path, MAX_PCK_DIRECTORY_ENTRIES);
    if !catalog.ok {
        return GodotBatchExtractResult {
            ok: false,
            extracted_count: 0,
            skipped_encrypted: 0,
            skipped_sparse: 0,
            skipped_removal: 0,
            failed_count: 0,
            bytes_written: 0,
            error: catalog.error,
        };
    }
    let mut file = match File::open(pck_path) {
        Ok(f) => f,
        Err(e) => {
            return GodotBatchExtractResult {
                ok: false,
                extracted_count: 0,
                skipped_encrypted: 0,
                skipped_sparse: 0,
                skipped_removal: 0,
                failed_count: 0,
                bytes_written: 0,
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let prefix_norm = normalize_res_path(prefix_filter).to_ascii_lowercase();
    let cap = max_files.clamp(1, 20_000);
    let root = Path::new(dest_dir);
    let mut extracted = 0usize;
    let mut skipped_enc = 0usize;
    let mut skipped_sparse = 0usize;
    let mut skipped_rem = 0usize;
    let mut failed = 0usize;
    let mut bytes_written = 0u64;

    for entry in &catalog.entries {
        if extracted >= cap {
            break;
        }
        let rel_norm = normalize_res_path(&entry.path);
        if !prefix_norm.is_empty() && !rel_norm.to_ascii_lowercase().starts_with(&prefix_norm) {
            continue;
        }
        if entry.is_removal {
            skipped_rem += 1;
            continue;
        }
        if entry.is_encrypted {
            skipped_enc += 1;
            continue;
        }
        if entry.is_sparse_external {
            skipped_sparse += 1;
            continue;
        }
        let Some(safe_rel) = sanitize_zip_path(&rel_norm) else {
            failed += 1;
            continue;
        };
        let out_path = root.join(safe_rel);
        match stream_pck_slice(&mut file, entry.offset, entry.size_bytes, &out_path) {
            Ok(written) => {
                extracted += 1;
                bytes_written = bytes_written.saturating_add(written);
            }
            Err(_) => {
                failed += 1;
            }
        }
    }

    GodotBatchExtractResult {
        ok: true,
        extracted_count: extracted,
        skipped_encrypted: skipped_enc,
        skipped_sparse: skipped_sparse,
        skipped_removal: skipped_rem,
        failed_count: failed,
        bytes_written,
        error: None,
    }
}

fn unquote_ini_value(raw: &str) -> String {
    let t = raw.trim();
    if t.len() >= 2 && t.starts_with('"') && t.ends_with('"') {
        t[1..t.len() - 1].to_string()
    } else {
        t.to_string()
    }
}

/// Parses a Godot `.remap` stub file (e.g. `MainTheme.tres.remap`, `scene_select.tscn.remap`).
pub fn parse_godot_remap(text: &str) -> GodotRemapInfo {
    let mut info = GodotRemapInfo {
        path: None,
        importer: None,
        resource_type: None,
        uid: None,
    };
    for line in text.lines() {
        let t = line.trim();
        if t.is_empty() || t.starts_with(';') || t.starts_with('[') {
            continue;
        }
        if let Some((k, v)) = t.split_once('=') {
            let key = k.trim();
            let val = unquote_ini_value(v);
            match key {
                "path" => info.path = Some(val),
                "importer" => info.importer = Some(val),
                "type" => info.resource_type = Some(val),
                "uid" => info.uid = Some(val),
                _ => {}
            }
        }
    }
    info
}

/// Parses a Godot `.import` descriptor file (`[remap]` + `[deps]`).
pub fn parse_godot_import(text: &str) -> GodotImportInfo {
    let mut info = GodotImportInfo {
        importer: None,
        resource_type: None,
        uid: None,
        source_file: None,
        imported_path: None,
        dest_files: Vec::new(),
    };
    for line in text.lines() {
        let t = line.trim();
        if t.is_empty() || t.starts_with(';') || t.starts_with('[') {
            continue;
        }
        if let Some((k, v)) = t.split_once('=') {
            let key = k.trim();
            let raw_val = v.trim();
            match key {
                "importer" => info.importer = Some(unquote_ini_value(raw_val)),
                "type" => info.resource_type = Some(unquote_ini_value(raw_val)),
                "uid" => info.uid = Some(unquote_ini_value(raw_val)),
                "source_file" => info.source_file = Some(unquote_ini_value(raw_val)),
                "path" => info.imported_path = Some(unquote_ini_value(raw_val)),
                "dest_files" => {
                    let inner = raw_val.trim_start_matches('[').trim_end_matches(']');
                    for part in inner.split(',') {
                        let cleaned = unquote_ini_value(part);
                        if !cleaned.is_empty() {
                            info.dest_files.push(cleaned);
                        }
                    }
                }
                _ => {}
            }
        }
    }
    info
}

fn extract_ascii_runs(bytes: &[u8], min_len: usize, max_items: usize) -> Vec<String> {
    let mut out = BTreeSet::new();
    let mut cur = Vec::<u8>::with_capacity(64);
    for &b in bytes {
        if (0x20..=0x7e).contains(&b) {
            cur.push(b);
        } else {
            if cur.len() >= min_len {
                if let Ok(s) = std::str::from_utf8(&cur) {
                    let trimmed = s.trim();
                    if trimmed.len() >= min_len
                        && trimmed.bytes().any(|c| c.is_ascii_alphanumeric())
                    {
                        let capped = if trimmed.len() > 160 {
                            &trimmed[..160]
                        } else {
                            trimmed
                        };
                        out.insert(capped.to_string());
                        if out.len() >= max_items {
                            break;
                        }
                    }
                }
            }
            cur.clear();
        }
    }
    if cur.len() >= min_len && out.len() < max_items {
        if let Ok(s) = std::str::from_utf8(&cur) {
            let trimmed = s.trim();
            if trimmed.len() >= min_len && trimmed.bytes().any(|c| c.is_ascii_alphanumeric()) {
                out.insert(trimmed.to_string());
            }
        }
    }
    out.into_iter().collect()
}

fn is_valid_ident(s: &str) -> bool {
    let bytes = s.as_bytes();
    if bytes.len() < 3 || bytes.len() > 64 {
        return false;
    }
    let first = bytes[0];
    if !(first.is_ascii_alphabetic() || first == b'_') {
        return false;
    }
    bytes
        .iter()
        .all(|&b| b.is_ascii_alphanumeric() || b == b'_')
}

/// Inspects a compiled Godot `.gdc` GDScript bytecode file (Godot 3 & 4 `GDSC`).
pub fn inspect_gdc_bytes(bytes: &[u8], file_name: &str, total_size: u64) -> GdcInspectReport {
    if bytes.len() < 8 {
        return GdcInspectReport {
            ok: false,
            magic: String::new(),
            format_version: 0,
            is_godot4: false,
            is_compressed: false,
            decompressed_size_hint: 0,
            file_size: total_size,
            identifiers: Vec::new(),
            string_literals: Vec::new(),
            resource_paths: Vec::new(),
            autoload_refs: Vec::new(),
            likely_api_symbols: Vec::new(),
            reconstructed_stub: "# Truncated or invalid .gdc bytecode file".to_string(),
            error: Some("File too small for .gdc bytecode".to_string()),
        };
    }

    let magic = String::from_utf8_lossy(&bytes[0..4]).to_string();
    let is_gdsc = &bytes[0..4] == b"GDSC";
    let format_version = if is_gdsc {
        read_u32_le(bytes, 4).unwrap_or(0)
    } else {
        0
    };
    let is_godot4 = format_version >= 100;
    let decompressed_size_hint = if is_gdsc && is_godot4 && bytes.len() >= 12 {
        read_u32_le(bytes, 8).unwrap_or(0)
    } else {
        0
    };
    // Godot 4 `.gdc` packs tokens with Zstd (0x28 B5 2F FD) or zlib (0x78 9C/DA/01)
    let is_compressed = bytes.windows(4).take(64).any(|w| {
        w == [0x28, 0xb5, 0x2f, 0xfd]
            || (w[0] == 0x78 && (w[1] == 0x9c || w[1] == 0xda || w[1] == 0x01))
    }) || (is_godot4 && decompressed_size_hint > bytes.len() as u32);

    let scan_limit = bytes.len().min(512 * 1024);
    let runs = extract_ascii_runs(&bytes[..scan_limit], 3, 600);

    let mut identifiers = Vec::new();
    let mut string_literals = Vec::new();
    let mut resource_paths = Vec::new();
    let mut autoload_refs = Vec::new();
    let mut likely_api_symbols = Vec::new();

    const API_HINTS: &[&str] = &[
        "save", "load", "unlock", "currency", "coin", "gold", "gem", "money", "score", "chapter",
        "scene", "level", "health", "hp", "mana", "xp", "exp", "inventory", "item", "debug",
        "cheat", "dev", "reset", "set_", "get_", "add_", "has_", "is_", "on_", "_ready",
        "_process", "_physics_process", "_input", "emit_signal", "change_scene",
    ];

    for r in runs {
        let lower = r.to_ascii_lowercase();
        if lower.contains("res://") || lower.contains("user://") {
            if resource_paths.len() < 80 {
                resource_paths.push(r.clone());
            }
            if lower.contains("autoload") && autoload_refs.len() < 40 {
                autoload_refs.push(r.clone());
            }
            continue;
        }
        if lower.contains("manager") || lower.contains("autoload") || lower.contains("singleton") {
            if autoload_refs.len() < 40 {
                autoload_refs.push(r.clone());
            }
        }
        if is_valid_ident(&r) {
            if identifiers.len() < 160 {
                identifiers.push(r.clone());
            }
            if API_HINTS.iter().any(|h| lower.contains(h)) && likely_api_symbols.len() < 80 {
                likely_api_symbols.push(r);
            }
        } else if r.len() >= 4 && string_literals.len() < 120 {
            string_literals.push(r);
        }
    }

    let mut stub = String::new();
    stub.push_str(&format!(
        "# ByteLab Compiled GDScript Inspection — {file_name}\n"
    ));
    stub.push_str(&format!(
        "# Magic: {magic} | Format v{format_version} | Engine: {} | Compressed: {is_compressed}\n",
        if is_godot4 { "Godot 4.x" } else { "Godot 3.x / Unknown" }
    ));
    if decompressed_size_hint > 0 {
        stub.push_str(&format!(
            "# Decompressed Payload Hint: {decompressed_size_hint} bytes\n"
        ));
    }
    stub.push_str(&format!("# File Size: {total_size} bytes\n"));
    if is_compressed && identifiers.is_empty() {
        stub.push_str("# Note: Godot 4 bytecode body is compressed; raw uncompressed token strings require Zstd/zlib decoding.\n");
    }
    stub.push_str("# Note: Reconstructed metadata only — original comments and .gd source are stripped during export.\n");

    if !autoload_refs.is_empty() {
        stub.push_str("\n# Autoload / Manager References:\n");
        for a in autoload_refs.iter().take(25) {
            stub.push_str(&format!("#   -> {a}\n"));
        }
    }
    if !resource_paths.is_empty() {
        stub.push_str("\n# Referenced Resource Paths:\n");
        for rp in resource_paths.iter().take(40) {
            stub.push_str(&format!("#   {rp}\n"));
        }
    }
    if !likely_api_symbols.is_empty() {
        stub.push_str("\n# Detected Likely State / API Symbols:\n");
        for sym in likely_api_symbols.iter().take(40) {
            stub.push_str(&format!("func {sym}() -> Variant: pass  # bytecode symbol hint\n"));
        }
    } else if !identifiers.is_empty() {
        stub.push_str("\n# Extracted Bytecode Identifiers (sample):\n");
        for id in identifiers.iter().take(40) {
            stub.push_str(&format!("#   {id}\n"));
        }
    }
    if !string_literals.is_empty() {
        stub.push_str("\n# Extracted String Literals (sample):\n");
        for lit in string_literals.iter().take(30) {
            stub.push_str(&format!("#   \"{lit}\"\n"));
        }
    }

    GdcInspectReport {
        ok: true,
        magic,
        format_version,
        is_godot4,
        is_compressed,
        decompressed_size_hint,
        file_size: total_size,
        identifiers,
        string_literals,
        resource_paths,
        autoload_refs,
        likely_api_symbols,
        reconstructed_stub: stub,
        error: None,
    }
}

pub fn inspect_gdc_file(path: &str) -> GdcInspectReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return GdcInspectReport {
                ok: false,
                magic: String::new(),
                format_version: 0,
                is_godot4: false,
                is_compressed: false,
                decompressed_size_hint: 0,
                file_size: 0,
                identifiers: Vec::new(),
                string_literals: Vec::new(),
                resource_paths: Vec::new(),
                autoload_refs: Vec::new(),
                likely_api_symbols: Vec::new(),
                reconstructed_stub: format!("# open error: {e}"),
                error: Some(format!("open error: {e}")),
            }
        }
    };
    let size = file.metadata().map(|m| m.len()).unwrap_or(0);
    let cap = (size as usize).min(512 * 1024);
    let mut buf = vec![0u8; cap];
    let n = file.read(&mut buf).unwrap_or(0);
    buf.truncate(n);
    let file_name = Path::new(path)
        .file_name()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| path.to_string());
    inspect_gdc_bytes(&buf, &file_name, size)
}

/// Inspects Godot `RSRC`, `RSCC`, `GST2`, or `GDST` binary resources and locates embedded media.
pub fn inspect_godot_binary_res(path: &str) -> GodotBinaryResReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return GodotBinaryResReport {
                ok: false,
                magic: String::new(),
                engine_version: String::new(),
                format_version: 0,
                big_endian: false,
                use_real64: false,
                compression_mode: 0,
                block_size: 0,
                uncompressed_size: 0,
                embedded_media: None,
                preview_strings: Vec::new(),
                error: Some(format!("open error: {e}")),
            }
        }
    };
    let size = file.metadata().map(|m| m.len()).unwrap_or(0);
    let cap = (size as usize).min(65_536);
    let mut buf = vec![0u8; cap];
    let n = file.read(&mut buf).unwrap_or(0);
    buf.truncate(n);
    if buf.len() < 16 {
        return GodotBinaryResReport {
            ok: false,
            magic: String::new(),
            engine_version: String::new(),
            format_version: 0,
            big_endian: false,
            use_real64: false,
            compression_mode: 0,
            block_size: 0,
            uncompressed_size: 0,
            embedded_media: None,
            preview_strings: Vec::new(),
            error: Some("Truncated Godot binary resource header".to_string()),
        };
    }

    let magic = String::from_utf8_lossy(&buf[0..4]).to_string();
    let mut engine_version = String::new();
    let mut format_version = 0u32;
    let mut big_endian = false;
    let mut use_real64 = false;
    let mut compression_mode = 0u32;
    let mut block_size = 0u32;
    let mut uncompressed_size = 0u32;

    if magic == "RSRC" && buf.len() >= 24 {
        big_endian = read_u32_le(&buf, 4).unwrap_or(0) != 0;
        use_real64 = read_u32_le(&buf, 8).unwrap_or(0) != 0;
        let major = read_u32_le(&buf, 12).unwrap_or(0);
        let minor = read_u32_le(&buf, 16).unwrap_or(0);
        format_version = read_u32_le(&buf, 20).unwrap_or(0);
        engine_version = format!("{major}.{minor}");
    } else if magic == "RSCC" && buf.len() >= 16 {
        compression_mode = read_u32_le(&buf, 4).unwrap_or(0);
        block_size = read_u32_le(&buf, 8).unwrap_or(0);
        uncompressed_size = read_u32_le(&buf, 12).unwrap_or(0);
    }

    let embedded_media = find_embedded_media_payload(&buf, 4, buf.len());
    let preview_strings = extract_ascii_runs(&buf, 4, 32);

    GodotBinaryResReport {
        ok: true,
        magic,
        engine_version,
        format_version,
        big_endian,
        use_real64,
        compression_mode,
        block_size,
        uncompressed_size,
        embedded_media,
        preview_strings,
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn build_synthetic_pck_v2(entries: &[(&str, &[u8], u32)], sparse: bool) -> Vec<u8> {
        let mut out = Vec::new();
        out.extend_from_slice(b"GDPC");
        out.extend_from_slice(&2u32.to_le_bytes()); // pack format v2
        out.extend_from_slice(&4u32.to_le_bytes()); // major
        out.extend_from_slice(&3u32.to_le_bytes()); // minor
        out.extend_from_slice(&0u32.to_le_bytes()); // patch
        out.extend_from_slice(&0u32.to_le_bytes()); // flags
        let file_base_pos = out.len();
        out.extend_from_slice(&0u64.to_le_bytes()); // file_base placeholder
        out.extend_from_slice(&[0u8; 64]); // reserved
        out.extend_from_slice(&(entries.len() as u32).to_le_bytes());

        let mut cur_rel_off = 0u64;
        for (path, payload, flags) in entries {
            let pb = path.as_bytes();
            let padded_len = (pb.len() + 3) & !3;
            out.extend_from_slice(&(padded_len as u32).to_le_bytes());
            out.extend_from_slice(pb);
            out.resize(out.len() + (padded_len - pb.len()), 0);
            let off = if sparse { 99_999 } else { cur_rel_off };
            out.extend_from_slice(&off.to_le_bytes());
            out.extend_from_slice(&(payload.len() as u64).to_le_bytes());
            out.extend_from_slice(&[0xabu8; 16]); // fake md5
            out.extend_from_slice(&flags.to_le_bytes());
            cur_rel_off += payload.len() as u64;
        }

        let file_base = out.len() as u64;
        out[file_base_pos..file_base_pos + 8].copy_from_slice(&file_base.to_le_bytes());
        if !sparse {
            for (_, payload, _) in entries {
                out.extend_from_slice(payload);
            }
        }
        out
    }

    #[test]
    fn parses_and_extracts_godot4_pck_and_sparsepck() {
        let dir = std::env::temp_dir().join(format!("bytelab_rust_godot_{}", std::process::id()));
        let _ = fs::create_dir_all(&dir);
        let pck_path = dir.join("game.pck");
        let bytes = build_synthetic_pck_v2(
            &[
                ("res://project.godot", b"[application]\nconfig/name=\"Demo\"", 0),
                ("res://scripts/save_manager.gdc", b"GDSC\x65\x00\x00\x00", 0),
                ("res://scenes/main.tscn.remap", b"[remap]\npath=\"res://.godot/main.scn\"", 0),
            ],
            false,
        );
        fs::write(&pck_path, &bytes).unwrap();
        let cat = parse_pck_catalog(pck_path.to_str().unwrap(), 100);
        assert!(cat.ok);
        assert_eq!(cat.pack_version, 2);
        assert_eq!(cat.engine_version, "4.3.0");
        assert!(cat.has_project_godot);
        assert_eq!(cat.gdc_count, 1);
        assert_eq!(cat.remap_count, 1);

        let dest = dir.join("out_proj.godot");
        let n = extract_pck_entry(
            pck_path.to_str().unwrap(),
            "res://project.godot",
            dest.to_str().unwrap(),
        )
        .unwrap();
        assert!(n > 10);
        assert!(fs::read_to_string(&dest).unwrap().contains("Demo"));

        let sparse_path = dir.join("assets.sparsepck");
        let sparse_bytes =
            build_synthetic_pck_v2(&[("res://assets/hero.webp", b"RIFF1234WEBP", 0)], true);
        fs::write(&sparse_path, &sparse_bytes).unwrap();
        let scat = parse_pck_catalog(sparse_path.to_str().unwrap(), 100);
        assert!(scat.ok);
        assert!(scat.is_sparse);
        assert!(scat.entries[0].is_sparse_external);

        let _ = fs::remove_dir_all(&dir);
    }

    #[test]
    fn parses_remap_import_and_gdc() {
        let remap = parse_godot_remap("[remap]\npath=\"res://.godot/exported/scene_select.scn\"\n");
        assert_eq!(
            remap.path.as_deref(),
            Some("res://.godot/exported/scene_select.scn")
        );

        let imp = parse_godot_import(
            "[remap]\nimporter=\"texture\"\npath=\"res://.godot/imported/a.ctex\"\n[deps]\nsource_file=\"res://a.png\"\ndest_files=[\"res://.godot/imported/a.ctex\"]\n",
        );
        assert_eq!(imp.importer.as_deref(), Some("texture"));
        assert_eq!(imp.source_file.as_deref(), Some("res://a.png"));
        assert_eq!(imp.dest_files.len(), 1);

        let mut gdc = Vec::new();
        gdc.extend_from_slice(b"GDSC");
        gdc.extend_from_slice(&101u32.to_le_bytes());
        gdc.extend_from_slice(&2048u32.to_le_bytes());
        gdc.extend_from_slice(b"\0save_manager\0unlock_chapter\0set_currency\0res://scenes/main.tscn\0");
        let rep = inspect_gdc_bytes(&gdc, "save_manager.gdc", gdc.len() as u64);
        assert!(rep.ok);
        assert!(rep.is_godot4);
        assert!(rep.autoload_refs.iter().any(|s| s.contains("save_manager")));
        assert!(rep.likely_api_symbols.iter().any(|s| s == "unlock_chapter"));
        assert!(rep.resource_paths.iter().any(|s| s.contains("main.tscn")));
    }
}
