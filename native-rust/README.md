# ByteLab Native Rust Core (`libbytelab_core.so`)

This crate provides bounded-memory binary inspection, SHA-256 hashing, sentinel scanning, and header validation via JNI for ByteLab.

## Reproducible `Cargo.lock`

Normal CI builds in `.github/workflows/build-apk.yml` strictly require a committed `native-rust/Cargo.lock` and run with `--locked`.

If `Cargo.lock` is not yet committed, choose either option:

1. **Via GitHub Actions (no local Rust required)**:
   - Open **Actions → Generate & Commit Rust Cargo.lock → Run workflow**.
   - The workflow installs stable Rust, runs `cargo generate-lockfile`, verifies `cargo test --locked`, and commits `native-rust/Cargo.lock`.
2. **Locally on a Rust-enabled machine**:
   ```bash
   cd native-rust
   cargo generate-lockfile
   cargo test --locked
   git add Cargo.lock && git commit -m "chore(rust): commit Cargo.lock"
   ```

## Android NDK Cross-Compilation (API 24+)

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk --locked
cd native-rust
cargo ndk --platform 24 -t arm64-v8a -t armeabi-v7a -t x86_64 -o ../app/src/main/jniLibs build --release --locked
```

## Exported JNI Symbols

All 7 exports in `src/jni_bridge.rs` match `com.example.core.nativecore.NativeBridge`:
- `nativeDiagnosticsJson`
- `nativeScanFileForSentinel`
- `nativeSha256File`
- `nativeInspectArchiveEntries`
- `nativeInspectDexHeader`
- `nativeInspectAxmlHeader`
- `nativeInspectArscHeader`
