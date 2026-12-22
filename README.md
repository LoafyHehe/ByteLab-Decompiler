# ByteLab

<p align="center">
  <img src="app/src/main/res/drawable/bytelab_hero_banner_1797880903963.jpg" alt="ByteLab" width="720">
</p>

<p align="center">
  <strong>Explore binaries. Reconstruct source. Understand what's inside.</strong>
  <br>
  A fast, on-device source reconstruction and binary analysis workbench for Android.
</p>

<p align="center">
  <a href="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml"><img src="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml/badge.svg?branch=main" alt="Build ByteLab"></a>
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/UI-Jetpack%20Compose-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Core-Kotlin-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Native-Rust-000000?logo=rust&logoColor=white" alt="Rust">
</p>

ByteLab takes compiled apps, archives and binaries and turns them into something you can actually explore. It builds browsable project trees, reconstructs code where the underlying format allows it, inspects binary metadata, and keeps track of where every result came from.

The project is designed to run locally on Android, with bounded archive reads, adaptive memory budgets and an optional Rust native core.

## ✦ What it does

- **Inspect app packages** — open Android packages, split APK bundles, DEX files, JVM archives, Windows binaries and iOS packages.
- **Reconstruct code** — use format-specific backends for Dalvik, JVM and managed .NET bytecode, plus experimental native-binary pseudocode lifting.
- **Browse the result** — explore reconstructed folders, resources, assets, libraries and metadata in one workspace.
- **Find symbols quickly** — search indexed classes, packages, methods, resources, native symbols and other project entries with SQLite FTS4.
- **Keep memory under control** — stream archive entries, cap expensive reads, use bounded caches and react to Android memory-pressure callbacks.
- **See what is actually known** — distinguish original files, decompiled representations, recovered metadata and generated approximations.

## 🔎 Supported formats

Support depends on the format and on what information survived compilation. The table below describes what ByteLab currently does, not a promise that every binary can be turned back into its original source.

| Format / ecosystem | Inputs | Current handling |
|---|---|---|
| Android | `.apk`, `.aab`, `.xapk`, `.apks`, `.apkm`, `.dex` | Package and split-DEX indexing, manifest/resource inspection, Java and Smali views |
| Android libraries | `.aar` | Archive inspection and nested `classes.jar` discovery |
| Java / JVM | `.class`, `.jar`, `.war`, `.ear` | JVM class analysis and Java reconstruction through CFR |
| Kotlin | DEX classes with Kotlin metadata; packaged `.kt` files | Kotlin metadata recovery, signatures, properties and coroutine hints; packaged source is preserved verbatim |
| .NET | Managed `.dll`, `.exe`, assemblies | PE/CLI metadata and CIL-based type/method reconstruction |
| F# | .NET assemblies, `.fs`, `.fsi`, `.fsx` | F#-oriented managed-code rendering; packaged source is preserved |
| Visual Basic | .NET assemblies, `.vb` | Visual Basic-oriented managed-code rendering; packaged source is preserved |
| Python | `.py`, `.pyc`, `.pyo` | Source recovery and CPython bytecode inspection/reconstruction |
| Lua | `.lua`, `.luac`, `.lub` | Source recovery and Lua chunk/prototype reconstruction |
| Flash | `.swf` | SWF inspection, ActionScript extraction/reconstruction and embedded asset discovery |
| Electron | `.asar` | ASAR archive tree browsing and bounded file extraction |
| C / C++ on Windows | Native PE `.dll`, `.exe`; `.c`, `.cpp`, `.h`, `.hpp` | PE analysis, symbols, imports/exports, RTTI, PDB-assisted recovery and experimental CFG-based pseudocode |
| Go on Windows | PE `.dll`, `.exe`; `.go` | Build-info and pclntab analysis, symbol recovery and experimental pseudocode |
| Rust on Windows | PE `.dll`, `.exe`; `.rs` | Crate/source-path hints, symbol demangling, PDB-assisted metadata and experimental pseudocode |
| Android native | ELF `.so` | ELF headers, ABI, dependencies, sections, exported/imported symbols and JNI entrypoints |
| Flutter | APK assets, `libapp.so`, `libflutter.so` | Dart AOT and engine artifact inspection, symbols and asset manifests |
| Unity | Mono assemblies, IL2CPP metadata and native libraries | Managed assembly inspection or IL2CPP metadata/runtime analysis |
| React Native | JS/TS files, Metro bundles, Hermes HBC | Packaged source/bundle inspection and Hermes header/string analysis |
| Godot | `.pck`, `.gd`, `.tscn`, `.tres`, `project.godot` | PCK index inspection and recovery of packaged text resources |
| iOS | `.ipa`, Mach-O, `.plist`, `.mobileprovision` | Bundle metadata, property lists, Mach-O load commands, Objective-C class and Swift symbol hints |

## 🧭 How a workspace is built

1. **Open a file** with Android's system document picker, browse supported local storage, or inspect an installed app.
2. **Read the container safely.** Archive entries are enumerated lazily and extracted through bounded streams. Unsafe paths and suspicious expansion ratios are rejected.
3. **Identify the contents.** ByteLab detects languages, frameworks, binary formats, DEX shards, resources and native libraries.
4. **Build a project tree.** Files and recovered metadata are organized into a workspace that can be browsed independently of the original archive layout.
5. **Reconstruct on demand.** The matching backend runs when a file is opened, rather than eagerly decompiling every class.
6. **Keep the result searchable.** Project nodes and symbols are stored in Room/SQLite, with FTS4 powering symbol search.
7. **Export the workspace.** Reconstructed project contents can be exported as a ZIP.

### Result provenance

ByteLab labels output so a reconstructed file is not mistaken for an original one.

| Label | Meaning |
|---|---|
| **Original source** | Text recovered directly from the input package or archive |
| **Decompiled** | Source-like output reconstructed from bytecode |
| **Metadata / inferred** | Information recovered from binary structures, symbols or compiler metadata |
| **Generated approximation** | Synthesized output or heuristic pseudocode; not the original source |

## ⚙️ Under the hood

- **Android app:** Kotlin, Jetpack Compose, Material 3 and coroutines.
- **DEX tooling:** dexlib2/baksmali, Kotlin metadata inspection and ByteLab's direct Dalvik reconstruction paths.
- **JVM:** CFR for standalone JVM class files and classes found in supported Java archives.
- **Managed .NET:** PE/CLI metadata parsing, TypeDef/MethodDef tables and CIL method-body reconstruction.
- **Native analysis:** Kotlin PE/ELF parsers, PDB/MSF reader, symbol demangling and an x86/x64 disassembler/control-flow lifter.
- **Native helper:** optional Rust `cdylib` exposed through JNI for archive metadata, DEX/AXML/ARSC header checks, SHA-256, diagnostics and sentinel scanning.
- **Index:** Room database with project, node, DEX class and symbol tables, plus an FTS4 virtual table.
- **Reference corpus:** versioned sample projects and framework fingerprints used to validate detection and reconstructed project structure.

## 🧠 Memory-conscious by design

Large archives and multidex applications can get expensive quickly. ByteLab tries to avoid loading everything into memory at once.

- Streaming file import with an 8 KB buffer and a SHA-256 pass.
- Bounded archive-entry reads and extraction, with ZIP-bomb and path-traversal checks.
- Lazy, on-demand reconstruction instead of eagerly decompiling every class.
- Single-threaded, bounded decompiler paths and capped previews.
- LRU caches with optional disk spill and quota enforcement.
- Memory tiers that reduce concurrency and cache budgets under pressure.
- Android `onTrimMemory` and `onLowMemory` handling.

The constrained tier is configured around a roughly 2 GB memory envelope. That is an engineering target, not a guarantee that every input will fit or run equally well on every device.

## 🛡️ Local-first inspection and safety

The core analysis flow is designed to work on-device. The system document picker and PackageManager are the normal access paths; Shizuku is optional.

- Shizuku access is read-only and falls back to the regular document-picker workflow.
- Archive paths are normalized and checked before entries are used.
- Reads and extraction have explicit size limits.
- The optional Rust library can fall back to Kotlin implementations when it is unavailable.
- Integrity checks report signing-certificate, packaged-asset and runtime indicators.

These checks are defense-in-depth, not an unbypassable security boundary. The packaged integrity manifest is stored inside the same APK, so it can detect accidental or partial changes but cannot independently prove that an APK has not been fully repackaged.

## ⚠️ Important limitations

Compiled programs do not contain all of the information needed to recreate their original source. ByteLab makes a best effort with the information that remains.

- **Native C/C++:** a stripped PE or ELF file does not contain the original C/C++ source. ByteLab can recover symbols, imports, exports, strings, RTTI and debug information, then produce experimental pseudocode. Companion PDB files can improve names and type recovery. The output is not a faithful source decompilation.
- **Go and Rust PE files:** symbol, build and debug metadata can reveal useful structure, but generated code is heuristic pseudocode, not a guaranteed source-level reconstruction.
- **Flutter AOT:** compiled Dart machine code is inspected for metadata, symbols and assets; original Dart source is not recovered from the AOT snapshot.
- **React Native / Hermes:** Metro bundles and readable packaged JS/TS are inspected; Hermes HBC support currently focuses on header metadata and readable strings, not full source decompilation.
- **Unity IL2CPP:** native metadata and runtime artifacts can be inspected, but original C# method bodies are not recreated from IL2CPP machine code. Managed Mono assemblies retain more recoverable information.
- **Godot:** packaged text scripts and project resources can be recovered; compiled GDScript bytecode is not restored to its exact original source.
- **F# and Visual Basic:** generated language views are reconstructed from managed metadata and CIL. They are not guaranteed to match the original formatting, comments or syntax choices.
- **Optimized or obfuscated builds:** names, comments, local variables and source structure may have been removed before ByteLab ever sees the file.

## 🧪 Reference corpus and tests

The repository includes a versioned reference corpus with eight sample project families:

- Kotlin Android
- Java Android
- Jetpack Compose
- Flutter
- React Native
- Unity
- Godot
- Native C++

The test suite covers archive safety, DEX and JVM parsing, language backends, PE/ELF analysis, iOS package inspection, file browsing, provenance, symbol indexing, security checks and native JNI behavior.

The GitHub Actions workflow builds and tests the Rust core, checks its JNI exports and Android ABI outputs, runs the Android/Robolectric suite with the host JNI library, builds the APK, and verifies packaged integrity data. Some reference fixtures are source-only: Unity compilation requires a licensed Unity toolchain, and optional framework toolchains are not assumed to be installed on the runner.

## 🚀 Build

### Requirements

- Android Studio or the Android command-line build tools
- JDK 21
- Android SDK with the platform required by the project (compile SDK 37)
- Rust stable and Android NDK r26d only if you want to build the optional native library yourself

### Build the Android app

```bash
git clone https://github.com/LoafyHehe/ByteLab-Decompiler.git
cd ByteLab-Decompiler

chmod +x gradlew
./gradlew :app:assembleDebug
```

The Rust library is optional at runtime. If it is not packaged, ByteLab uses its Kotlin fallback paths for the operations that provide them.

### Build the Rust native core

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk --locked

cd native-rust
cargo test --locked
cargo ndk --platform 24 \
  -t arm64-v8a \
  -t armeabi-v7a \
  -t x86_64 \
  -o ../app/src/main/jniLibs \
  build --release --locked
```

### Run the Android tests

```bash
./gradlew :app:testDebugUnitTest
```

The main CI workflow is [Build ByteLab APK & Reference Corpus](.github/workflows/build-apk.yml). The separate [Cargo.lock workflow](.github/workflows/generate-cargo-lock.yml) can regenerate and commit the Rust lockfile when dependencies change.

## 📁 Repository layout

```text
.
├── app/
│   └── src/main/
│       ├── java/com/example/
│       │   ├── core/          # Analysis engine, parsers, backends and integrations
│       │   ├── data/          # Room database and repository
│       │   └── ui/            # Compose screens, components and theme
│       ├── assets/            # Reference corpus, sentinel and integrity manifest
│       └── jniLibs/           # Generated native libraries in CI builds
├── native-rust/               # Optional Rust JNI core
├── reference-corpus/          # Sample projects and corpus metadata
├── .github/workflows/         # Android build and Rust lockfile workflows
└── public/assets/              # Project screenshots and visual assets
```

## 📌 Project status

ByteLab is actively being developed. Backend coverage and reconstruction quality vary by format, and some native-language paths are still experimental. If you find a parser issue or a format that needs better handling, an issue with a small, legally shareable sample file and the expected result is especially useful.

## License

There is currently no `LICENSE` file in this repository. Until a license is added, all rights remain with the copyright holder; do not assume that public availability grants permission to redistribute or reuse the code.
