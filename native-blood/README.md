# ByteLab Experimental Blood Rewrite (`native-blood/`)

Full parity Blood (`https://github.com/anomalyco/blood`) core rewrite mirroring **every module in `native-rust/`** (all 16 requested numbered items plus existing ByteLab parsers, Luau static bytecode, BLENC1 encrypted export contract, and collaborative line-patch rebase engine). Android UI stays Jetpack Compose + Kotlin with a thin JNI shell.

**Toolchain note:** `blood` and `cargo`/`rustc` are pre-alpha / external toolchains. Use `.github/workflows/blood-prototype.yml` (manual) for Blood checks and `.github/workflows/build-apk.yml` for Rust cross-compilation.

## Complete Parity Matrix (Rust + Blood)

| Item / Feature | `native-rust/src/` | `native-blood/src/` |
| --- | --- | --- |
| 1, 2: Effect sandbox & bounded slice guards | `sandbox.rs` | `sandbox.blood` |
| 3: PE32/PE32+ & .NET `BSJB` metadata | `pe_dotnet.rs` | `pe_dotnet.blood` |
| 4: WebAssembly lifter & `i32` folder | `wasm_lifter.rs` | `wasm_lifter.blood` |
| 5: Mach-O 32/64/Fat & `bplist00` | `macho_ios.rs` | `macho_ios.blood` |
| 6: Lua 5.1-5.4 / Luau & Electron `.asar` | `lua_asar.rs` | `lua_asar.blood` |
| 7: Deterministic property-based fuzz tests | `tests_fuzz.rs` | `tests_fuzz.blood` |
| 9: Defensive YARA-lite hex wildcard rules | `rules_scanner.rs` | `rules_scanner.blood` |
| 11: XOR/ROT13/Base64/GZIP-B64 & heatmap | `deobf_entropy.rs` | `deobf_entropy.blood` |
| 13: IL2CPP `global-metadata.dat` restorer | `il2cpp.rs` | `il2cpp.blood` |
| 14: Godot `.pck` / `.gdc` / `.tscn` | `godot.rs` | `godot_decomp.blood` |
| 16: Ogg/Theora & Godot `GST2`/`RSRC` demux | `media_demux.rs` | `media_demux.blood` |
| 17: 36-export JNI / C-ABI bridge | `jni_bridge.rs` | `ffi_bridge.blood` |
| 18: Side-by-side JSON + MD benchmark | `benchmark.sh` | `benchmark.sh` |
| 19: Flash `.swf` & Hermes `.hbc` | `swf_hermes.rs` | `swf_hermes.blood` |
| 20: Standalone CLI & WASM target notes | `bin/bytelab-cli.rs` | `main.blood`, `package.blood` |
| Existing core (DEX, AXML, ARSC, ELF, PYC, ZIP, Diff) | `dex.rs`, `axml.rs`, `arsc.rs`, `elf_disasm.rs`, `python.rs`, `archive.rs`, `diff.rs`, `integrity.rs`, `sentinel.rs`, `strings.rs`, `diagnostics.rs` | `core_formats.blood` |
| Static Luau v3-v6 bytecode decompiler | `lua_asar.rs` | `luau_decompiler.blood` |
| Cross-device `BLENC1` header & PBKDF2-HMAC-SHA256 | `encrypted_export.rs` | `encrypted_export.blood` |
| IP-private collab room & line-patch rebase | `collab_patch.rs` | `collab_patch.blood` |

## Running Benchmarks

```bash
cd native-blood
blood check
blood test
blood run
./benchmark.sh /path/to/sample.apk
```
