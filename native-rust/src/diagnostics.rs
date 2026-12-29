use serde::Serialize;

#[derive(Serialize)]
pub struct NativeDiagnostics {
    pub crate_name: &'static str,
    pub version: &'static str,
    pub target_arch: &'static str,
    pub modules: Vec<&'static str>,
}

pub fn diagnostics_json() -> String {
    let diag = NativeDiagnostics {
        crate_name: "bytelab_core",
        version: env!("CARGO_PKG_VERSION"),
        target_arch: std::env::consts::ARCH,
        modules: vec![
            "archive",
            "axml",
            "arsc",
            "dex",
            "diff",
            "entropy",
            "godot",
            "integrity",
            "media",
            "python",
            "scanner",
            "sentinel",
            "strings",
            "triage",
            "diagnostics",
        ],
    };
    serde_json::to_string(&diag).unwrap_or_else(|_| "{}".to_string())
}
