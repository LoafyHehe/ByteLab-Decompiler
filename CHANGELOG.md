# Changelog

All notable changes to **ByteLab** are documented in this file.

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
