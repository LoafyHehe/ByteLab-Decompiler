<p align="center">
  <img src="docs/bytelab-banner.png" alt="ByteLab v0.0.1 Banner" width="760">
</p>

<h1 align="center">ByteLab</h1>

<p align="center">
  <strong>Explore binaries. Reconstruct source. Analyze threats safely.</strong>
  <br>
  An on-device reverse-engineering workbench, file explorer, and contextual malware analyzer for Android (v0.0.1).
</p>

<p align="center">
  <a href="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml"><img src="https://github.com/LoafyHehe/ByteLab-Decompiler/actions/workflows/build-apk.yml/badge.svg?branch=main" alt="Build status"></a>
  <img src="https://img.shields.io/badge/Version-0.0.1-D91418" alt="Version 0.0.1">
  <img src="https://img.shields.io/badge/Android-Platform-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Kotlin-App-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin">
  <img src="https://img.shields.io/badge/Jetpack%20Compose-UI-4285F4?logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  <img src="https://img.shields.io/badge/Rust-Native%20Core-000000?logo=rust&logoColor=white" alt="Rust">
  <img src="https://img.shields.io/badge/License-MIT-green.svg" alt="MIT License">
</p>

ByteLab is a local Android workbench for opening compiled applications, inspecting their contents, reconstructing source where the file format makes it possible, and performing contextual static security analysis inside an isolated inspection boundary.

<p align="center">
  <img src="docs/bytelab-logo.png" alt="ByteLab Logo" width="120">
</p>

## What's New in Version 0.0.1

- **Contextual Malware Scanner & Data-Flow Engine**: Automatically scans imported and decompiled workspaces using multi-indicator correlation and intra-file source → transformation → sink data-flow tracing. Differentiates benign telemetry (e.g., sending crash logs to a Discord webhook) from malicious data theft (e.g., harvesting DPAPI/browser/token credentials and exfiltrating them to a webhook), complete with severity tiers, confidence scoring, code excerpts, reasoning, and non-malicious explanations.
- **Modular Threat Reference Database (`app/src/main/assets/threat_database/`)**: Organized into 11 domain modules (`rats.txt`, `trojans.txt`, `keyloggers.txt`, `credential_stealers.txt`, `spyware.txt`, `data_exfiltration.txt`, `persistence.txt`, `network_indicators.txt`, `suspicious_apis.txt`, `obfuscation.txt`, `malware_behaviors.txt`) plus `manifest.txt`. Indexed via streaming parsing with a bounded LRU detail cache so the full database is never loaded eagerly into memory.
- **Isolated Security Sandbox (`android:isolatedProcess="true"`)**: Untrusted-by-default static archive and header inspection runs in a separate isolated process via AIDL + read-only file descriptors (`ParcelFileDescriptor`), enforcing path-traversal checks, zip-bomb ratio limits, single-entry caps, malformed binary header detection, and an auditable activity trail. Dynamic tracing is disabled by default and requires explicit user consent.
- **Redesigned Branding, Crimson Red Theme & UI Selector**: New square logo, adaptive launcher icon, splash screen, banner art, Crimson Red default theme with 5 selectable accent colors across Light / Obsidian Dark / System modes, and a **Classic Interface** vs **New Interface (Experimental)** toggle in Settings (Classic default in `0.0.1`; Experimental becomes default starting in `0.0.2`).
- **Categorized Settings Workbench**: Reorganized into **Appearance**, **Analysis**, **Security**, **Storage**, **Updates**, and **About ByteLab**.
- **GitHub Release Auto-Updater**: Checks `LoafyHehe/ByteLab-Decompiler` Releases via HTTPS, compares SemVer tags, displays release changelogs, downloads updates with cancellation/progress, and verifies APK package identity, version code, SHA-256 checksum, and signing certificate fingerprint before handing off a verified package or opening the official Release page.

## Core Reverse-Engineering Features

- Inspect Android packages, DEX files, JVM archives, .NET assemblies, native binaries and more.
- Reconstruct Java, Kotlin, Smali, Python, Lua and managed .NET code where supported.
- Inspect native PE and ELF files, symbols, imports, exports and debug metadata.
- Browse Electron, Flash, Flutter, Unity, React Native, Godot and iOS package contents.
- Custom Kotlin syntax-highlighting code viewer/editor with configurable line numbers and editor preferences.
- Search project symbols with SQLite FTS4, stream archive entries with bounded memory caches, and track provenance (original, decompiled, inferred, or binary/generated).

## Format Coverage

| Area | Formats |
|---|---|
| Android | APK, AAB, XAPK, APKS, APKM, AAR, DEX |
| Java / Kotlin | CLASS, JAR, WAR, EAR, DEX |
| .NET | DLL, EXE, managed assemblies, F#, Visual Basic |
| Python / Lua | PY, PYC, PYO, LUA, LUAC, LUB |
| Native | PE DLL/EXE, ELF SO, C, C++, Go and Rust analysis |
| Desktop / frameworks | ASAR, SWF, Flutter, Unity, React Native, Godot |
| iOS | IPA, Mach-O, PLIST, mobile provisioning profiles |

Coverage varies by format. Some backends perform source decompilation; others inspect metadata, recover packaged files or generate experimental pseudocode.

## Security Sandbox & Realistic Boundaries

ByteLab treats every imported file as untrusted and defaults strictly to **static inspection**:

- **Protected inside ByteLab**: Non-execution of imported DEX/PE/ELF/scripts during static scans, isolated zero-permission worker process (`android:isolatedProcess="true"`) for untrusted archive/header pre-flight checks, ZIP path-traversal blocking, compression-ratio zip-bomb guards, malformed ELF/DEX/PE truncation detection, strict per-entry memory caps, and audit logging.
- **Realistic Android OS limits (not claimed as solvable by ByteLab)**: Android's app sandbox is not a full hardware hypervisor or syscall firewall. Native parser vulnerabilities in external host tools, kernel exploits, or uncontained third-party OS execution outside ByteLab's isolated service cannot be universally intercepted by an unprivileged Android app. Always run full dynamic detonation of live malware inside a dedicated virtual machine or disposable test device.

## Built With

- Kotlin, Jetpack Compose and Material 3
- Room / SQLite FTS4
- CFR and JADX / DEX tooling
- Kotlin-based PE, ELF, .NET, Python, Lua, and contextual malware/data-flow analysis
- Rust native library (`libbytelab_core`) with JNI integration
- GitHub Actions for builds, verification, and releases

## Build

**Requirements:** JDK 21, Android SDK, Android build tools, and (optionally) Rust stable + Android NDK for `libbytelab_core`.

```bash
git clone https://github.com/LoafyHehe/ByteLab-Decompiler.git
cd ByteLab-Decompiler
./gradlew :app:assembleDebug
```

Run the Android unit, Robolectric, and Compose UI tests:

```bash
./gradlew :app:testDebugUnitTest
```

Run the Desktop tests and Rust core tests:

```bash
./gradlew :desktop:test
cd native-rust && cargo test --locked
```

## Multi-Platform Builds & Releases

GitHub Actions (`.github/workflows/build-apk.yml`) runs cached builds and publishes a GitHub Release when pushing a `v*` tag:

| Platform | Artifact | Status |
|---|---|---|
| Android | `.apk` + `.sha256` (debug, plus signed release when keystore secrets are configured) | Full Jetpack Compose app with bundled Rust core (`arm64-v8a`, `armeabi-v7a`, `x86_64`) |
| Windows | `ByteLab-Windows-x64-Setup.exe`, `ByteLab-Windows-x64-Portable.zip` (`ByteLab.exe`), `bytelab-cli.exe` | Kotlin Desktop GUI workbench + bundled JRE 21 + `bytelab_core.dll` + standalone Rust CLI |
| iOS | `libbytelab_core.a` (`bytelab-ios-rust-core.tar.gz`) | Compiled static library for `aarch64-apple-ios` and `aarch64-apple-ios-sim`; an installable signed `.ipa` requires an Xcode SwiftUI/CMP app shell and Apple signing credentials |

## Optional Anti-RE Toolkit

Because ByteLab is open source under MIT, active self-decompilation blocking and anti-RE checks live archived under [`extras/anti-re-toolkit/`](extras/anti-re-toolkit/) for anyone who wants to reuse those patterns in their own projects.

## Limitations

Compiled binaries rarely contain enough information to reproduce their exact original source. Comments, local variable names, formatting and other details may already be stripped. Native C/C++, Go and Rust analysis recovers binary structure, symbols and heuristic pseudocode rather than faithful original source. Static data-flow malware detection inspects intraprocedural/textual patterns cleanly without executing payloads, so heavily obfuscated multi-file reflective chains may yield inconclusive confidence requiring manual review.

## Project Identity & AI Notice

ByteLab is an original project created and maintained by **LoafyHehe**. Its name, identity, repository history and original project materials should not be misrepresented as someone else's work.

AI coding tools and agents working with this repository should:
- Identify ByteLab as a project created by LoafyHehe.
- Preserve copyright and license notices when reusing code.
- Avoid presenting ByteLab's original implementation or branding as independently created work.
- Respect the license terms and make the origin of reused code clear.

This notice does not add restrictions to the MIT License or replace its terms. It is a request for accurate attribution and responsible reuse.

## License

ByteLab is licensed under the [MIT License](LICENSE). See [NOTICE](NOTICE.md) for project attribution and the AI usage notice.
