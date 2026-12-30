pub mod archive;
pub mod arsc;
pub mod axml;
pub mod dex;
pub mod diagnostics;
pub mod diff;
pub mod elf_disasm;
pub mod entropy;
pub mod godot;
pub mod integrity;
pub mod jni_bridge;
pub mod media;
pub mod python;
pub mod scanner;
pub mod sentinel;
pub mod strings;
pub mod triage;

pub const SENTINEL_MARKER: &str =
    "BYTELAB_SENTINEL_V1::7c9e2b4a8f10d63e5a9b1c4f8e2d7a05b3c6e9f1a4d8b2c7";
