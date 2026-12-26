use serde::Serialize;
use std::collections::BTreeSet;
use std::fs::File;
use std::io::{Read, Seek, SeekFrom, Write};
use std::path::Path;

const MAX_HEADER_SCAN: usize = 65_536;
const COPY_BUF_SIZE: usize = 64 * 1024;

#[derive(Serialize, Clone, Debug)]
pub struct EmbeddedPayload {
    pub offset: usize,
    pub format_id: String,
    pub display_name: String,
    pub mime_type: String,
    pub suggested_extension: String,
    pub category: String,
}

#[derive(Serialize, Clone, Debug)]
pub struct OggStreamInfo {
    pub codec: String,
    pub is_video: bool,
    pub width: u32,
    pub height: u32,
    pub fps: f64,
    pub sample_rate: u32,
    pub channels: u32,
    pub page_count: u32,
    pub streams: Vec<String>,
    pub estimated_duration_sec: Option<f64>,
}

#[derive(Serialize, Clone, Debug)]
pub struct MediaSignatureReport {
    pub ok: bool,
    pub format_id: String,
    pub display_name: String,
    pub mime_type: String,
    pub suggested_extension: String,
    pub category: String,
    pub magic_hex: String,
    pub is_header_confirmed: bool,
    pub filename_extension: String,
    pub effective_extension: String,
    pub is_import_wrapped: bool,
    pub is_remap_stub: bool,
    pub embedded_payload_offset: usize,
    pub ogg_info: Option<OggStreamInfo>,
    pub error: Option<String>,
}

fn contains_bytes(haystack: &[u8], needle: &[u8]) -> bool {
    if needle.is_empty() || haystack.len() < needle.len() {
        return false;
    }
    haystack.windows(needle.len()).any(|w| w == needle)
}

fn to_hex_prefix(bytes: &[u8], count: usize) -> String {
    bytes
        .iter()
        .take(count)
        .map(|b| format!("{b:02X}"))
        .collect::<Vec<_>>()
        .join(" ")
}

pub fn strip_import_suffix(file_name: &str) -> String {
    let mut cur = file_name.to_string();
    loop {
        let lower = cur.to_ascii_lowercase();
        if lower.ends_with(".import") {
            let new_len = cur.len() - ".import".len();
            cur.truncate(new_len);
        } else if lower.ends_with(".remap") {
            let new_len = cur.len() - ".remap".len();
            cur.truncate(new_len);
        } else {
            break;
        }
    }
    if cur.is_empty() {
        file_name.to_string()
    } else {
        cur
    }
}

fn ext_of(name: &str) -> String {
    match name.rsplit_once('.') {
        Some((_, ext)) => ext.to_ascii_lowercase(),
        None => String::new(),
    }
}

/// Scans Godot/engine container headers (`GST2`/`GDST`/`RSRC`/`RSCC`, `.oggvorbisstr`, `.sample`)
/// for real embedded PNG, WebP, JPEG, Ogg/Theora/Vorbis/Opus, or WAV payloads.
pub fn find_embedded_media_payload(
    bytes: &[u8],
    start_offset: usize,
    max_scan_bytes: usize,
) -> Option<EmbeddedPayload> {
    let limit = bytes.len().min(max_scan_bytes);
    if limit <= start_offset + 8 {
        return None;
    }
    for i in start_offset..(limit - 8) {
        match bytes[i] {
            0x89 if bytes[i..].starts_with(&[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]) => {
                return Some(EmbeddedPayload {
                    offset: i,
                    format_id: "png".to_string(),
                    display_name: "PNG Image".to_string(),
                    mime_type: "image/png".to_string(),
                    suggested_extension: "png".to_string(),
                    category: "IMAGE".to_string(),
                });
            }
            b'R' if i + 12 <= bytes.len() && &bytes[i..i + 4] == b"RIFF" => {
                if &bytes[i + 8..i + 12] == b"WEBP" {
                    return Some(EmbeddedPayload {
                        offset: i,
                        format_id: "webp".to_string(),
                        display_name: "WebP Image".to_string(),
                        mime_type: "image/webp".to_string(),
                        suggested_extension: "webp".to_string(),
                        category: "IMAGE".to_string(),
                    });
                }
                if &bytes[i + 8..i + 12] == b"WAVE" {
                    return Some(EmbeddedPayload {
                        offset: i,
                        format_id: "wav".to_string(),
                        display_name: "WAV Audio".to_string(),
                        mime_type: "audio/wav".to_string(),
                        suggested_extension: "wav".to_string(),
                        category: "AUDIO".to_string(),
                    });
                }
            }
            0xFF if i + 4 <= bytes.len() && &bytes[i..i + 3] == b"\xFF\xD8\xFF" => {
                let m = bytes[i + 3];
                if (0xE0..=0xEF).contains(&m) || m == 0xDB || m == 0xC0 || m == 0xC4 {
                    return Some(EmbeddedPayload {
                        offset: i,
                        format_id: "jpeg".to_string(),
                        display_name: "JPEG Image".to_string(),
                        mime_type: "image/jpeg".to_string(),
                        suggested_extension: "jpg".to_string(),
                        category: "IMAGE".to_string(),
                    });
                }
            }
            b'O' if i + 14 <= bytes.len()
                && &bytes[i..i + 4] == b"OggS"
                && bytes[i + 4] == 0 =>
            {
                let probe_end = bytes.len().min(i + 512);
                let probe = &bytes[i..probe_end];
                if contains_bytes(probe, b"\x80theora") {
                    return Some(EmbeddedPayload {
                        offset: i,
                        format_id: "ogv".to_string(),
                        display_name: "OGV / Ogg Theora Video".to_string(),
                        mime_type: "video/ogg".to_string(),
                        suggested_extension: "ogv".to_string(),
                        category: "VIDEO".to_string(),
                    });
                }
                if contains_bytes(probe, b"OpusHead") {
                    return Some(EmbeddedPayload {
                        offset: i,
                        format_id: "opus".to_string(),
                        display_name: "Ogg Opus Audio".to_string(),
                        mime_type: "audio/ogg".to_string(),
                        suggested_extension: "opus".to_string(),
                        category: "AUDIO".to_string(),
                    });
                }
                return Some(EmbeddedPayload {
                    offset: i,
                    format_id: "ogg".to_string(),
                    display_name: "Ogg Vorbis Audio".to_string(),
                    mime_type: "audio/ogg".to_string(),
                    suggested_extension: "ogg".to_string(),
                    category: "AUDIO".to_string(),
                });
            }
            _ => {}
        }
    }
    None
}

pub fn parse_ogg_bytes(data: &[u8], tail_granule: i64) -> Option<OggStreamInfo> {
    if data.len() < 27 || &data[0..4] != b"OggS" {
        return None;
    }
    let mut offset = 0usize;
    let mut pages = 0u32;
    let mut is_video = false;
    let mut width = 0u32;
    let mut height = 0u32;
    let mut fps = 0.0f64;
    let mut sample_rate = 0u32;
    let mut channels = 0u32;
    let mut streams = BTreeSet::new();

    while offset + 27 <= data.len() && pages < 64 {
        if &data[offset..offset + 4] != b"OggS" {
            break;
        }
        let seg_count = data[offset + 26] as usize;
        let table_end = offset + 27 + seg_count;
        if table_end > data.len() {
            break;
        }
        let body_len: usize = data[offset + 27..table_end]
            .iter()
            .map(|&b| b as usize)
            .sum();
        let body_start = table_end;
        let body_end = (body_start + body_len).min(data.len());
        let body = &data[body_start..body_end];

        if body.len() >= 7 {
            if body.starts_with(b"\x80theora") {
                is_video = true;
                streams.insert("Theora Video".to_string());
                if body.len() >= 42 {
                    width = ((body[14] as u32) << 16) | ((body[15] as u32) << 8) | (body[16] as u32);
                    height = ((body[17] as u32) << 16) | ((body[18] as u32) << 8) | (body[19] as u32);
                    let frn = u32::from_be_bytes([body[22], body[23], body[24], body[25]]);
                    let frd = u32::from_be_bytes([body[26], body[27], body[28], body[29]]);
                    if frd > 0 && frn > 0 {
                        fps = (frn as f64) / (frd as f64);
                    }
                }
            } else if body.starts_with(b"\x01vorbis") {
                streams.insert("Vorbis Audio".to_string());
                if body.len() >= 16 {
                    channels = body[11] as u32;
                    sample_rate = u32::from_le_bytes([body[12], body[13], body[14], body[15]]);
                }
            } else if body.len() >= 19 && body.starts_with(b"OpusHead") {
                streams.insert("Opus Audio".to_string());
                channels = body[9] as u32;
                let sr = u32::from_le_bytes([body[12], body[13], body[14], body[15]]);
                sample_rate = if sr > 0 { sr } else { 48_000 };
            } else if body.len() >= 5 && &body[1..5] == b"FLAC" {
                streams.insert("FLAC Audio".to_string());
            }
        }

        pages += 1;
        offset = body_end;
    }

    let codec = if streams.is_empty() {
        "Ogg".to_string()
    } else {
        streams.iter().cloned().collect::<Vec<_>>().join(" + ")
    };
    let estimated_duration_sec = if tail_granule > 0 && sample_rate > 0 && !is_video {
        Some((tail_granule as f64) / (sample_rate as f64))
    } else {
        None
    };

    Some(OggStreamInfo {
        codec,
        is_video,
        width,
        height,
        fps,
        sample_rate,
        channels,
        page_count: pages,
        streams: streams.into_iter().collect(),
        estimated_duration_sec,
    })
}

fn read_last_ogg_granule(file: &mut File, file_len: u64) -> i64 {
    if file_len < 28 {
        return -1;
    }
    let tail_len = file_len.min(65_536) as usize;
    if file.seek(SeekFrom::Start(file_len - tail_len as u64)).is_err() {
        return -1;
    }
    let mut buf = vec![0u8; tail_len];
    let got = file.read(&mut buf).unwrap_or(0);
    if got < 27 {
        return -1;
    }
    let mut i = got - 27;
    loop {
        if &buf[i..i + 4] == b"OggS" {
            let gran = i64::from_le_bytes([
                buf[i + 6],
                buf[i + 7],
                buf[i + 8],
                buf[i + 9],
                buf[i + 10],
                buf[i + 11],
                buf[i + 12],
                buf[i + 13],
            ]);
            if gran > 0 {
                return gran;
            }
        }
        if i == 0 {
            break;
        }
        i -= 1;
    }
    -1
}

pub fn detect_media_bytes(bytes: &[u8], file_name: &str) -> MediaSignatureReport {
    let lower_name = file_name.to_ascii_lowercase();
    let is_import = lower_name.ends_with(".import");
    let is_remap = lower_name.ends_with(".remap");
    let raw_ext = ext_of(file_name);
    let eff_ext = ext_of(&strip_import_suffix(file_name));
    let magic_hex = to_hex_prefix(bytes, 12);

    let make = |id: &str,
                name: &str,
                mime: &str,
                ext: &str,
                cat: &str,
                confirmed: bool,
                emb_off: usize,
                ogg: Option<OggStreamInfo>| MediaSignatureReport {
        ok: true,
        format_id: id.to_string(),
        display_name: name.to_string(),
        mime_type: mime.to_string(),
        suggested_extension: ext.to_string(),
        category: cat.to_string(),
        magic_hex: magic_hex.clone(),
        is_header_confirmed: confirmed,
        filename_extension: raw_ext.clone(),
        effective_extension: eff_ext.clone(),
        is_import_wrapped: is_import,
        is_remap_stub: is_remap,
        embedded_payload_offset: emb_off,
        ogg_info: ogg,
        error: None,
    };

    // Godot GST2/GDST texture container
    if bytes.len() >= 4 && (&bytes[0..4] == b"GST2" || &bytes[0..4] == b"GDST") {
        let emb = find_embedded_media_payload(bytes, 4, bytes.len().min(MAX_HEADER_SCAN));
        let tag = String::from_utf8_lossy(&bytes[0..4]);
        let (mime, ext, off, desc) = match emb {
            Some(e) => (
                e.mime_type,
                e.suggested_extension.clone(),
                e.offset,
                e.suggested_extension.to_ascii_uppercase(),
            ),
            None => (
                "application/octet-stream".to_string(),
                "ctex".to_string(),
                0,
                "Compressed".to_string(),
            ),
        };
        return make(
            "godot_ctex",
            &format!("Godot Texture ({desc} inside {tag})"),
            &mime,
            &ext,
            "IMAGE",
            true,
            off,
            None,
        );
    }

    // Godot RSRC/RSCC/audio/texture binary containers
    let is_godot_bin = (bytes.len() >= 4 && (&bytes[0..4] == b"RSRC" || &bytes[0..4] == b"RSCC"))
        || matches!(
            eff_ext.as_str(),
            "oggvorbisstr" | "oggstr" | "sample" | "ctex" | "stex"
        );
    if is_godot_bin {
        if let Some(emb) = find_embedded_media_payload(bytes, 4, bytes.len().min(MAX_HEADER_SCAN)) {
            return make(
                &format!("godot_{}", emb.format_id),
                &format!("Godot {}", emb.display_name),
                &emb.mime_type,
                &emb.suggested_extension,
                &emb.category,
                true,
                emb.offset,
                None,
            );
        }
    }

    // Direct magic bytes
    if bytes.starts_with(&[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A]) {
        return make("png", "PNG Image", "image/png", "png", "IMAGE", true, 0, None);
    }
    if bytes.starts_with(&[0xFF, 0xD8, 0xFF]) {
        return make("jpeg", "JPEG Image", "image/jpeg", "jpg", "IMAGE", true, 0, None);
    }
    if bytes.starts_with(b"GIF87a") || bytes.starts_with(b"GIF89a") {
        return make("gif", "GIF Image", "image/gif", "gif", "IMAGE", true, 0, None);
    }
    if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WEBP" {
        return make("webp", "WebP Image", "image/webp", "webp", "IMAGE", true, 0, None);
    }
    if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WAVE" {
        return make("wav", "WAV Audio", "audio/wav", "wav", "AUDIO", true, 0, None);
    }
    if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"AVI " {
        return make("avi", "AVI Video", "video/x-msvideo", "avi", "VIDEO", true, 0, None);
    }
    if bytes.starts_with(b"OggS") {
        let ogg = parse_ogg_bytes(bytes, -1);
        let has_theora = contains_bytes(bytes, b"\x80theora") || eff_ext == "ogv" || eff_ext == "ogm";
        let has_opus = contains_bytes(bytes, b"OpusHead");
        if has_theora {
            return make("ogv", "OGV / Ogg Theora Video", "video/ogg", "ogv", "VIDEO", true, 0, ogg);
        }
        if has_opus {
            return make("opus", "Ogg Opus Audio", "audio/ogg", "opus", "AUDIO", true, 0, ogg);
        }
        return make("ogg", "Ogg Vorbis Audio", "audio/ogg", "ogg", "AUDIO", true, 0, ogg);
    }
    if bytes.len() >= 12 && &bytes[4..8] == b"ftyp" {
        let brand = String::from_utf8_lossy(&bytes[8..12]).to_ascii_lowercase();
        if brand.starts_with("avif") || brand.starts_with("avis") {
            return make("avif", "AVIF Image", "image/avif", "avif", "IMAGE", true, 0, None);
        }
        if brand.starts_with("m4a") || brand.starts_with("m4b") {
            return make("m4a", "M4A Audio", "audio/mp4", "m4a", "AUDIO", true, 0, None);
        }
        return make("mp4", "MP4 Video", "video/mp4", "mp4", "VIDEO", true, 0, None);
    }
    if bytes.starts_with(&[0x1A, 0x45, 0xDF, 0xA3]) {
        if contains_bytes(bytes, b"webm") {
            return make("webm", "WebM Video", "video/webm", "webm", "VIDEO", true, 0, None);
        }
        return make("mkv", "Matroska MKV Video", "video/x-matroska", "mkv", "VIDEO", true, 0, None);
    }
    if bytes.starts_with(b"fLaC") {
        return make("flac", "FLAC Audio", "audio/flac", "flac", "AUDIO", true, 0, None);
    }
    if bytes.starts_with(b"ID3")
        || bytes.starts_with(&[0xFF, 0xFB])
        || bytes.starts_with(&[0xFF, 0xF3])
        || bytes.starts_with(&[0xFF, 0xF2])
    {
        return make("mp3", "MP3 Audio", "audio/mpeg", "mp3", "AUDIO", true, 0, None);
    }
    if bytes.starts_with(b"GDPC") {
        let name = if lower_name.ends_with(".sparsepck") {
            "Godot Sparse PCK Archive"
        } else {
            "Godot PCK Archive"
        };
        return make("godot_pck", name, "application/x-godot-pack", "pck", "GAME_ASSET", true, 0, None);
    }
    if bytes.starts_with(b"GDSC") {
        return make("godot_gdc", "Godot Compiled GDScript (.gdc)", "application/x-godot-gdscript", "gdc", "GAME_ASSET", true, 0, None);
    }
    if bytes.starts_with(b"RSRC") || bytes.starts_with(b"RSCC") {
        return make("godot_res", "Godot Binary Resource", "application/x-godot-resource", "res", "GAME_ASSET", true, 0, None);
    }
    if bytes.starts_with(b"UnityFS") || bytes.starts_with(b"UnityRaw") || bytes.starts_with(b"UnityWeb") {
        return make("unity_fs", "Unity AssetBundle", "application/x-unity-bundle", "bundle", "GAME_ASSET", true, 0, None);
    }
    if bytes.starts_with(b"PK\x03\x04") {
        return make("zip", "ZIP / APK Archive", "application/zip", "zip", "ARCHIVE", true, 0, None);
    }
    if bytes.starts_with(b"\x7fELF") {
        return make("elf", "ELF Binary", "application/x-elf", "so", "EXECUTABLE", true, 0, None);
    }
    if bytes.starts_with(b"dex\n") {
        return make("dex", "Android DEX Bytecode", "application/x-dex", "dex", "EXECUTABLE", true, 0, None);
    }
    if is_remap {
        return make("godot_remap", "Godot .remap Stub", "text/plain", "remap", "TEXT", true, 0, None);
    }
    if is_import {
        return make("godot_import", "Godot .import Descriptor", "text/plain", "import", "TEXT", true, 0, None);
    }

    make("unknown", "Unknown Binary", "application/octet-stream", &eff_ext, "UNKNOWN", false, 0, None)
}

pub fn detect_media_file(path: &str) -> MediaSignatureReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return MediaSignatureReport {
                ok: false,
                format_id: "unknown".to_string(),
                display_name: "Unknown".to_string(),
                mime_type: "application/octet-stream".to_string(),
                suggested_extension: String::new(),
                category: "UNKNOWN".to_string(),
                magic_hex: String::new(),
                is_header_confirmed: false,
                filename_extension: String::new(),
                effective_extension: String::new(),
                is_import_wrapped: false,
                is_remap_stub: false,
                embedded_payload_offset: 0,
                ogg_info: None,
                error: Some(format!("open error: {e}")),
            }
        }
    };
    let file_len = file.metadata().map(|m| m.len()).unwrap_or(0);
    let read_len = (file_len as usize).min(MAX_HEADER_SCAN);
    let mut buf = vec![0u8; read_len];
    let n = file.read(&mut buf).unwrap_or(0);
    buf.truncate(n);

    let file_name = Path::new(path)
        .file_name()
        .map(|s| s.to_string_lossy().to_string())
        .unwrap_or_else(|| path.to_string());
    let mut rep = detect_media_bytes(&buf, &file_name);

    if matches!(rep.format_id.as_str(), "ogg" | "ogv" | "opus") {
        let tail = read_last_ogg_granule(&mut file, file_len);
        if let Some(ogg) = parse_ogg_bytes(&buf, tail) {
            if ogg.is_video {
                rep.format_id = "ogv".to_string();
                rep.category = "VIDEO".to_string();
                rep.mime_type = "video/ogg".to_string();
                rep.suggested_extension = "ogv".to_string();
                rep.display_name = "OGV / Ogg Theora Video".to_string();
            }
            rep.ogg_info = Some(ogg);
        }
    }
    rep
}

pub fn unwrap_media_file(src_path: &str, offset: u64, dest_path: &str) -> Result<u64, String> {
    let mut src = File::open(src_path).map_err(|e| format!("open failed: {e}"))?;
    let len = src.metadata().map_err(|e| format!("stat failed: {e}"))?.len();
    if offset >= len {
        return Err("Payload offset beyond end of file".to_string());
    }
    src.seek(SeekFrom::Start(offset))
        .map_err(|e| format!("seek failed: {e}"))?;
    let dest = Path::new(dest_path);
    if let Some(parent) = dest.parent() {
        std::fs::create_dir_all(parent).map_err(|e| format!("mkdir failed: {e}"))?;
    }
    let mut out = File::create(dest).map_err(|e| format!("create failed: {e}"))?;
    let mut buf = vec![0u8; COPY_BUF_SIZE];
    let mut written = 0u64;
    loop {
        let n = src.read(&mut buf).map_err(|e| format!("read failed: {e}"))?;
        if n == 0 {
            break;
        }
        out.write_all(&buf[..n])
            .map_err(|e| format!("write failed: {e}"))?;
        written += n as u64;
    }
    Ok(written)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_embedded_ogg_in_rsrc_and_png_in_gst2() {
        let mut rsrc = b"RSRC".to_vec();
        rsrc.extend_from_slice(&[0u8; 40]);
        rsrc.extend_from_slice(b"OggS\x00\x02");
        rsrc.extend_from_slice(&[0u8; 22]);
        rsrc.extend_from_slice(b"\x01vorbis");
        rsrc.extend_from_slice(&[0u8; 20]);
        let rep = detect_media_bytes(&rsrc, "bgm.oggvorbisstr");
        assert_eq!(rep.format_id, "godot_ogg");
        assert_eq!(rep.category, "AUDIO");
        assert_eq!(rep.embedded_payload_offset, 44);

        let mut gst2 = b"GST2".to_vec();
        gst2.extend_from_slice(&[0u8; 20]);
        gst2.extend_from_slice(&[0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0]);
        let tex = detect_media_bytes(&gst2, "hero.ctex");
        assert_eq!(tex.format_id, "godot_ctex");
        assert_eq!(tex.suggested_extension, "png");
        assert_eq!(tex.embedded_payload_offset, 24);
    }

    #[test]
    fn detects_gdsc_and_sparsepck_magic() {
        assert_eq!(detect_media_bytes(b"GDSC\x65\x00\x00\x00", "save.gdc").format_id, "godot_gdc");
        assert_eq!(detect_media_bytes(b"GDPC\x02\x00\x00\x00", "assets.sparsepck").format_id, "godot_pck");
        assert_eq!(detect_media_bytes(b"[remap]\n", "ui.tres.remap").format_id, "godot_remap");
    }
}
