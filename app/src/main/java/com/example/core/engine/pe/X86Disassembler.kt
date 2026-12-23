package com.example.core.engine.pe

/**
 * Pure-Kotlin x86 (32-bit) and x86_64 (64-bit) decoder covering control-flow, stack,
 * ALU, LEA, MOV, RIP-relative IAT/data addressing, and direct/indirect CALL/JMP instructions.
 */
object X86Disassembler {

    enum class FlowKind {
        SEQUENTIAL,
        UNCONDITIONAL_JUMP,
        CONDITIONAL_JUMP,
        CALL,
        RETURN
    }

    data class DecodedInstruction(
        val rva: Long,
        val length: Int,
        val rawHex: String,
        val mnemonic: String,
        val operands: String,
        val flowKind: FlowKind,
        val targetRva: Long? = null,
        val memDispRva: Long? = null,
        val branchCond: String? = null,
        val isIndirectBranch: Boolean = false
    ) {
        val nextRva: Long get() = rva + length

        fun formatLine(symbolLookup: (Long) -> String? = { null }, stringLookup: (Long) -> String? = { null }): String {
            val comment = buildList {
                targetRva?.let { t -> symbolLookup(t)?.let { add("-> $it") } }
                memDispRva?.let { m ->
                    symbolLookup(m)?.let { add("[$it]") }
                        ?: stringLookup(m)?.let { add("\"$it\"") }
                }
            }.joinToString(" • ")
            val base = "%08X  %-18s  %-7s %s".format(rva, rawHex, mnemonic, operands).trimEnd()
            return if (comment.isNotEmpty()) "$base ; $comment" else base
        }
    }

    private val GPR64 = arrayOf("rax", "rcx", "rdx", "rbx", "rsp", "rbp", "rsi", "rdi", "r8", "r9", "r10", "r11", "r12", "r13", "r14", "r15")
    private val GPR32 = arrayOf("eax", "ecx", "edx", "ebx", "esp", "ebp", "esi", "edi", "r8d", "r9d", "r10d", "r11d", "r12d", "r13d", "r14d", "r15d")
    private val GPR8 = arrayOf("al", "cl", "dl", "bl", "spl", "bpl", "sil", "dil", "r8b", "r9b", "r10b", "r11b", "r12b", "r13b", "r14b", "r15b")
    private val XMM_REGS = Array(16) { "xmm$it" }
    private val CC_NAMES = arrayOf("o", "no", "b", "ae", "z", "nz", "be", "a", "s", "ns", "p", "np", "l", "ge", "le", "g")
    private val ALU_NAMES = arrayOf("add", "or", "adc", "sbb", "and", "sub", "xor", "cmp")

    fun disassembleRange(
        bytes: ByteArray,
        startOffset: Int,
        startRva: Long,
        maxBytes: Int,
        is64Bit: Boolean,
        maxInstructions: Int = 400,
        stopAtFunctionEnd: Boolean = false
    ): List<DecodedInstruction> {
        val out = ArrayList<DecodedInstruction>(minOf(maxInstructions, 128))
        var off = startOffset
        val endOffset = minOf(bytes.size, startOffset + maxBytes)
        var maxBranchTarget = startRva
        while (off < endOffset && out.size < maxInstructions) {
            val rva = startRva + (off - startOffset)
            val insn = decodeOne(bytes, off, endOffset, rva, is64Bit)
            out += insn
            off += insn.length
            if (insn.flowKind == FlowKind.CONDITIONAL_JUMP || insn.flowKind == FlowKind.UNCONDITIONAL_JUMP) {
                insn.targetRva?.let { tgt ->
                    if (tgt > maxBranchTarget && tgt < startRva + maxBytes) {
                        maxBranchTarget = tgt
                    }
                }
            }
            // Stop trailing int3 padding runs
            if (insn.mnemonic == "int3" && off < endOffset && (bytes[off].toInt() and 0xFF) == 0xCC) {
                var pad = 0
                while (off + pad < endOffset && (bytes[off + pad].toInt() and 0xFF) == 0xCC) pad++
                if (pad >= 2) break
            }
            // Stop cleanly at function exit (ret/ud2/hlt) once all internal forward branches have been passed
            if (stopAtFunctionEnd && insn.flowKind == FlowKind.RETURN && insn.nextRva > maxBranchTarget) {
                if (off >= endOffset || looksLikeInterFunctionBoundary(bytes, off, endOffset, is64Bit)) {
                    break
                }
            }
        }
        return out
    }

    private fun looksLikeInterFunctionBoundary(bytes: ByteArray, pos: Int, end: Int, is64Bit: Boolean): Boolean {
        if (pos >= end) return true
        val b0 = bytes[pos].toInt() and 0xFF
        val b1 = if (pos + 1 < end) bytes[pos + 1].toInt() and 0xFF else 0
        val b2 = if (pos + 2 < end) bytes[pos + 2].toInt() and 0xFF else 0
        val b3 = if (pos + 3 < end) bytes[pos + 3].toInt() and 0xFF else 0
        if (b0 == 0xCC || b0 == 0x90) return true
        if (b0 == 0x66 && (b1 == 0x90 || b1 == 0x66 || b1 == 0x2E || b1 == 0x0F)) return true
        if (b0 == 0x0F && b1 == 0x1F) return true
        if (is64Bit) {
            // Common aligned Win64 / EH funclet prologues immediately following ret
            if (b0 == 0x48 && b1 == 0x89 && (b2 == 0x54 || b2 == 0x4C || b2 == 0x5C)) return true
            if (b0 == 0x4C && b1 == 0x89) return true
            if (b0 == 0x40 && b1 in 0x53..0x57) return true
            if (b0 == 0x48 && b1 == 0x83 && b2 == 0xEC) return true
            if (b0 == 0x48 && b1 == 0x81 && b2 == 0xEC) return true
            if (b0 == 0x55 && b1 == 0x48 && b2 == 0x8B && b3 == 0xEC) return true
        }
        return false
    }

    private fun decodeOne(
        bytes: ByteArray,
        start: Int,
        end: Int,
        rva: Long,
        is64Bit: Boolean
    ): DecodedInstruction {
        var pos = start
        var has66 = false
        var repPrefix: String? = null
        var segPrefix = ""
        var rexW = false
        var rexR = 0
        var rexX = 0
        var rexB = 0

        // Prefixes (up to 14 bytes to absorb MSVC 15-byte 66 66 ... 2E 0F 1F NOP sleds)
        while (pos < end && pos - start < 14) {
            val b = bytes[pos].toInt() and 0xFF
            when (b) {
                0x66 -> { has66 = true; pos++ }
                0x64 -> { segPrefix = "fs:"; pos++ }
                0x65 -> { segPrefix = "gs:"; pos++ }
                0x67, 0xF0, 0x2E, 0x3E, 0x26, 0x36 -> pos++
                0xF2 -> { repPrefix = "repne"; pos++ }
                0xF3 -> { repPrefix = "repe"; pos++ }
                else -> break
            }
        }
        if (is64Bit && pos < end && (bytes[pos].toInt() and 0xF0) == 0x40) {
            val rex = bytes[pos].toInt() and 0xFF
            rexW = (rex and 0x08) != 0
            rexR = if ((rex and 0x04) != 0) 8 else 0
            rexX = if ((rex and 0x02) != 0) 8 else 0
            rexB = if ((rex and 0x01) != 0) 8 else 0
            pos++
        }

        fun finish(
            lenFromStart: Int,
            mnemonic: String,
            operands: String,
            flow: FlowKind = FlowKind.SEQUENTIAL,
            targetRva: Long? = null,
            memDispRva: Long? = null,
            cond: String? = null,
            isIndirect: Boolean = false
        ): DecodedInstruction {
            val actualLen = lenFromStart.coerceIn(1, (end - start).coerceAtLeast(1))
            val hex = (start until start + minOf(actualLen, 8)).joinToString("") {
                "%02X".format(bytes[it].toInt() and 0xFF)
            }
            val fullMnem = if (repPrefix != null && mnemonic in listOf("ret", "movsb", "stosb")) mnemonic else mnemonic
            return DecodedInstruction(rva, actualLen, hex, fullMnem, operands, flow, targetRva, memDispRva, cond, isIndirect)
        }

        if (pos >= end) return finish(1, "db", "0x00")
        val firstOp = bytes[pos].toInt() and 0xFF

        // 64-bit VEX 3-byte (0xC4) and 2-byte (0xC5) AVX / AVX2 / BMI1 / BMI2 prefix decoding
        if (is64Bit && !rexW && rexR == 0 && rexX == 0 && rexB == 0 && (firstOp == 0xC4 || firstOp == 0xC5)) {
            val is3Byte = firstOp == 0xC4
            val needBytes = if (is3Byte) 3 else 2
            if (pos + needBytes < end) {
                pos++
                val vRexR: Int
                val vRexX: Int
                val vRexB: Int
                val mmmmm: Int
                val vexW: Boolean
                val vvvv: Int
                val vexL: Boolean
                val pp: Int
                if (is3Byte) {
                    val b1 = bytes[pos].toInt() and 0xFF
                    val b2 = bytes[pos + 1].toInt() and 0xFF
                    pos += 2
                    vRexR = if ((b1 and 0x80) == 0) 8 else 0
                    vRexX = if ((b1 and 0x40) == 0) 8 else 0
                    vRexB = if ((b1 and 0x20) == 0) 8 else 0
                    mmmmm = b1 and 0x1F
                    vexW = (b2 and 0x80) != 0
                    vvvv = ((b2 ushr 3) and 0x0F) xor 0x0F
                    vexL = (b2 and 0x04) != 0
                    pp = b2 and 0x03
                } else {
                    val b1 = bytes[pos].toInt() and 0xFF
                    pos += 1
                    vRexR = if ((b1 and 0x80) == 0) 8 else 0
                    vRexX = 0
                    vRexB = 0
                    mmmmm = 1
                    vexW = false
                    vvvv = ((b1 ushr 3) and 0x0F) xor 0x0F
                    vexL = (b1 and 0x04) != 0
                    pp = b1 and 0x03
                }
                val vexOp = bytes[pos].toInt() and 0xFF
                pos++
                val vecPrefix = if (vexL) "ymm" else "xmm"
                fun vreg(idx: Int): String = "$vecPrefix${idx and 15}"

                // Map 1 0x77: vzeroupper / vzeroall (no ModRM)
                if (mmmmm == 1 && vexOp == 0x77) {
                    return finish(pos - start, if (vexL) "vzeroall" else "vzeroupper", "")
                }

                val mod = decodeModRm(bytes, pos, end, rva, start, true, vRexB, vRexX, vexW, segPrefix)
                var nextPos = mod.nextPos
                val hasImm8 = mmmmm == 3 || (mmmmm == 1 && vexOp in setOf(0x70, 0x71, 0x72, 0x73, 0xC2, 0xC4, 0xC5, 0xC6))
                val imm8 = if (hasImm8) {
                    val v = readU8(bytes, nextPos, end)
                    nextPos += 1
                    v
                } else null

                val regIdx = (mod.reg or vRexR) and 15
                val isBmiGpr = mmmmm == 2 && (vexOp in setOf(0xF2, 0xF3, 0xF5, 0xF6, 0xF7))
                val mnem = when (mmmmm) {
                    1 -> when (vexOp) {
                        0x10, 0x11 -> if (pp == 3) "vmovsd" else if (pp == 2) "vmovss" else if (pp == 1) "vmovupd" else "vmovups"
                        0x28, 0x29 -> if (pp == 1) "vmovapd" else "vmovaps"
                        0x54 -> if (pp == 1) "vandpd" else "vandps"
                        0x55 -> if (pp == 1) "vandnpd" else "vandnps"
                        0x56 -> if (pp == 1) "vorpd" else "vorps"
                        0x57 -> if (pp == 1) "vxorpd" else "vxorps"
                        0x6C -> "vpunpcklqdq"
                        0x6D -> "vpunpckhqdq"
                        0x6E, 0x7E -> if (vexW || pp == 2) "vmovq" else "vmovd"
                        0x6F, 0x7F -> if (pp == 2) "vmovdqu" else "vmovdqa"
                        0x70 -> if (pp == 1) "vpshufd" else if (pp == 2) "vpshufhw" else "vpshuflw"
                        0x71, 0x72, 0x73 -> when (mod.reg and 7) {
                            2 -> "vpsrl"
                            3 -> "vpsrldq"
                            4 -> "vpsra"
                            6 -> "vpsll"
                            7 -> "vpslldq"
                            else -> "vpshift"
                        }
                        0x74 -> "vpcmpeqb"
                        0x75 -> "vpcmpeqw"
                        0x76 -> "vpcmpeqd"
                        0xD4 -> "vpaddq"
                        0xD6 -> "vmovq"
                        0xDB -> "vpand"
                        0xEB -> "vpor"
                        0xEF -> "vpxor"
                        0xFB -> "vpsubq"
                        else -> "vex_${vexOp.toString(16)}"
                    }
                    2 -> when (vexOp) {
                        0x00 -> "vpshufb"
                        0x18 -> "vbroadcastss"
                        0x19 -> "vbroadcastsd"
                        0x45 -> if (vexW) "vpsrlvq" else "vpsrlvd"
                        0x46 -> "vpsravd"
                        0x47 -> if (vexW) "vpsllvq" else "vpsllvd"
                        0x58 -> "vpbroadcastd"
                        0x59 -> "vpbroadcastq"
                        0x78 -> "vpbroadcastb"
                        0x79 -> "vpbroadcastw"
                        0xF2 -> "andn"
                        0xF5 -> when (pp) {
                            0 -> "bzhi"
                            2 -> "pext"
                            3 -> "pdep"
                            else -> "vex38_f5"
                        }
                        0xF6 -> "mulx"
                        0xF7 -> when (pp) {
                            0 -> "bextr"
                            1 -> "shlx"
                            2 -> "sarx"
                            3 -> "shrx"
                            else -> "vex38_f7"
                        }
                        else -> "vex38_${vexOp.toString(16)}"
                    }
                    3 -> when (vexOp) {
                        0x00 -> "vpermq"
                        0x01 -> "vpermpd"
                        0x0F -> "vpalignr"
                        0x18 -> "vinsertf128"
                        0x19 -> "vextractf128"
                        0x38 -> "vinserti128"
                        0x39 -> "vextracti128"
                        0x46 -> "vperm2i128"
                        else -> "vex3a_${vexOp.toString(16)}"
                    }
                    else -> "vex_${vexOp.toString(16)}"
                }
                val ops = when {
                    isBmiGpr -> {
                        val dstGpr = if (vexW) GPR64[regIdx] else GPR32[regIdx]
                        val vvvvGpr = if (vexW) GPR64[vvvv] else GPR32[vvvv]
                        if (vexOp == 0xF7 && pp in 1..3) "$dstGpr, ${mod.memText}, $vvvvGpr"
                        else "$dstGpr, $vvvvGpr, ${mod.memText}"
                    }
                    mmmmm == 1 && (vexOp == 0x11 || vexOp == 0x29 || vexOp == 0x7F || vexOp == 0xD6) -> {
                        val rm = if (mod.isRegister) vreg(mod.rmRegIndex) else mod.memText
                        "$rm, ${vreg(regIdx)}"
                    }
                    mmmmm == 1 && vexOp in 0x71..0x73 -> {
                        val rm = if (mod.isRegister) vreg(mod.rmRegIndex) else mod.memText
                        "${vreg(vvvv)}, $rm, 0x${(imm8 ?: 0).toString(16)}"
                    }
                    else -> {
                        val rm = if (mod.isRegister) vreg(mod.rmRegIndex) else mod.memText
                        val base = if (mmmmm == 1 && vexOp in setOf(0x10, 0x28, 0x6F, 0x70)) {
                            "${vreg(regIdx)}, $rm"
                        } else {
                            "${vreg(regIdx)}, ${vreg(vvvv)}, $rm"
                        }
                        if (imm8 != null) "$base, 0x${imm8.toString(16)}" else base
                    }
                }
                return finish(nextPos - start, mnem, ops, memDispRva = mod.ripTargetRva)
            }
        }

        val op = bytes[pos].toInt() and 0xFF
        pos++

        fun regName(idx: Int, byteOp: Boolean = false, force64: Boolean = false): String {
            val i = idx and 15
            return when {
                byteOp -> GPR8[i]
                (rexW || force64) && is64Bit -> GPR64[i]
                has66 -> GPR32[i].removePrefix("e").let { if (i >= 8) "r${i}w" else it }
                else -> GPR32[i]
            }
        }

        // Single-byte fast opcodes
        when (op) {
            in 0x50..0x57 -> {
                val r = regName((op - 0x50) or rexB, force64 = is64Bit)
                return finish(pos - start, "push", r)
            }
            in 0x58..0x5F -> {
                val r = regName((op - 0x58) or rexB, force64 = is64Bit)
                return finish(pos - start, "pop", r)
            }
            0x90 -> return finish(pos - start, "nop", "")
            in 0x91..0x97 -> {
                val r = regName((op - 0x90) or rexB)
                val acc = if (rexW) "rax" else "eax"
                return finish(pos - start, "xchg", "$acc, $r")
            }
            0x98 -> return finish(pos - start, if (rexW) "cdqe" else "cwde", "")
            0x99 -> return finish(pos - start, if (rexW) "cqo" else "cdq", "")
            0x9C -> return finish(pos - start, "pushfq", "")
            0x9D -> return finish(pos - start, "popfq", "")
            0xA4 -> return finish(pos - start, "movsb", "")
            0xA5 -> return finish(pos - start, if (rexW) "movsq" else "movsd", "")
            0xAA -> return finish(pos - start, "stosb", "")
            0xAB -> return finish(pos - start, if (rexW) "stosq" else "stosd", "")
            0xC3 -> return finish(pos - start, "ret", "", FlowKind.RETURN)
            0xC2 -> {
                val imm = readU16(bytes, pos, end)
                return finish((pos + 2) - start, "ret", "0x${imm.toString(16)}", FlowKind.RETURN)
            }
            0xC9 -> return finish(pos - start, "leave", "")
            0xCC -> return finish(pos - start, "int3", "")
            0xF8 -> return finish(pos - start, "clc", "")
            0xF9 -> return finish(pos - start, "stc", "")
            0xFA -> return finish(pos - start, "cli", "")
            0xFB -> return finish(pos - start, "sti", "")
            0xFC -> return finish(pos - start, "cld", "")
            0xFD -> return finish(pos - start, "std", "")
            0xF4 -> return finish(pos - start, "hlt", "", FlowKind.RETURN)
            0xCD -> {
                val imm = readU8(bytes, pos, end)
                return finish((pos + 1) - start, "int", "0x${imm.toString(16)}")
            }
            0xE8 -> {
                val rel = readI32(bytes, pos, end)
                val nextRva = rva + ((pos + 4) - start)
                val target = nextRva + rel
                return finish((pos + 4) - start, "call", "0x${target.toString(16)}", FlowKind.CALL, targetRva = target)
            }
            0xE9 -> {
                val rel = readI32(bytes, pos, end)
                val nextRva = rva + ((pos + 4) - start)
                val target = nextRva + rel
                return finish((pos + 4) - start, "jmp", "0x${target.toString(16)}", FlowKind.UNCONDITIONAL_JUMP, targetRva = target)
            }
            0xEB -> {
                val rel = readI8(bytes, pos, end)
                val nextRva = rva + ((pos + 1) - start)
                val target = nextRva + rel
                return finish((pos + 1) - start, "jmp", "0x${target.toString(16)}", FlowKind.UNCONDITIONAL_JUMP, targetRva = target)
            }
            in 0x70..0x7F -> {
                val cond = CC_NAMES[op - 0x70]
                val rel = readI8(bytes, pos, end)
                val nextRva = rva + ((pos + 1) - start)
                val target = nextRva + rel
                return finish((pos + 1) - start, "j$cond", "0x${target.toString(16)}", FlowKind.CONDITIONAL_JUMP, targetRva = target, cond = cond)
            }
            0x68 -> {
                val imm = readU32(bytes, pos, end)
                return finish((pos + 4) - start, "push", "0x${imm.toString(16)}")
            }
            0x6A -> {
                val imm = readI8(bytes, pos, end)
                return finish((pos + 1) - start, "push", formatSignedHex(imm))
            }
            in 0xB0..0xB7 -> {
                val r = regName((op - 0xB0) or rexB, byteOp = true)
                val imm = readU8(bytes, pos, end)
                return finish((pos + 1) - start, "mov", "$r, 0x${imm.toString(16)}")
            }
            in 0xB8..0xBF -> {
                val r = regName((op - 0xB8) or rexB)
                return when {
                    rexW && is64Bit -> {
                        val imm = readI64(bytes, pos, end)
                        finish((pos + 8) - start, "mov", "$r, 0x${imm.toULong().toString(16)}")
                    }
                    has66 -> {
                        val imm = readU16(bytes, pos, end)
                        finish((pos + 2) - start, "mov", "$r, 0x${imm.toString(16)}")
                    }
                    else -> {
                        val imm = readU32(bytes, pos, end)
                        finish((pos + 4) - start, "mov", "$r, 0x${imm.toString(16)}")
                    }
                }
            }
            0x3C -> {
                val imm = readU8(bytes, pos, end)
                return finish((pos + 1) - start, "cmp", "al, 0x${imm.toString(16)}")
            }
            0x3D -> {
                val immLen = if (has66 && !rexW) 2 else 4
                val imm = if (immLen == 2) readU16(bytes, pos, end).toLong() else readU32(bytes, pos, end)
                val acc = if (rexW) "rax" else if (has66) "ax" else "eax"
                return finish((pos + immLen) - start, "cmp", "$acc, 0x${imm.toString(16)}")
            }
            0xA8 -> {
                val imm = readU8(bytes, pos, end)
                return finish((pos + 1) - start, "test", "al, 0x${imm.toString(16)}")
            }
            0xA9 -> {
                val immLen = if (has66 && !rexW) 2 else 4
                val imm = if (immLen == 2) readU16(bytes, pos, end).toLong() else readU32(bytes, pos, end)
                val acc = if (rexW) "rax" else if (has66) "ax" else "eax"
                return finish((pos + immLen) - start, "test", "$acc, 0x${imm.toString(16)}")
            }
        }

        // Two-byte 0x0F opcodes (Control flow, CMOV, SETcc, IMUL, SSE2/XMM string & crypto, anti-debug)
        if (op == 0x0F && pos < end) {
            val op2 = bytes[pos].toInt() and 0xFF
            pos++
            when (op2) {
                0x05 -> return finish(pos - start, "syscall", "")
                0x0B -> return finish(pos - start, "ud2", "", FlowKind.RETURN)
                0x31 -> return finish(pos - start, "rdtsc", "")
                0xA2 -> return finish(pos - start, "cpuid", "")
                0x1F -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    return finish(mod.nextPos - start, "nop", mod.memText)
                }
                in 0x80..0x8F -> {
                    val cond = CC_NAMES[op2 - 0x80]
                    val rel = readI32(bytes, pos, end)
                    val nextRva = rva + ((pos + 4) - start)
                    val target = nextRva + rel
                    return finish((pos + 4) - start, "j$cond", "0x${target.toString(16)}", FlowKind.CONDITIONAL_JUMP, targetRva = target, cond = cond)
                }
                0xB6, 0xB7, 0xBE, 0xBF, 0xAF -> {
                    val mnem = when (op2) {
                        0xB6, 0xB7 -> "movzx"
                        0xBE, 0xBF -> "movsx"
                        else -> "imul"
                    }
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val reg = regName(mod.reg or rexR)
                    return finish(mod.nextPos - start, mnem, "$reg, ${mod.memText}", memDispRva = mod.ripTargetRva)
                }
                in 0x40..0x4F -> {
                    val cond = CC_NAMES[op2 - 0x40]
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val reg = regName(mod.reg or rexR)
                    return finish(mod.nextPos - start, "cmov$cond", "$reg, ${mod.memText}", memDispRva = mod.ripTargetRva)
                }
                in 0x90..0x9F -> {
                    val cond = CC_NAMES[op2 - 0x90]
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    return finish(mod.nextPos - start, "set$cond", mod.memTextByte)
                }
                in 0xC8..0xCF -> {
                    val r = regName((op2 - 0xC8) or rexB)
                    return finish(pos - start, "bswap", r)
                }
                // SSE / SSE2 / SSSE3 / SSE4 / bit-scan / atomic instructions
                0x18 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    return finish(mod.nextPos - start, "prefetch", mod.memText, memDispRva = mod.ripTargetRva)
                }
                0xAE -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val mnem = when (mod.reg and 7) {
                        5 -> "lfence"
                        6 -> "mfence"
                        7 -> "sfence"
                        else -> "grp15"
                    }
                    return finish(mod.nextPos - start, mnem, if (mod.isRegister) "" else mod.memText, memDispRva = mod.ripTargetRva)
                }
                0x38 -> {
                    val op3 = if (pos < end) bytes[pos].toInt() and 0xFF else 0
                    val mod = decodeModRm(bytes, pos + 1, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val xmmReg = XMM_REGS[(mod.reg or rexR) and 15]
                    val rmXmm = if (mod.isRegister) XMM_REGS[mod.rmRegIndex and 15] else mod.memText
                    val mnem = when (op3) {
                        0x00 -> "pshufb"
                        0x17 -> "ptest"
                        0xF0, 0xF1 -> "crc32"
                        else -> "ssse3_${op3.toString(16)}"
                    }
                    return finish(mod.nextPos - start, mnem, "$xmmReg, $rmXmm", memDispRva = mod.ripTargetRva)
                }
                0x3A -> {
                    val op3 = if (pos < end) bytes[pos].toInt() and 0xFF else 0
                    val mod = decodeModRm(bytes, pos + 1, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val imm = readU8(bytes, mod.nextPos, end)
                    val xmmReg = XMM_REGS[(mod.reg or rexR) and 15]
                    val rmXmm = if (mod.isRegister) XMM_REGS[mod.rmRegIndex and 15] else mod.memText
                    val mnem = when (op3) {
                        0x0F -> "palignr"
                        0x14, 0x15, 0x16, 0x17 -> "pextr"
                        0x20, 0x22 -> "pinsr"
                        0x61 -> "pcmpestri"
                        0x63 -> "pcmpistri"
                        else -> "sse4_${op3.toString(16)}"
                    }
                    return finish((mod.nextPos + 1) - start, mnem, "$xmmReg, $rmXmm, 0x${imm.toString(16)}", memDispRva = mod.ripTargetRva)
                }
                0xBC, 0xBD, 0xB8 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val reg = regName(mod.reg or rexR)
                    val mnem = when (op2) {
                        0xBC -> if (repPrefix == "repe") "tzcnt" else "bsf"
                        0xBD -> if (repPrefix == "repe") "lzcnt" else "bsr"
                        else -> "popcnt"
                    }
                    return finish(mod.nextPos - start, mnem, "$reg, ${mod.memText}", memDispRva = mod.ripTargetRva)
                }
                0xA3, 0xAB, 0xB3, 0xBB -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val reg = regName(mod.reg or rexR)
                    val mnem = when (op2) {
                        0xA3 -> "bt"
                        0xAB -> "bts"
                        0xB3 -> "btr"
                        else -> "btc"
                    }
                    return finish(mod.nextPos - start, mnem, "${mod.memText}, $reg", memDispRva = mod.ripTargetRva)
                }
                0xBA -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val imm = readU8(bytes, mod.nextPos, end)
                    val mnem = when (mod.reg and 7) {
                        4 -> "bt"
                        5 -> "bts"
                        6 -> "btr"
                        7 -> "btc"
                        else -> "grp8"
                    }
                    return finish((mod.nextPos + 1) - start, mnem, "${mod.memText}, 0x${imm.toString(16)}", memDispRva = mod.ripTargetRva)
                }
                0xB0, 0xB1, 0xC0, 0xC1 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val isByte = op2 == 0xB0 || op2 == 0xC0
                    val reg = regName(mod.reg or rexR, byteOp = isByte)
                    val rm = if (isByte) mod.memTextByte else mod.memText
                    val mnem = if (op2 == 0xB0 || op2 == 0xB1) "cmpxchg" else "xadd"
                    return finish(mod.nextPos - start, mnem, "$rm, $reg", memDispRva = mod.ripTargetRva)
                }
                0xA4, 0xA5, 0xAC, 0xAD -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val reg = regName(mod.reg or rexR)
                    val hasImm = op2 == 0xA4 || op2 == 0xAC
                    val cnt = if (hasImm) "0x${readU8(bytes, mod.nextPos, end).toString(16)}" else "cl"
                    val mnem = if (op2 == 0xA4 || op2 == 0xA5) "shld" else "shrd"
                    return finish((mod.nextPos + if (hasImm) 1 else 0) - start, mnem, "${mod.memText}, $reg, $cnt", memDispRva = mod.ripTargetRva)
                }
                0xD7 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val reg = regName(mod.reg or rexR)
                    val rmXmm = if (mod.isRegister) XMM_REGS[mod.rmRegIndex and 15] else mod.memText
                    return finish(mod.nextPos - start, "pmovmskb", "$reg, $rmXmm", memDispRva = mod.ripTargetRva)
                }
                0x6E -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val xmmReg = XMM_REGS[(mod.reg or rexR) and 15]
                    val mnem = if (rexW) "movq" else "movd"
                    return finish(mod.nextPos - start, mnem, "$xmmReg, ${mod.memText}", memDispRva = mod.ripTargetRva)
                }
                0x7E -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val xmmReg = XMM_REGS[(mod.reg or rexR) and 15]
                    val mnem = if (rexW || repPrefix == "repe") "movq" else "movd"
                    val ops = if (repPrefix == "repe") {
                        val rmXmm = if (mod.isRegister) XMM_REGS[mod.rmRegIndex and 15] else mod.memText
                        "$xmmReg, $rmXmm"
                    } else {
                        "${mod.memText}, $xmmReg"
                    }
                    return finish(mod.nextPos - start, mnem, ops, memDispRva = mod.ripTargetRva)
                }
                0x70, 0xC6 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val imm = readU8(bytes, mod.nextPos, end)
                    val xmmReg = XMM_REGS[(mod.reg or rexR) and 15]
                    val rmXmm = if (mod.isRegister) XMM_REGS[mod.rmRegIndex and 15] else mod.memText
                    val mnem = when {
                        op2 == 0x70 -> if (has66) "pshufd" else if (repPrefix == "repe") "pshufhw" else "pshuflw"
                        has66 -> "shufpd"
                        else -> "shufps"
                    }
                    return finish((mod.nextPos + 1) - start, mnem, "$xmmReg, $rmXmm, 0x${imm.toString(16)}", memDispRva = mod.ripTargetRva)
                }
                0x71, 0x72, 0x73 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val imm = readU8(bytes, mod.nextPos, end)
                    val rmXmm = if (mod.isRegister) XMM_REGS[mod.rmRegIndex and 15] else mod.memText
                    val mnem = when (mod.reg and 7) {
                        2 -> "psrl"
                        4 -> "psra"
                        6 -> "psll"
                        3 -> "psrldq"
                        7 -> "pslldq"
                        else -> "pshift"
                    }
                    return finish((mod.nextPos + 1) - start, mnem, "$rmXmm, 0x${imm.toString(16)}")
                }
                0x10, 0x11, 0x28, 0x29, 0x6F, 0x7F, 0x57, 0xEF, 0xFC, 0xFD, 0xFE, 0xF8, 0xF9, 0xFA, 0xFB,
                0x74, 0x75, 0x76, 0x64, 0x65, 0x66, 0xDB, 0xDF, 0xEB, 0xD4, 0xD5, 0xF4, 0xF1, 0xF2, 0xF3,
                0xD1, 0xD2, 0xD3, 0xE1, 0xE2, 0xD8, 0xD9, 0xDA, 0xDC, 0xDD, 0xDE, 0xE0, 0xE3, 0xE8, 0xE9,
                0xEA, 0xEC, 0xED, 0xEE, 0x14, 0x15, 0x16, 0x17, 0x2E, 0x2F, 0x54, 0x55, 0x56, 0x58, 0x59,
                0x5C, 0x5E, 0x60, 0x61, 0x62, 0x63, 0x67, 0x68, 0x69, 0x6A, 0x6B, 0x6C, 0x6D, 0xD6 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val xmmReg = XMM_REGS[(mod.reg or rexR) and 15]
                    val rmXmm = if (mod.isRegister) XMM_REGS[mod.rmRegIndex and 15] else mod.memText
                    val storeToMem = op2 == 0x11 || op2 == 0x29 || op2 == 0x7F || op2 == 0xD6
                    val mnem = when (op2) {
                        0x6F, 0x7F -> if (repPrefix == "repe") "movdqu" else "movdqa"
                        0x10, 0x11 -> "movups"
                        0x28, 0x29 -> "movaps"
                        0x57 -> "xorps"
                        0xEF -> "pxor"
                        0xFC -> "paddb"
                        0xFD -> "paddw"
                        0xFE -> "paddd"
                        0xF8 -> "psubb"
                        0xF9 -> "psubw"
                        0xFA -> "psubd"
                        0xFB -> "psubq"
                        0x74 -> "pcmpeqb"
                        0x75 -> "pcmpeqw"
                        0x76 -> "pcmpeqd"
                        0x64 -> "pcmpgtb"
                        0x65 -> "pcmpgtw"
                        0x66 -> "pcmpgtd"
                        0x6C -> "punpcklqdq"
                        0x6D -> "punpckhqdq"
                        0xDB -> "pand"
                        0xDF -> "pandn"
                        0xEB -> "por"
                        0xD4 -> "paddq"
                        0xD5 -> "pmullw"
                        0xF4 -> "pmuludq"
                        0xF1 -> "psllw"
                        0xF2 -> "pslld"
                        0xF3 -> "psllq"
                        0xD1 -> "psrlw"
                        0xD2 -> "psrld"
                        0xD3 -> "psrlq"
                        0xE1 -> "psraw"
                        0xE2 -> "psrad"
                        0xD8 -> "psubusb"
                        0xD9 -> "psubusw"
                        0xDA -> "pminub"
                        0xDC -> "paddusb"
                        0xDD -> "paddusw"
                        0xDE -> "pmaxub"
                        0xE0 -> "pavgb"
                        0xE3 -> "pavgw"
                        0xE8 -> "psubsb"
                        0xE9 -> "psubsw"
                        0xEA -> "pminsw"
                        0xEC -> "paddsb"
                        0xED -> "paddsw"
                        0xEE -> "pmaxsw"
                        0x63 -> "packsswb"
                        0x67 -> "packuswb"
                        0x6B -> "packssdw"
                        0x2E -> "ucomiss"
                        0x2F -> "comiss"
                        0x54 -> "andps"
                        0x55 -> "andnps"
                        0x56 -> "orps"
                        0x58 -> "addps"
                        0x59 -> "mulps"
                        0x5C -> "subps"
                        0x5E -> "divps"
                        0xD6 -> "movq"
                        else -> "sse_${op2.toString(16)}"
                    }
                    val ops = if (storeToMem) "$rmXmm, $xmmReg" else "$xmmReg, $rmXmm"
                    return finish(mod.nextPos - start, mnem, ops, memDispRva = mod.ripTargetRva)
                }
            }
            return finish(pos - start, "db", "0x0F 0x${op2.toString(16)}")
        }

        // ModRM-based ALU & MOV / LEA / TEST / IMUL / Unary / CALL / JMP groups
        if (pos < end) {
            when (op) {
                0x86, 0x87 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val isByte = op == 0x86
                    val reg = regName(mod.reg or rexR, byteOp = isByte)
                    val rm = if (isByte) mod.memTextByte else mod.memText
                    return finish(mod.nextPos - start, "xchg", "$rm, $reg", memDispRva = mod.ripTargetRva)
                }
                0x69, 0x6B -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val reg = regName(mod.reg or rexR)
                    val immLen = if (op == 0x69) { if (has66 && !rexW) 2 else 4 } else 1
                    val imm = when (immLen) {
                        4 -> formatSignedHex(readI32(bytes, mod.nextPos, end))
                        2 -> formatSignedHex(readU16(bytes, mod.nextPos, end).toShort().toInt())
                        else -> formatSignedHex(readI8(bytes, mod.nextPos, end))
                    }
                    return finish((mod.nextPos + immLen) - start, "imul", "$reg, ${mod.memText}, $imm", memDispRva = mod.ripTargetRva)
                }
                0xF6, 0xF7 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val isByte = op == 0xF6
                    val rm = if (isByte) mod.memTextByte else mod.memText
                    val sub = mod.reg and 7
                    if (sub == 0 || sub == 1) {
                        val immLen = if (isByte) 1 else if (has66 && !rexW) 2 else 4
                        val imm = when (immLen) {
                            1 -> readU8(bytes, mod.nextPos, end).toLong()
                            2 -> readU16(bytes, mod.nextPos, end).toLong()
                            else -> readU32(bytes, mod.nextPos, end)
                        }
                        return finish((mod.nextPos + immLen) - start, "test", "$rm, 0x${imm.toString(16)}", memDispRva = mod.ripTargetRva)
                    }
                    val unaryMnem = when (sub) {
                        2 -> "not"
                        3 -> "neg"
                        4 -> "mul"
                        5 -> "imul"
                        6 -> "div"
                        7 -> "idiv"
                        else -> "grp3"
                    }
                    return finish(mod.nextPos - start, unaryMnem, rm, memDispRva = mod.ripTargetRva)
                }
                0x88, 0x89, 0x8A, 0x8B, 0x8D, 0x84, 0x85, 0x63 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val isByte = op == 0x88 || op == 0x8A || op == 0x84
                    val reg = regName(mod.reg or rexR, byteOp = isByte)
                    val mnem = when (op) {
                        0x8D -> "lea"
                        0x84, 0x85 -> "test"
                        0x63 -> "movsxd"
                        else -> "mov"
                    }
                    val rmText = if (isByte) mod.memTextByte else mod.memText
                    val operands = when (op) {
                        0x88, 0x89, 0x84, 0x85 -> "$rmText, $reg"
                        else -> "$reg, $rmText"
                    }
                    return finish(mod.nextPos - start, mnem, operands, memDispRva = mod.ripTargetRva)
                }
                // ALU r/m, reg or reg, r/m
                0x00, 0x01, 0x02, 0x03,
                0x08, 0x09, 0x0A, 0x0B,
                0x10, 0x11, 0x12, 0x13,
                0x18, 0x19, 0x1A, 0x1B,
                0x20, 0x21, 0x22, 0x23,
                0x28, 0x29, 0x2A, 0x2B,
                0x30, 0x31, 0x32, 0x33,
                0x38, 0x39, 0x3A, 0x3B -> {
                    val alu = ALU_NAMES[(op shr 3) and 7]
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val isByte = (op and 1) == 0
                    val dirToReg = (op and 2) != 0
                    val reg = regName(mod.reg or rexR, byteOp = isByte)
                    val rm = if (isByte) mod.memTextByte else mod.memText
                    val ops = if (dirToReg) "$reg, $rm" else "$rm, $reg"
                    return finish(mod.nextPos - start, alu, ops, memDispRva = mod.ripTargetRva)
                }
                // Group 1: ALU r/m, imm
                0x80, 0x81, 0x83 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val alu = ALU_NAMES[mod.reg and 7]
                    val isByte = op == 0x80
                    val immLen = when {
                        op != 0x81 -> 1
                        has66 && !rexW -> 2
                        else -> 4
                    }
                    val imm = when (immLen) {
                        4 -> formatSignedHex(readI32(bytes, mod.nextPos, end))
                        2 -> formatSignedHex(readU16(bytes, mod.nextPos, end).toShort().toInt())
                        else -> formatSignedHex(readI8(bytes, mod.nextPos, end))
                    }
                    val rm = if (isByte) mod.memTextByte else mod.memText
                    return finish((mod.nextPos + immLen) - start, alu, "$rm, $imm", memDispRva = mod.ripTargetRva)
                }
                // MOV r/m, imm
                0xC6, 0xC7 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val immLen = when {
                        op == 0xC6 -> 1
                        has66 && !rexW -> 2
                        else -> 4
                    }
                    val imm = when (immLen) {
                        1 -> readU8(bytes, mod.nextPos, end).toLong()
                        2 -> readU16(bytes, mod.nextPos, end).toLong()
                        else -> readU32(bytes, mod.nextPos, end)
                    }
                    val rm = if (op == 0xC6) mod.memTextByte else mod.memText
                    return finish((mod.nextPos + immLen) - start, "mov", "$rm, 0x${imm.toString(16)}", memDispRva = mod.ripTargetRva)
                }
                // Shifts
                0xC0, 0xC1, 0xD0, 0xD1, 0xD2, 0xD3 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix)
                    val shiftNames = arrayOf("rol", "ror", "rcl", "rcr", "shl", "shr", "sal", "sar")
                    val mnem = shiftNames[mod.reg and 7]
                    val hasImm = op == 0xC0 || op == 0xC1
                    val cnt = when {
                        hasImm -> "0x${readU8(bytes, mod.nextPos, end).toString(16)}"
                        op == 0xD0 || op == 0xD1 -> "1"
                        else -> "cl"
                    }
                    return finish((mod.nextPos + if (hasImm) 1 else 0) - start, mnem, "${mod.memText}, $cnt")
                }
                // Group 5: INC / DEC / CALL / JMP / PUSH
                0xFF -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW, segPrefix, forceReg64 = true)
                    val mnem = when (mod.reg and 7) {
                        0 -> "inc"
                        1 -> "dec"
                        2 -> "call"
                        4 -> "jmp"
                        6 -> "push"
                        else -> "grp5"
                    }
                    val flow = when (mod.reg and 7) {
                        2 -> FlowKind.CALL
                        4 -> FlowKind.UNCONDITIONAL_JUMP
                        else -> FlowKind.SEQUENTIAL
                    }
                    val indirect = (mod.reg and 7) in listOf(2, 4) && mod.ripTargetRva == null
                    return finish(
                        mod.nextPos - start,
                        mnem,
                        mod.memText,
                        flow = flow,
                        targetRva = mod.ripTargetRva,
                        memDispRva = mod.ripTargetRva,
                        isIndirect = indirect
                    )
                }
            }
        }

        // ALU AL/AX/EAX, imm
        if ((op and 0xC7) in listOf(0x04, 0x05)) {
            val alu = ALU_NAMES[(op shr 3) and 7]
            return if ((op and 1) == 0) {
                val imm = readU8(bytes, pos, end)
                finish((pos + 1) - start, alu, "al, 0x${imm.toString(16)}")
            } else {
                val immLen = if (has66 && !rexW) 2 else 4
                val imm = if (immLen == 2) readU16(bytes, pos, end).toLong() else readU32(bytes, pos, end)
                val acc = if (rexW) "rax" else if (has66) "ax" else "eax"
                finish((pos + immLen) - start, alu, "$acc, 0x${imm.toString(16)}")
            }
        }

        return finish(pos - start, "db", "0x${op.toString(16)}")
    }

    private data class ModRmResult(
        val reg: Int,
        val memText: String,
        val memTextByte: String,
        val nextPos: Int,
        val ripTargetRva: Long?,
        val isRegister: Boolean = false,
        val rmRegIndex: Int = 0
    )

    private fun decodeModRm(
        bytes: ByteArray,
        pos: Int,
        end: Int,
        insnRva: Long,
        insnStart: Int,
        is64Bit: Boolean,
        rexB: Int,
        rexX: Int,
        rexW: Boolean,
        segPrefix: String = "",
        forceReg64: Boolean = false
    ): ModRmResult {
        if (pos >= end) return ModRmResult(0, "?", "?", pos, null)
        val modrm = bytes[pos].toInt() and 0xFF
        val mod = (modrm ushr 6) and 3
        val reg = (modrm ushr 3) and 7
        val rm = modrm and 7
        var p = pos + 1

        if (mod == 3) {
            val r = rm or rexB
            val wide = if ((rexW || forceReg64) && is64Bit) GPR64[r] else GPR32[r]
            return ModRmResult(reg, wide, GPR8[r], p, null, isRegister = true, rmRegIndex = r)
        }

        val addrRegs = if (is64Bit) GPR64 else GPR32
        var baseExpr: String
        var ripDisp: Int? = null

        if (rm == 4) {
            // SIB byte
            val sib = if (p < end) bytes[p].toInt() and 0xFF else 0
            p++
            val scale = 1 shl ((sib ushr 6) and 3)
            val index = ((sib ushr 3) and 7) or rexX
            val base = (sib and 7) or rexB
            val idxExpr = if ((sib ushr 3) and 7 == 4) "" else {
                if (scale > 1) "${addrRegs[index]}*$scale" else addrRegs[index]
            }
            baseExpr = if (mod == 0 && (sib and 7) == 5) {
                val disp32 = readI32(bytes, p, end)
                p += 4
                val d = formatSignedHex(disp32, includeZero = true)
                if (idxExpr.isNotEmpty()) "$idxExpr+$d" else "0x${disp32.toUInt().toString(16)}"
            } else {
                if (idxExpr.isNotEmpty()) "${addrRegs[base]}+$idxExpr" else addrRegs[base]
            }
        } else if (mod == 0 && rm == 5) {
            val disp32 = readI32(bytes, p, end)
            p += 4
            if (is64Bit) {
                ripDisp = disp32
                baseExpr = "rip${formatOffset(disp32)}"
            } else {
                val absVa = disp32.toLong() and 0xFFFFFFFFL
                baseExpr = "0x${absVa.toString(16)}"
            }
        } else {
            baseExpr = addrRegs[rm or rexB]
        }

        val dispStr = when (mod) {
            1 -> {
                val d8 = readI8(bytes, p, end)
                p += 1
                formatOffset(d8)
            }
            2 -> {
                val d32 = readI32(bytes, p, end)
                p += 4
                formatOffset(d32)
            }
            else -> ""
        }

        val ripTargetRva = if (ripDisp != null && is64Bit) {
            val nextRva = insnRva + (p - insnStart)
            nextRva + ripDisp
        } else {
            null
        }
        val inner = if (dispStr.isNotEmpty() && !baseExpr.startsWith("rip")) "$baseExpr$dispStr" else baseExpr
        return ModRmResult(reg, "$segPrefix[$inner]", "byte ptr $segPrefix[$inner]", p, ripTargetRva)
    }

    private fun formatOffset(d: Int): String = when {
        d == 0 -> ""
        d > 0 -> "+0x${d.toString(16)}"
        else -> "-0x${(-d).toString(16)}"
    }

    private fun formatSignedHex(d: Int, includeZero: Boolean = false): String = when {
        d == 0 && includeZero -> "0"
        d >= 0 -> "0x${d.toString(16)}"
        else -> "-0x${(-d).toString(16)}"
    }

    private fun readU8(b: ByteArray, p: Int, end: Int): Int = if (p < end) b[p].toInt() and 0xFF else 0
    private fun readI8(b: ByteArray, p: Int, end: Int): Int = if (p < end) b[p].toInt() else 0
    private fun readU16(b: ByteArray, p: Int, end: Int): Int {
        if (p + 2 > end) return 0
        return (b[p].toInt() and 0xFF) or ((b[p + 1].toInt() and 0xFF) shl 8)
    }
    private fun readI32(b: ByteArray, p: Int, end: Int): Int {
        if (p + 4 > end) return 0
        return (b[p].toInt() and 0xFF) or
            ((b[p + 1].toInt() and 0xFF) shl 8) or
            ((b[p + 2].toInt() and 0xFF) shl 16) or
            ((b[p + 3].toInt() and 0xFF) shl 24)
    }
    private fun readU32(b: ByteArray, p: Int, end: Int): Long = readI32(b, p, end).toLong() and 0xFFFFFFFFL
    private fun readI64(b: ByteArray, p: Int, end: Int): Long {
        if (p + 8 > end) return 0L
        var v = 0L
        for (i in 0 until 8) {
            v = v or ((b[p + i].toLong() and 0xFFL) shl (i * 8))
        }
        return v
    }
}
