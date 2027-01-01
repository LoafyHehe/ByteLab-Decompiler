const std = @import("std");

// Zero-allocation Zig kernel for ByteLab v0.0.4:
// 1. Magic-byte header classification
// 2. Zero-alloc ARM64 (AArch64) 32-bit instruction category/mnemonic classifier
// 3. Deterministic 16M scan benchmark (exact parity with Rust/C++20)

export fn bytelab_zig_abi_version() callconv(.C) u32 {
    return 1;
}

export fn bytelab_zig_triage_magic(b0: u8, b1: u8, b2: u8, b3: u8) callconv(.C) u32 {
    if (b0 == 0x64 and b1 == 0x65 and b2 == 0x78 and b3 == 0x0A) return 1; // DEX
    if (b0 == 0x7F and b1 == 0x45 and b2 == 0x4C and b3 == 0x46) return 2; // ELF
    if (b0 == 0x4D and b1 == 0x5A) return 3; // PE
    if (b0 == 0xCF and b1 == 0xFA and b2 == 0xED and b3 == 0xFE) return 4; // MACH-O64
    if (b0 == 0x50 and b1 == 0x4B and b2 == 0x03 and b3 == 0x04) return 5; // ZIP/APK
    if (b0 == 0x47 and b1 == 0x44 and b2 == 0x50 and b3 == 0x43) return 6; // GDPC
    if (b0 == 0x47 and b1 == 0x44 and b2 == 0x53 and b3 == 0x43) return 7; // GDSC
    if (b0 == 0x52 and b1 == 0x53 and b2 == 0x52 and b3 == 0x43) return 8; // RSRC
    if (b0 == 0x47 and b1 == 0x53 and b2 == 0x54 and b3 == 0x32) return 9; // GST2
    if (b0 == 0x00 and b1 == 0x61 and b2 == 0x73 and b3 == 0x6D) return 10; // WASM
    if (b0 == 0x1B and b1 == 0x4C and b2 == 0x75 and b3 == 0x61) return 11; // LUA
    if (b0 == 0x43 and b1 == 0x57 and b2 == 0x53) return 12; // SWF-CWS
    if (b0 == 0x89 and b1 == 0x50 and b2 == 0x4E and b3 == 0x47) return 13; // PNG
    if (b0 == 0x4F and b1 == 0x67 and b2 == 0x67 and b3 == 0x53) return 14; // OGG
    return 0;
}

// Returns packed opcode classification code:
// 1=NOP, 2=RET, 3=BL, 4=B, 5=B.COND, 6=CBZ/CBNZ, 7=SVC, 8=BRK,
// 9=ADRP, 10=ADR, 11=BR/BLR, 12=STP/LDP, 13=LDR/STR, 14=ADD/SUB, 15=MOV, 0=DATA
export fn bytelab_zig_decode_arm64_insn(insn: u32) callconv(.C) u32 {
    if (insn == 0xD503201F) return 1; // NOP
    if ((insn & 0xFFFFFC1F) == 0xD65F0000) return 2; // RET
    if ((insn & 0xFC000000) == 0x94000000) return 3; // BL
    if ((insn & 0xFC000000) == 0x14000000) return 4; // B
    if ((insn & 0xFF000010) == 0x54000000) return 5; // B.cond
    if ((insn & 0x7E000000) == 0x34000000) return 6; // CBZ/CBNZ
    if ((insn & 0xFFE0001F) == 0xD4000001) return 7; // SVC
    if ((insn & 0xFFE0001F) == 0xD4200000) return 8; // BRK
    if ((insn & 0x9F000000) == 0x90000000) return 9; // ADRP
    if ((insn & 0x9F000000) == 0x10000000) return 10; // ADR
    if ((insn & 0xFEFFF800) == 0xD61F0000 or (insn & 0xFEFFF800) == 0xD63F0000) return 11; // BR/BLR
    if ((insn & 0x3A000000) == 0x28000000) return 12; // STP/LDP
    if ((insn & 0x3B000000) == 0x39000000 or (insn & 0x3B000000) == 0x38000000) return 13; // LDR/STR
    if ((insn & 0x1F000000) == 0x11000000) return 14; // ADD/SUB imm
    if ((insn & 0x1F800000) == 0x12800000 or (insn & 0x7F800000) == 0x52800000) return 15; // MOVZ/MOVN
    return 0;
}

inline fn lcgNext(state: u32) u32 {
    const s: u64 = state;
    return @truncate(((s *% 1664525) +% 1013904223) & 0xFFFFFFFF);
}

export fn bytelab_zig_scan_packed(iterations: u64) callconv(.C) u64 {
    var state: u32 = 0x1AB00004;
    var checksum: u32 = 0;
    var hits: u64 = 0;
    var b0: u8 = 0;
    var b1: u8 = 0;
    var b2: u8 = 0;
    var b3: u8 = 0;

    var i: u64 = 0;
    while (i < iterations) : (i += 1) {
        state = lcgNext(state);
        const byte_val: u8 = @truncate((state >> 16) & 0xFF);
        b0 = b1;
        b1 = b2;
        b2 = b3;
        b3 = byte_val;
        checksum +%= byte_val;
        if (bytelab_zig_triage_magic(b0, b1, b2, b3) != 0) {
            hits += 1;
        }
    }

    return (hits << 32) | @as(u64, checksum);
}

test "bytelab_zig magic triage and arm64 decoder" {
    try std.testing.expectEqual(@as(u32, 1), bytelab_zig_abi_version());
    try std.testing.expectEqual(@as(u32, 1), bytelab_zig_triage_magic(0x64, 0x65, 0x78, 0x0A));
    try std.testing.expectEqual(@as(u32, 2), bytelab_zig_triage_magic(0x7F, 0x45, 0x4C, 0x46));
    try std.testing.expectEqual(@as(u32, 6), bytelab_zig_triage_magic(0x47, 0x44, 0x50, 0x43));
    try std.testing.expectEqual(@as(u32, 1), bytelab_zig_decode_arm64_insn(0xD503201F)); // NOP
    try std.testing.expectEqual(@as(u32, 2), bytelab_zig_decode_arm64_insn(0xD65F03C0)); // RET
    try std.testing.expectEqual(@as(u32, 7), bytelab_zig_decode_arm64_insn(0xD4000001)); // SVC #0
}

test "bytelab_zig scan_packed matches reference checksum" {
    const packed_10k = bytelab_zig_scan_packed(10_000);
    const packed_16m = bytelab_zig_scan_packed(16_000_000);
    try std.testing.expect((packed_10k & 0xFFFFFFFF) != 0);
    try std.testing.expectEqual(@as(u64, 2039994562), packed_16m & 0xFFFFFFFF);
    try std.testing.expectEqual(@as(u64, 248), (packed_16m >> 32) & 0xFFFFFFFF);
}
