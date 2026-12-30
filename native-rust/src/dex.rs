use serde::Serialize;
use std::fs::File;
use std::io::{BufReader, Read};
use std::time::Instant;
use zip::ZipArchive;

#[derive(Serialize)]
pub struct DexHeaderReport {
    pub valid: bool,
    pub version: String,
    pub file_size: u32,
    pub string_ids_size: u32,
    pub type_ids_size: u32,
    pub proto_ids_size: u32,
    pub field_ids_size: u32,
    pub method_ids_size: u32,
    pub class_defs_size: u32,
    pub error: Option<String>,
}

#[derive(Serialize)]
pub struct DexClassIndexedEntry {
    pub descriptor: String,
    pub superclass: Option<String>,
    pub access_flags: u32,
    pub is_framework: bool,
}

#[derive(Serialize)]
pub struct DexParallelShardResult {
    pub dex_entry: String,
    pub valid: bool,
    pub version: String,
    pub class_count: u32,
    pub method_count: u32,
    pub string_count: u32,
    pub app_classes: usize,
    pub framework_classes: usize,
    pub sample_classes: Vec<DexClassIndexedEntry>,
    pub interesting_strings: Vec<String>,
    pub error: Option<String>,
}

#[derive(Serialize)]
pub struct ApkParallelIndexReport {
    pub ok: bool,
    pub dex_files_found: usize,
    pub dex_files_indexed: usize,
    pub threads_used: usize,
    pub total_classes: u64,
    pub total_methods: u64,
    pub total_strings: u64,
    pub app_classes_sampled: usize,
    pub elapsed_ms: u64,
    pub shards: Vec<DexParallelShardResult>,
    pub error: Option<String>,
}

fn read_u32_le(buf: &[u8], off: usize) -> u32 {
    u32::from_le_bytes([buf[off], buf[off + 1], buf[off + 2], buf[off + 3]])
}

fn read_uleb128(data: &[u8], pos: &mut usize) -> u32 {
    let mut result = 0u32;
    let mut shift = 0u32;
    while *pos < data.len() && shift <= 28 {
        let b = data[*pos];
        *pos += 1;
        result |= ((b & 0x7F) as u32) << shift;
        if (b & 0x80) == 0 {
            break;
        }
        shift += 7;
    }
    result
}

fn read_mutf8_string(data: &[u8], data_off: usize) -> Option<String> {
    if data_off >= data.len() {
        return None;
    }
    let mut pos = data_off;
    let _utf16_len = read_uleb128(data, &mut pos);
    let start = pos;
    let cap = (start + 256).min(data.len());
    while pos < cap && data[pos] != 0 {
        pos += 1;
    }
    Some(String::from_utf8_lossy(&data[start..pos]).to_string())
}

fn is_framework_descriptor(desc: &str) -> bool {
    desc.starts_with("Ljava/")
        || desc.starts_with("Ljavax/")
        || desc.starts_with("Landroid/")
        || desc.starts_with("Landroidx/")
        || desc.starts_with("Lkotlin/")
        || desc.starts_with("Lkotlinx/")
        || desc.starts_with("Lcom/google/android/")
        || desc.starts_with("Lcom/google/firebase/")
        || desc.starts_with("Ldalvik/")
        || desc.starts_with("Lsun/")
}

pub fn index_dex_bytes(bytes: &[u8], dex_entry: &str, max_classes: usize) -> DexParallelShardResult {
    if bytes.len() < 112 || !bytes.starts_with(b"dex\n") {
        return DexParallelShardResult {
            dex_entry: dex_entry.to_string(),
            valid: false,
            version: String::new(),
            class_count: 0,
            method_count: 0,
            string_count: 0,
            app_classes: 0,
            framework_classes: 0,
            sample_classes: Vec::new(),
            interesting_strings: Vec::new(),
            error: Some("invalid or truncated DEX header".to_string()),
        };
    }

    let version = String::from_utf8_lossy(&bytes[4..7]).to_string();
    let string_ids_size = read_u32_le(bytes, 56);
    let string_ids_off = read_u32_le(bytes, 60) as usize;
    let type_ids_size = read_u32_le(bytes, 64);
    let type_ids_off = read_u32_le(bytes, 68) as usize;
    let method_ids_size = read_u32_le(bytes, 88);
    let class_defs_size = read_u32_le(bytes, 96);
    let class_defs_off = read_u32_le(bytes, 100) as usize;

    let mut interesting = Vec::new();
    let read_string = |idx: u32| -> Option<String> {
        let off = string_ids_off.checked_add((idx as usize).checked_mul(4)?)?;
        if off + 4 > bytes.len() {
            return None;
        }
        let str_data_off = read_u32_le(bytes, off) as usize;
        read_mutf8_string(bytes, str_data_off)
    };

    let read_type = |type_idx: u32| -> Option<String> {
        if type_idx >= type_ids_size {
            return None;
        }
        let off = type_ids_off.checked_add((type_idx as usize).checked_mul(4)?)?;
        if off + 4 > bytes.len() {
            return None;
        }
        let str_idx = read_u32_le(bytes, off);
        read_string(str_idx)
    };

    // Sample interesting strings (endpoints, secrets, JNI/Unity/Godot hints)
    let str_scan_cap = (string_ids_size as usize).min(24_000);
    for i in 0..str_scan_cap {
        if interesting.len() >= 120 {
            break;
        }
        if let Some(s) = read_string(i as u32) {
            if s.len() >= 7
                && (s.starts_with("http://")
                    || s.starts_with("https://")
                    || s.starts_with("wss://")
                    || s.starts_with("ws://")
                    || s.contains("JNI_OnLoad"))
            {
                interesting.push(s);
            }
        }
    }

    let mut app_classes = 0usize;
    let mut framework_classes = 0usize;
    let mut samples = Vec::new();
    let cls_cap = (class_defs_size as usize).min(max_classes.max(1));

    for i in 0..cls_cap {
        let off = match class_defs_off.checked_add(i * 32) {
            Some(v) if v + 32 <= bytes.len() => v,
            _ => break,
        };
        let class_idx = read_u32_le(bytes, off);
        let access_flags = read_u32_le(bytes, off + 4);
        let super_idx = read_u32_le(bytes, off + 8);
        let descriptor = match read_type(class_idx) {
            Some(d) => d,
            None => continue,
        };
        let superclass = if super_idx != 0xFFFF_FFFF {
            read_type(super_idx)
        } else {
            None
        };
        let is_fw = is_framework_descriptor(&descriptor);
        if is_fw {
            framework_classes += 1;
        } else {
            app_classes += 1;
        }
        if !is_fw || samples.len() < 40 {
            if samples.len() < 400 {
                samples.push(DexClassIndexedEntry {
                    descriptor,
                    superclass,
                    access_flags,
                    is_framework: is_fw,
                });
            }
        }
    }

    DexParallelShardResult {
        dex_entry: dex_entry.to_string(),
        valid: true,
        version,
        class_count: class_defs_size,
        method_count: method_ids_size,
        string_count: string_ids_size,
        app_classes,
        framework_classes,
        sample_classes: samples,
        interesting_strings: interesting,
        error: None,
    }
}

pub fn index_apk_parallel(
    zip_path: &str,
    max_dex_files: usize,
    max_classes_per_dex: usize,
) -> ApkParallelIndexReport {
    let start = Instant::now();
    let file = match File::open(zip_path) {
        Ok(f) => f,
        Err(e) => {
            return ApkParallelIndexReport {
                ok: false,
                dex_files_found: 0,
                dex_files_indexed: 0,
                threads_used: 0,
                total_classes: 0,
                total_methods: 0,
                total_strings: 0,
                app_classes_sampled: 0,
                elapsed_ms: 0,
                shards: Vec::new(),
                error: Some(format!("open apk failed: {e}")),
            }
        }
    };

    let archive = match ZipArchive::new(BufReader::with_capacity(64 * 1024, file)) {
        Ok(a) => a,
        Err(e) => {
            return ApkParallelIndexReport {
                ok: false,
                dex_files_found: 0,
                dex_files_indexed: 0,
                threads_used: 0,
                total_classes: 0,
                total_methods: 0,
                total_strings: 0,
                app_classes_sampled: 0,
                elapsed_ms: 0,
                shards: Vec::new(),
                error: Some(format!("zip parse failed: {e}")),
            }
        }
    };

    let mut dex_names: Vec<String> = archive
        .file_names()
        .filter(|name| {
            let base = name.rsplit('/').next().unwrap_or(name);
            base.starts_with("classes") && base.ends_with(".dex")
        })
        .map(|s| s.to_string())
        .collect();
    dex_names.sort();
    let dex_found = dex_names.len();
    dex_names.truncate(max_dex_files.clamp(1, 64));

    let hw_threads = std::thread::available_parallelism()
        .map(|n| n.get())
        .unwrap_or(4)
        .min(dex_names.len().max(1))
        .min(8);

    let mut shards: Vec<DexParallelShardResult> = if dex_names.is_empty() {
        Vec::new()
    } else if hw_threads <= 1 || dex_names.len() == 1 {
        let mut rdr = archive;
        dex_names
            .iter()
            .map(|name| read_and_index_dex_entry(&mut rdr, name, max_classes_per_dex))
            .collect()
    } else {
        drop(archive);
        let chunk_size = (dex_names.len() + hw_threads - 1) / hw_threads;
        let chunks: Vec<&[String]> = dex_names.chunks(chunk_size).collect();
        std::thread::scope(|scope| {
            let handles: Vec<_> = chunks
                .into_iter()
                .map(|chunk| {
                    scope.spawn(move || {
                        let mut local = Vec::with_capacity(chunk.len());
                        match File::open(zip_path)
                            .ok()
                            .and_then(|f| ZipArchive::new(BufReader::with_capacity(64 * 1024, f)).ok())
                        {
                            Some(mut zip) => {
                                for name in chunk {
                                    local.push(read_and_index_dex_entry(
                                        &mut zip,
                                        name,
                                        max_classes_per_dex,
                                    ));
                                }
                            }
                            None => {
                                for name in chunk {
                                    local.push(DexParallelShardResult {
                                        dex_entry: name.clone(),
                                        valid: false,
                                        version: String::new(),
                                        class_count: 0,
                                        method_count: 0,
                                        string_count: 0,
                                        app_classes: 0,
                                        framework_classes: 0,
                                        sample_classes: Vec::new(),
                                        interesting_strings: Vec::new(),
                                        error: Some("worker failed opening archive".to_string()),
                                    });
                                }
                            }
                        }
                        local
                    })
                })
                .collect();

            let mut merged = Vec::with_capacity(dex_names.len());
            for h in handles {
                if let Ok(mut part) = h.join() {
                    merged.append(&mut part);
                }
            }
            merged
        })
    };

    shards.sort_by(|a, b| a.dex_entry.cmp(&b.dex_entry));
    let dex_indexed = shards.iter().filter(|s| s.valid).count();
    let total_classes: u64 = shards.iter().map(|s| s.class_count as u64).sum();
    let total_methods: u64 = shards.iter().map(|s| s.method_count as u64).sum();
    let total_strings: u64 = shards.iter().map(|s| s.string_count as u64).sum();
    let app_classes_sampled: usize = shards.iter().map(|s| s.app_classes).sum();

    ApkParallelIndexReport {
        ok: true,
        dex_files_found: dex_found,
        dex_files_indexed: dex_indexed,
        threads_used: hw_threads,
        total_classes,
        total_methods,
        total_strings,
        app_classes_sampled,
        elapsed_ms: start.elapsed().as_millis() as u64,
        shards,
        error: None,
    }
}

fn read_and_index_dex_entry(
    zip: &mut ZipArchive<BufReader<File>>,
    name: &str,
    max_classes: usize,
) -> DexParallelShardResult {
    let entry = match zip.by_name(name) {
        Ok(e) => e,
        Err(e) => {
            return DexParallelShardResult {
                dex_entry: name.to_string(),
                valid: false,
                version: String::new(),
                class_count: 0,
                method_count: 0,
                string_count: 0,
                app_classes: 0,
                framework_classes: 0,
                sample_classes: Vec::new(),
                interesting_strings: Vec::new(),
                error: Some(format!("zip entry error: {e}")),
            }
        }
    };
    let cap = entry.size().min(64 * 1024 * 1024) as usize;
    let mut buf = Vec::with_capacity(cap.min(4 * 1024 * 1024));
    if let Err(e) = entry.take(64 * 1024 * 1024).read_to_end(&mut buf) {
        return DexParallelShardResult {
            dex_entry: name.to_string(),
            valid: false,
            version: String::new(),
            class_count: 0,
            method_count: 0,
            string_count: 0,
            app_classes: 0,
            framework_classes: 0,
            sample_classes: Vec::new(),
            interesting_strings: Vec::new(),
            error: Some(format!("decompress error: {e}")),
        };
    }
    index_dex_bytes(&buf, name, max_classes)
}

pub fn inspect_dex_header(path: &str) -> DexHeaderReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return DexHeaderReport {
                valid: false,
                version: String::new(),
                file_size: 0,
                string_ids_size: 0,
                type_ids_size: 0,
                proto_ids_size: 0,
                field_ids_size: 0,
                method_ids_size: 0,
                class_defs_size: 0,
                error: Some(format!("open error: {e}")),
            }
        }
    };

    let mut hdr = [0u8; 112];
    if let Err(e) = file.read_exact(&mut hdr) {
        return DexHeaderReport {
            valid: false,
            version: String::new(),
            file_size: 0,
            string_ids_size: 0,
            type_ids_size: 0,
            proto_ids_size: 0,
            field_ids_size: 0,
            method_ids_size: 0,
            class_defs_size: 0,
            error: Some(format!("read error: {e}")),
        };
    }

    if !hdr.starts_with(b"dex\n") {
        return DexHeaderReport {
            valid: false,
            version: String::new(),
            file_size: 0,
            string_ids_size: 0,
            type_ids_size: 0,
            proto_ids_size: 0,
            field_ids_size: 0,
            method_ids_size: 0,
            class_defs_size: 0,
            error: Some("invalid DEX magic".to_string()),
        };
    }

    let version = String::from_utf8_lossy(&hdr[4..7]).to_string();
    let declared_size = read_u32_le(&hdr, 32);
    let actual_size = file.metadata().map(|m| m.len()).unwrap_or(0);
    if declared_size < 112 || (declared_size as u64) > actual_size {
        return DexHeaderReport {
            valid: false,
            version,
            file_size: declared_size,
            string_ids_size: 0,
            type_ids_size: 0,
            proto_ids_size: 0,
            field_ids_size: 0,
            method_ids_size: 0,
            class_defs_size: 0,
            error: Some(format!(
                "invalid DEX file_size ({declared_size}) for actual size ({actual_size})"
            )),
        };
    }

    DexHeaderReport {
        valid: true,
        version,
        file_size: declared_size,
        string_ids_size: read_u32_le(&hdr, 56),
        type_ids_size: read_u32_le(&hdr, 64),
        proto_ids_size: read_u32_le(&hdr, 72),
        field_ids_size: read_u32_le(&hdr, 80),
        method_ids_size: read_u32_le(&hdr, 88),
        class_defs_size: read_u32_le(&hdr, 96),
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;
    use zip::write::SimpleFileOptions;
    use zip::ZipWriter;

    fn temp_dex(name: &str, bytes: &[u8]) -> std::path::PathBuf {
        let p = std::env::temp_dir().join(format!("bytelab_rust_dex_{}_{}", std::process::id(), name));
        std::fs::write(&p, bytes).unwrap();
        p
    }

    fn build_mini_dex(class_desc: &str) -> Vec<u8> {
        let super_desc = "Ljava/lang/Object;";
        let mut strings_blob = Vec::new();
        let s0_off = 112 + 8 + 8 + 32; // header + 2 string_ids + 2 type_ids + 1 class_def
        strings_blob.push(class_desc.len() as u8);
        strings_blob.extend_from_slice(class_desc.as_bytes());
        strings_blob.push(0);
        let s1_off = s0_off + strings_blob.len();
        strings_blob.push(super_desc.len() as u8);
        strings_blob.extend_from_slice(super_desc.as_bytes());
        strings_blob.push(0);

        let total = s0_off + strings_blob.len();
        let mut dex = vec![0u8; total];
        dex[..8].copy_from_slice(b"dex\n039\0");
        dex[32..36].copy_from_slice(&(total as u32).to_le_bytes());
        dex[36..40].copy_from_slice(&112u32.to_le_bytes());
        // string_ids_size=2, off=112
        dex[56..60].copy_from_slice(&2u32.to_le_bytes());
        dex[60..64].copy_from_slice(&112u32.to_le_bytes());
        // type_ids_size=2, off=120
        dex[64..68].copy_from_slice(&2u32.to_le_bytes());
        dex[68..72].copy_from_slice(&120u32.to_le_bytes());
        // class_defs_size=1, off=128
        dex[96..100].copy_from_slice(&1u32.to_le_bytes());
        dex[100..104].copy_from_slice(&128u32.to_le_bytes());

        dex[112..116].copy_from_slice(&(s0_off as u32).to_le_bytes());
        dex[116..120].copy_from_slice(&(s1_off as u32).to_le_bytes());
        dex[120..124].copy_from_slice(&0u32.to_le_bytes());
        dex[124..128].copy_from_slice(&1u32.to_le_bytes());
        // class_def[0]: class_idx=0, flags=1, super_idx=1
        dex[128..132].copy_from_slice(&0u32.to_le_bytes());
        dex[132..136].copy_from_slice(&1u32.to_le_bytes());
        dex[136..140].copy_from_slice(&1u32.to_le_bytes());
        dex[s0_off..].copy_from_slice(&strings_blob);
        dex
    }

    #[test]
    fn parses_valid_dex_header() {
        let mut hdr = [0u8; 112];
        hdr[..8].copy_from_slice(b"dex\n039\0");
        hdr[32..36].copy_from_slice(&112u32.to_le_bytes());
        hdr[56..60].copy_from_slice(&12u32.to_le_bytes());
        hdr[64..68].copy_from_slice(&6u32.to_le_bytes());
        hdr[96..100].copy_from_slice(&3u32.to_le_bytes());
        let p = temp_dex("ok.dex", &hdr);
        let r = inspect_dex_header(p.to_str().unwrap());
        let _ = std::fs::remove_file(&p);
        assert!(r.valid);
        assert_eq!(r.version, "039");
        assert_eq!(r.file_size, 112);
        assert_eq!(r.string_ids_size, 12);
        assert_eq!(r.class_defs_size, 3);
    }

    #[test]
    fn indexes_multidex_apk_in_parallel() {
        let p = std::env::temp_dir().join(format!("bytelab_parallel_{}.apk", std::process::id()));
        {
            let f = File::create(&p).unwrap();
            let mut zw = ZipWriter::new(f);
            let opts = SimpleFileOptions::default();
            zw.start_file("classes.dex", opts).unwrap();
            zw.write_all(&build_mini_dex("Lcom/demo/MainActivity;")).unwrap();
            zw.start_file("classes2.dex", opts).unwrap();
            zw.write_all(&build_mini_dex("Lcom/demo/NetClient;")).unwrap();
            zw.finish().unwrap();
        }
        let report = index_apk_parallel(p.to_str().unwrap(), 8, 500);
        let _ = std::fs::remove_file(&p);
        assert!(report.ok);
        assert_eq!(report.dex_files_found, 2);
        assert_eq!(report.dex_files_indexed, 2);
        assert_eq!(report.total_classes, 2);
        assert_eq!(report.app_classes_sampled, 2);
    }

    #[test]
    fn rejects_bad_magic_and_invalid_sizes() {
        let bad_magic = [0u8; 112];
        let p1 = temp_dex("bad_magic.dex", &bad_magic);
        assert!(!inspect_dex_header(p1.to_str().unwrap()).valid);
        let _ = std::fs::remove_file(&p1);

        let mut too_large = [0u8; 112];
        too_large[..8].copy_from_slice(b"dex\n039\0");
        too_large[32..36].copy_from_slice(&9999u32.to_le_bytes());
        let p2 = temp_dex("bad_size.dex", &too_large);
        let r2 = inspect_dex_header(p2.to_str().unwrap());
        let _ = std::fs::remove_file(&p2);
        assert!(!r2.valid);
        assert!(r2.error.unwrap_or_default().contains("invalid DEX file_size"));

        let p3 = temp_dex("truncated.dex", b"dex\n039");
        assert!(!inspect_dex_header(p3.to_str().unwrap()).valid);
        let _ = std::fs::remove_file(&p3);
    }
}
