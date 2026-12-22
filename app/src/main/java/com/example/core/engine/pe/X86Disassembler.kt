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
        val branchCond: String? = null
    ) {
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
    private val CC_NAMES = arrayOf("o", "no", "b", "ae", "z", "nz", "be", "a", "s", "ns", "p", "np", "l", "ge", "le", "g")
    private val ALU_NAMES = arrayOf("add", "or", "adc", "sbb", "and", "sub", "xor", "cmp")

    fun disassembleRange(
        bytes: ByteArray,
        startOffset: Int,
        startRva: Long,
        maxBytes: Int,
        is64Bit: Boolean,
        maxInstructions: Int = 400
    ): List<DecodedInstruction> {
        val out = ArrayList<DecodedInstruction>(minOf(maxInstructions, 128))
        var off = startOffset
        val endOffset = minOf(bytes.size, startOffset + maxBytes)
        while (off < endOffset && out.size < maxInstructions) {
            val rva = startRva + (off - startOffset)
            val insn = decodeOne(bytes, off, endOffset, rva, is64Bit)
            out += insn
            off += insn.length
            // Stop trailing int3 padding runs
            if (insn.mnemonic == "int3" && off < endOffset && (bytes[off].toInt() and 0xFF) == 0xCC) {
                var pad = 0
                while (off + pad < endOffset && (bytes[off + pad].toInt() and 0xFF) == 0xCC) pad++
                if (pad >= 2) break
            }
        }
        return out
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
        var rexW = false
        var rexR = 0
        var rexX = 0
        var rexB = 0

        // Prefixes
        while (pos < end && pos - start < 5) {
            val b = bytes[pos].toInt() and 0xFF
            when (b) {
                0x66 -> { has66 = true; pos++ }
                0x67, 0xF0, 0x2E, 0x3E, 0x26, 0x36, 0x64, 0x65 -> pos++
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
            cond: String? = null
        ): DecodedInstruction {
            val actualLen = lenFromStart.coerceIn(1, (end - start).coerceAtLeast(1))
            val hex = (start until start + minOf(actualLen, 8)).joinToString("") {
                "%02X".format(bytes[it].toInt() and 0xFF)
            }
            val fullMnem = if (repPrefix != null && mnemonic in listOf("ret", "movsb", "stosb")) mnemonic else mnemonic
            return DecodedInstruction(rva, actualLen, hex, fullMnem, operands, flow, targetRva, memDispRva, cond)
        }

        if (pos >= end) return finish(1, "db", "0x00")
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
            0x99 -> return finish(pos - start, if (rexW) "cqo" else "cdq", "")
            0xC3 -> return finish(pos - start, "ret", "", FlowKind.RETURN)
            0xC2 -> {
                val imm = readU16(bytes, pos, end)
                return finish((pos + 2) - start, "ret", "0x${imm.toString(16)}", FlowKind.RETURN)
            }
            0xC9 -> return finish(pos - start, "leave", "")
            0xCC -> return finish(pos - start, "int3", "")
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
                return if (rexW && is64Bit) {
                    val imm = readI64(bytes, pos, end)
                    finish((pos + 8) - start, "mov", "$r, 0x${imm.toULong().toString(16)}")
                } else {
                    val imm = readU32(bytes, pos, end)
                    finish((pos + 4) - start, "mov", "$r, 0x${imm.toString(16)}")
                }
            }
            0x3C -> {
                val imm = readU8(bytes, pos, end)
                return finish((pos + 1) - start, "cmp", "al, 0x${imm.toString(16)}")
            }
            0x3D -> {
                val imm = readU32(bytes, pos, end)
                return finish((pos + 4) - start, "cmp", "${if (rexW) "rax" else "eax"}, 0x${imm.toString(16)}")
            }
            0xA8 -> {
                val imm = readU8(bytes, pos, end)
                return finish((pos + 1) - start, "test", "al, 0x${imm.toString(16)}")
            }
            0xA9 -> {
                val imm = readU32(bytes, pos, end)
                return finish((pos + 4) - start, "test", "${if (rexW) "rax" else "eax"}, 0x${imm.toString(16)}")
            }
        }

        // Two-byte 0x0F opcodes
        if (op == 0x0F && pos < end) {
            val op2 = bytes[pos].toInt() and 0xFF
            pos++
            when (op2) {
                0x1F -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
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
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
                    val reg = regName(mod.reg or rexR)
                    return finish(mod.nextPos - start, mnem, "$reg, ${mod.memText}", memDispRva = mod.ripTargetRva)
                }
                in 0x40..0x4F -> {
                    val cond = CC_NAMES[op2 - 0x40]
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
                    val reg = regName(mod.reg or rexR)
                    return finish(mod.nextPos - start, "cmov$cond", "$reg, ${mod.memText}", memDispRva = mod.ripTargetRva)
                }
                in 0x90..0x9F -> {
                    val cond = CC_NAMES[op2 - 0x90]
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
                    return finish(mod.nextPos - start, "set$cond", mod.memTextByte)
                }
            }
            return finish(pos - start, "db", "0x0F 0x${op2.toString(16)}")
        }

        // ModRM-based ALU & MOV / LEA / TEST / CALL / JMP groups
        if (pos < end) {
            when (op) {
                0x88, 0x89, 0x8A, 0x8B, 0x8D, 0x84, 0x85, 0x63 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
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
                0x20, 0x21, 0x22, 0x23,
                0x28, 0x29, 0x2A, 0x2B,
                0x30, 0x31, 0x32, 0x33,
                0x38, 0x39, 0x3A, 0x3B -> {
                    val alu = ALU_NAMES[(op shr 3) and 7]
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
                    val isByte = (op and 1) == 0
                    val dirToReg = (op and 2) != 0
                    val reg = regName(mod.reg or rexR, byteOp = isByte)
                    val rm = if (isByte) mod.memTextByte else mod.memText
                    val ops = if (dirToReg) "$reg, $rm" else "$rm, $reg"
                    return finish(mod.nextPos - start, alu, ops, memDispRva = mod.ripTargetRva)
                }
                // Group 1: ALU r/m, imm
                0x80, 0x81, 0x83 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
                    val alu = ALU_NAMES[mod.reg and 7]
                    val isByte = op == 0x80
                    val immLen = if (op == 0x81) 4 else 1
                    val imm = when (immLen) {
                        4 -> formatSignedHex(readI32(bytes, mod.nextPos, end))
                        else -> formatSignedHex(readI8(bytes, mod.nextPos, end))
                    }
                    val rm = if (isByte) mod.memTextByte else mod.memText
                    return finish((mod.nextPos + immLen) - start, alu, "$rm, $imm", memDispRva = mod.ripTargetRva)
                }
                // MOV r/m, imm
                0xC6, 0xC7 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
                    val immLen = if (op == 0xC6) 1 else 4
                    val imm = if (immLen == 1) readU8(bytes, mod.nextPos, end).toLong() else readU32(bytes, mod.nextPos, end)
                    val rm = if (op == 0xC6) mod.memTextByte else mod.memText
                    return finish((mod.nextPos + immLen) - start, "mov", "$rm, 0x${imm.toString(16)}", memDispRva = mod.ripTargetRva)
                }
                // Shifts
                0xC0, 0xC1, 0xD0, 0xD1, 0xD2, 0xD3 -> {
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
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
                    val mod = decodeModRm(bytes, pos, end, rva, start, is64Bit, rexB, rexX, rexW)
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
                    return finish(
                        mod.nextPos - start,
                        mnem,
                        mod.memText,
                        flow = flow,
                        targetRva = mod.ripTargetRva,
                        memDispRva = mod.ripTargetRva
                    )
                }
            }
        }

        // ALU AL/EAX, imm
        if ((op and 0xC7) in listOf(0x04, 0x05)) {
            val alu = ALU_NAMES[(op shr 3) and 7]
            return if ((op and 1) == 0) {
                val imm = readU8(bytes, pos, end)
                finish((pos + 1) - start, alu, "al, 0x${imm.toString(16)}")
            } else {
                val imm = readU32(bytes, pos, end)
                finish((pos + 4) - start, alu, "${if (rexW) "rax" else "eax"}, 0x${imm.toString(16)}")
            }
        }

        return finish(pos - start, "db", "0x${op.toString(16)}")
    }

    private data class ModRmResult(
        val reg: Int,
        val memText: String,
        val memTextByte: String,
        val nextPos: Int,
        val ripTargetRva: Long?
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
        rexW: Boolean
    ): ModRmResult {
        if (pos >= end) return ModRmResult(0, "?", "?", pos, null)
        val modrm = bytes[pos].toInt() and 0xFF
        val mod = (modrm ushr 6) and 3
        val reg = (modrm ushr 3) and 7
        val rm = modrm and 7
        var p = pos + 1

        if (mod == 3) {
            val r = rm or rexB
            val wide = if (rexW && is64Bit) GPR64[r] else GPR32[r]
            return ModRmResult(reg, wide, GPR8[r], p, null)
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
        return ModRmResult(reg, "[$inner]", "byte ptr [$inner]", p, ripTargetRva)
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
