use jni::objects::{JByteArray, JClass, JString};
use jni::sys::{jboolean, jstring, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;

use crate::{
    archive, arsc, axml, dex, diagnostics, entropy, integrity, scanner, sentinel, triage,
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
