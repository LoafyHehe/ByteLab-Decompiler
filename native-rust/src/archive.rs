use crate::media::{detect_media_bytes, strip_import_suffix};
use serde::{Deserialize, Serialize};
use std::collections::{HashMap, HashSet};
use std::fs::{self, File};
use std::io::{BufReader, BufWriter, Read, Write};
use std::path::{Path, PathBuf};
use zip::write::SimpleFileOptions;
use zip::{CompressionMethod, ZipArchive, ZipWriter};

const MAX_ENTRIES: usize = 20_000;
const IO_BUF_SIZE: usize = 512 * 1024;
const HEADER_PROBE_BYTES: usize = 65_536;
const MAX_EXTRACT_ENTRY_BYTES: u64 = 128 * 1024 * 1024;
const MAX_EXPANSION_RATIO: u64 = 200;

#[derive(Serialize)]
pub struct ArchiveEntryReport {
    pub path: String,
    pub compressed_size: u64,
    pub uncompressed_size: u64,
    pub crc32: u32,
    pub method: u16,
    pub is_directory: bool,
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

#[derive(Serialize)]
pub struct BatchMediaExtractReport {
    pub ok: bool,
    pub extracted_count: usize,
    pub skipped_count: usize,
    pub failed_count: usize,
    pub mismatched_fixed_count: usize,
    pub total_bytes: u64,
    pub error: Option<String>,
}

#[derive(Deserialize)]
pub struct RawZipCopyMapping {
    pub src: String,
    pub dst: String,
}

#[derive(Deserialize)]
pub struct ExtraZipEntry {
    pub dst: String,
    pub file_path: String,
    #[serde(default)]
    pub store: bool,
}

#[derive(Deserialize)]
pub struct ExportZipManifest {
    #[serde(default)]
    pub raw_copies: Vec<RawZipCopyMapping>,
    #[serde(default)]
    pub extra_files: Vec<ExtraZipEntry>,
}

#[derive(Serialize)]
pub struct FastZipExportReport {
    pub ok: bool,
    pub raw_copied_count: usize,
    pub extra_written_count: usize,
    pub skipped_count: usize,
    pub bytes_written: u64,
    pub error: Option<String>,
}

#[derive(Serialize)]
pub struct GameAssetItem {
    pub archive_path: String,
    pub display_name: String,
    pub kind: String,
    pub size_bytes: u64,
    pub preview_detail: String,
}

#[derive(Serialize)]
pub struct GameAssetCatalogReport {
    pub ok: bool,
    pub engine_label: String,
    pub unity_version: Option<String>,
    pub texture_count: usize,
    pub audio_count: usize,
    pub shader_count: usize,
    pub bundle_count: usize,
    pub entries: Vec<GameAssetItem>,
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

fn sanitize_filename(raw: &str, fallback: &str) -> String {
    let cleaned: String = raw
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || matches!(c, '.' | '_' | '-') {
                c
            } else {
                '_'
            }
        })
        .collect();
    if cleaned.is_empty() || cleaned == "." || cleaned == ".." {
        fallback.to_string()
    } else {
        cleaned
    }
}

fn compression_method_code(method: CompressionMethod) -> u16 {
    match method {
        CompressionMethod::Stored => 0,
        CompressionMethod::Deflated => 8,
        _ => 99,
    }
}

fn is_precompressed_path(path: &str) -> bool {
    let lower = path.to_ascii_lowercase();
    for ext in [
        ".png", ".jpg", ".jpeg", ".webp", ".gif", ".avif", ".ogg", ".ogv", ".opus", ".mp3",
        ".mp4", ".m4a", ".webm", ".mkv", ".flac", ".aac", ".zip", ".apk", ".jar", ".gz",
        ".pck", ".sparsepck", ".ctex", ".stex", ".bundle", ".unity3d",
    ] {
        if lower.ends_with(ext) {
            return true;
        }
    }
    false
}

pub fn inspect_archive(path: &str) -> ArchiveSummary {
    inspect_archive_with_limit(path, 500)
}

pub fn inspect_archive_with_limit(path: &str, max_return_entries: usize) -> ArchiveSummary {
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

    let mut archive = match ZipArchive::new(BufReader::with_capacity(IO_BUF_SIZE, file)) {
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
    let return_cap = max_return_entries.clamp(1, MAX_ENTRIES);
    let mut entries = Vec::with_capacity(limit.min(return_cap));
    let mut total_comp = 0u64;
    let mut total_uncomp = 0u64;

    for i in 0..limit {
        if let Ok(entry) = archive.by_index_raw(i) {
            if let Some(safe) = sanitize_zip_path(entry.name()) {
                let comp = entry.compressed_size();
                let uncomp = entry.size();
                let is_dir = entry.is_dir() || safe.ends_with('/');
                total_comp = total_comp.saturating_add(comp);
                total_uncomp = total_uncomp.saturating_add(uncomp);
                if entries.len() < return_cap {
                    entries.push(ArchiveEntryReport {
                        path: safe,
                        compressed_size: comp,
                        uncompressed_size: uncomp,
                        crc32: entry.crc32(),
                        method: compression_method_code(entry.compression()),
                        is_directory: is_dir,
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

fn category_matches_filter(category: &str, filter: &str) -> bool {
    match filter.trim().to_ascii_uppercase().as_str() {
        "ALL_MEDIA" | "ALL" | "" => matches!(category, "IMAGE" | "AUDIO" | "VIDEO"),
        "IMAGES" | "IMAGE" => category == "IMAGE",
        "AUDIO" => category == "AUDIO",
        "VIDEOS" | "VIDEO" => category == "VIDEO",
        "GAME_ASSETS" | "GAME_ASSET" => category == "GAME_ASSET",
        _ => matches!(category, "IMAGE" | "AUDIO" | "VIDEO"),
    }
}

fn unique_dest_path(folder: &Path, filename: &str) -> PathBuf {
    let candidate = folder.join(filename);
    if !candidate.exists() {
        return candidate;
    }
    let (base, ext) = match filename.rsplit_once('.') {
        Some((b, e)) if !b.is_empty() => (b, format!(".{e}")),
        _ => (filename, String::new()),
    };
    let mut i = 1usize;
    loop {
        let next = folder.join(format!("{base}_{i}{ext}"));
        if !next.exists() {
            return next;
        }
        i += 1;
    }
}

/// Single-pass streaming batch media extractor with hex magic-byte detection,
/// Godot `.import` suffix stripping, embedded payload unwrapping, and zip-bomb checks.
/// Never reads the same entry twice and never buffers whole files in RAM.
pub fn batch_extract_media(
    zip_path: &str,
    dest_dir: &str,
    filter: &str,
    max_files: usize,
) -> BatchMediaExtractReport {
    let out_root = Path::new(dest_dir);
    if let Err(e) = fs::create_dir_all(out_root) {
        return BatchMediaExtractReport {
            ok: false,
            extracted_count: 0,
            skipped_count: 0,
            failed_count: 0,
            mismatched_fixed_count: 0,
            total_bytes: 0,
            error: Some(format!("mkdir error: {e}")),
        };
    }

    let file = match File::open(zip_path) {
        Ok(f) => f,
        Err(e) => {
            return BatchMediaExtractReport {
                ok: false,
                extracted_count: 0,
                skipped_count: 0,
                failed_count: 0,
                mismatched_fixed_count: 0,
                total_bytes: 0,
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let mut archive = match ZipArchive::new(BufReader::with_capacity(IO_BUF_SIZE, file)) {
        Ok(a) => a,
        Err(e) => {
            return BatchMediaExtractReport {
                ok: false,
                extracted_count: 0,
                skipped_count: 0,
                failed_count: 0,
                mismatched_fixed_count: 0,
                total_bytes: 0,
                error: Some(format!("zip error: {e}")),
            }
        }
    };

    let total_entries = archive.len().min(MAX_ENTRIES);
    let cap = max_files.clamp(1, MAX_ENTRIES);
    let mut extracted = 0usize;
    let mut skipped = 0usize;
    let mut failed = 0usize;
    let mut mismatched = 0usize;
    let mut total_bytes = 0u64;
    let mut probe_buf = vec![0u8; HEADER_PROBE_BYTES];
    let mut stream_buf = vec![0u8; IO_BUF_SIZE];

    for idx in 0..total_entries {
        if extracted >= cap {
            skipped += total_entries - idx;
            break;
        }
        let mut entry = match archive.by_index(idx) {
            Ok(e) => e,
            Err(_) => {
                failed += 1;
                continue;
            }
        };
        if entry.is_dir() {
            continue;
        }
        let Some(safe_path) = sanitize_zip_path(entry.name()) else {
            skipped += 1;
            continue;
        };
        let compressed_ref = entry.compressed_size().max(1);
        let declared_comp = entry.compressed_size();

        // Read header probe once from the live decompression stream
        let mut probe_len = 0usize;
        let mut hit_eof = false;
        while probe_len < probe_buf.len() {
            match entry.read(&mut probe_buf[probe_len..]) {
                Ok(0) => {
                    hit_eof = true;
                    break;
                }
                Ok(n) => probe_len += n,
                Err(_) => {
                    failed += 1;
                    probe_len = 0;
                    hit_eof = true;
                    break;
                }
            }
        }
        if probe_len == 0 {
            skipped += 1;
            continue;
        }

        let base_name = safe_path.rsplit('/').next().unwrap_or(&safe_path);
        let sig = detect_media_bytes(&probe_buf[..probe_len], base_name);
        if !category_matches_filter(&sig.category, filter) {
            skipped += 1;
            continue;
        }

        let folder_name = match sig.category.as_str() {
            "IMAGE" => "image",
            "AUDIO" => "audio",
            "VIDEO" => "video",
            "GAME_ASSET" => "game_asset",
            _ => "other",
        };
        let folder = out_root.join(folder_name);
        if fs::create_dir_all(&folder).is_err() {
            failed += 1;
            continue;
        }

        let stripped = strip_import_suffix(base_name);
        let fallback_name = if sig.suggested_extension.is_empty() {
            format!("asset_{idx}")
        } else {
            format!("asset_{idx}.{}", sig.suggested_extension)
        };
        let mut out_name = sanitize_filename(&stripped, &fallback_name);
        if sig.is_header_confirmed && !sig.suggested_extension.is_empty() {
            let ext_dot = format!(".{}", sig.suggested_extension.to_ascii_lowercase());
            if !out_name.to_ascii_lowercase().ends_with(&ext_dot) {
                let is_mismatch = !sig.effective_extension.is_empty()
                    && !sig
                        .effective_extension
                        .eq_ignore_ascii_case(&sig.suggested_extension);
                if is_mismatch || sig.embedded_payload_offset > 0 {
                    out_name.push_str(&ext_dot);
                    if is_mismatch {
                        mismatched += 1;
                    }
                }
            }
        }

        let dest_path = unique_dest_path(&folder, &out_name);
        let out_file = match File::create(&dest_path) {
            Ok(f) => f,
            Err(_) => {
                failed += 1;
                continue;
            }
        };
        let mut writer = BufWriter::with_capacity(IO_BUF_SIZE, out_file);
        let start_off = if sig.embedded_payload_offset < probe_len {
            sig.embedded_payload_offset
        } else {
            0
        };
        let mut entry_written = 0u64;
        let mut write_ok = true;

        if writer.write_all(&probe_buf[start_off..probe_len]).is_err() {
            write_ok = false;
        } else {
            entry_written += (probe_len - start_off) as u64;
        }

        let mut total_read = probe_len as u64;
        while write_ok && !hit_eof {
            match entry.read(&mut stream_buf) {
                Ok(0) => break,
                Ok(n) => {
                    total_read = total_read.saturating_add(n as u64);
                    if total_read > MAX_EXTRACT_ENTRY_BYTES {
                        write_ok = false;
                        break;
                    }
                    if total_read > 1024 * 1024
                        && declared_comp > 0
                        && total_read / compressed_ref > MAX_EXPANSION_RATIO
                    {
                        write_ok = false;
                        break;
                    }
                    if writer.write_all(&stream_buf[..n]).is_err() {
                        write_ok = false;
                        break;
                    }
                    entry_written += n as u64;
                }
                Err(_) => {
                    write_ok = false;
                    break;
                }
            }
        }

        if write_ok && writer.flush().is_ok() {
            extracted += 1;
            total_bytes = total_bytes.saturating_add(entry_written);
        } else {
            let _ = fs::remove_file(&dest_path);
            failed += 1;
        }
    }

    BatchMediaExtractReport {
        ok: true,
        extracted_count: extracted,
        skipped_count: skipped,
        failed_count: failed,
        mismatched_fixed_count: mismatched,
        total_bytes,
        error: None,
    }
}

/// Ultra-fast ZIP exporter using `zip::ZipWriter::raw_copy_file_rename` so already-compressed
/// APK entries transfer with ZERO decompression and ZERO recompression, plus fast streaming
/// inclusion of reconstructed files from disk.
pub fn export_zip_with_raw_copy(
    source_zip: &str,
    out_zip: &str,
    manifest_json: &str,
) -> FastZipExportReport {
    let manifest: ExportZipManifest = match serde_json::from_str(manifest_json) {
        Ok(m) => m,
        Err(e) => {
            return FastZipExportReport {
                ok: false,
                raw_copied_count: 0,
                extra_written_count: 0,
                skipped_count: 0,
                bytes_written: 0,
                error: Some(format!("manifest json error: {e}")),
            }
        }
    };

    let out_path = Path::new(out_zip);
    if let Some(parent) = out_path.parent() {
        if !parent.as_os_str().is_empty() {
            if let Err(e) = fs::create_dir_all(parent) {
                return FastZipExportReport {
                    ok: false,
                    raw_copied_count: 0,
                    extra_written_count: 0,
                    skipped_count: 0,
                    bytes_written: 0,
                    error: Some(format!("mkdir error: {e}")),
                };
            }
        }
    }

    let tmp_path = PathBuf::from(format!("{out_zip}.part"));
    let out_file = match File::create(&tmp_path) {
        Ok(f) => f,
        Err(e) => {
            return FastZipExportReport {
                ok: false,
                raw_copied_count: 0,
                extra_written_count: 0,
                skipped_count: 0,
                bytes_written: 0,
                error: Some(format!("create error: {e}")),
            }
        }
    };

    let mut writer = ZipWriter::new(BufWriter::with_capacity(IO_BUF_SIZE, out_file));
    let mut used_paths: HashSet<String> =
        HashSet::with_capacity(manifest.raw_copies.len() + manifest.extra_files.len() + 4);
    let mut raw_copied = 0usize;
    let mut extra_written = 0usize;
    let mut skipped = 0usize;
    let mut bytes_written = 0u64;

    let dedup = |path: &str, used: &mut HashSet<String>| -> String {
        if used.insert(path.to_string()) {
            return path.to_string();
        }
        let (base, ext) = match path.rsplit_once('.') {
            Some((b, e)) if !b.contains('/') || path.rfind('/').unwrap_or(0) < b.len() => {
                (b, format!(".{e}"))
            }
            _ => (path, String::new()),
        };
        let mut i = 1usize;
        loop {
            let cand = format!("{base}_{i}{ext}");
            if used.insert(cand.clone()) {
                return cand;
            }
            i += 1;
        }
    };

    // 1. Zero-recompression raw copies in sequential archive index order for optimal disk locality
    if !manifest.raw_copies.is_empty() && !source_zip.is_empty() {
        let mut wanted: HashMap<String, Vec<String>> =
            HashMap::with_capacity(manifest.raw_copies.len());
        for m in &manifest.raw_copies {
            if let (Some(src), Some(dst)) = (sanitize_zip_path(&m.src), sanitize_zip_path(&m.dst)) {
                wanted.entry(src).or_default().push(dst);
            } else {
                skipped += 1;
            }
        }

        if let Ok(src_file) = File::open(source_zip) {
            if let Ok(mut src_zip) = ZipArchive::new(BufReader::with_capacity(IO_BUF_SIZE, src_file))
            {
                let mut matched_indices: Vec<(usize, String)> = Vec::new();
                for i in 0..src_zip.len() {
                    if let Ok(entry) = src_zip.by_index_raw(i) {
                        if let Some(safe_name) = sanitize_zip_path(entry.name()) {
                            if let Some(dst_list) = wanted.remove(&safe_name) {
                                for d in dst_list {
                                    matched_indices.push((i, d));
                                }
                            }
                        }
                    }
                }
                for rem in wanted.values() {
                    skipped += rem.len();
                }

                for (idx, dst_raw) in matched_indices {
                    let unique_dst = dedup(&dst_raw, &mut used_paths);
                    let copy_res = match src_zip.by_index_raw(idx) {
                        Ok(entry) => {
                            let sz = entry.size();
                            writer
                                .raw_copy_file_rename(entry, unique_dst)
                                .map(|()| sz)
                        }
                        Err(e) => Err(e),
                    };
                    match copy_res {
                        Ok(sz) => {
                            raw_copied += 1;
                            bytes_written = bytes_written.saturating_add(sz);
                        }
                        Err(_) => {
                            skipped += 1;
                        }
                    }
                }
            } else {
                skipped += manifest.raw_copies.len();
            }
        } else {
            skipped += manifest.raw_copies.len();
        }
    }

    // 2. Write rendered/reconstructed extra files using fast deflate (level 1) or Stored for media
    let mut copy_buf = vec![0u8; IO_BUF_SIZE];
    for extra in &manifest.extra_files {
        let Some(safe_dst) = sanitize_zip_path(&extra.dst) else {
            skipped += 1;
            continue;
        };
        let mut src = match File::open(&extra.file_path) {
            Ok(f) => f,
            Err(_) => {
                skipped += 1;
                continue;
            }
        };
        let unique_dst = dedup(&safe_dst, &mut used_paths);
        let opts = if extra.store || is_precompressed_path(&unique_dst) {
            SimpleFileOptions::default().compression_method(CompressionMethod::Stored)
        } else {
            SimpleFileOptions::default()
                .compression_method(CompressionMethod::Deflated)
                .compression_level(Some(1))
        };
        if writer.start_file(unique_dst, opts).is_err() {
            skipped += 1;
            continue;
        }
        let mut ok = true;
        let mut written_here = 0u64;
        loop {
            match src.read(&mut copy_buf) {
                Ok(0) => break,
                Ok(n) => {
                    if writer.write_all(&copy_buf[..n]).is_err() {
                        ok = false;
                        break;
                    }
                    written_here = written_here.saturating_add(n as u64);
                }
                Err(_) => {
                    ok = false;
                    break;
                }
            }
        }
        if ok {
            extra_written += 1;
            bytes_written = bytes_written.saturating_add(written_here);
        } else {
            skipped += 1;
        }
    }

    if let Err(e) = writer.finish() {
        let _ = fs::remove_file(&tmp_path);
        return FastZipExportReport {
            ok: false,
            raw_copied_count: 0,
            extra_written_count: 0,
            skipped_count: skipped,
            bytes_written: 0,
            error: Some(format!("zip finish error: {e}")),
        };
    }

    if out_path.exists() {
        let _ = fs::remove_file(out_path);
    }
    if let Err(e) = fs::rename(&tmp_path, out_path) {
        let copy_ok = fs::copy(&tmp_path, out_path).is_ok();
        let _ = fs::remove_file(&tmp_path);
        if !copy_ok {
            return FastZipExportReport {
                ok: false,
                raw_copied_count: 0,
                extra_written_count: 0,
                skipped_count: skipped,
                bytes_written: 0,
                error: Some(format!("rename error: {e}")),
            };
        }
    }

    FastZipExportReport {
        ok: true,
        raw_copied_count: raw_copied,
        extra_written_count: extra_written,
        skipped_count: skipped,
        bytes_written,
        error: None,
    }
}

/// Fast single-pass Unity / Godot / Unreal / Media asset cataloger.
pub fn catalog_game_assets(zip_path: &str, max_entries: usize) -> GameAssetCatalogReport {
    let file = match File::open(zip_path) {
        Ok(f) => f,
        Err(e) => {
            return GameAssetCatalogReport {
                ok: false,
                engine_label: "Standalone Binary".to_string(),
                unity_version: None,
                texture_count: 0,
                audio_count: 0,
                shader_count: 0,
                bundle_count: 0,
                entries: Vec::new(),
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let mut archive = match ZipArchive::new(BufReader::with_capacity(IO_BUF_SIZE, file)) {
        Ok(a) => a,
        Err(e) => {
            return GameAssetCatalogReport {
                ok: false,
                engine_label: "Standalone Binary".to_string(),
                unity_version: None,
                texture_count: 0,
                audio_count: 0,
                shader_count: 0,
                bundle_count: 0,
                entries: Vec::new(),
                error: Some(format!("zip error: {e}")),
            }
        }
    };

    let total = archive.len().min(max_entries.clamp(1, MAX_ENTRIES));
    let mut items = Vec::new();
    let mut has_unity = false;
    let mut has_godot = false;
    let mut has_unreal = false;
    let mut unity_ver: Option<String> = None;
    let mut tex_count = 0usize;
    let mut aud_count = 0usize;
    let mut shd_count = 0usize;
    let mut bnd_count = 0usize;
    let mut hdr = vec![0u8; 256];

    for i in 0..total {
        let mut entry = match archive.by_index(i) {
            Ok(e) => e,
            Err(_) => continue,
        };
        if entry.is_dir() {
            continue;
        }
        let Some(path) = sanitize_zip_path(entry.name()) else {
            continue;
        };
        let lower = path.to_ascii_lowercase();
        let name = path.rsplit('/').next().unwrap_or(&path).to_string();
        if lower.contains("unity")
            || lower.ends_with(".assets")
            || lower.ends_with(".ress")
            || name == "global-metadata.dat"
        {
            has_unity = true;
        }
        if lower.ends_with(".pck")
            || lower.ends_with(".sparsepck")
            || lower.ends_with(".tscn")
            || lower.ends_with(".tres")
            || lower.ends_with(".res")
            || lower.ends_with(".ctex")
            || lower.ends_with(".stex")
            || lower.ends_with("project.binary")
        {
            has_godot = true;
        }
        if lower.ends_with(".pak") && lower.contains("ue4") {
            has_unreal = true;
        }

        let effective = strip_import_suffix(&name);
        let eff_lower = effective.to_ascii_lowercase();
        let kind = if name == "global-metadata.dat" {
            "UNITY_METADATA"
        } else if eff_lower.ends_with(".assets")
            || eff_lower.ends_with(".unity3d")
            || eff_lower.ends_with(".bundle")
            || eff_lower.ends_with(".ress")
        {
            "UNITY_BUNDLE"
        } else if eff_lower.ends_with(".pck")
            || eff_lower.ends_with(".sparsepck")
            || eff_lower.ends_with(".tscn")
            || eff_lower.ends_with(".tres")
            || eff_lower.ends_with(".res")
        {
            "GODOT_PACK"
        } else if [
            ".png", ".jpg", ".jpeg", ".webp", ".ktx", ".astc", ".dds", ".tga", ".ctex", ".stex",
        ]
        .iter()
        .any(|ext| eff_lower.ends_with(ext))
        {
            "TEXTURE"
        } else if [
            ".ogg",
            ".wav",
            ".mp3",
            ".aac",
            ".flac",
            ".bank",
            ".ogv",
            ".opus",
            ".oggvorbisstr",
        ]
        .iter()
        .any(|ext| eff_lower.ends_with(ext))
        {
            "AUDIO"
        } else if [
            ".shader",
            ".gdshader",
            ".glsl",
            ".hlsl",
            ".spv",
            ".frag",
            ".vert",
        ]
        .iter()
        .any(|ext| eff_lower.ends_with(ext))
        {
            "SHADER"
        } else if [".obj", ".fbx", ".glb", ".gltf"]
            .iter()
            .any(|ext| eff_lower.ends_with(ext))
        {
            "MESH_OR_DATA"
        } else {
            continue;
        };

        let n = entry.read(&mut hdr).unwrap_or(0);
        let slice = &hdr[..n];
        let detail = match kind {
            "UNITY_METADATA" => {
                if slice.len() >= 8 {
                    let sanity = u32::from_le_bytes([slice[0], slice[1], slice[2], slice[3]]);
                    let ver = u32::from_le_bytes([slice[4], slice[5], slice[6], slice[7]]);
                    if sanity == 0xFAB1_1BAF {
                        format!("IL2CPP global-metadata v{ver} (valid sanity 0xFAB11BAF)")
                    } else {
                        format!("Metadata blob ({} bytes)", entry.size())
                    }
                } else {
                    "IL2CPP metadata".to_string()
                }
            }
            "UNITY_BUNDLE" => {
                if slice.starts_with(b"UnityFS") {
                    let parts: Vec<&str> = slice
                        .split(|&b| b == 0)
                        .filter_map(|p| std::str::from_utf8(p).ok())
                        .filter(|s| !s.is_empty())
                        .collect();
                    let ver = parts
                        .get(2)
                        .filter(|s| s.chars().any(|c| c.is_ascii_digit()))
                        .map(|s| (*s).to_string());
                    if unity_ver.is_none() {
                        unity_ver = ver.clone();
                    }
                    match ver {
                        Some(v) => format!("UnityFS bundle • Unity {v}"),
                        None => "UnityFS bundle".to_string(),
                    }
                } else if slice.starts_with(b"UnityWeb") || slice.starts_with(b"UnityRaw") {
                    "Legacy Unity asset archive".to_string()
                } else {
                    "Unity serialized data / resource stream".to_string()
                }
            }
            "GODOT_PACK" => {
                if slice.len() >= 20 && &slice[0..4] == b"GDPC" {
                    let fmt = u32::from_le_bytes([slice[4], slice[5], slice[6], slice[7]]);
                    let maj = u32::from_le_bytes([slice[8], slice[9], slice[10], slice[11]]);
                    let min = u32::from_le_bytes([slice[12], slice[13], slice[14], slice[15]]);
                    let patch = u32::from_le_bytes([slice[16], slice[17], slice[18], slice[19]]);
                    let kind_label = if eff_lower.ends_with(".sparsepck") {
                        "GDPC sparse"
                    } else {
                        "GDPC"
                    };
                    format!("{kind_label} v{fmt} (Godot {maj}.{min}.{patch})")
                } else if slice.starts_with(b"RSRC") || slice.starts_with(b"RSCC") {
                    "Godot binary resource".to_string()
                } else {
                    "Godot resource / scene".to_string()
                }
            }
            "TEXTURE" | "AUDIO" => {
                let sig = detect_media_bytes(slice, &name);
                if sig.is_header_confirmed {
                    format!("{} ({})", sig.display_name, sig.magic_hex)
                } else {
                    sig.display_name
                }
            }
            "SHADER" => {
                let ext = effective
                    .rsplit_once('.')
                    .map(|(_, e)| e.to_ascii_uppercase())
                    .unwrap_or_else(|| "GPU".to_string());
                format!("{ext} GPU shader")
            }
            _ => {
                let ext = effective
                    .rsplit_once('.')
                    .map(|(_, e)| e.to_ascii_uppercase())
                    .unwrap_or_else(|| "3D".to_string());
                format!("{ext} 3D asset")
            }
        };

        match kind {
            "TEXTURE" => tex_count += 1,
            "AUDIO" => aud_count += 1,
            "SHADER" => shd_count += 1,
            "UNITY_BUNDLE" | "UNITY_METADATA" | "GODOT_PACK" => bnd_count += 1,
            _ => {}
        }

        items.push(GameAssetItem {
            archive_path: path,
            display_name: name,
            kind: kind.to_string(),
            size_bytes: entry.size(),
            preview_detail: detail,
        });
    }

    let engine_label = if has_unity {
        match &unity_ver {
            Some(v) => format!("Unity ({v})"),
            None => "Unity Engine".to_string(),
        }
    } else if has_godot {
        "Godot Engine".to_string()
    } else if has_unreal {
        "Unreal Engine".to_string()
    } else {
        "App Assets & Media".to_string()
    };

    GameAssetCatalogReport {
        ok: true,
        engine_label,
        unity_version: unity_ver,
        texture_count: tex_count,
        audio_count: aud_count,
        shader_count: shd_count,
        bundle_count: bnd_count,
        entries: items,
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
    fn raw_copy_export_and_batch_media_extract_work() {
        let src_zip = temp_path("src_media.apk");
        let out_zip = temp_path("out_export.zip");
        let extra_txt = temp_path("readme.md");
        let media_dir = temp_path("media_out");
        let png_bytes = [0x89u8, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0];

        {
            let f = File::create(&src_zip).unwrap();
            let mut zw = ZipWriter::new(f);
            let opts = SimpleFileOptions::default().compression_method(CompressionMethod::Stored);
            zw.start_file("res/hero.png.import", opts).unwrap();
            zw.write_all(&png_bytes).unwrap();
            zw.start_file("assets/note.txt", opts).unwrap();
            zw.write_all(b"hello world").unwrap();
            zw.finish().unwrap();
        }
        fs::write(&extra_txt, b"# Exported").unwrap();

        let manifest = format!(
            r#"{{"raw_copies":[{{"src":"res/hero.png.import","dst":"Assets/hero.png"}}],"extra_files":[{{"dst":"README.md","file_path":"{}"}}]}}"#,
            extra_txt.to_str().unwrap().replace('\\', "\\\\")
        );
        let export_rep = export_zip_with_raw_copy(
            src_zip.to_str().unwrap(),
            out_zip.to_str().unwrap(),
            &manifest,
        );
        assert!(export_rep.ok);
        assert_eq!(export_rep.raw_copied_count, 1);
        assert_eq!(export_rep.extra_written_count, 1);

        let batch_rep = batch_extract_media(
            src_zip.to_str().unwrap(),
            media_dir.to_str().unwrap(),
            "IMAGES",
            50,
        );
        assert!(batch_rep.ok);
        assert_eq!(batch_rep.extracted_count, 1);

        let _ = fs::remove_file(&src_zip);
        let _ = fs::remove_file(&out_zip);
        let _ = fs::remove_file(&extra_txt);
        let _ = fs::remove_dir_all(&media_dir);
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
