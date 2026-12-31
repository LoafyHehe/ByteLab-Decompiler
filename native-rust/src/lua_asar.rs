use serde::Serialize;
use std::fs;

const MAX_STRINGS: usize = 16_384;
const MAX_PROTOS: usize = 4_096;
const MAX_INSNS: usize = 16_384;

#[derive(Debug, Clone, Serialize)]
pub struct LuauInstruction {
    pub pc: usize,
    pub mnemonic: String,
    pub a: u8,
    pub b: u8,
    pub c: u8,
    pub d: i16,
    pub aux: Option<u32>,
    pub comment: String,
}

#[derive(Debug, Clone, Serialize)]
pub struct LuauProtoSummary {
    pub index: usize,
    pub max_stack_size: u8,
    pub num_params: u8,
    pub num_upvalues: u8,
    pub is_vararg: bool,
    pub debug_name: Option<String>,
    pub constant_count: usize,
    pub instruction_count: usize,
    pub instructions: Vec<LuauInstruction>,
}

#[derive(Debug, Clone, Serialize)]
pub struct LuauDecompileReport {
    pub ok: bool,
    pub flavor: String,
    pub version: u8,
    pub types_version: u8,
    pub strings: Vec<String>,
    pub protos: Vec<LuauProtoSummary>,
    pub main_proto_id: usize,
    pub pseudocode: String,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct AsarHeaderReport {
    pub ok: bool,
    pub payload_size: u32,
    pub json_size: u32,
    pub data_offset: u64,
    pub header_json_preview: String,
    pub error: Option<String>,
}

const LUAU_OPCODES: &[&str] = &[
    "NOP", "BREAK", "LOADNIL", "LOADB", "LOADN", "LOADK", "MOVE", "GETGLOBAL", "SETGLOBAL",
    "GETUPVAL", "SETUPVAL", "CLOSEUPVALS", "GETIMPORT", "GETTABLE", "SETTABLE", "GETTABLEKS",
    "SETTABLEKS", "GETTABLEN", "SETTABLEN", "NEWCLOSURE", "NAMECALL", "CALL", "RETURN", "JUMP",
    "JUMPBACK", "JUMPIF", "JUMPIFNOT", "JUMPIFEQ", "JUMPIFLE", "JUMPIFLT", "JUMPIFNOTEQ",
    "JUMPIFNOTLE", "JUMPIFNOTLT", "ADD", "SUB", "MUL", "DIV", "MOD", "POW", "ADDK", "SUBK",
    "MULK", "DIVK", "MODK", "POWK", "AND", "OR", "ANDK", "ORK", "CONCAT", "NOT", "MINUS",
    "LENGTH", "NEWTABLE", "DUPTABLE", "SETLIST", "FORNPREP", "FORNLOOP", "FORGLOOP",
    "FORGPREP_INEXT", "FASTCALL3", "FORGPREP_NEXT", "NATIVECALL", "GETVARARGS", "DUPCLOSURE",
    "PREPVARARGS", "LOADKX", "JUMPX", "FASTCALL", "COVERAGE", "CAPTURE", "SUBRK", "DIVRK",
    "FASTCALL1", "FASTCALL2", "FASTCALL2K", "FORGPREP", "JUMPXEQKNIL", "JUMPXEQKB",
    "JUMPXEQKN", "JUMPXEQKS", "IDIV", "IDIVK",
];

fn has_aux(op: u8) -> bool {
    matches!(
        op,
        7 | 8 | 12 | 15 | 16 | 20 | 27..=32 | 53 | 55 | 58 | 60 | 66 | 74 | 75 | 77..=80
    )
}

pub fn classify_lua_flavor(bytes: &[u8]) -> &'static str {
    if bytes.len() >= 5 && &bytes[0..4] == b"\x1BLua" {
        return match bytes[4] {
            0x51 => "Lua 5.1",
            0x52 => "Lua 5.2",
            0x53 => "Lua 5.3",
            0x54 => "Lua 5.4",
            _ => "Lua (other)",
        };
    }
    if bytes.len() >= 3 && &bytes[0..3] == b"\x1BLJ" {
        return "LuaJIT";
    }
    if is_luau_bytecode(bytes) {
        return "Luau";
    }
    "INVALID"
}

pub fn is_luau_bytecode(bytes: &[u8]) -> bool {
    if bytes.len() < 4 || bytes[0] == 0x1B {
        return false;
    }
    let ver = bytes[0];
    if !(3..=6).contains(&ver) {
        return false;
    }
    if ver >= 4 && !(1..=3).contains(&bytes[1]) {
        return false;
    }
    true
}

struct Reader<'a> {
    bytes: &'a [u8],
    pos: usize,
}

impl<'a> Reader<'a> {
    fn rem(&self) -> usize {
        self.bytes.len().saturating_sub(self.pos)
    }

    fn u8(&mut self) -> u8 {
        if self.pos >= self.bytes.len() {
            return 0;
        }
        let v = self.bytes[self.pos];
        self.pos += 1;
        v
    }

    fn varint(&mut self) -> usize {
        let mut res = 0usize;
        let mut shift = 0u32;
        while self.pos < self.bytes.len() && shift < 35 {
            let b = self.u8();
            res |= ((b & 0x7F) as usize) << shift;
            if (b & 0x80) == 0 {
                return res;
            }
            shift += 7;
        }
        res
    }

    fn u32_le(&mut self) -> u32 {
        if self.rem() < 4 {
            self.pos = self.bytes.len();
            return 0;
        }
        let v = u32::from_le_bytes(self.bytes[self.pos..self.pos + 4].try_into().unwrap());
        self.pos += 4;
        v
    }

    fn skip(&mut self, n: usize) {
        self.pos = self.pos.saturating_add(n).min(self.bytes.len());
    }

    fn str_len(&mut self, len: usize) -> String {
        let actual = len.min(self.rem());
        let s = String::from_utf8_lossy(&self.bytes[self.pos..self.pos + actual]).to_string();
        self.pos += actual;
        s
    }
}

/// Strictly static Luau bytecode v3-v6 parser, disassembler, and pseudocode reconstructor.
pub fn parse_luau_bytes(bytes: &[u8]) -> LuauDecompileReport {
    if !is_luau_bytecode(bytes) {
        let flavor = classify_lua_flavor(bytes);
        return LuauDecompileReport {
            ok: false,
            flavor: flavor.to_string(),
            version: 0,
            types_version: 0,
            strings: Vec::new(),
            protos: Vec::new(),
            main_proto_id: 0,
            pseudocode: String::new(),
            error: Some("Not valid Luau v3-v6 bytecode".to_string()),
        };
    }

    let mut r = Reader { bytes, pos: 0 };
    let version = r.u8();
    let types_version = if version >= 4 { r.u8() } else { 0 };

    let str_count = r.varint().min(MAX_STRINGS);
    let mut strings = Vec::with_capacity(str_count);
    for _ in 0..str_count {
        if r.rem() == 0 {
            break;
        }
        let len = r.varint();
        strings.push(r.str_len(len));
    }

    if types_version == 3 {
        for _ in 0..1024 {
            if r.rem() == 0 || r.u8() == 0 {
                break;
            }
            let _ = r.varint();
        }
    }

    let proto_count = r.varint().min(MAX_PROTOS);
    let mut protos = Vec::with_capacity(proto_count);

    for idx in 0..proto_count {
        if r.rem() < 4 {
            break;
        }
        let max_stack_size = r.u8();
        let num_params = r.u8();
        let num_upvalues = r.u8();
        let is_vararg = r.u8() != 0;
        if version >= 4 {
            let _flags = r.u8();
            let type_info_size = r.varint();
            if type_info_size > 0 && type_info_size <= r.rem() {
                r.skip(type_info_size);
            }
        }

        let code_len = r.varint().min(MAX_INSNS);
        let mut raw_words = Vec::with_capacity(code_len);
        for _ in 0..code_len {
            raw_words.push(r.u32_le());
        }

        let const_count = r.varint().min(8_192);
        let mut const_labels = Vec::with_capacity(const_count);
        for _ in 0..const_count {
            if r.rem() == 0 {
                break;
            }
            let tag = r.u8();
            let lbl = match tag {
                0 => "nil".to_string(),
                1 => if r.u8() != 0 { "true" } else { "false" }.to_string(),
                2 => {
                    if r.rem() >= 8 {
                        let f = f64::from_le_bytes(r.bytes[r.pos..r.pos + 8].try_into().unwrap());
                        r.pos += 8;
                        format!("{f}")
                    } else {
                        "0".to_string()
                    }
                }
                3 => {
                    let sid = r.varint();
                    let s = sid.checked_sub(1).and_then(|i| strings.get(i)).cloned().unwrap_or_default();
                    format!("\"{s}\"")
                }
                4 => {
                    let _ = r.u32_le();
                    "<import>".to_string()
                }
                5 => {
                    let kc = r.varint().min(1024);
                    for _ in 0..kc {
                        let _ = r.varint();
                    }
                    "{...}".to_string()
                }
                6 => format!("proto_{}", r.varint()),
                7 => {
                    r.skip(32);
                    "Vector3".to_string()
                }
                _ => "?".to_string(),
            };
            const_labels.push(lbl);
        }

        let child_count = r.varint().min(MAX_PROTOS);
        for _ in 0..child_count {
            let _ = r.varint();
        }
        let _line_def = r.varint();
        let dbg_idx = r.varint();
        let debug_name = dbg_idx.checked_sub(1).and_then(|i| strings.get(i)).cloned();

        if r.rem() > 0 && r.u8() != 0 {
            let gap = r.u8().min(24);
            let intervals = ((code_len.saturating_sub(1)) >> gap) + 1;
            r.skip(code_len + intervals * 4);
        }
        if r.rem() > 0 && r.u8() != 0 {
            let lc = r.varint().min(1024);
            for _ in 0..lc {
                let _ = r.varint();
                let _ = r.varint();
                let _ = r.varint();
                let _ = r.u8();
            }
            let uc = r.varint().min(256);
            for _ in 0..uc {
                let _ = r.varint();
            }
        }

        let mut insns = Vec::new();
        let mut pc = 0usize;
        while pc < raw_words.len() {
            let w = raw_words[pc];
            let op = (w & 0xFF) as u8;
            let a = ((w >> 8) & 0xFF) as u8;
            let b = ((w >> 16) & 0xFF) as u8;
            let c = ((w >> 24) & 0xFF) as u8;
            let d = (w >> 16) as i16;
            let aux = if has_aux(op) && pc + 1 < raw_words.len() {
                Some(raw_words[pc + 1])
            } else {
                None
            };
            let mnem = LUAU_OPCODES.get(op as usize).copied().unwrap_or("OP");
            let comment = match op {
                2 => format!("r{a} = nil"),
                3 => format!("r{a} = {}", b != 0),
                4 => format!("r{a} = {d}"),
                5 => format!("r{a} = {}", const_labels.get(d as usize).map(|s| s.as_str()).unwrap_or("K")),
                6 => format!("r{a} = r{b}"),
                7 => format!("r{a} = _ENV[{}]", aux.and_then(|i| const_labels.get(i as usize)).map(|s| s.as_str()).unwrap_or("aux")),
                8 => format!("_ENV[{}] = r{a}", aux.and_then(|i| const_labels.get(i as usize)).map(|s| s.as_str()).unwrap_or("aux")),
                21 => format!("r{a}({} args) -> {} ret", b.saturating_sub(1), c.saturating_sub(1)),
                22 => format!("return r{a}"),
                33 => format!("r{a} = r{b} + r{c}"),
                34 => format!("r{a} = r{b} - r{c}"),
                49 => format!("r{a} = r{b} .. r{c}"),
                _ => format!("{mnem} A={a} B={b} C={c}"),
            };
            insns.push(LuauInstruction {
                pc,
                mnemonic: mnem.to_string(),
                a,
                b,
                c,
                d,
                aux,
                comment,
            });
            pc += if aux.is_some() { 2 } else { 1 };
        }

        protos.push(LuauProtoSummary {
            index: idx,
            max_stack_size,
            num_params,
            num_upvalues,
            is_vararg,
            debug_name,
            constant_count: const_labels.len(),
            instruction_count: insns.len(),
            instructions: insns,
        });
    }

    let main_proto_id = if r.rem() > 0 {
        r.varint().min(protos.len().saturating_sub(1))
    } else {
        protos.len().saturating_sub(1)
    };

    let mut out = format!(
        "-- ByteLab Rust Static Luau Decompiler\n-- Version: v{version} (types v{types_version})\n-- Strings: {}, Protos: {} (main={main_proto_id})\n\n",
        strings.len(),
        protos.len()
    );
    for p in &protos {
        let name = p
            .debug_name
            .clone()
            .unwrap_or_else(|| if p.index == main_proto_id { "main".to_string() } else { format!("proto_{}", p.index) });
        out.push_str(&format!("local function {name}(/* params={} */)\n", p.num_params));
        for ins in p.instructions.iter().take(128) {
            out.push_str(&format!("    {} -- [{}] {}\n", ins.comment, ins.pc, ins.mnemonic));
        }
        out.push_str("end\n\n");
    }

    LuauDecompileReport {
        ok: true,
        flavor: "Luau".to_string(),
        version,
        types_version,
        strings,
        protos,
        main_proto_id,
        pseudocode: out,
        error: None,
    }
}

pub fn inspect_luau_file(path: &str) -> LuauDecompileReport {
    match fs::read(path) {
        Ok(b) => parse_luau_bytes(&b),
        Err(e) => LuauDecompileReport {
            ok: false,
            flavor: "INVALID".to_string(),
            version: 0,
            types_version: 0,
            strings: Vec::new(),
            protos: Vec::new(),
            main_proto_id: 0,
            pseudocode: String::new(),
            error: Some(format!("Failed to read file: {e}")),
        },
    }
}

/// Electron ASAR Chromium Pickle header parser.
pub fn parse_asar_header_bytes(bytes: &[u8]) -> AsarHeaderReport {
    let err = |msg: &str| AsarHeaderReport {
        ok: false,
        payload_size: 0,
        json_size: 0,
        data_offset: 0,
        header_json_preview: String::new(),
        error: Some(msg.to_string()),
    };
    if bytes.len() < 16 {
        return err("Buffer too small for ASAR Pickle header");
    }
    let magic_size = u32::from_le_bytes(bytes[0..4].try_into().unwrap());
    let payload_size = u32::from_le_bytes(bytes[4..8].try_into().unwrap());
    let inner_size = u32::from_le_bytes(bytes[8..12].try_into().unwrap());
    let json_size = u32::from_le_bytes(bytes[12..16].try_into().unwrap());
    if magic_size != 4 || payload_size < 8 || json_size > inner_size {
        return err("Invalid ASAR Pickle header sizes");
    }
    let end = (16usize + json_size as usize).min(bytes.len());
    let preview = String::from_utf8_lossy(&bytes[16..end]).chars().take(512).collect();
    AsarHeaderReport {
        ok: true,
        payload_size,
        json_size,
        data_offset: 8 + payload_size as u64,
        header_json_preview: preview,
        error: None,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_luau_v5_and_asar_pickle() {
        assert_eq!(classify_lua_flavor(b"\x1BLua\x54\x00"), "Lua 5.4");
        assert_eq!(classify_lua_flavor(b"\x1BLJ\x02\x00"), "LuaJIT");

        let mut c = Vec::new();
        c.extend_from_slice(&[5, 2, 1, 5]);
        c.extend_from_slice(b"print");
        c.extend_from_slice(&[1, 4, 0, 0, 0, 0, 0, 3]);
        c.extend_from_slice(&7u32.to_le_bytes()); // GETGLOBAL
        c.extend_from_slice(&0u32.to_le_bytes()); // aux
        c.extend_from_slice(&((22u32) | (1u32 << 16)).to_le_bytes()); // RETURN
        c.extend_from_slice(&[1, 3, 1, 0, 1, 0, 0, 0, 0]);
        let r = parse_luau_bytes(&c);
        assert!(r.ok);
        assert_eq!(r.strings, vec!["print".to_string()]);
        assert_eq!(r.protos.len(), 1);
        assert_eq!(r.protos[0].instructions[0].mnemonic, "GETGLOBAL");

        let mut asar = Vec::new();
        asar.extend_from_slice(&4u32.to_le_bytes());
        asar.extend_from_slice(&16u32.to_le_bytes());
        asar.extend_from_slice(&12u32.to_le_bytes());
        asar.extend_from_slice(&2u32.to_le_bytes());
        asar.extend_from_slice(b"{}");
        let ar = parse_asar_header_bytes(&asar);
        assert!(ar.ok);
        assert_eq!(ar.data_offset, 24);
    }
}
