<p align="center">
  <img src="docs/bytelab-banner.png" alt="ByteLab v0.0.4 Banner" width="760">
</p>

<h1 align="center">ByteLab</h1>

<p align="center">
  <strong>Explore binaries. Reconstruct source. Analyze threats safely.</strong>
  <br>
  An on-device polyglot reverse-engineering workbench, file explorer, and contextual malware analyzer for Android &amp; Desktop (v0.0.4).
</p>

<p align="center">
  <a href="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml"><img src="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml/badge.svg?branch=main" alt="Build status"></a>
  <img src="https://img.shields.io/badge/Version-0.0.4-D91418" alt="Version 0.0.4">
  <img src="https://img.shields.io/badge/Kotlin-App%20%26%20UI-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Rust-RE%20Core-000000?logo=rust&logoColor=white" alt="Rust">
  <img src="https://img.shields.io/badge/C%2B%2B20-NEON%20SIMD-00599C?logo=cplusplus&logoColor=white" alt="C++20">
  <img src="https://img.shields.io/badge/Zig-0.14%20Kernel-F7A41D?logo=zig&logoColor=white" alt="Zig">
  <img src="https://img.shields.io/badge/Python-Toolkit-3776AB?logo=python&logoColor=white" alt="Python">
  <img src="https://img.shields.io/badge/License-GPL--3.0-blue.svg" alt="GNU GPL v3 License">
</p>

ByteLab (`v0.0.4`, 2027) is a local Android and Desktop workbench for opening compiled applications, inspecting their contents, reconstructing source where the file format makes it possible, and performing contextual static security analysis inside an isolated inspection boundary.

<p align="center">
  <img src="docs/bytelab-logo.png" alt="ByteLab Logo" width="120">
</p>

## Polyglot Architecture (v0.0.4)

Each runtime layer handles the workload where it is fastest and cleanest:

| Language | Component | Role |
|---|---|---|
| **Kotlin + Jetpack Compose** | `app/`, `desktop/` | Material 3 Android & Desktop UI, custom startup engine preloader, Storage Access Framework, Room FTS4, isolated sandbox IPC |
| **Rust** | `native-rust/` (`libbytelab_core.so`, `bytelab_core.dll`, `bytelab-cli`) | Primary reverse-engineering engine: DEX/APK/ELF/PE/.NET/Mach-O/WASM/IL2CPP/Luau/Godot inspection, raw-copy ZIP export, SHA-256, YARA-lite |
| **C++20 + ARM64 NEON** | `native-cpp/` (`libbytelab_fast.so`) | Block-parallel Shannon entropy heatmap, NEON-accelerated 255-key single-byte XOR secret sweep, high-throughput scan benchmark |
| **Zig 0.14.0** | `native-zig/` (`libbytelab_zig.so`) | Ultra-compact zero-allocation magic-byte triage, AArch64 opcode classifier, and deterministic benchmark kernel |
| **Python 3** | `python-tools/bytelab_toolkit.py` | Zero-dependency CLI toolkit for batch Godot APK reporting, archive CRC32 diffing, media signature audits, and `.pyc` inspection |

## What's New in Version 0.0.4 (2027)

- **GNU General Public License v3 (`GPL-3.0`)**: Relicense ByteLab under copyleft GPLv3 (`Copyright (C) 2027 LoafyHehe`) so derivative redistributions must keep full source open.
- **Deeper C++ Decompilation (Windows PE & Android/Linux ELF)**:
  - Upgraded `CppSymbolDemangler` with Itanium vtables/RTTI (`_ZTV`, `_ZTI`, `_ZTS`), operator overloads, `std::` abbreviations, and nested templates alongside MSVC constructors/destructors/vftables.
  - Added `ElfCppLifter` for `.so` binaries: resolves AArch64 `ADRP + ADD / LDR` string & GOT xrefs against `.rodata`, reconstructs Itanium RTTI classes and vtable slot maps, and lifts ARM64 / x86-64 functions into structured C++ pseudocode integrated with `NativeCppBackend` and FTS4 search.
  - Upgraded `CppControlFlowLifter` (PE) with virtual dispatch (`vptr->slot_N`) calls, typed stack frame variables, and structured `if/else` control flow recovery.
- **Custom Startup Preload Screen (`ByteLabPreloadScreen`)**: Warms up native JNI libraries (`Rust`, `C++20 NEON`, `Zig`), Threat DB indexing, Reference Corpus fingerprints, syntax palettes, and decompiler lifters upfront with live step progress before entering the workbench.
- **Parallel Streaming ZIP Export & Faster Decompiling**:
  - Producer-consumer coroutine channel pipeline + `Async` parallel formatting before Rust `nativeExportZipRawCopy`, 512 KB native I/O copy buffers, `ZipEntry.STORED` fast-path for pre-compressed media, and cached opcode tables in `FastJavaDecompiler`.
- **Material 3 UI Redesign**: Refreshed workbench tool categories, crisp M3 breadcrumb bars, live storage/archive capacity indicators, and cleaner explorer hierarchy.
- **Polyglot Benchmark Card**: Side-by-side 16M-byte deterministic scan & signature benchmark across **Rust Core**, **C++20 NEON**, **Zig Kernel**, and **Kotlin JVM**.

## Core Reverse-Engineering Features

- Inspect Android packages, DEX files, JVM archives, .NET assemblies, native binaries and more.
- Reconstruct Java, Kotlin, Smali, Python, Lua/Roblox Luau, Godot GDScript, managed .NET, and heuristic C/C++ (PE & ELF) pseudocode where supported.
- Inspect native PE, ELF, and Mach-O files, demangled C++ symbols, RTTI vtables, `.rodata` cross-references, imports, exports, and AArch64/x86-64 disassembly.
- Browse Electron, Flash, Flutter, Unity, React Native, Godot, and iOS package contents.
- Custom syntax-highlighting code viewer/editor with configurable themes, line numbers, encrypted relay export, and collaborative patch sync.
- Search project symbols with SQLite FTS4, stream archive entries with bounded memory caches, and track provenance (original, decompiled, inferred, or binary/generated).

## Format Coverage

| Area | Formats |
|---|---|
| Android | APK, AAB, XAPK, APKS, APKM, AAR, DEX |
| Java / Kotlin | CLASS, JAR, WAR, EAR, DEX |
| .NET | DLL, EXE, managed assemblies, F#, Visual Basic |
| Python / Lua | PY, PYC, PYO, LUA, LUAC, LUB, Roblox Luau |
| Native | PE DLL/EXE, ELF SO (C++ RTTI + ARM64/x86-64 lifter), Mach-O, WASM, C, C++, Go and Rust analysis |
| Desktop / frameworks | ASAR, SWF, Flutter, Unity, React Native, Godot PCK/GDC/RSRC |
| iOS | IPA, Mach-O, PLIST, mobile provisioning profiles |

Coverage varies by format. Managed bytecode supports high-fidelity source reconstruction; native compiled binaries provide demangled symbols, RTTI vtables, resolved string/symbol xrefs, metadata, and structured C++ pseudocode rather than verbatim original source.

## Security Sandbox & Realistic Boundaries

ByteLab treats every imported file as untrusted and defaults strictly to **static inspection**:

- **Protected inside ByteLab**: Non-execution of imported DEX/PE/ELF/scripts during static scans, isolated zero-permission worker process (`android:isolatedProcess="true"`) for untrusted archive/header pre-flight checks, ZIP path-traversal blocking, compression-ratio zip-bomb guards, malformed ELF/DEX/PE truncation detection, strict per-entry memory caps, and audit logging.
- **Realistic Android OS limits (not claimed as solvable by ByteLab)**: Android's app sandbox is not a full hardware hypervisor or syscall firewall. Native parser vulnerabilities in external host tools, kernel exploits, or uncontained third-party OS execution outside ByteLab's isolated service cannot be universally intercepted by an unprivileged Android app. Always run full dynamic detonation of live malware inside a dedicated virtual machine or disposable test device.

## Build

**Requirements:** JDK 21, Android SDK/NDK r26d, Rust stable + `cargo-ndk`, Zig `0.14.0`, and a C++20 compiler.

```bash
git clone https://github.com/LoafyHehe/ByteLab-Decompiler.git
cd ByteLab-Decompiler
./gradlew :app:assembleDebug
```

Run tests across all components:

```bash
./gradlew :app:testDebugUnitTest
./gradlew :desktop:test
cd native-rust && cargo test
zig test native-zig/src/bytelab_zig.zig
python3 -m unittest python-tools/test_toolkit.py -v
```

## Multi-Platform Builds & Releases

GitHub Actions (`.github/workflows/build-apk.yml`) builds Android, Desktop, and companion artifacts:

| Platform | Artifact | Status |
|---|---|---|
| Android | `.apk` (debug, plus signed release when keystore secrets are configured) | Full Jetpack Compose app with bundled Rust + C++20 + Zig native libs (`arm64-v8a`, `armeabi-v7a`, `x86_64`) |
| Windows | `ByteLab-Windows-x64-Setup.exe`, `ByteLab-Windows-x64-Portable.zip` (`ByteLab.exe`), `bytelab-cli.exe` | Kotlin Desktop GUI workbench + bundled JRE 21 + `bytelab_core.dll` + standalone Rust CLI |

## Optional Anti-RE Toolkit

Because ByteLab is open source under GNU GPL v3, active self-decompilation blocking and anti-RE checks live archived under [`extras/anti-re-toolkit/`](extras/anti-re-toolkit/) for developers who want to study or reuse those patterns in compatible GPLv3 software.

## Limitations

Compiled binaries rarely contain enough information to reproduce their exact original source. Comments, local variable names, macro definitions, and exact formatting are stripped during compilation. Native C/C++, Go, and Rust analysis recovers binary structure, RTTI vtables, demangled signatures, `.rodata` xrefs, and structured pseudocode rather than verbatim original source. Static data-flow malware detection inspects intraprocedural/textual patterns without executing payloads, so heavily obfuscated multi-file reflective chains may yield inconclusive confidence requiring manual review.

## Project Identity & AI Notice

ByteLab is an original project created and maintained by **LoafyHehe** (`Copyright (C) 2027 LoafyHehe`). Its name, identity, repository history and original project materials should not be misrepresented as someone else's work.

AI coding tools and agents working with this repository should:
- Identify ByteLab as a project created by LoafyHehe (`2027`).
- Preserve copyright and GNU GPL v3 license notices when reusing code.
- Avoid presenting ByteLab's original implementation or branding as independently created work.
- Respect the copyleft license terms and make the origin of reused code clear.

## License

ByteLab is licensed under the **GNU General Public License v3.0** ([LICENSE](LICENSE)). Any modified or derivative distributions must remain open source under GPL-3.0. See [NOTICE](NOTICE.md) for project attribution and the AI usage notice.
