use bytelab_core::{
    archive, arsc, axml, dex, diagnostics, entropy, godot, integrity, media, scanner, strings,
    triage,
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
         \x20 bytelab-cli triage <file>              Fast PE/ELF/Mach-O/DEX/Godot/ZIP triage as JSON\n\
         \x20 bytelab-cli scan <file> <p1,p2,...>    Fast multi-pattern scan (files/APKs) as JSON\n\
         \x20 bytelab-cli strings <file>             Fast URL/webhook/IP/res:// /Base64 extractor\n\
         \x20 bytelab-cli media-sig <file>           Hex magic-byte + Ogg/Godot media detector as JSON\n\
         \x20 bytelab-cli godot-pck <file>           Parse Godot .pck / .sparsepck catalog as JSON\n\
         \x20 bytelab-cli godot-extract <pck> <out>  Batch-extract non-sparse entries from .pck\n\
         \x20 bytelab-cli godot-gdc <file>           Inspect compiled .gdc GDScript bytecode as JSON\n\
         \x20 bytelab-cli godot-project-binary <f>   Decode project.binary (ECFG) into project.godot\n\
         \x20 bytelab-cli archive <file>             Inspect ZIP/APK/JAR/IPA archive entries as JSON\n\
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
        other => {
            eprintln!("error: unknown command '{other}'");
            print_usage();
            process::exit(2);
        }
    }
}
