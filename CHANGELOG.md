# Changelog

All notable changes to **ByteLab** are documented in this file.

## [0.0.4] - 2027 Polyglot Native Architecture, C++ Lifter & Preload

### Added
- **Custom Startup Preload Screen (`ByteLabPreloadScreen`)**:
  - Warms up Rust, C++20 NEON, and Zig JNI engines, Threat DB index, Reference Corpus fingerprints, syntax palettes, and C++/ELF lifters upfront with live step progress and elapsed timing.
- **ELF C++ Pseudocode & RTTI Lifter (`ElfCppLifter`)**:
  - Resolves AArch64 `ADRP + ADD / LDR` string & GOT xrefs against `.rodata`, recovers Itanium RTTI classes and vtable slot tables (`_ZTV*` / `_ZTI*` / `_ZTS*`), and lifts ARM64 / x86-64 ELF functions into structured C++ pseudocode in `NativeCppBackend` and SQLite FTS4 search.
- **C++20 + ARM64 NEON Module (`native-cpp/` -> `libbytelab_fast.so`)**:
  - NEON-accelerated single-byte XOR key sweep across 255 keys, block-parallel Shannon entropy heatmaps, and deterministic 16M scan benchmark JNI bridge (`FastCppBridge`).
- **Zig 0.14.0 Zero-Allocation Kernel (`native-zig/` -> `libbytelab_zig.so`)**:
  - Ultra-compact native magic-byte triage, AArch64 opcode classifier, and deterministic benchmark JNI bridge (`ZigBridge`).
- **Polyglot Benchmark Card (`PolyglotBenchmarkCard`)**:
  - Side-by-side 16M scan benchmark comparing **Rust Core**, **C++20 NEON**, **Zig Kernel**, and **Kotlin JVM** with checksum verification (`2039994562`, `248` hits).
- **Python Companion CLI `--version`**:
  - Added `--version` reporting (`ByteLab Python Toolkit v0.0.4`) and companion unit tests.

### Changed
- **Retired Blood Native Rewrite**: Removed `native-blood/` and dedicated Blood workflows in favor of specialized Rust, C++20, Zig, Python, and Kotlin modules.
- **ZIP Export Throughput**: `StreamingProjectExporter` and `ByteLabViewModel` now reuse existing extraction caches, parallelize non-raw formatting across CPU cores, stream through 256 KB buffers, skip recompression on compressed media formats, and prefer Rust `nativeExportZipRawCopy` when `NativeBridge` is available.
- **Version Sync**: Standardized version to `0.0.4` (`versionCode = 4`) across Android, Windows Desktop GUI/CLI, Inno Setup installer, PDF/HTML/JSON reports, Rust crate, and Python CLI.

## [0.0.1] - First Official Release

### Added
- **Contextual Malware Scanner & Threat Analysis Engine**:
  - Automatic post-import / post-decompile security scanning with configurable sensitivity (`Conservative`, `Balanced`, `Strict`) and toggleable auto-scan.
  - Intra-file contextual data-flow tracing (`source -> transformations -> sink`) and multi-indicator correlation to distinguish benign telemetry/logging (e.g., ordinary Discord crash webhook reporting) from credential/cookie/token stealers posting stolen secrets to webhooks or external endpoints.
  - Structured threat findings including category, disposition (`Confirmed Malicious`, `Suspicious`, `Inconclusive`, `Benign Context`), severity (`Informational` through `Critical`), numeric confidence score, file & line location, code excerpt, reasoning, supporting indicators, plausible benign explanations, and recommended actions.
  - Dedicated `MalwareAnalysisScreen` with active Report, persistent Room Scan History, and Threat DB explorer tabs.
- **Expandable Modular Threat Database (`app/src/main/assets/threat_database/`)**:
  - Split across 11 topical indicator modules (`rats.txt`, `trojans.txt`, `keyloggers.txt`, `credential_stealers.txt`, `spyware.txt`, `data_exfiltration.txt`, `persistence.txt`, `network_indicators.txt`, `suspicious_apis.txt`, `obfuscation.txt`, `malware_behaviors.txt`) plus `manifest.txt`.
  - Streaming indexed reader with bounded LRU detail cache and manual release/re-index support in Settings.
- **Isolated Security Sandbox**:
  - Out-of-process `IsolatedInspectorService` (`android:isolatedProcess="true"`) communicating over AIDL (`ISandboxInspector`) using read-only `ParcelFileDescriptor` handles.
  - Path traversal (`../`) validation, compression-ratio zip-bomb protection, per-entry and archive entry limits, malformed ELF/DEX/PE/ZIP header checks, and live sandbox audit trail.
  - Explicit opt-in consent gate for disposable behavioral dry-trace probes and transparent documentation of Android OS sandbox limitations in `SandboxSecurityScreen`.
- **Branding, Themes & UI Redesign**:
  - Updated launcher adaptive icon, splash screen, in-app logo mark, and repository visual assets (`docs/bytelab-logo.png`, `docs/bytelab-banner.png`).
  - Replaced blue default accents with **Crimson Red** (`#D91418` / `#EF3B3F`) plus 5 additional selectable accent palettes across Light, Obsidian Dark, and Follow System themes.
  - Added **Classic Interface** vs **New Interface (Experimental)** selector in Settings (`Classic` default in `0.0.1`; `New Interface (Experimental)` automatically becomes default in `0.0.2+`).
  - Reorganized Settings into 6 structured sections: **Appearance**, **Analysis**, **Security**, **Storage**, **Updates**, and **About ByteLab**.
- **GitHub Release Auto-Updater**:
  - Non-blocking version checks against `LoafyHehe/ByteLab-Decompiler` Releases API with SemVer comparison, changelog dialog, dismissible home update banner, cancellable download progress, SHA-256 verification, and package/signing-certificate matching before SAF APK export or Release page handoff.
