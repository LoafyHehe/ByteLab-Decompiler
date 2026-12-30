use serde::Serialize;
use std::collections::HashMap;
use std::fs::File;
use std::io::Read;

const MAX_ELF_BYTES: usize = 8 * 1024 * 1024;
const SHT_SYMTAB: u32 = 2;
const SHT_STRTAB: u32 = 3;
const SHT_DYNSYM: u32 = 11;

#[derive(Serialize)]
pub struct DisasmInstruction {
    pub address: String,
    pub bytes: String,
    pub mnemonic: String,
    pub operands: String,
    pub comment: Option<String>,
}

#[derive(Serialize)]
pub struct ElfDisassemblyReport {
    pub ok: bool,
    pub arch: String,
    pub bits: u8,
    pub little_endian: bool,
    pub text_section: String,
    pub text_vaddr: u64,
    pub text_size: u64,
    pub symbol_count: usize,
    pub instruction_count: usize,
    pub instructions: Vec<DisasmInstruction>,
    pub listing: String,
    pub error: Option<String>,
}

#[derive(Clone)]
struct Section {
    name: String,
    sh_type: u32,
    sh_addr: u64,
    sh_offset: u64,
    sh_size: u64,
    sh_link: u32,
    sh_entsize: u64,
}

fn r_u16(b: &[u8], o: usize, le: bool) -> u16 {
    if le {
        u16::from_le_bytes([b[o], b[o + 1]])
    } else {
        u16::from_be_bytes([b[o], b[o + 1]])
    }
}

fn r_u32(b: &[u8], o: usize, le: bool) -> u32 {
    if le {
        u32::from_le_bytes([b[o], b[o + 1], b[o + 2], b[o + 3]])
    } else {
        u32::from_be_bytes([b[o], b[o + 1], b[o + 2], b[o + 3]])
    }
}

fn r_u64(b: &[u8], o: usize, le: bool) -> u64 {
    if le {
        u64::from_le_bytes([
            b[o], b[o + 1], b[o + 2], b[o + 3], b[o + 4], b[o + 5], b[o + 6], b[o + 7],
        ])
    } else {
        u64::from_be_bytes([
            b[o], b[o + 1], b[o + 2], b[o + 3], b[o + 4], b[o + 5], b[o + 6], b[o + 7],
        ])
    }
}

fn read_cstr(data: &[u8], off: usize, max_len: usize) -> String {
    if off >= data.len() {
        return String::new();
    }
    let end = (off + max_len).min(data.len());
    let mut cur = off;
    while cur < end && data[cur] != 0 {
        cur += 1;
    }
    String::from_utf8_lossy(&data[off..cur]).to_string()
}

fn sign_extend(val: u64, bits: u32) -> i64 {
    let shift = 64 - bits;
    ((val << shift) as i64) >> shift
}

pub fn disassemble_elf_file(path: &str, max_insns: usize) -> ElfDisassemblyReport {
    let mut f = match File::open(path) {
        Ok(file) => file,
        Err(e) => return err_report(format!("open error: {e}")),
    };
    let mut buf = Vec::new();
    if let Err(e) = (&mut f).take(MAX_ELF_BYTES as u64).read_to_end(&mut buf) {
        return err_report(format!("read error: {e}"));
    }
    disassemble_elf_bytes(&buf, max_insns)
}

pub fn disassemble_elf_bytes(bytes: &[u8], max_insns: usize) -> ElfDisassemblyReport {
    if bytes.len() < 52 || &bytes[0..4] != b"\x7fELF" {
        return err_report("not a valid ELF binary".to_string());
    }
    let ei_class = bytes[4];
    let is_64 = ei_class == 2;
    if ei_class != 1 && ei_class != 2 {
        return err_report(format!("unsupported ELF class {ei_class}"));
    }
    if is_64 && bytes.len() < 64 {
        return err_report("truncated ELF64 header".to_string());
    }
    let le = bytes[5] == 1;
    let e_machine = r_u16(bytes, 18, le);
    let arch_name = match e_machine {
        183 => "ARM64 (AArch64)",
        40 => "ARM32",
        62 => "x86_64",
        3 => "x86 (i386)",
        _ => "Unknown",
    };

    let (e_shoff, e_shentsize, e_shnum, e_shstrndx) = if is_64 {
        (
            r_u64(bytes, 40, le),
            r_u16(bytes, 58, le) as usize,
            r_u16(bytes, 60, le) as usize,
            r_u16(bytes, 62, le) as usize,
        )
    } else {
        (
            r_u32(bytes, 32, le) as u64,
            r_u16(bytes, 46, le) as usize,
            r_u16(bytes, 48, le) as usize,
            r_u16(bytes, 50, le) as usize,
        )
    };

    let min_sh = if is_64 { 64 } else { 40 };
    if e_shoff == 0
        || e_shnum == 0
        || e_shnum > 1024
        || e_shentsize < min_sh
        || (e_shoff as usize).saturating_add(e_shnum * e_shentsize) > bytes.len()
    {
        return err_report(format!(
            "section table missing or out of bounds for {arch_name}"
        ));
    }

    let mut raw_sections = Vec::with_capacity(e_shnum);
    for i in 0..e_shnum {
        let base = e_shoff as usize + i * e_shentsize;
        let name_off = r_u32(bytes, base, le) as usize;
        let sh_type = r_u32(bytes, base + 4, le);
        let (sh_addr, sh_offset, sh_size, sh_link, sh_entsize) = if is_64 {
            (
                r_u64(bytes, base + 16, le),
                r_u64(bytes, base + 24, le),
                r_u64(bytes, base + 32, le),
                r_u32(bytes, base + 40, le),
                r_u64(bytes, base + 56, le),
            )
        } else {
            (
                r_u32(bytes, base + 12, le) as u64,
                r_u32(bytes, base + 16, le) as u64,
                r_u32(bytes, base + 20, le) as u64,
                r_u32(bytes, base + 24, le),
                r_u32(bytes, base + 36, le) as u64,
            )
        };
        raw_sections.push((name_off, sh_type, sh_addr, sh_offset, sh_size, sh_link, sh_entsize));
    }

    let shstr_bounds = raw_sections.get(e_shstrndx).and_then(|s| {
        let off = s.3 as usize;
        let end = off.saturating_add(s.4 as usize).min(bytes.len());
        if off < end { Some((off, end)) } else { None }
    });

    let sections: Vec<Section> = raw_sections
        .into_iter()
        .map(|(name_off, sh_type, sh_addr, sh_offset, sh_size, sh_link, sh_entsize)| {
            let name = match shstr_bounds {
                Some((s, e)) => read_cstr(&bytes[s..e], name_off, 128),
                None => String::new(),
            };
            Section {
                name,
                sh_type,
                sh_addr,
                sh_offset,
                sh_size,
                sh_link,
                sh_entsize,
            }
        })
        .collect();

    // Build virtual address -> symbol name map from .symtab & .dynsym
    let mut syms: HashMap<u64, String> = HashMap::new();
    for sec in &sections {
        if sec.sh_type != SHT_SYMTAB && sec.sh_type != SHT_DYNSYM {
            continue;
        }
        let str_sec = match sections.get(sec.sh_link as usize) {
            Some(s) if s.sh_type == SHT_STRTAB || s.name.contains("str") => s,
            _ => continue,
        };
        let str_off = str_sec.sh_offset as usize;
        let str_end = str_off.saturating_add(str_sec.sh_size as usize).min(bytes.len());
        if str_off >= str_end {
            continue;
        }
        let ent = if sec.sh_entsize > 0 {
            sec.sh_entsize as usize
        } else if is_64 {
            24
        } else {
            16
        };
        let sym_off = sec.sh_offset as usize;
        let sym_end = sym_off.saturating_add(sec.sh_size as usize).min(bytes.len());
        let mut pos = sym_off;
        while pos + ent <= sym_end && syms.len() < 8192 {
            let (st_name, st_value) = if is_64 {
                (r_u32(bytes, pos, le) as usize, r_u64(bytes, pos + 8, le))
            } else {
                (r_u32(bytes, pos, le) as usize, r_u32(bytes, pos + 4, le) as u64)
            };
            if st_name > 0 && st_value != 0 {
                let sname = read_cstr(&bytes[str_off..str_end], st_name, 160);
                if !sname.is_empty() {
                    syms.entry(st_value).or_insert(sname);
                }
            }
            pos += ent;
        }
    }

    // Also map .rodata strings by virtual address for xrefs
    let mut ro_strings: HashMap<u64, String> = HashMap::new();
    if let Some(ro) = sections.iter().find(|s| s.name == ".rodata") {
        let start = ro.sh_offset as usize;
        let end = start.saturating_add(ro.sh_size as usize).min(bytes.len());
        let mut i = start;
        while i < end && ro_strings.len() < 2048 {
            if bytes[i].is_ascii_graphic() || bytes[i] == b' ' {
                let s = read_cstr(bytes, i, 96.min(end - i));
                if s.len() >= 4 {
                    let vaddr = ro.sh_addr + (i - start) as u64;
                    ro_strings.insert(vaddr, s.clone());
                }
                i += s.len() + 1;
            } else {
                i += 1;
            }
        }
    }

    let text_sec = sections
        .iter()
        .find(|s| s.name == ".text" && s.sh_size > 0)
        .or_else(|| sections.iter().find(|s| s.name == ".plt" && s.sh_size > 0));

    let text = match text_sec {
        Some(s) => s,
        None => return err_report(format!("no .text or .plt code section found in {arch_name}")),
    };

    let code_start = text.sh_offset as usize;
    let code_end = code_start.saturating_add(text.sh_size as usize).min(bytes.len());
    if code_start >= code_end {
        return err_report("code section lies beyond read cap".to_string());
    }

    let code = &bytes[code_start..code_end];
    let cap = max_insns.clamp(1, 2000);
    let insns = match e_machine {
        183 => disasm_aarch64(code, text.sh_addr, le, cap, &syms, &ro_strings),
        40 => disasm_arm32(code, text.sh_addr, le, cap, &syms),
        62 => disasm_x86_64(code, text.sh_addr, cap, &syms),
        _ => disasm_hex_words(code, text.sh_addr, le, cap),
    };

    let mut listing = String::with_capacity(insns.len() * 48);
    for insn in &insns {
        if let Some(sym) = u64::from_str_radix(insn.address.trim_start_matches("0x"), 16)
            .ok()
            .and_then(|addr| syms.get(&addr))
        {
            listing.push_str(&format!("\n<{sym}>:\n"));
        }
        listing.push_str(&format!(
            "  {}: {:<12} {:<8} {}",
            insn.address, insn.bytes, insn.mnemonic, insn.operands
        ));
        if let Some(c) = &insn.comment {
            listing.push_str(&format!("  ; {c}"));
        }
        listing.push('\n');
    }

    ElfDisassemblyReport {
        ok: true,
        arch: arch_name.to_string(),
        bits: if is_64 { 64 } else { 32 },
        little_endian: le,
        text_section: text.name.clone(),
        text_vaddr: text.sh_addr,
        text_size: text.sh_size,
        symbol_count: syms.len(),
        instruction_count: insns.len(),
        instructions: insns,
        listing,
        error: None,
    }
}

fn arm64_reg(idx: u32, is64: bool, zr_is_sp: bool) -> String {
    if idx == 31 {
        return if zr_is_sp {
            if is64 { "sp".into() } else { "wsp".into() }
        } else {
            if is64 { "xzr".into() } else { "wzr".into() }
        };
    }
    if is64 {
        format!("x{idx}")
    } else {
        format!("w{idx}")
    }
}

fn aarch64_cond(code: u32) -> &'static str {
    match code & 0xF {
        0x0 => "eq",
        0x1 => "ne",
        0x2 => "hs",
        0x3 => "lo",
        0x4 => "mi",
        0x5 => "pl",
        0x6 => "vs",
        0x7 => "vc",
        0x8 => "hi",
        0x9 => "ls",
        0xA => "ge",
        0xB => "lt",
        0xC => "gt",
        0xD => "le",
        0xE => "al",
        _ => "nv",
    }
}

fn disasm_aarch64(
    code: &[u8],
    base_addr: u64,
    le: bool,
    max_insns: usize,
    syms: &HashMap<u64, String>,
    _ro_strings: &HashMap<u64, String>,
) -> Vec<DisasmInstruction> {
    let mut out = Vec::new();
    let mut off = 0usize;
    while off + 4 <= code.len() && out.len() < max_insns {
        let w = r_u32(code, off, le);
        let addr = base_addr + off as u64;
        let bytes_hex = format!("{:08x}", w);
        let (mnemonic, operands, comment) = if w == 0xD503_201F {
            ("nop".into(), String::new(), None)
        } else if w == 0xD65F_03C0 {
            ("ret".into(), String::new(), None)
        } else if (w & 0xFFFF_FC1F) == 0xD65F_0000 {
            let rn = (w >> 5) & 0x1F;
            ("ret".into(), arm64_reg(rn, true, false), None)
        } else if (w & 0xFFFF_FC1F) == 0xD61F_0000 {
            ("br".into(), arm64_reg((w >> 5) & 0x1F, true, false), None)
        } else if (w & 0xFFFF_FC1F) == 0xD63F_0000 {
            ("blr".into(), arm64_reg((w >> 5) & 0x1F, true, false), None)
        } else if (w & 0xFFE0_001F) == 0xD400_0001 {
            let imm16 = (w >> 5) & 0xFFFF;
            ("svc".into(), format!("#{imm16:#x}"), None)
        } else if (w & 0x7C00_0000) == 0x1400_0000 {
            let link = (w >> 31) & 1 == 1;
            let imm26 = sign_extend((w & 0x03FF_FFFF) as u64, 26) << 2;
            let target = (addr as i64).wrapping_add(imm26) as u64;
            let sym = syms.get(&target).cloned();
            (
                if link { "bl" } else { "b" }.into(),
                format!("0x{target:x}"),
                sym,
            )
        } else if (w & 0xFF00_0010) == 0x5400_0000 {
            let imm19 = sign_extend(((w >> 5) & 0x7FFFF) as u64, 19) << 2;
            let target = (addr as i64).wrapping_add(imm19) as u64;
            let cond = aarch64_cond(w & 0xF);
            (
                format!("b.{cond}"),
                format!("0x{target:x}"),
                syms.get(&target).cloned(),
            )
        } else if (w & 0x7E00_0000) == 0x3400_0000 {
            let sf = (w >> 31) & 1 == 1;
            let op = (w >> 24) & 1 == 1;
            let rt = w & 0x1F;
            let imm19 = sign_extend(((w >> 5) & 0x7FFFF) as u64, 19) << 2;
            let target = (addr as i64).wrapping_add(imm19) as u64;
            (
                if op { "cbnz" } else { "cbz" }.into(),
                format!("{}, 0x{target:x}", arm64_reg(rt, sf, false)),
                syms.get(&target).cloned(),
            )
        } else if (w & 0x1F00_0000) == 0x1000_0000 {
            let is_adrp = (w >> 31) & 1 == 1;
            let rd = w & 0x1F;
            let immlo = ((w >> 29) & 0x3) as u64;
            let immhi = ((w >> 5) & 0x7FFFF) as u64;
            let imm = sign_extend((immhi << 2) | immlo, 21);
            let target = if is_adrp {
                ((addr & !0xFFF) as i64).wrapping_add(imm << 12) as u64
            } else {
                (addr as i64).wrapping_add(imm) as u64
            };
            (
                if is_adrp { "adrp" } else { "adr" }.into(),
                format!("{}, 0x{target:x}", arm64_reg(rd, true, false)),
                syms.get(&target).cloned(),
            )
        } else if (w & 0x1F80_0000) == 0x1100_0000 {
            let sf = (w >> 31) & 1 == 1;
            let op = (w >> 30) & 1 == 1;
            let sh = (w >> 22) & 1 == 1;
            let imm12 = ((w >> 10) & 0xFFF) << if sh { 12 } else { 0 };
            let rn = (w >> 5) & 0x1F;
            let rd = w & 0x1F;
            (
                if op { "sub" } else { "add" }.into(),
                format!(
                    "{}, {}, #{imm12:#x}",
                    arm64_reg(rd, sf, true),
                    arm64_reg(rn, sf, true)
                ),
                None,
            )
        } else if (w & 0x1F80_0000) == 0x1280_0000 {
            let sf = (w >> 31) & 1 == 1;
            let opc = (w >> 29) & 0x3;
            let hw = (w >> 21) & 0x3;
            let imm16 = (w >> 5) & 0xFFFF;
            let rd = w & 0x1F;
            let mnem = match opc {
                0 => "movn",
                2 => "movz",
                3 => "movk",
                _ => "mov?",
            };
            let shift_str = if hw > 0 {
                format!(", lsl #{}", hw * 16)
            } else {
                String::new()
            };
            (
                mnem.into(),
                format!("{}, #{imm16:#x}{shift_str}", arm64_reg(rd, sf, false)),
                None,
            )
        } else if (w & 0x7FE0_FFE0) == 0x2A00_03E0 {
            let sf = (w >> 31) & 1 == 1;
            let rm = (w >> 16) & 0x1F;
            let rd = w & 0x1F;
            (
                "mov".into(),
                format!("{}, {}", arm64_reg(rd, sf, false), arm64_reg(rm, sf, false)),
                None,
            )
        } else if (w & 0x3B00_0000) == 0x3900_0000 {
            let size = (w >> 30) & 0x3;
            let is_load = ((w >> 22) & 1) == 1;
            let imm12 = ((w >> 10) & 0xFFF) << size;
            let rn = (w >> 5) & 0x1F;
            let rt = w & 0x1F;
            let is64 = size == 3;
            (
                if is_load { "ldr" } else { "str" }.into(),
                format!(
                    "{}, [{}, #{imm12:#x}]",
                    arm64_reg(rt, is64, false),
                    arm64_reg(rn, true, true)
                ),
                None,
            )
        } else if (w & 0x3A00_0000) == 0x2800_0000 {
            let is64 = (w >> 31) & 1 == 1;
            let is_load = (w >> 22) & 1 == 1;
            let rt = w & 0x1F;
            let rt2 = (w >> 10) & 0x1F;
            let rn = (w >> 5) & 0x1F;
            let scale = if is64 { 8 } else { 4 };
            let imm7 = sign_extend(((w >> 15) & 0x7F) as u64, 7) * scale;
            (
                if is_load { "ldp" } else { "stp" }.into(),
                format!(
                    "{}, {}, [{}, #{imm7}]",
                    arm64_reg(rt, is64, false),
                    arm64_reg(rt2, is64, false),
                    arm64_reg(rn, true, true)
                ),
                None,
            )
        } else {
            (".word".into(), format!("0x{w:08x}"), None)
        };

        out.push(DisasmInstruction {
            address: format!("0x{addr:08x}"),
            bytes: bytes_hex,
            mnemonic,
            operands,
            comment,
        });
        off += 4;
    }
    out
}

fn disasm_arm32(
    code: &[u8],
    base_addr: u64,
    le: bool,
    max_insns: usize,
    syms: &HashMap<u64, String>,
) -> Vec<DisasmInstruction> {
    let mut out = Vec::new();
    let mut off = 0usize;
    while off + 4 <= code.len() && out.len() < max_insns {
        let w = r_u32(code, off, le);
        let addr = base_addr + off as u64;
        let (mnem, ops, comment) = if w == 0xE1A0_0000 {
            ("nop".into(), String::new(), None)
        } else if w == 0xE12F_FF1E {
            ("bx".into(), "lr".into(), None)
        } else if (w & 0x0F00_0000) == 0x0F00_0000 {
            ("svc".into(), format!("#{:#x}", w & 0x00FF_FFFF), None)
        } else if (w & 0x0E00_0000) == 0x0A00_0000 {
            let link = (w >> 24) & 1 == 1;
            let imm24 = sign_extend((w & 0x00FF_FFFF) as u64, 24) << 2;
            let target = ((addr + 8) as i64).wrapping_add(imm24) as u64;
            (
                if link { "bl" } else { "b" }.into(),
                format!("0x{target:x}"),
                syms.get(&target).cloned(),
            )
        } else if (w & 0x0FE0_0000) == 0x03A0_0000 {
            let rd = (w >> 12) & 0xF;
            let imm8 = w & 0xFF;
            ("mov".into(), format!("r{rd}, #{imm8:#x}"), None)
        } else if (w & 0x0FEF_0000) == 0x0280_0000 || (w & 0x0FEF_0000) == 0x0240_0000 {
            let sub = ((w >> 22) & 1) == 1;
            let rn = (w >> 16) & 0xF;
            let rd = (w >> 12) & 0xF;
            let imm8 = w & 0xFF;
            (
                if sub { "sub" } else { "add" }.into(),
                format!("r{rd}, r{rn}, #{imm8:#x}"),
                None,
            )
        } else if (w & 0x0E50_0000) == 0x0410_0000 || (w & 0x0E50_0000) == 0x0400_0000 {
            let load = ((w >> 20) & 1) == 1;
            let rn = (w >> 16) & 0xF;
            let rt = (w >> 12) & 0xF;
            let off12 = w & 0xFFF;
            (
                if load { "ldr" } else { "str" }.into(),
                format!("r{rt}, [r{rn}, #{off12:#x}]"),
                None,
            )
        } else {
            (".word".into(), format!("0x{w:08x}"), None)
        };
        out.push(DisasmInstruction {
            address: format!("0x{addr:08x}"),
            bytes: format!("{:08x}", w),
            mnemonic: mnem,
            operands: ops,
            comment,
        });
        off += 4;
    }
    out
}

fn x64_reg64(idx: u8) -> &'static str {
    match idx & 15 {
        0 => "rax",
        1 => "rcx",
        2 => "rdx",
        3 => "rbx",
        4 => "rsp",
        5 => "rbp",
        6 => "rsi",
        7 => "rdi",
        8 => "r8",
        9 => "r9",
        10 => "r10",
        11 => "r11",
        12 => "r12",
        13 => "r13",
        14 => "r14",
        _ => "r15",
    }
}

fn x64_cc(cc: u8) -> &'static str {
    match cc & 0xF {
        0x0 => "jo",
        0x1 => "jno",
        0x2 => "jb",
        0x3 => "jae",
        0x4 => "je",
        0x5 => "jne",
        0x6 => "jbe",
        0x7 => "ja",
        0x8 => "js",
        0x9 => "jns",
        0xA => "jp",
        0xB => "jnp",
        0xC => "jl",
        0xD => "jge",
        0xE => "jle",
        _ => "jg",
    }
}

fn disasm_x86_64(
    code: &[u8],
    base_addr: u64,
    max_insns: usize,
    syms: &HashMap<u64, String>,
) -> Vec<DisasmInstruction> {
    let mut out = Vec::new();
    let mut off = 0usize;
    while off < code.len() && out.len() < max_insns {
        let start = off;
        let addr = base_addr + off as u64;

        // endbr64
        if off + 4 <= code.len() && code[off..off + 4] == [0xF3, 0x0F, 0x1E, 0xFA] {
            off += 4;
            push_x64(&mut out, addr, &code[start..off], "endbr64", "", None);
            continue;
        }

        let mut rex: Option<u8> = None;
        if code[off] >= 0x40 && code[off] <= 0x4F {
            rex = Some(code[off]);
            off += 1;
            if off >= code.len() {
                push_x64(&mut out, addr, &code[start..off], ".byte", &format!("0x{:02x}", code[start]), None);
                break;
            }
        }

        let op = code[off];
        let rex_b = rex.map(|r| (r & 1) << 3).unwrap_or(0);
        let rex_r = rex.map(|r| ((r >> 2) & 1) << 3).unwrap_or(0);
        let rex_w = rex.map(|r| (r & 8) != 0).unwrap_or(false);

        match op {
            0x90 => {
                off += 1;
                push_x64(&mut out, addr, &code[start..off], "nop", "", None);
            }
            0xC3 => {
                off += 1;
                push_x64(&mut out, addr, &code[start..off], "ret", "", None);
            }
            0xCC => {
                off += 1;
                push_x64(&mut out, addr, &code[start..off], "int3", "", None);
            }
            0x50..=0x57 => {
                off += 1;
                let reg = x64_reg64((op - 0x50) | rex_b);
                push_x64(&mut out, addr, &code[start..off], "push", reg, None);
            }
            0x58..=0x5F => {
                off += 1;
                let reg = x64_reg64((op - 0x58) | rex_b);
                push_x64(&mut out, addr, &code[start..off], "pop", reg, None);
            }
            0xE8 | 0xE9 if off + 5 <= code.len() => {
                let rel = i32::from_le_bytes([code[off + 1], code[off + 2], code[off + 3], code[off + 4]]) as i64;
                off += 5;
                let target = (base_addr as i64 + off as i64).wrapping_add(rel) as u64;
                let mnem = if op == 0xE8 { "call" } else { "jmp" };
                push_x64(&mut out, addr, &code[start..off], mnem, &format!("0x{target:x}"), syms.get(&target).cloned());
            }
            0xEB if off + 2 <= code.len() => {
                let rel = (code[off + 1] as i8) as i64;
                off += 2;
                let target = (base_addr as i64 + off as i64).wrapping_add(rel) as u64;
                push_x64(&mut out, addr, &code[start..off], "jmp", &format!("0x{target:x}"), syms.get(&target).cloned());
            }
            0x70..=0x7F if off + 2 <= code.len() => {
                let rel = (code[off + 1] as i8) as i64;
                off += 2;
                let target = (base_addr as i64 + off as i64).wrapping_add(rel) as u64;
                push_x64(&mut out, addr, &code[start..off], x64_cc(op - 0x70), &format!("0x{target:x}"), syms.get(&target).cloned());
            }
            0xB8..=0xBF if rex_w && off + 9 <= code.len() => {
                let imm = u64::from_le_bytes([
                    code[off + 1], code[off + 2], code[off + 3], code[off + 4],
                    code[off + 5], code[off + 6], code[off + 7], code[off + 8],
                ]);
                off += 9;
                let reg = x64_reg64((op - 0xB8) | rex_b);
                push_x64(&mut out, addr, &code[start..off], "movabs", &format!("{reg}, 0x{imm:x}"), None);
            }
            0xB8..=0xBF if !rex_w && off + 5 <= code.len() => {
                let imm = r_u32(code, off + 1, true);
                off += 5;
                let reg = x64_reg64((op - 0xB8) | rex_b);
                push_x64(&mut out, addr, &code[start..off], "mov", &format!("{reg}, 0x{imm:x}"), None);
            }
            0x0F if off + 2 <= code.len() => {
                let op2 = code[off + 1];
                if op2 == 0x05 {
                    off += 2;
                    push_x64(&mut out, addr, &code[start..off], "syscall", "", None);
                } else if (0x80..=0x8F).contains(&op2) && off + 6 <= code.len() {
                    let rel = i32::from_le_bytes([code[off + 2], code[off + 3], code[off + 4], code[off + 5]]) as i64;
                    off += 6;
                    let target = (base_addr as i64 + off as i64).wrapping_add(rel) as u64;
                    push_x64(&mut out, addr, &code[start..off], x64_cc(op2 - 0x80), &format!("0x{target:x}"), syms.get(&target).cloned());
                } else {
                    off += 2;
                    push_x64(&mut out, addr, &code[start..off], ".word", &format!("0x0f{op2:02x}"), None);
                }
            }
            0x89 | 0x8B | 0x8D | 0x31 | 0x39 | 0x01 | 0x29 if off + 2 <= code.len() => {
                let modrm = code[off + 1];
                let md = (modrm >> 6) & 3;
                let reg = ((modrm >> 3) & 7) | rex_r;
                let rm = (modrm & 7) | rex_b;
                if md == 3 {
                    off += 2;
                    let mnem = match op {
                        0x89 | 0x8B => "mov",
                        0x31 => "xor",
                        0x39 => "cmp",
                        0x01 => "add",
                        0x29 => "sub",
                        _ => "lea",
                    };
                    let ops_str = if op == 0x8B {
                        format!("{}, {}", x64_reg64(reg), x64_reg64(rm))
                    } else {
                        format!("{}, {}", x64_reg64(rm), x64_reg64(reg))
                    };
                    push_x64(&mut out, addr, &code[start..off], mnem, &ops_str, None);
                } else if md == 0 && (modrm & 7) == 5 && off + 6 <= code.len() {
                    let disp = i32::from_le_bytes([code[off + 2], code[off + 3], code[off + 4], code[off + 5]]) as i64;
                    off += 6;
                    let rip_target = (base_addr as i64 + off as i64).wrapping_add(disp) as u64;
                    let mnem = if op == 0x8D { "lea" } else { "mov" };
                    push_x64(
                        &mut out,
                        addr,
                        &code[start..off],
                        mnem,
                        &format!("{}, [rip+0x{disp:x}]", x64_reg64(reg)),
                        Some(format!("0x{rip_target:x}")),
                    );
                } else {
                    off += 2;
                    push_x64(&mut out, addr, &code[start..off], ".bytes", &format!("op={op:02x} modrm={modrm:02x}"), None);
                }
            }
            _ => {
                off += 1;
                push_x64(&mut out, addr, &code[start..off], ".byte", &format!("0x{:02x}", op), None);
            }
        }
    }
    out
}

fn push_x64(
    out: &mut Vec<DisasmInstruction>,
    addr: u64,
    raw: &[u8],
    mnem: &str,
    ops: &str,
    comment: Option<String>,
) {
    let bytes: String = raw.iter().map(|b| format!("{b:02x}")).collect();
    out.push(DisasmInstruction {
        address: format!("0x{addr:08x}"),
        bytes,
        mnemonic: mnem.to_string(),
        operands: ops.to_string(),
        comment,
    });
}

fn disasm_hex_words(code: &[u8], base_addr: u64, le: bool, max_insns: usize) -> Vec<DisasmInstruction> {
    let mut out = Vec::new();
    let mut off = 0usize;
    while off + 4 <= code.len() && out.len() < max_insns {
        let w = r_u32(code, off, le);
        out.push(DisasmInstruction {
            address: format!("0x{:08x}", base_addr + off as u64),
            bytes: format!("{w:08x}"),
            mnemonic: ".word".to_string(),
            operands: format!("0x{w:08x}"),
            comment: None,
        });
        off += 4;
    }
    out
}

fn err_report(msg: String) -> ElfDisassemblyReport {
    ElfDisassemblyReport {
        ok: false,
        arch: String::new(),
        bits: 0,
        little_endian: true,
        text_section: String::new(),
        text_vaddr: 0,
        text_size: 0,
        symbol_count: 0,
        instruction_count: 0,
        instructions: Vec::new(),
        listing: String::new(),
        error: Some(msg),
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn build_minimal_elf64(e_machine: u16, code: &[u8]) -> Vec<u8> {
        // Layout:
        // 0..64: Elf64_Ehdr
        // 64..128: .text bytes (padded)
        // 128..160: .shstrtab ("\0.text\0.shstrtab\0")
        // 160..352: 3 Elf64_Shdr (null, .text, .shstrtab)
        let text_off = 64usize;
        let shstr = b"\0.text\0.shstrtab\0";
        let shstr_off = text_off + code.len();
        let sh_off = shstr_off + shstr.len();
        let total = sh_off + 3 * 64;
        let mut buf = vec![0u8; total];

        buf[0..4].copy_from_slice(b"\x7fELF");
        buf[4] = 2; // ELF64
        buf[5] = 1; // LE
        buf[6] = 1;
        buf[16..18].copy_from_slice(&3u16.to_le_bytes()); // ET_DYN
        buf[18..20].copy_from_slice(&e_machine.to_le_bytes());
        buf[20..24].copy_from_slice(&1u32.to_le_bytes());
        buf[40..48].copy_from_slice(&(sh_off as u64).to_le_bytes());
        buf[52..54].copy_from_slice(&64u16.to_le_bytes());
        buf[58..60].copy_from_slice(&64u16.to_le_bytes());
        buf[60..62].copy_from_slice(&3u16.to_le_bytes());
        buf[62..64].copy_from_slice(&2u16.to_le_bytes());

        buf[text_off..text_off + code.len()].copy_from_slice(code);
        buf[shstr_off..shstr_off + shstr.len()].copy_from_slice(shstr);

        // Shdr 1: .text
        let s1 = sh_off + 64;
        buf[s1..s1 + 4].copy_from_slice(&1u32.to_le_bytes());
        buf[s1 + 4..s1 + 8].copy_from_slice(&1u32.to_le_bytes()); // SHT_PROGBITS
        buf[s1 + 16..s1 + 24].copy_from_slice(&0x1000u64.to_le_bytes());
        buf[s1 + 24..s1 + 32].copy_from_slice(&(text_off as u64).to_le_bytes());
        buf[s1 + 32..s1 + 40].copy_from_slice(&(code.len() as u64).to_le_bytes());

        // Shdr 2: .shstrtab
        let s2 = sh_off + 128;
        buf[s2..s2 + 4].copy_from_slice(&7u32.to_le_bytes());
        buf[s2 + 4..s2 + 8].copy_from_slice(&3u32.to_le_bytes()); // SHT_STRTAB
        buf[s2 + 24..s2 + 32].copy_from_slice(&(shstr_off as u64).to_le_bytes());
        buf[s2 + 32..s2 + 40].copy_from_slice(&(shstr.len() as u64).to_le_bytes());

        buf
    }

    #[test]
    fn disassembles_aarch64_text_section() {
        let mut code = Vec::new();
        // movz x0, #0x42  (0xD2800840)
        code.extend_from_slice(&0xD280_0840u32.to_le_bytes());
        // bl +8 (offset 2 insns = 0x94000002)
        code.extend_from_slice(&0x9400_0002u32.to_le_bytes());
        // nop
        code.extend_from_slice(&0xD503_201Fu32.to_le_bytes());
        // ret
        code.extend_from_slice(&0xD65F_03C0u32.to_le_bytes());

        let elf = build_minimal_elf64(183, &code);
        let rep = disassemble_elf_bytes(&elf, 64);
        assert!(rep.ok);
        assert_eq!(rep.arch, "ARM64 (AArch64)");
        assert_eq!(rep.instructions.len(), 4);
        assert_eq!(rep.instructions[0].mnemonic, "movz");
        assert!(rep.instructions[0].operands.contains("x0"));
        assert_eq!(rep.instructions[1].mnemonic, "bl");
        assert_eq!(rep.instructions[2].mnemonic, "nop");
        assert_eq!(rep.instructions[3].mnemonic, "ret");
    }

    #[test]
    fn disassembles_x86_64_text_section() {
        let code = [
            0xF3, 0x0F, 0x1E, 0xFA, // endbr64
            0x55,                   // push rbp
            0x48, 0x89, 0xE5,       // mov rbp, rsp
            0x5D,                   // pop rbp
            0xC3,                   // ret
        ];
        let elf = build_minimal_elf64(62, &code);
        let rep = disassemble_elf_bytes(&elf, 64);
        assert!(rep.ok);
        assert_eq!(rep.arch, "x86_64");
        assert_eq!(rep.instructions.len(), 5);
        assert_eq!(rep.instructions[0].mnemonic, "endbr64");
        assert_eq!(rep.instructions[1].mnemonic, "push");
        assert_eq!(rep.instructions[2].mnemonic, "mov");
        assert_eq!(rep.instructions[4].mnemonic, "ret");
    }
}
