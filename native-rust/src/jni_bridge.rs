use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

use crate::{
    archive, arsc, axml, deobf_entropy, dex, diagnostics, diff, elf_disasm, entropy, godot,
    il2cpp, integrity, lua_asar, macho_ios, media, media_demux, pe_dotnet, python, rules_scanner,
    scanner, sentinel, strings, swf_hermes, triage, wasm_lifter,
};

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeDiagnosticsJson(
    mut env: JNIEnv,
    _class: JClass,
) -> jstring {
    let out = diagnostics::diagnostics_json();
    env.new_string(out)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeScanFileForSentinel(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    marker: JString,
) -> jboolean {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    let m: String = match env.get_string(&marker) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    if sentinel::scan_file_for_sentinel(&p, &m) {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeSha256File(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let res = integrity::sha256_file(&p).unwrap_or_default();
    env.new_string(res)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectArchiveEntries(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&archive::inspect_archive(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectDexHeader(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&dex::inspect_dex_header(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectAxmlHeader(
    mut env: JNIEnv,
    _class: JClass,
    bytes: JByteArray,
) -> jstring {
    let raw = match env.convert_byte_array(&bytes) {
        Ok(v) => v,
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&axml::inspect_axml_header(&raw)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectArscHeader(
    mut env: JNIEnv,
    _class: JClass,
    bytes: JByteArray,
) -> jstring {
    let raw = match env.convert_byte_array(&bytes) {
        Ok(v) => v,
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&arsc::inspect_arsc_header(&raw)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeEntropyFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&entropy::analyze_file_entropy(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeTriageBinaryFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&triage::triage_binary_file(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeScanPatternsFile(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    patterns_newline: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let pats: String = match env.get_string(&patterns_newline) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&scanner::scan_patterns_file(&p, &pats)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectGodotPck(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    max_entries: jint,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let cap = if max_entries > 0 { max_entries as usize } else { 500 };
    let json = serde_json::to_string(&godot::parse_pck_catalog(&p, cap)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeExtractGodotPckEntry(
    mut env: JNIEnv,
    _class: JClass,
    pck_path: JString,
    entry_path: JString,
    dest_path: JString,
) -> jboolean {
    let pck: String = match env.get_string(&pck_path) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    let entry: String = match env.get_string(&entry_path) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    let dest: String = match env.get_string(&dest_path) {
        Ok(s) => s.into(),
        Err(_) => return JNI_FALSE,
    };
    if godot::extract_pck_entry(&pck, &entry, &dest).is_ok() {
        JNI_TRUE
    } else {
        JNI_FALSE
    }
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeExtractGodotPckBatch(
    mut env: JNIEnv,
    _class: JClass,
    pck_path: JString,
    dest_dir: JString,
    prefix_filter: JString,
    max_files: jint,
) -> jstring {
    let pck: String = match env.get_string(&pck_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let dest: String = match env.get_string(&dest_dir) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let prefix: String = match env.get_string(&prefix_filter) {
        Ok(s) => s.into(),
        Err(_) => String::new(),
    };
    let cap = if max_files > 0 { max_files as usize } else { 2000 };
    let json = serde_json::to_string(&godot::extract_pck_batch(&pck, &dest, &prefix, cap))
        .unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectGodotGdc(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&godot::inspect_gdc_file(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectGodotRes(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&godot::inspect_godot_binary_res(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeDetectMediaSignature(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&media::detect_media_file(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeExtractStringsAndEndpoints(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    max_results: jint,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let cap = if max_results > 0 { max_results as usize } else { 200 };
    let json = serde_json::to_string(&strings::extract_strings_and_endpoints(&p, cap))
        .unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeDecodeGodotProjectBinary(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&godot::decode_project_binary_file(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectArchiveEntriesLimit(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    max_entries: jint,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let cap = if max_entries > 0 {
        max_entries as usize
    } else {
        20_000
    };
    let json =
        serde_json::to_string(&archive::inspect_archive_with_limit(&p, cap)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeBatchExtractMedia(
    mut env: JNIEnv,
    _class: JClass,
    zip_path: JString,
    dest_dir: JString,
    filter: JString,
    max_files: jint,
) -> jstring {
    let zp: String = match env.get_string(&zip_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let dd: String = match env.get_string(&dest_dir) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let flt: String = match env.get_string(&filter) {
        Ok(s) => s.into(),
        Err(_) => "ALL_MEDIA".to_string(),
    };
    let cap = if max_files > 0 {
        max_files as usize
    } else {
        20_000
    };
    let json = serde_json::to_string(&archive::batch_extract_media(&zp, &dd, &flt, cap))
        .unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeExportZipRawCopy(
    mut env: JNIEnv,
    _class: JClass,
    source_zip: JString,
    out_zip: JString,
    manifest_json: JString,
) -> jstring {
    let src: String = match env.get_string(&source_zip) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let dst: String = match env.get_string(&out_zip) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let man: String = match env.get_string(&manifest_json) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&archive::export_zip_with_raw_copy(&src, &dst, &man))
        .unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeCatalogGameAssets(
    mut env: JNIEnv,
    _class: JClass,
    zip_path: JString,
    max_entries: jint,
) -> jstring {
    let zp: String = match env.get_string(&zip_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let cap = if max_entries > 0 {
        max_entries as usize
    } else {
        20_000
    };
    let json = serde_json::to_string(&archive::catalog_game_assets(&zp, cap)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectPythonPyc(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&python::inspect_pyc_file(&p)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeDiffArchives(
    mut env: JNIEnv,
    _class: JClass,
    left_zip: JString,
    right_zip: JString,
) -> jstring {
    let l: String = match env.get_string(&left_zip) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let r: String = match env.get_string(&right_zip) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&diff::diff_archives(&l, &r)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeDisassembleElf(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    max_insns: jint,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let cap = if max_insns > 0 { max_insns as usize } else { 320 };
    let json = serde_json::to_string(&elf_disasm::disassemble_elf_file(&p, cap)).unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeIndexApkParallel(
    mut env: JNIEnv,
    _class: JClass,
    apk_path: JString,
    max_dex_files: jint,
    max_classes_per_dex: jint,
) -> jstring {
    let p: String = match env.get_string(&apk_path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let max_dex = if max_dex_files > 0 { max_dex_files as usize } else { 24 };
    let max_cls = if max_classes_per_dex > 0 { max_classes_per_dex as usize } else { 1500 };
    let json = serde_json::to_string(&dex::index_apk_parallel(&p, max_dex, max_cls))
        .unwrap_or_default();
    env.new_string(json)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectPeDotNet(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&pe_dotnet::inspect_pe_dotnet_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectWasm(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&wasm_lifter::inspect_wasm_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectMachO(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&macho_ios::inspect_macho_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeDecompileLuau(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&lua_asar::inspect_luau_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectIl2Cpp(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&il2cpp::inspect_il2cpp_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectSwf(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&swf_hermes::inspect_swf_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeInspectHermes(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&swf_hermes::inspect_hermes_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeDemuxMedia(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&media_demux::inspect_media_demux_file(&p)).unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeAnalyzeDeobfEntropy(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    block_size: jint,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let bs = if block_size > 0 { block_size as usize } else { 1024 };
    let json = serde_json::to_string(&deobf_entropy::inspect_deobf_entropy_file(&p, bs))
        .unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_com_example_core_nativecore_NativeBridge_nativeScanYaraLite(
    mut env: JNIEnv,
    _class: JClass,
    path: JString,
    hex_pattern: JString,
) -> jstring {
    let p: String = match env.get_string(&path) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let pat: String = match env.get_string(&hex_pattern) {
        Ok(s) => s.into(),
        Err(_) => return std::ptr::null_mut(),
    };
    let json = serde_json::to_string(&rules_scanner::scan_file_yara_lite(&p, &pat))
        .unwrap_or_default();
    env.new_string(json).map(|s| s.into_raw()).unwrap_or(std::ptr::null_mut())
}
