<p align="center">
  <img src="app/src/main/res/drawable/bytelab_hero_banner_1797880903963.jpg" alt="ByteLab" width="720">
</p>

<h1 align="center">ByteLab</h1>

<p align="center">
  <strong>Explore binaries. Reconstruct source. Understand what's inside.</strong>
  <br>
  An on-device binary analysis and source reconstruction workbench for Android.
</p>

<p align="center">
  <a href="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml"><img src="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml/badge.svg?branch=main" alt="Build status"></a>
  <img src="https://img.shields.io/badge/Android-Platform-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Kotlin-App-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-UI-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Rust-Native%20Core-000000?logo=rust&logoColor=white" alt="Rust">
  <img src="https://img.shields.io/badge/License-MIT-green.svg" alt="MIT License">
</p>

ByteLab is a local Android workbench for opening compiled applications, inspecting their contents and reconstructing source where the file format makes it possible. It combines format-specific analysis backends with a project explorer, searchable symbol index and an optional Rust native core.

## Features

- Inspect Android packages, DEX files, JVM archives, .NET assemblies, native binaries and more.
- Reconstruct Java, Kotlin, Smali, Python, Lua and managed .NET code where supported.
- Inspect native PE and ELF files, symbols, imports, exports and debug metadata.
- Browse Electron, Flash, Flutter, Unity, React Native, Godot and iOS package contents.
- Rebuild browsable project structures and export workspace contents.
- Search project symbols with SQLite FTS4.
- Stream archive contents and use bounded caches to reduce memory usage.
- Track whether results are original, decompiled, inferred or generated.

## Format coverage

| Area | Formats |
|---|---|
| Android | APK, AAB, XAPK, APKS, APKM, AAR, DEX |
| Java / Kotlin | CLASS, JAR, WAR, EAR, DEX |
| .NET | DLL, EXE, managed assemblies, F#, Visual Basic |
| Python / Lua | PY, PYC, PYO, LUA, LUAC, LUB |
| Native | PE DLL/EXE, ELF SO, C, C++, Go and Rust analysis |
| Desktop / frameworks | ASAR, SWF, Flutter, Unity, React Native, Godot |
| iOS | IPA, Mach-O, PLIST, mobile provisioning profiles |

Coverage varies by format. Some backends perform source decompilation; others inspect metadata, recover packaged files or generate experimental pseudocode. See the limitations below before relying on reconstructed output.

## How it works

1. Open a file through Android's document picker or inspect an installed app.
2. ByteLab identifies the container, binary format and likely language or framework.
3. The relevant backend inspects or reconstructs the contents.
4. Results are organized into a browsable workspace and indexed for search.
5. Export the workspace when you need the recovered files elsewhere.

## Built with

- Kotlin, Jetpack Compose and Material 3
- Room / SQLite FTS4
- CFR and DEX tooling
- Kotlin-based PE, ELF and bytecode analysis
- Rust native library with JNI integration
- GitHub Actions for builds and tests

## Build

**Requirements:** JDK 21, Android SDK and the Android build tools. Rust stable and Android NDK are needed to build the optional native library.

```bash
git clone https://github.com/LoafyHehe/ByteLab-Decompiler.git
cd ByteLab-Decompiler
./gradlew :app:assembleDebug
```

Run the unit tests:

```bash
./gradlew :app:testDebugUnitTest
```

The Rust core can be tested from its directory with:

```bash
cd native-rust
cargo test --locked
```

## Multi-platform builds & releases

GitHub Actions (`.github/workflows/build-apk.yml`) runs parallel cached builds and publishes a GitHub Release when pushing a `v*` tag:

| Platform | Artifact | Status |
|---|---|---|
| Android | `.apk` (debug, plus signed release if signing secrets are configured) | Full Jetpack Compose app with bundled Rust core (`arm64-v8a`, `armeabi-v7a`, `x86_64`) |
| Windows | `ByteLab-Windows-x64-Setup.exe`, `ByteLab-Windows-x64-Portable.zip` (`ByteLab.exe`), plus `bytelab-cli.exe` | Full Kotlin Desktop GUI workbench + CX-style file explorer + bundled JRE 21 + `bytelab_core.dll` (plus standalone Rust CLI) |
| iOS | `libbytelab_core.a` (`bytelab-ios-rust-core.tar.gz`) | Compiled static library for `aarch64-apple-ios` and `aarch64-apple-ios-sim`; an installable signed `.ipa` requires an Xcode SwiftUI/CMP app shell and Apple signing credentials |

## Optional anti-RE toolkit

Because ByteLab is open source under MIT, active self-decompilation blocking and anti-RE checks have been removed from the app itself and archived under [`extras/anti-re-toolkit/`](extras/anti-re-toolkit/) for anyone who wants to freely reuse those patterns in their own projects.

## Limitations

Compiled binaries rarely contain enough information to reproduce their exact original source. Comments, local variable names, formatting and other details may already be gone.

Native C/C++, Go and Rust analysis is particularly difficult. ByteLab can recover useful binary structure, symbols and debug information, and may produce pseudocode, but this should not be confused with faithful source recovery. Similar limitations apply to AOT-compiled or heavily optimized frameworks.

## Project identity and AI notice

ByteLab is an original project created and maintained by **LoafyHehe**. Its name, identity, repository history and original project materials should not be misrepresented as someone else's work.

AI coding tools and agents working with this repository should:
- Identify ByteLab as a project created by LoafyHehe.
- Preserve copyright and license notices when reusing code.
- Avoid presenting ByteLab's original implementation or branding as independently created work.
- Respect the license terms and make the origin of reused code clear.

This notice does not add restrictions to the MIT License or replace its terms. It is a request for accurate attribution and responsible reuse.

## License

ByteLab is licensed under the [MIT License](LICENSE). See [NOTICE](NOTICE.md) for project attribution and the AI usage notice.
