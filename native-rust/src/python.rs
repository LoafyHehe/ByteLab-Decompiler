use serde::Serialize;
use std::fs::File;
use std::io::Read;

const MAX_PYC_BYTES: usize = 4 * 1024 * 1024;
const MAX_MARSHAL_DEPTH: usize = 32;
const MAX_COLLECTION_LEN: usize = 4096;

#[derive(Serialize, Clone, Debug)]
pub struct PycInspectReport {
    pub ok: bool,
    pub is_valid_pyc: bool,
    pub magic_number: u16,
    pub python_version: String,
    pub major: u16,
    pub minor: u16,
    pub header_size: usize,
    pub bit_field: u32,
    pub timestamp_or_hash: u32,
    pub source_size: u32,
    pub module_filename: String,
    pub module_name: String,
    pub code_object_count: usize,
    pub const_count: usize,
    pub names: Vec<String>,
    pub disassembly: String,
    pub error: Option<String>,
}

#[derive(Clone, Debug)]
enum MarshalObj {
    Null,
    None,
    Bool(bool),
    Int(i64),
    Float(f64),
    Str(String),
    Bytes(Vec<u8>),
    Tuple(Vec<MarshalObj>),
    List(Vec<MarshalObj>),
    Dict(Vec<(MarshalObj, MarshalObj)>),
    Code(PyCode),
}

#[derive(Clone, Debug)]
struct PyCode {
    arg_count: u32,
    code: Vec<u8>,
    consts: Vec<MarshalObj>,
    names: Vec<String>,
    var_names: Vec<String>,
    filename: String,
    name: String,
}

fn detect_version(magic: u16) -> (&'static str, u16, u16) {
    match magic {
        62200..=62220 => ("Python 2.7", 2, 7),
        3300..=3320 => ("Python 3.4", 3, 4),
        3340..=3360 => ("Python 3.5", 3, 5),
        3361..=3385 => ("Python 3.6", 3, 6),
        3390..=3405 => ("Python 3.7", 3, 7),
        3406..=3420 => ("Python 3.8", 3, 8),
        3421..=3435 => ("Python 3.9", 3, 9),
        3436..=3455 => ("Python 3.10", 3, 10),
        3456..=3505 => ("Python 3.11", 3, 11),
        3506..=3550 => ("Python 3.12", 3, 12),
        3551..=3599 => ("Python 3.13", 3, 13),
        3600..=3649 => ("Python 3.14", 3, 14),
        3650..=3720 => ("Python 3.15", 3, 15),
        3721..=9999 => ("Python 3.16+", 3, 16),
        _ => ("Unknown Python", 0, 0),
    }
}

struct MarshalReader<'a> {
    data: &'a [u8],
    pos: usize,
    major: u16,
    minor: u16,
    refs: Vec<MarshalObj>,
}

impl<'a> MarshalReader<'a> {
    fn new(data: &'a [u8], pos: usize, major: u16, minor: u16) -> Self {
        Self {
            data,
            pos,
            major,
            minor,
            refs: Vec::with_capacity(64),
        }
    }

    fn read_u8(&mut self) -> Option<u8> {
        let b = *self.data.get(self.pos)?;
        self.pos += 1;
        Some(b)
    }

    fn read_i32(&mut self) -> Option<i32> {
        let slice = self.data.get(self.pos..self.pos + 4)?;
        self.pos += 4;
        Some(i32::from_le_bytes([slice[0], slice[1], slice[2], slice[3]]))
    }

    fn read_i64(&mut self) -> Option<i64> {
        let slice = self.data.get(self.pos..self.pos + 8)?;
        self.pos += 8;
        Some(i64::from_le_bytes([
            slice[0], slice[1], slice[2], slice[3], slice[4], slice[5], slice[6], slice[7],
        ]))
    }

    fn read_f64(&mut self) -> Option<f64> {
        let slice = self.data.get(self.pos..self.pos + 8)?;
        self.pos += 8;
        Some(f64::from_le_bytes([
            slice[0], slice[1], slice[2], slice[3], slice[4], slice[5], slice[6], slice[7],
        ]))
    }

    fn read_bytes(&mut self, len: usize) -> Vec<u8> {
        let avail = self.data.len().saturating_sub(self.pos);
        let take = len.min(avail);
        let out = self.data[self.pos..self.pos + take].to_vec();
        self.pos += take;
        out
    }

    fn read_obj(&mut self, depth: usize) -> Option<MarshalObj> {
        if depth > MAX_MARSHAL_DEPTH {
            return Some(MarshalObj::None);
        }
        let code = self.read_u8()?;
        let is_ref = (code & 0x80) != 0;
        let kind = code & 0x7F;
        let slot = if is_ref {
            self.refs.push(MarshalObj::None);
            Some(self.refs.len() - 1)
        } else {
            None
        };

        let obj = match kind {
            b'0' => MarshalObj::Null,
            b'N' => MarshalObj::None,
            b'F' => MarshalObj::Bool(false),
            b'T' => MarshalObj::Bool(true),
            b'.' => MarshalObj::Str("...".to_string()),
            b'i' => MarshalObj::Int(self.read_i32()? as i64),
            b'I' => MarshalObj::Int(self.read_i64()?),
            b'g' => MarshalObj::Float(self.read_f64()?),
            b'f' => {
                let len = self.read_u8()? as usize;
                let bytes = self.read_bytes(len);
                let s = String::from_utf8_lossy(&bytes);
                MarshalObj::Float(s.parse::<f64>().unwrap_or(0.0))
            }
            b's' => {
                let len = self.read_i32()?.max(0) as usize;
                MarshalObj::Bytes(self.read_bytes(len))
            }
            b'a' | b'A' | b't' | b'u' => {
                let len = self.read_i32()?.max(0) as usize;
                let bytes = self.read_bytes(len);
                MarshalObj::Str(String::from_utf8_lossy(&bytes).into_owned())
            }
            b'z' | b'Z' => {
                let len = self.read_u8()? as usize;
                let bytes = self.read_bytes(len);
                MarshalObj::Str(String::from_utf8_lossy(&bytes).into_owned())
            }
            b'r' => {
                let idx = self.read_i32()?.max(0) as usize;
                return Some(self.refs.get(idx).cloned().unwrap_or(MarshalObj::None));
            }
            b')' => {
                let n = self.read_u8()? as usize;
                let mut items = Vec::with_capacity(n);
                for _ in 0..n {
                    items.push(self.read_obj(depth + 1)?);
                }
                MarshalObj::Tuple(items)
            }
            b'(' => {
                let n = (self.read_i32()?.max(0) as usize).min(MAX_COLLECTION_LEN);
                let mut items = Vec::with_capacity(n.min(256));
                for _ in 0..n {
                    items.push(self.read_obj(depth + 1)?);
                }
                MarshalObj::Tuple(items)
            }
            b'[' | b'<' | b'>' => {
                let n = (self.read_i32()?.max(0) as usize).min(MAX_COLLECTION_LEN);
                let mut items = Vec::with_capacity(n.min(256));
                for _ in 0..n {
                    items.push(self.read_obj(depth + 1)?);
                }
                MarshalObj::List(items)
            }
            b'{' => {
                let mut pairs = Vec::new();
                for _ in 0..MAX_COLLECTION_LEN {
                    let k = self.read_obj(depth + 1)?;
                    if matches!(k, MarshalObj::Null) {
                        break;
                    }
                    let v = self.read_obj(depth + 1)?;
                    pairs.push((k, v));
                }
                MarshalObj::Dict(pairs)
            }
            b'c' => self.read_code(depth + 1)?,
            _ => MarshalObj::None,
        };

        if let Some(i) = slot {
            self.refs[i] = obj.clone();
        }
        Some(obj)
    }

    fn read_str_list(&mut self, depth: usize) -> Option<Vec<String>> {
        let obj = self.read_obj(depth)?;
        let items = match obj {
            MarshalObj::Tuple(v) | MarshalObj::List(v) => v,
            _ => return Some(Vec::new()),
        };
        Some(
            items
                .into_iter()
                .filter_map(|x| match x {
                    MarshalObj::Str(s) => Some(s),
                    _ => None,
                })
                .collect(),
        )
    }

    fn read_code(&mut self, depth: usize) -> Option<MarshalObj> {
        let is_py311_plus = self.major == 3 && self.minor >= 11;
        let is_py38_plus = self.major == 3 && self.minor >= 8;
        let arg_count = self.read_i32()?.max(0) as u32;
        if is_py38_plus {
            let _posonly = self.read_i32()?;
        }
        if self.major >= 3 {
            let _kwonly = self.read_i32()?;
        }
        if !is_py311_plus {
            let _nlocals = self.read_i32()?;
        }
        let _stack_size = self.read_i32()?;
        let _flags = self.read_i32()?;

        let code = match self.read_obj(depth)? {
            MarshalObj::Bytes(b) => b,
            _ => Vec::new(),
        };
        let consts = match self.read_obj(depth)? {
            MarshalObj::Tuple(v) => v,
            _ => Vec::new(),
        };
        let names = self.read_str_list(depth)?;
        let var_names = if is_py311_plus {
            let locals = self.read_str_list(depth)?;
            let _kinds = self.read_obj(depth)?;
            locals
        } else {
            let locals = self.read_str_list(depth)?;
            let _free = self.read_str_list(depth)?;
            let _cell = self.read_str_list(depth)?;
            locals
        };
        let filename = match self.read_obj(depth)? {
            MarshalObj::Str(s) => s,
            _ => String::new(),
        };
        let name = match self.read_obj(depth)? {
            MarshalObj::Str(s) => s,
            _ => String::new(),
        };
        if is_py311_plus {
            let _qualname = self.read_obj(depth)?;
        }
        let _firstlineno = self.read_i32()?;
        let _linetable = self.read_obj(depth)?;
        if is_py311_plus {
            let _exctable = self.read_obj(depth)?;
        }

        Some(MarshalObj::Code(PyCode {
            arg_count,
            code,
            consts,
            names,
            var_names,
            filename,
            name,
        }))
    }
}

fn opcode_name(major: u16, minor: u16, op: u8) -> &'static str {
    if major == 3 && minor >= 11 {
        match op {
            1 => "POP_TOP",
            2 => "PUSH_NULL",
            4 => "END_FOR",
            9 => "NOP",
            11 => "UNARY_NEGATIVE",
            12 => "UNARY_NOT",
            25 => "BINARY_SUBSCR",
            26 => "BINARY_SLICE",
            35 => "PUSH_EXC_INFO",
            36 => "CHECK_EXC_MATCH",
            60 => "STORE_SUBSCR",
            68 => "GET_ITER",
            83 => "RETURN_VALUE",
            87 => "POP_EXCEPT",
            90 => "STORE_NAME",
            91 => "DELETE_NAME",
            92 => "UNPACK_SEQUENCE",
            93 => "FOR_ITER",
            95 => "STORE_ATTR",
            97 => "STORE_GLOBAL",
            99 => "SWAP",
            100 => "LOAD_CONST",
            101 => "LOAD_NAME",
            102 => "BUILD_TUPLE",
            103 => "BUILD_LIST",
            104 => "BUILD_SET",
            105 => "BUILD_MAP",
            106 => "LOAD_ATTR",
            107 => "COMPARE_OP",
            108 => "IMPORT_NAME",
            109 => "IMPORT_FROM",
            110 => "JUMP_FORWARD",
            114 => "POP_JUMP_IF_FALSE",
            115 => "POP_JUMP_IF_TRUE",
            116 => "LOAD_GLOBAL",
            117 => "IS_OP",
            118 => "CONTAINS_OP",
            120 => "COPY",
            121 => "RETURN_CONST",
            122 => "BINARY_OP",
            124 => "LOAD_FAST",
            125 => "STORE_FAST",
            126 => "DELETE_FAST",
            128 => "POP_JUMP_IF_NONE",
            129 => "POP_JUMP_IF_NOT_NONE",
            130 => "RAISE_VARARGS",
            132 => "MAKE_FUNCTION",
            133 => "BUILD_SLICE",
            134 => "JUMP_BACKWARD_NO_INTERRUPT",
            140 => "JUMP_BACKWARD",
            143 => "LOAD_FAST_AND_CLEAR",
            144 => "EXTENDED_ARG",
            145 => "LIST_APPEND",
            146 => "SET_ADD",
            147 => "MAP_ADD",
            151 => "RESUME",
            155 => "FORMAT_VALUE",
            157 => "BUILD_STRING",
            160 => "LOAD_METHOD",
            166 => "PRECALL",
            171 => "CALL",
            172 => "KW_NAMES",
            173 => "CALL_KW",
            _ => "OP",
        }
    } else {
        match op {
            1 => "POP_TOP",
            9 => "NOP",
            11 => "UNARY_NEGATIVE",
            12 => "UNARY_NOT",
            19 => "BINARY_POWER",
            20 => "BINARY_MULTIPLY",
            22 => "BINARY_MODULO",
            23 => "BINARY_ADD",
            24 => "BINARY_SUBTRACT",
            25 => "BINARY_SUBSCR",
            26 => "BINARY_FLOOR_DIVIDE",
            27 => "BINARY_TRUE_DIVIDE",
            55 => "INPLACE_ADD",
            56 => "INPLACE_SUBTRACT",
            60 => "STORE_SUBSCR",
            68 => "GET_ITER",
            83 => "RETURN_VALUE",
            90 => "STORE_NAME",
            93 => "FOR_ITER",
            95 => "STORE_ATTR",
            97 => "STORE_GLOBAL",
            100 => "LOAD_CONST",
            101 => "LOAD_NAME",
            102 => "BUILD_TUPLE",
            103 => "BUILD_LIST",
            104 => "BUILD_SET",
            105 => "BUILD_MAP",
            106 => "LOAD_ATTR",
            107 => "COMPARE_OP",
            108 => "IMPORT_NAME",
            109 => "IMPORT_FROM",
            110 => "JUMP_FORWARD",
            113 => "JUMP_ABSOLUTE",
            114 => "POP_JUMP_IF_FALSE",
            115 => "POP_JUMP_IF_TRUE",
            116 => "LOAD_GLOBAL",
            124 => "LOAD_FAST",
            125 => "STORE_FAST",
            130 => "RAISE_VARARGS",
            131 => "CALL_FUNCTION",
            132 => "MAKE_FUNCTION",
            141 => "CALL_FUNCTION_KW",
            144 => "EXTENDED_ARG",
            155 => "FORMAT_VALUE",
            157 => "BUILD_STRING",
            160 => "LOAD_METHOD",
            161 => "CALL_METHOD",
            _ => "OP",
        }
    }
}

fn cache_slots(major: u16, minor: u16, op: &str) -> usize {
    if major < 3 || minor < 11 {
        return 0;
    }
    match op {
        "BINARY_OP" | "COMPARE_OP" | "CONTAINS_OP" | "STORE_SUBSCR" | "PRECALL" => 1,
        "LOAD_GLOBAL" | "STORE_ATTR" => 4,
        "LOAD_ATTR" => if minor == 11 { 4 } else { 9 },
        "LOAD_METHOD" => 10,
        "BINARY_SUBSCR" => if minor == 11 { 4 } else { 1 },
        "CALL" => if minor == 11 { 4 } else { 3 },
        "FOR_ITER" => if minor >= 12 { 1 } else { 0 },
        _ => 0,
    }
}

fn format_const(obj: &MarshalObj) -> String {
    match obj {
        MarshalObj::Null | MarshalObj::None => "None".to_string(),
        MarshalObj::Bool(true) => "True".to_string(),
        MarshalObj::Bool(false) => "False".to_string(),
        MarshalObj::Int(v) => v.to_string(),
        MarshalObj::Float(v) => v.to_string(),
        MarshalObj::Str(s) => format!("{s:?}"),
        MarshalObj::Bytes(b) => format!("b<{} bytes>", b.len()),
        MarshalObj::Tuple(v) => format!("(tuple len={})", v.len()),
        MarshalObj::List(v) => format!("[list len={}]", v.len()),
        MarshalObj::Dict(v) => format!("{{dict len={}}}", v.len()),
        MarshalObj::Code(c) => format!("<code {}>", c.name),
    }
}

fn disassemble_code(
    code: &PyCode,
    major: u16,
    minor: u16,
    indent: usize,
    out: &mut String,
    code_count: &mut usize,
) {
    *code_count += 1;
    let pad = "  ".repeat(indent);
    out.push_str(&format!(
        "{pad}Code <{}> args={} locals=[{}]\n",
        code.name,
        code.arg_count,
        code.var_names.join(", ")
    ));
    let mut i = 0usize;
    while i + 1 < code.code.len() && out.len() < 256 * 1024 {
        let op = code.code[i];
        let arg = code.code[i + 1];
        let name = opcode_name(major, minor, op);
        let extra = match name {
            "LOAD_CONST" | "RETURN_CONST" => code
                .consts
                .get(arg as usize)
                .map(|c| format!(" ({})", format_const(c)))
                .unwrap_or_default(),
            "LOAD_FAST" | "STORE_FAST" | "DELETE_FAST" => code
                .var_names
                .get(arg as usize)
                .map(|s| format!(" ({s})"))
                .unwrap_or_default(),
            "LOAD_NAME" | "STORE_NAME" | "LOAD_GLOBAL" | "STORE_GLOBAL" | "LOAD_ATTR"
            | "STORE_ATTR" | "LOAD_METHOD" | "IMPORT_NAME" | "IMPORT_FROM" => code
                .names
                .get(arg as usize)
                .or_else(|| code.names.get((arg >> 1) as usize))
                .map(|s| format!(" ({s})"))
                .unwrap_or_default(),
            _ => String::new(),
        };
        if name == "OP" {
            out.push_str(&format!("{pad}  {i:4}  OP_{op:<19} {arg:3}\n"));
        } else {
            out.push_str(&format!("{pad}  {i:4}  {name:<22} {arg:3}{extra}\n"));
        }
        i += 2 + cache_slots(major, minor, name) * 2;
    }
    for c in &code.consts {
        if let MarshalObj::Code(child) = c {
            out.push('\n');
            disassemble_code(child, major, minor, indent + 1, out, code_count);
        }
    }
}

pub fn inspect_pyc_bytes(bytes: &[u8]) -> PycInspectReport {
    let err = |msg: String, magic: u16, label: &str, maj: u16, min: u16| PycInspectReport {
        ok: true,
        is_valid_pyc: false,
        magic_number: magic,
        python_version: label.to_string(),
        major: maj,
        minor: min,
        header_size: 0,
        bit_field: 0,
        timestamp_or_hash: 0,
        source_size: 0,
        module_filename: String::new(),
        module_name: String::new(),
        code_object_count: 0,
        const_count: 0,
        names: Vec::new(),
        disassembly: String::new(),
        error: Some(msg),
    };

    if bytes.len() < 12 {
        return err("File smaller than 12 bytes.".to_string(), 0, "Truncated", 0, 0);
    }
    let magic = u16::from_le_bytes([bytes[0], bytes[1]]);
    let (ver_label, maj, min) = detect_version(magic);
    if bytes[2] != 0x0D || bytes[3] != 0x0A || maj == 0 {
        return err(
            "Invalid CPython .pyc magic header.".to_string(),
            magic,
            ver_label,
            maj,
            min,
        );
    }

    let header_size = if maj == 2 {
        8
    } else if maj == 3 && min >= 7 {
        16
    } else {
        12
    };
    if bytes.len() <= header_size {
        return err(
            "Missing marshal payload after header.".to_string(),
            magic,
            ver_label,
            maj,
            min,
        );
    }
    let (bit_field, ts_or_hash, src_size) = match header_size {
        16 => (
            u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]),
            u32::from_le_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]),
            u32::from_le_bytes([bytes[12], bytes[13], bytes[14], bytes[15]]),
        ),
        12 => (
            0,
            u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]),
            u32::from_le_bytes([bytes[8], bytes[9], bytes[10], bytes[11]]),
        ),
        _ => (
            0,
            u32::from_le_bytes([bytes[4], bytes[5], bytes[6], bytes[7]]),
            0,
        ),
    };

    let mut reader = MarshalReader::new(bytes, header_size, maj, min);
    let root = match reader.read_obj(0) {
        Some(MarshalObj::Code(c)) => c,
        _ => {
            return PycInspectReport {
                ok: true,
                is_valid_pyc: false,
                magic_number: magic,
                python_version: ver_label.to_string(),
                major: maj,
                minor: min,
                header_size,
                bit_field,
                timestamp_or_hash: ts_or_hash,
                source_size: src_size,
                module_filename: String::new(),
                module_name: String::new(),
                code_object_count: 0,
                const_count: 0,
                names: Vec::new(),
                disassembly: String::new(),
                error: Some("Top-level marshal object was not a PyCodeObject.".to_string()),
            };
        }
    };

    let mut disasm = String::new();
    disasm.push_str(&format!(
        "# Python Bytecode Disassembly (Rust Core — {ver_label}, magic {magic})\n"
    ));
    disasm.push_str(&format!(
        "# File: {}  Consts: {}  Names: {}\n\n",
        root.filename,
        root.consts.len(),
        root.names.len()
    ));
    let mut code_count = 0usize;
    disassemble_code(&root, maj, min, 0, &mut disasm, &mut code_count);

    PycInspectReport {
        ok: true,
        is_valid_pyc: true,
        magic_number: magic,
        python_version: ver_label.to_string(),
        major: maj,
        minor: min,
        header_size,
        bit_field,
        timestamp_or_hash: ts_or_hash,
        source_size: src_size,
        module_filename: root.filename,
        module_name: root.name,
        code_object_count: code_count,
        const_count: root.consts.len(),
        names: root.names,
        disassembly: disasm,
        error: None,
    }
}

pub fn inspect_pyc_file(path: &str) -> PycInspectReport {
    let mut file = match File::open(path) {
        Ok(f) => f,
        Err(e) => {
            return PycInspectReport {
                ok: false,
                is_valid_pyc: false,
                magic_number: 0,
                python_version: "Unknown".to_string(),
                major: 0,
                minor: 0,
                header_size: 0,
                bit_field: 0,
                timestamp_or_hash: 0,
                source_size: 0,
                module_filename: String::new(),
                module_name: String::new(),
                code_object_count: 0,
                const_count: 0,
                names: Vec::new(),
                disassembly: String::new(),
                error: Some(format!("open error: {e}")),
            }
        }
    };
    let len = file.metadata().map(|m| m.len() as usize).unwrap_or(0);
    let mut buf = vec![0u8; len.min(MAX_PYC_BYTES)];
    let n = file.read(&mut buf).unwrap_or(0);
    buf.truncate(n);
    inspect_pyc_bytes(&buf)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_python_311_magic_and_rejects_bad_header() {
        let bad = inspect_pyc_bytes(b"not a pyc file");
        assert!(!bad.is_valid_pyc);

        let mut hdr = Vec::new();
        hdr.extend_from_slice(&3495u16.to_le_bytes()); // Python 3.11
        hdr.extend_from_slice(&[0x0D, 0x0A]);
        hdr.extend_from_slice(&0u32.to_le_bytes()); // bit_field
        hdr.extend_from_slice(&0u32.to_le_bytes()); // timestamp
        hdr.extend_from_slice(&0u32.to_le_bytes()); // source_size
        let rep = inspect_pyc_bytes(&hdr);
        assert!(!rep.is_valid_pyc);
        assert_eq!(rep.python_version, "Python 3.11");
    }
}
