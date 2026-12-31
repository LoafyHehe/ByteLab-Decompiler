use serde::{Deserialize, Serialize};
use std::fs;

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct YaraLiteRule {
    pub id: String,
    pub severity: String,
    pub hex_pattern: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct YaraLiteHit {
    pub rule_id: String,
    pub severity: String,
    pub offset: usize,
}

#[derive(Debug, Clone, Serialize)]
pub struct YaraLiteReport {
    pub ok: bool,
    pub risk_score: u32,
    pub hits: Vec<YaraLiteHit>,
    pub error: Option<String>,
}

/// Parses space-separated hex bytes with `??` wildcards into `(pattern, mask)`.
pub fn compile_hex_pattern(pattern: &str) -> Result<(Vec<u8>, Vec<u8>), String> {
    let mut pat = Vec::new();
    let mut mask = Vec::new();
    for tok in pattern.split_whitespace() {
        if tok == "??" {
            pat.push(0);
            mask.push(0);
        } else {
            let b = u8::from_str_radix(tok, 16)
                .map_err(|_| format!("Invalid hex token in pattern: {tok}"))?;
            pat.push(b);
            mask.push(0xFF);
        }
    }
    if pat.is_empty() {
        return Err("Empty hex pattern".to_string());
    }
    Ok((pat, mask))
}

pub fn severity_weight(sev: &str) -> u32 {
    match sev.to_ascii_uppercase().as_str() {
        "HIGH" => 60,
        "MEDIUM" => 30,
        "LOW" => 10,
        _ => 0,
    }
}

pub fn scan_bytes_with_rules(bytes: &[u8], rules: &[YaraLiteRule], max_hits: usize) -> YaraLiteReport {
    let mut hits = Vec::new();
    let mut score = 0u32;

    for rule in rules {
        let Ok((pat, mask)) = compile_hex_pattern(&rule.hex_pattern) else {
            continue;
        };
        if pat.len() > bytes.len() {
            continue;
        }
        let end = bytes.len() - pat.len();
        for i in 0..=end {
            let matched = pat
                .iter()
                .zip(mask.iter())
                .enumerate()
                .all(|(k, (&p, &m))| (bytes[i + k] & m) == (p & m));
            if matched {
                score = score.saturating_add(severity_weight(&rule.severity)).min(100);
                hits.push(YaraLiteHit {
                    rule_id: rule.id.clone(),
                    severity: rule.severity.clone(),
                    offset: i,
                });
                break;
            }
        }
        if hits.len() >= max_hits {
            break;
        }
    }

    YaraLiteReport {
        ok: true,
        risk_score: score,
        hits,
        error: None,
    }
}

pub fn scan_file_yara_lite(path: &str, pattern: &str) -> YaraLiteReport {
    let bytes = match fs::read(path) {
        Ok(b) => b,
        Err(e) => {
            return YaraLiteReport {
                ok: false,
                risk_score: 0,
                hits: Vec::new(),
                error: Some(format!("Failed to read file: {e}")),
            }
        }
    };
    let rule = YaraLiteRule {
        id: "cli_rule".to_string(),
        severity: "INFO".to_string(),
        hex_pattern: pattern.to_string(),
    };
    scan_bytes_with_rules(&bytes, &[rule], 64)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn matches_wildcard_signature_and_caps_score() {
        let data = [0x00, 0x7F, 0x45, 0x4C, 0x46, 0x02];
        let rules = vec![
            YaraLiteRule {
                id: "elf_header".to_string(),
                severity: "LOW".to_string(),
                hex_pattern: "7F 45 ?? 46".to_string(),
            },
            YaraLiteRule {
                id: "high_dummy".to_string(),
                severity: "HIGH".to_string(),
                hex_pattern: "45 4C 46".to_string(),
            },
        ];
        let rep = scan_bytes_with_rules(&data, &rules, 16);
        assert_eq!(rep.hits.len(), 2);
        assert_eq!(rep.hits[0].offset, 1);
        assert_eq!(rep.risk_score, 70);
    }
}
