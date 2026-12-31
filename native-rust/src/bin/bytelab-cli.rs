use bytelab_core::{
    archive, arsc, axml, collab_patch, deobf_entropy, dex, diagnostics, diff, entropy, godot,
    il2cpp, integrity, lua_asar, macho_ios, media, media_demux, pe_dotnet, python, rules_scanner,
    scanner, strings, swf_hermes, triage, wasm_lifter,
};
use std::env;
use std::fs;
use std::process;

fn print_usage() {
    eprintln!(
        "ByteLab Rust Core CLI v{}\n\
         \n\
         Usage:\n\
         \x20 bytelab-cli diagnostics                Print native core diagnostics as JSON\n\
         \x20 bytelab-cli sha256 <file>              Stream SHA-256 digest of a file\n\
         \x20 bytelab-cli entropy <file>             Stream Shannon entropy & packing report as JSON\n\
         \x20 bytelab-cli deobf <file>               Rolling entropy heatmap & XOR/GZIP-B64 scan\n\
         \x20 bytelab-cli triage <file>              Fast PE/ELF/Mach-O/DEX/Godot/ZIP triage as JSON\n\
         \x20 bytelab-cli pe <file>                  Parse PE32/PE32+ & .NET BSJB metadata as JSON\n\
         \x20 bytelab-cli wasm <file>                Parse & lift WebAssembly (.wasm) as JSON\n\
         \x20 bytelab-cli macho <file>               Parse Mach-O 32/64/Fat header as JSON\n\
         \x20 bytelab-cli luau <file>                Static Luau bytecode v3-v6 decompiler as JSON\n\
         \x20 bytelab-cli asar <file>                Parse Electron .asar Pickle header as JSON\n\
         \x20 bytelab-cli il2cpp <file>              Parse IL2CPP global-metadata.dat as JSON\n\
         \x20 bytelab-cli swf <file>                 Parse Flash .swf (FWS/CWS/ZWS) header as JSON\n\
         \x20 bytelab-cli hermes <file>              Parse React Native Hermes .hbc header as JSON\n\
         \x20 bytelab-cli ogg <file>                 Demux Ogg pages / GST2 / RSRC as JSON\n\
         \x20 bytelab-cli yara-lite <file> <hex>     Defensive masked hex signature scan as JSON\n\
         \x20 bytelab-cli collab-room [seed]         Generate a shareable BL-XXXX-XXXX room code\n\
         \x20 bytelab-cli scan <file> <p1,p2,...>    Fast multi-pattern scan (files/APKs) as JSON\n\
         \x20 bytelab-cli strings <file>             Fast URL/webhook/IP/res:// /Base64 extractor\n\
         \x20 bytelab-cli media-sig <file>           Hex magic-byte + Ogg/Godot media detector as JSON\n\
         \x20 bytelab-cli godot-pck <file>           Parse Godot .pck / .sparsepck catalog as JSON\n\
         \x20 bytelab-cli godot-extract <pck> <out>  Batch-extract non-sparse entries from .pck\n\
         \x20 bytelab-cli godot-gdc <file>           Inspect compiled .gdc GDScript bytecode as JSON\n\
         \x20 bytelab-cli godot-project-binary <f>   Decode project.binary (ECFG) into project.godot\n\
         \x20 bytelab-cli archive <file>             Inspect ZIP/APK/JAR/IPA archive entries as JSON\n\
         \x20 bytelab-cli batch-extract <zip> <out>  Single-pass hex-detected media extraction as JSON\n\
         \x20 bytelab-cli export-raw-copy <src> <out> <manifest.json>  Zero-recompression ZIP export\n\
         \x20 bytelab-cli game-assets <zip>          Fast Unity/Godot/Unreal asset catalog as JSON\n\
         \x20 bytelab-cli pyc <file.pyc>             Inspect & disassemble CPython bytecode as JSON\n\
         \x20 bytelab-cli diff <old.apk> <new.apk>   Zero-decompression APK/ZIP diff as JSON\n\
         \x20 bytelab-cli dex <file>                 Inspect Android DEX header as JSON\n\
         \x20 bytelab-cli axml <file>                Inspect binary Android XML header as JSON\n\
         \x20 bytelab-cli arsc <file>                Inspect Android resources.arsc header as JSON\n\
         \x20 bytelab-cli --help                     Show this help message",
        env!("CARGO_PKG_VERSION")
    );
}

fn require_path<'a>(args: &'a [String], cmd: &str) -> &'a str {
    if args.len() < 3 {
        eprintln!("error: missing <file> argument for '{cmd}'");
        print_usage();
        process::exit(2);
    }
    &args[2]
}

fn main() {
    let args: Vec<String> = env::args().collect();
    if args.len() < 2 {
        print_usage();
        process::exit(2);
    }

    match args[1].as_str() {
        "-h" | "--help" | "help" => {
            print_usage();
        }
        "diagnostics" => {
            println!("{}", diagnostics::diagnostics_json());
        }
        "sha256" => {
            let path = require_path(&args, "sha256");
            match integrity::sha256_file(path) {
                Ok(digest) => println!("{digest}"),
                Err(err) => {
                    eprintln!("error: {err}");
                    process::exit(1);
                }
            }
        }
        "entropy" => {
            let path = require_path(&args, "entropy");
            let report = entropy::analyze_file_entropy(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "triage" => {
            let path = require_path(&args, "triage");
            let report = triage::triage_binary_file(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "scan" => {
            let path = require_path(&args, "scan");
            if args.len() < 4 {
                eprintln!("error: missing <patterns> argument for 'scan'");
                print_usage();
                process::exit(2);
            }
            let patterns = args[3].replace(',', "\n");
            let report = scanner::scan_patterns_file(path, &patterns);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "archive" => {
            let path = require_path(&args, "archive");
            let report = archive::inspect_archive(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "dex" => {
            let path = require_path(&args, "dex");
            let report = dex::inspect_dex_header(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.valid {
                process::exit(1);
            }
        }
        "axml" => {
            let path = require_path(&args, "axml");
            match fs::read(path) {
                Ok(bytes) => {
                    let report = axml::inspect_axml_header(&bytes);
                    let out =
                        serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
                    println!("{out}");
                    if !report.is_axml {
                        process::exit(1);
                    }
                }
                Err(err) => {
                    eprintln!("error: read failed: {err}");
                    process::exit(1);
                }
            }
        }
        "arsc" => {
            let path = require_path(&args, "arsc");
            match fs::read(path) {
                Ok(bytes) => {
                    let report = arsc::inspect_arsc_header(&bytes);
                    let out =
                        serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
                    println!("{out}");
                    if !report.is_arsc {
                        process::exit(1);
                    }
                }
                Err(err) => {
                    eprintln!("error: read failed: {err}");
                    process::exit(1);
                }
            }
        }
        "strings" => {
            let path = require_path(&args, "strings");
            let report = strings::extract_strings_and_endpoints(path, 250);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "media-sig" => {
            let path = require_path(&args, "media-sig");
            let report = media::detect_media_file(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "godot-pck" => {
            let path = require_path(&args, "godot-pck");
            let report = godot::parse_pck_catalog(path, 5000);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "godot-extract" => {
            let path = require_path(&args, "godot-extract");
            if args.len() < 4 {
                eprintln!("error: missing <dest_dir> argument for 'godot-extract'");
                print_usage();
                process::exit(2);
            }
            let prefix = args.get(4).map(|s| s.as_str()).unwrap_or("");
            let report = godot::extract_pck_batch(path, &args[3], prefix, 10_000);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "godot-gdc" => {
            let path = require_path(&args, "godot-gdc");
            let report = godot::inspect_gdc_file(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "godot-project-binary" => {
            let path = require_path(&args, "godot-project-binary");
            let report = godot::decode_project_binary_file(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "batch-extract" => {
            let path = require_path(&args, "batch-extract");
            if args.len() < 4 {
                eprintln!("error: missing <dest_dir> argument for 'batch-extract'");
                print_usage();
                process::exit(2);
            }
            let filter = args.get(4).map(|s| s.as_str()).unwrap_or("ALL_MEDIA");
            let report = archive::batch_extract_media(path, &args[3], filter, 20_000);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "export-raw-copy" => {
            let src = require_path(&args, "export-raw-copy");
            if args.len() < 5 {
                eprintln!("error: usage: bytelab-cli export-raw-copy <src_zip> <out_zip> <manifest.json>");
                process::exit(2);
            }
            let manifest = match fs::read_to_string(&args[4]) {
                Ok(s) => s,
                Err(e) => {
                    eprintln!("error: failed to read manifest: {e}");
                    process::exit(1);
                }
            };
            let report = archive::export_zip_with_raw_copy(src, &args[3], &manifest);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "game-assets" => {
            let path = require_path(&args, "game-assets");
            let report = archive::catalog_game_assets(path, 20_000);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "pyc" => {
            let path = require_path(&args, "pyc");
            let report = python::inspect_pyc_file(path);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "diff" => {
            let left = require_path(&args, "diff");
            if args.len() < 4 {
                eprintln!("error: missing <right_zip> argument for 'diff'");
                process::exit(2);
            }
            let report = diff::diff_archives(left, &args[3]);
            let out = serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string());
            println!("{out}");
            if !report.ok {
                process::exit(1);
            }
        }
        "pe" => {
            let path = require_path(&args, "pe");
            let report = pe_dotnet::inspect_pe_dotnet_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "wasm" => {
            let path = require_path(&args, "wasm");
            let report = wasm_lifter::inspect_wasm_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "macho" => {
            let path = require_path(&args, "macho");
            let report = macho_ios::inspect_macho_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "luau" => {
            let path = require_path(&args, "luau");
            let report = lua_asar::inspect_luau_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "asar" => {
            let path = require_path(&args, "asar");
            match fs::read(path) {
                Ok(b) => {
                    let report = lua_asar::parse_asar_header_bytes(&b);
                    println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
                    if !report.ok {
                        process::exit(1);
                    }
                }
                Err(e) => {
                    eprintln!("error: {e}");
                    process::exit(1);
                }
            }
        }
        "il2cpp" => {
            let path = require_path(&args, "il2cpp");
            let report = il2cpp::inspect_il2cpp_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "swf" => {
            let path = require_path(&args, "swf");
            let report = swf_hermes::inspect_swf_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "hermes" => {
            let path = require_path(&args, "hermes");
            let report = swf_hermes::inspect_hermes_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "ogg" => {
            let path = require_path(&args, "ogg");
            let report = media_demux::inspect_media_demux_file(path);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "deobf" => {
            let path = require_path(&args, "deobf");
            let report = deobf_entropy::inspect_deobf_entropy_file(path, 1024);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "yara-lite" => {
            let path = require_path(&args, "yara-lite");
            if args.len() < 4 {
                eprintln!("error: missing <hex_pattern> argument for 'yara-lite'");
                process::exit(2);
            }
            let report = rules_scanner::scan_file_yara_lite(path, &args[3]);
            println!("{}", serde_json::to_string_pretty(&report).unwrap_or_else(|_| "{}".to_string()));
            if !report.ok {
                process::exit(1);
            }
        }
        "collab-room" => {
            let seed: u64 = args.get(2).and_then(|s| s.parse().ok()).unwrap_or(0xB17E_1ABu64);
            println!("{}", collab_patch::format_room_code(seed));
        }
        other => {
            eprintln!("error: unknown command '{other}'");
            print_usage();
            process::exit(2);
        }
    }
}
