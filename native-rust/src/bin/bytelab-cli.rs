use bytelab_core::{archive, arsc, axml, dex, diagnostics, integrity};
use std::env;
use std::fs;
use std::process;

fn print_usage() {
    eprintln!(
        "ByteLab Rust Core CLI v{}\n\
         \n\
         Usage:\n\
         \x20 bytelab-cli diagnostics           Print native core diagnostics as JSON\n\
         \x20 bytelab-cli sha256 <file>         Stream SHA-256 digest of a file\n\
         \x20 bytelab-cli archive <file>        Inspect ZIP/APK/JAR/IPA archive entries as JSON\n\
         \x20 bytelab-cli dex <file>            Inspect Android DEX header as JSON\n\
         \x20 bytelab-cli axml <file>           Inspect binary Android XML header as JSON\n\
         \x20 bytelab-cli arsc <file>           Inspect Android resources.arsc header as JSON\n\
         \x20 bytelab-cli --help                Show this help message",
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
        other => {
            eprintln!("error: unknown command '{other}'");
            print_usage();
            process::exit(2);
        }
    }
}
