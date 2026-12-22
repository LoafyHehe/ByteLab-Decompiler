# ByteLab Anti-RE & Self-Protection Toolkit (MIT License)

This folder preserves ByteLab's original self-decompilation sentinel guard and client-side anti-reverse-engineering modules as a standalone, reusable toolkit. Because ByteLab itself is now open source, these checks are no longer enforced inside the app—anyone is welcome to drop them into their own Android, Kotlin, or Rust projects under the [MIT License](LICENSE).

Created by **LoafyHehe** as part of [ByteLab](../../README.md). Just keep the copyright and license notice from `LICENSE` when reusing or modifying these files—no DMCA surprises.

## What's Inside

| Path | Purpose |
|---|---|
| `kotlin/SentinelGuard.kt` | Streaming APK/DEX/asset marker scanner to refuse self-decompilation (supports optional Rust JNI acceleration with Kotlin fallback). |
| `kotlin/DebugDetector.kt` | Detects `FLAG_DEBUGGABLE`, attached debuggers, `/proc/self/status` `TracerPid`, and instrumentation libraries in `/proc/self/maps` (Frida, Xposed, Substrate). |
| `kotlin/SignatureVerifier.kt` | Reads signing certificates via `signingInfo` (API 28+) / legacy fallback and validates against rotation-friendly SHA-256 certificate pins. |
| `kotlin/IntegrityChecker.kt` | Verifies packaged asset SHA-256 hashes from a build-time JSON manifest and checks native `.so` ABI coverage. |
| `kotlin/TamperDetector.kt` | Aggregates package identity, signature, manifest, native library, and debugger signals into a structured severity report. |
| `kotlin/RuntimeProtection.kt` | Throttles runtime checks with a configurable cooldown interval so apps avoid background polling overhead. |
| `kotlin/SecurityManager.kt` | Coordinates all modules above into a `StateFlow<SecurityReport>` (`NORMAL` / `WARNING` / `CRITICAL`). |
| `rust/sentinel.rs` | Bounded-memory Rust streaming marker scanner for raw files and multidex ZIP/APK archives. |
| `assets/bytelab_sentinel.marker.example` | Example sentinel marker file to customize with your own unique string and place in `app/src/main/assets/`. |
| `gradle/integrity-manifest-task.gradle.kts` | Sample Gradle tasks to generate a build-time asset SHA-256 manifest and verify release certificate pins. |

## Quick Usage

1. Copy the Kotlin files you want into your app's source tree and update the `package` declaration and `expectedPackageName` in `TamperDetector.kt`.
2. Replace `SENTINEL_MARKER` in `SentinelGuard.kt` (and your marker asset) with your own unique random identifier.
3. If you don't use ByteLab's Rust JNI bridge, remove the `NativeBridge` calls inside `SentinelGuard.kt` and `IntegrityChecker.kt` (the pure Kotlin fallbacks work standalone).
4. Optionally wire `gradle/integrity-manifest-task.gradle.kts` into your `app/build.gradle.kts`.

> **Honest note:** Client-side anti-RE and integrity checks are defense-in-depth only. A determined attacker with full control of a device can patch or bypass checks embedded in the same APK.
