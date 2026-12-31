use serde::Serialize;
use std::fs;

#[derive(Debug, Clone, Serialize)]
pub struct WasmSectionSummary {
    pub id: u8,
    pub name: String,
    pub payload_size: usize,
}

#[derive(Debug, Clone, Serialize)]
pub struct WasmOptStats {
    pub input_ops: usize,
    pub folded_constants: usize,
    pub eliminated_nops: usize,
    pub output_ops: usize,
}

#[derive(Debug, Clone, Serialize)]
pub struct WasmReport {
    pub ok: bool,
    pub version: u32,
    pub sections: Vec<WasmSectionSummary>,
    pub custom_section_names: Vec<String>,
    pub lifted_preview: Vec<String>,
    pub opt_stats: WasmOptStats,
    pub error: Option<String>,
}

pub fn section_name(id: u8) -> &'static str {
    match id {
        0 => "custom",
        1 => "type",
        2 => "import",
        3 => "function",
        4 => "table",
        5 => "memory",
        6 => "global",
        7 => "export",
        8 => "start",
        9 => "element",
        10 => "code",
        11 => "data",
        12 => "data_count",
        _ => "unknown",
    }
}

fn read_uleb128(bytes: &[u8], pos: &mut usize) -> Option<u64> {
    let mut result = 0u64;
    let mut shift = 0u32;
    while *pos < bytes.len() && shift < 64 {
        let b = bytes[*pos];
        *pos += 1;
        result |= ((b & 0x7F) as u64) << shift;
        if (b & 0x80) == 0 {
            return Some(result);
        }
        shift += 7;
    }
    None
}

pub fn fold_i32_binop(opcode: u8, lhs: i32, rhs: i32) -> Option<i32> {
    match opcode {
        0x6A => Some(lhs.wrapping_add(rhs)),
        0x6B => Some(lhs.wrapping_sub(rhs)),
        0x6C => Some(lhs.wrapping_mul(rhs)),
        0x71 => Some(lhs & rhs),
        0x72 => Some(lhs | rhs),
        0x73 => Some(lhs ^ rhs),
        _ => None,
    }
}

fn lift_opcode_name(op: u8) -> &'static str {
    match op {
        0x01 => "nop",
        0x0B => "end",
        0x0F => "return",
        0x10 => "call",
        0x20 => "local.get",
        0x21 => "local.set",
        0x41 => "i32.const",
        0x6A => "i32.add",
        0x6B => "i32.sub",
        0x6C => "i32.mul",
        0x71 => "i32.and",
        0x72 => "i32.or",
        0x73 => "i32.xor",
        _ => "op",
    }
}

pub fn parse_wasm_bytes(bytes: &[u8]) -> WasmReport {
    let err = |msg: &str| WasmReport {
        ok: false,
        version: 0,
        sections: Vec::new(),
        custom_section_names: Vec::new(),
        lifted_preview: Vec::new(),
        opt_stats: WasmOptStats {
            input_ops: 0,
            folded_constants: 0,
            eliminated_nops: 0,
            output_ops: 0,
        },
        error: Some(msg.to_string()),
    };

    if bytes.len() < 8 || &bytes[0..4] != b"\0asm" {
        return err("Invalid WebAssembly magic header");
    }
    let version = u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]);
    let mut pos = 8usize;
    let mut sections = Vec::new();
    let mut custom_names = Vec::new();
    let mut lifted = Vec::new();
    let mut input_ops = 0usize;
    let mut nops = 0usize;

    while pos < bytes.len() {
        let id = bytes[pos];
        pos += 1;
        let Some(size) = read_uleb128(bytes, &mut pos).map(|v| v as usize) else {
            break;
        };
        let end = pos.saturating_add(size).min(bytes.len());
        let payload = &bytes[pos..end];

        if id == 0 {
            let mut np = 0usize;
            if let Some(nlen) = read_uleb128(payload, &mut np).map(|v| v as usize) {
                if np + nlen <= payload.len() {
                    custom_names.push(String::from_utf8_lossy(&payload[np..np + nlen]).to_string());
                }
            }
        } else if id == 10 {
            for &op in payload.iter().take(64) {
                input_ops += 1;
                if op == 0x01 {
                    nops += 1;
                }
                if lifted.len() < 32 {
                    lifted.push(format!("0x{op:02x} {}", lift_opcode_name(op)));
                }
            }
        }

        sections.push(WasmSectionSummary {
            id,
            name: section_name(id).to_string(),
            payload_size: payload.len(),
        });
        pos = end;
    }

    WasmReport {
        ok: true,
        version,
        sections,
        custom_section_names: custom_names,
        lifted_preview: lifted,
        opt_stats: WasmOptStats {
            input_ops,
            folded_constants: 0,
            eliminated_nops: nops,
            output_ops: input_ops.saturating_sub(nops),
        },
        error: None,
    }
}

pub fn inspect_wasm_file(path: &str) -> WasmReport {
    match fs::read(path) {
        Ok(bytes) => parse_wasm_bytes(&bytes),
        Err(e) => WasmReport {
            ok: false,
            version: 0,
            sections: Vec::new(),
            custom_section_names: Vec::new(),
            lifted_preview: Vec::new(),
            opt_stats: WasmOptStats {
                input_ops: 0,
                folded_constants: 0,
                eliminated_nops: 0,
                output_ops: 0,
            },
            error: Some(format!("Failed to read wasm: {e}")),
        },
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_minimal_wasm_and_folds_i32() {
        let wasm = [0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00, 0x0A, 0x03, 0x01, 0x41, 0x0B];
        let report = parse_wasm_bytes(&wasm);
        assert!(report.ok);
        assert_eq!(report.version, 1);
        assert_eq!(report.sections.len(), 1);
        assert_eq!(report.sections[0].name, "code");
        assert_eq!(fold_i32_binop(0x6A, 20, 22), Some(42));
    }
}
