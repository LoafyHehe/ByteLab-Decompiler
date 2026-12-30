package com.example.core.engine

import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin ELF32/ELF64 .text/.plt disassembler (ARM64/AArch64, ARM32, x86_64)
 * with optional Rust JNI acceleration via NativeBridge.
 */
object ElfDisassembler {

    private val json = Json { ignoreUnknownKeys = true }

    @Serializable
    data class InstructionLine(
        val address: String = "",
        val bytes: String = "",
        val mnemonic: String = "",
        val operands: String = "",
        val comment: String? = null
    )

    @Serializable
    data class DisassemblyReport(
        val ok: Boolean = false,
        val arch: String = "",
        val bits: Int = 0,
        @SerialName("little_endian") val littleEndian: Boolean = true,
        @SerialName("text_section") val textSection: String = "",
        @SerialName("text_vaddr") val textVaddr: Long = 0L,
        @SerialName("text_size") val textSize: Long = 0L,
        @SerialName("symbol_count") val symbolCount: Int = 0,
        @SerialName("instruction_count") val instructionCount: Int = 0,
        val instructions: List<InstructionLine> = emptyList(),
        val listing: String = "",
        val error: String? = null,
        val viaRustNative: Boolean = false
    )

    fun disassembleFile(file: File, maxInstructions: Int = 260): DisassemblyReport {
        if (NativeBridge.isAvailable) {
            val rawJson = NativeBridge.disassembleElfJson(file.absolutePath, maxInstructions)
            if (!rawJson.isNullOrBlank()) {
                runCatching {
                    return json.decodeFromString<DisassemblyReport>(rawJson).copy(viaRustNative = true)
                }
            }
        }
        val bytes = runCatching { file.readBytes() }.getOrElse { ByteArray(0) }
        return disassembleBytes(bytes, maxInstructions)
    }

    fun extractElfSymbols(bytes: ByteArray): Map<Long, String> {
        if (bytes.size < 52 ||
            bytes[0] != 0x7F.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) return emptyMap()
        val eiClass = bytes[4].toInt() and 0xFF
        val is64 = eiClass == 2
        if ((eiClass != 1 && eiClass != 2) || (is64 && bytes.size < 64)) return emptyMap()
        val le = (bytes[5].toInt() and 0xFF) == 1
        val buf = ByteBuffer.wrap(bytes).order(if (le) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val eShoff = if (is64) buf.getLong(40) else (buf.getInt(32).toLong() and 0xFFFFFFFFL)
        val eShentsize = (if (is64) buf.getShort(58) else buf.getShort(46)).toInt() and 0xFFFF
        val eShnum = (if (is64) buf.getShort(60) else buf.getShort(48)).toInt() and 0xFFFF
        val minSh = if (is64) 64 else 40
        if (eShoff <= 0 || eShnum !in 1..1024 || eShentsize < minSh ||
            eShoff + eShentsize.toLong() * eShnum > bytes.size
        ) return emptyMap()

        data class SymSec(val type: Int, val offset: Long, val size: Long, val link: Int, val entsize: Long)
        val secs = ArrayList<SymSec>(eShnum)
        for (i in 0 until eShnum) {
            val base = (eShoff + i.toLong() * eShentsize).toInt()
            val shType = buf.getInt(base + 4)
            val shOff = if (is64) buf.getLong(base + 24) else (buf.getInt(base + 16).toLong() and 0xFFFFFFFFL)
            val shSize = if (is64) buf.getLong(base + 32) else (buf.getInt(base + 20).toLong() and 0xFFFFFFFFL)
            val shLink = buf.getInt(if (is64) base + 40 else base + 24)
            val shEnt = if (is64) buf.getLong(base + 56) else (buf.getInt(base + 36).toLong() and 0xFFFFFFFFL)
            secs.add(SymSec(shType, shOff, shSize, shLink, shEnt))
        }
        val syms = HashMap<Long, String>()
        secs.forEach { sec ->
            if (sec.type == 2 || sec.type == 11) {
                val strSec = secs.getOrNull(sec.link)
                if (strSec != null && sec.offset >= 0 && sec.offset + sec.size <= bytes.size) {
                    val ent = (if (sec.entsize > 0) sec.entsize else if (is64) 24L else 16L).toInt()
                    var pos = sec.offset.toInt()
                    val end = (sec.offset + sec.size).toInt()
                    while (pos + ent <= end && syms.size < 8192) {
                        val stName = buf.getInt(pos)
                        val stValue = if (is64) buf.getLong(pos + 8) else (buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL)
                        if (stName > 0 && stValue != 0L) {
                            val name = readCStr(bytes, strSec.offset, strSec.size, stName)
                            if (name.isNotBlank()) syms.putIfAbsent(stValue, name)
                        }
                        pos += ent
                    }
                }
            }
        }
        return syms
    }

    fun disassembleBytes(bytes: ByteArray, maxInstructions: Int = 260): DisassemblyReport {
        if (bytes.size < 52 ||
            bytes[0] != 0x7F.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) {
            return DisassemblyReport(ok = false, error = "Not a valid ELF binary")
        }
        val eiClass = bytes[4].toInt() and 0xFF
        val is64 = eiClass == 2
        if (eiClass != 1 && eiClass != 2) return DisassemblyReport(ok = false, error = "Unsupported ELF class $eiClass")
        if (is64 && bytes.size < 64) return DisassemblyReport(ok = false, error = "Truncated ELF64 header")
        val le = (bytes[5].toInt() and 0xFF) == 1
        val buf = ByteBuffer.wrap(bytes).order(if (le) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)

        val eMachine = buf.getShort(18).toInt() and 0xFFFF
        val archName = when (eMachine) {
            183 -> "ARM64 (AArch64)"
            40 -> "ARM32"
            62 -> "x86_64"
            3 -> "x86 (i386)"
            else -> "Machine $eMachine"
        }
        val eShoff = if (is64) buf.getLong(40) else (buf.getInt(32).toLong() and 0xFFFFFFFFL)
        val eShentsize = (if (is64) buf.getShort(58) else buf.getShort(46)).toInt() and 0xFFFF
        val eShnum = (if (is64) buf.getShort(60) else buf.getShort(48)).toInt() and 0xFFFF
        val eShstrndx = (if (is64) buf.getShort(62) else buf.getShort(50)).toInt() and 0xFFFF

        val minSh = if (is64) 64 else 40
        if (eShoff <= 0 || eShnum !in 1..1024 || eShentsize < minSh ||
            eShoff + eShentsize.toLong() * eShnum > bytes.size
        ) {
            return DisassemblyReport(ok = false, arch = archName, error = "Section table unavailable within read cap")
        }

        data class Sec(
            val nameOff: Int,
            val type: Int,
            val addr: Long,
            val offset: Long,
            val size: Long,
            val link: Int,
            val entsize: Long
        )

        val rawSecs = ArrayList<Sec>(eShnum)
        for (i in 0 until eShnum) {
            val base = (eShoff + i.toLong() * eShentsize).toInt()
            val nameOff = buf.getInt(base)
            val shType = buf.getInt(base + 4)
            val shAddr = if (is64) buf.getLong(base + 16) else (buf.getInt(base + 12).toLong() and 0xFFFFFFFFL)
            val shOff = if (is64) buf.getLong(base + 24) else (buf.getInt(base + 16).toLong() and 0xFFFFFFFFL)
            val shSize = if (is64) buf.getLong(base + 32) else (buf.getInt(base + 20).toLong() and 0xFFFFFFFFL)
            val shLink = buf.getInt(if (is64) base + 40 else base + 24)
            val shEnt = if (is64) buf.getLong(base + 56) else (buf.getInt(base + 36).toLong() and 0xFFFFFFFFL)
            rawSecs.add(Sec(nameOff, shType, shAddr, shOff, shSize, shLink, shEnt))
        }

        val shstr = rawSecs.getOrNull(eShstrndx)
        val names = rawSecs.map { s ->
            if (shstr != null) readCStr(bytes, shstr.offset, shstr.size, s.nameOff) else ""
        }

        // Build address -> symbol map
        val syms = HashMap<Long, String>()
        rawSecs.forEach { sec ->
            if (sec.type == 2 || sec.type == 11) {
                val strSec = rawSecs.getOrNull(sec.link)
                if (strSec != null && sec.offset >= 0 && sec.offset + sec.size <= bytes.size) {
                    val ent = (if (sec.entsize > 0) sec.entsize else if (is64) 24L else 16L).toInt()
                    var pos = sec.offset.toInt()
                    val end = (sec.offset + sec.size).toInt()
                    while (pos + ent <= end && syms.size < 8192) {
                        val stName = buf.getInt(pos)
                        val stValue = if (is64) buf.getLong(pos + 8) else (buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL)
                        if (stName > 0 && stValue != 0L) {
                            val name = readCStr(bytes, strSec.offset, strSec.size, stName)
                            if (name.isNotBlank()) syms.putIfAbsent(stValue, name)
                        }
                        pos += ent
                    }
                }
            }
        }

        val textIdx = names.indexOfFirst { it == ".text" && rawSecs[names.indexOf(it)].size > 0 }
            .takeIf { it >= 0 }
            ?: names.indexOfFirst { it == ".plt" && rawSecs[names.indexOf(it)].size > 0 }

        if (textIdx < 0) {
            return DisassemblyReport(ok = false, arch = archName, error = "No .text or .plt section found")
        }
        val text = rawSecs[textIdx]
        val codeStart = text.offset.toInt()
        val codeEnd = minOf((text.offset + text.size).toInt(), bytes.size)
        if (codeStart !in 0 until codeEnd) {
            return DisassemblyReport(ok = false, arch = archName, error = "Code section out of bounds")
        }

        val cap = maxInstructions.coerceIn(1, 1500)
        val insns = when (eMachine) {
            183 -> disasmAarch64(bytes, codeStart, codeEnd, text.addr, le, cap, syms)
            40 -> disasmArm32(bytes, codeStart, codeEnd, text.addr, le, cap, syms)
            62 -> disasmX86_64(bytes, codeStart, codeEnd, text.addr, cap, syms)
            else -> disasmHexWords(bytes, codeStart, codeEnd, text.addr, le, cap)
        }

        val listing = buildString {
            for (insn in insns) {
                val addrLong = insn.address.removePrefix("0x").toLongOrNull(16)
                val sym = if (addrLong != null) syms[addrLong] else null
                if (sym != null) appendLine("\n<$sym>:")
                append("  ${insn.address}: ${insn.bytes.padEnd(12)} ${insn.mnemonic.padEnd(8)} ${insn.operands}")
                if (!insn.comment.isNullOrBlank()) append("  ; ${insn.comment}")
                appendLine()
            }
        }

        return DisassemblyReport(
            ok = true,
            arch = archName,
            bits = if (is64) 64 else 32,
            littleEndian = le,
            textSection = names[textIdx],
            textVaddr = text.addr,
            textSize = text.size,
            symbolCount = syms.size,
            instructionCount = insns.size,
            instructions = insns,
            listing = listing
        )
    }

    private fun readWord(bytes: ByteArray, off: Int, le: Boolean): Long {
        val b0 = bytes[off].toLong() and 0xFF
        val b1 = bytes[off + 1].toLong() and 0xFF
        val b2 = bytes[off + 2].toLong() and 0xFF
        val b3 = bytes[off + 3].toLong() and 0xFF
        return if (le) b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }

    private fun signExtend(v: Long, bits: Int): Long {
        val shift = 64 - bits
        return (v shl shift) shr shift
    }

    private fun arm64Reg(idx: Int, is64: Boolean, zrIsSp: Boolean): String =
        if (idx == 31) {
            if (zrIsSp) (if (is64) "sp" else "wsp") else (if (is64) "xzr" else "wzr")
        } else {
            (if (is64) "x" else "w") + idx
        }

    private fun aarch64Cond(c: Int): String = when (c and 0xF) {
        0 -> "eq"; 1 -> "ne"; 2 -> "hs"; 3 -> "lo"; 4 -> "mi"; 5 -> "pl"; 6 -> "vs"; 7 -> "vc"
        8 -> "hi"; 9 -> "ls"; 10 -> "ge"; 11 -> "lt"; 12 -> "gt"; 13 -> "le"; 14 -> "al"; else -> "nv"
    }

    private fun disasmAarch64(
        bytes: ByteArray,
        start: Int,
        end: Int,
        baseAddr: Long,
        le: Boolean,
        cap: Int,
        syms: Map<Long, String>
    ): List<InstructionLine> {
        val out = ArrayList<InstructionLine>(minOf(cap, (end - start) / 4))
        var off = start
        while (off + 4 <= end && out.size < cap) {
            val w = readWord(bytes, off, le)
            val addr = baseAddr + (off - start)
            val hex = "%08x".format(w)
            val (mnem, ops, comment) = when {
                w == 0xD503201FL -> Triple("nop", "", null)
                w == 0xD65F03C0L -> Triple("ret", "", null)
                (w and 0xFFFFFC1FL) == 0xD65F0000L -> Triple("ret", arm64Reg(((w shr 5) and 31).toInt(), true, false), null)
                (w and 0xFFFFFC1FL) == 0xD61F0000L -> Triple("br", arm64Reg(((w shr 5) and 31).toInt(), true, false), null)
                (w and 0xFFFFFC1FL) == 0xD63F0000L -> Triple("blr", arm64Reg(((w shr 5) and 31).toInt(), true, false), null)
                (w and 0xFFE0001FL) == 0xD4000001L -> Triple("svc", "#0x%x".format((w shr 5) and 0xFFFF), null)
                (w and 0x7C000000L) == 0x14000000L -> {
                    val link = ((w shr 31) and 1L) == 1L
                    val imm = signExtend(w and 0x03FFFFFFL, 26) shl 2
                    val target = addr + imm
                    Triple(if (link) "bl" else "b", "0x${java.lang.Long.toHexString(target)}", syms[target])
                }
                (w and 0xFF000010L) == 0x54000000L -> {
                    val imm = signExtend((w shr 5) and 0x7FFFFL, 19) shl 2
                    val target = addr + imm
                    Triple("b.${aarch64Cond((w and 0xF).toInt())}", "0x${java.lang.Long.toHexString(target)}", syms[target])
                }
                (w and 0x7E000000L) == 0x34000000L -> {
                    val sf = ((w shr 31) and 1L) == 1L
                    val op = ((w shr 24) and 1L) == 1L
                    val imm = signExtend((w shr 5) and 0x7FFFFL, 19) shl 2
                    val target = addr + imm
                    val rt = (w and 31).toInt()
                    Triple(if (op) "cbnz" else "cbz", "${arm64Reg(rt, sf, false)}, 0x${java.lang.Long.toHexString(target)}", syms[target])
                }
                (w and 0x1F000000L) == 0x10000000L -> {
                    val adrp = ((w shr 31) and 1L) == 1L
                    val rd = (w and 31).toInt()
                    val imm = signExtend((((w shr 5) and 0x7FFFFL) shl 2) or ((w shr 29) and 3L), 21)
                    val target = if (adrp) (addr and 0xFFF.inv()) + (imm shl 12) else addr + imm
                    Triple(if (adrp) "adrp" else "adr", "${arm64Reg(rd, true, false)}, 0x${java.lang.Long.toHexString(target)}", syms[target])
                }
                (w and 0x1F800000L) == 0x11000000L -> {
                    val sf = ((w shr 31) and 1L) == 1L
                    val op = ((w shr 30) and 1L) == 1L
                    val sh = ((w shr 22) and 1L) == 1L
                    val imm12 = ((w shr 10) and 0xFFFL) shl (if (sh) 12 else 0)
                    val rn = ((w shr 5) and 31).toInt()
                    val rd = (w and 31).toInt()
                    Triple(if (op) "sub" else "add", "${arm64Reg(rd, sf, true)}, ${arm64Reg(rn, sf, true)}, #0x%x".format(imm12), null)
                }
                (w and 0x1F800000L) == 0x12800000L -> {
                    val sf = ((w shr 31) and 1L) == 1L
                    val opc = ((w shr 29) and 3L).toInt()
                    val hw = ((w shr 21) and 3L).toInt()
                    val imm16 = (w shr 5) and 0xFFFFL
                    val rd = (w and 31).toInt()
                    val m = when (opc) { 0 -> "movn"; 2 -> "movz"; 3 -> "movk"; else -> "mov?" }
                    val lsl = if (hw > 0) ", lsl #${hw * 16}" else ""
                    Triple(m, "${arm64Reg(rd, sf, false)}, #0x%x%s".format(imm16, lsl), null)
                }
                (w and 0x7FE0FFE0L) == 0x2A0003E0L -> {
                    val sf = ((w shr 31) and 1L) == 1L
                    val rm = ((w shr 16) and 31).toInt()
                    val rd = (w and 31).toInt()
                    Triple("mov", "${arm64Reg(rd, sf, false)}, ${arm64Reg(rm, sf, false)}", null)
                }
                (w and 0x3B000000L) == 0x39000000L -> {
                    val size = ((w shr 30) and 3L).toInt()
                    val load = ((w shr 22) and 1L) == 1L
                    val imm12 = ((w shr 10) and 0xFFFL) shl size
                    val rn = ((w shr 5) and 31).toInt()
                    val rt = (w and 31).toInt()
                    Triple(if (load) "ldr" else "str", "${arm64Reg(rt, size == 3, false)}, [${arm64Reg(rn, true, true)}, #0x%x]".format(imm12), null)
                }
                else -> Triple(".word", "0x%08x".format(w), null)
            }
            out.add(InstructionLine("0x${java.lang.Long.toHexString(addr).padStart(8, '0')}", hex, mnem, ops, comment))
            off += 4
        }
        return out
    }

    private fun disasmArm32(
        bytes: ByteArray,
        start: Int,
        end: Int,
        baseAddr: Long,
        le: Boolean,
        cap: Int,
        syms: Map<Long, String>
    ): List<InstructionLine> {
        val out = ArrayList<InstructionLine>(minOf(cap, (end - start) / 4))
        var off = start
        while (off + 4 <= end && out.size < cap) {
            val w = readWord(bytes, off, le)
            val addr = baseAddr + (off - start)
            val (mnem, ops, comment) = when {
                w == 0xE1A00000L -> Triple("nop", "", null)
                w == 0xE12FFF1EL -> Triple("bx", "lr", null)
                (w and 0x0F000000L) == 0x0F000000L -> Triple("svc", "#0x%x".format(w and 0xFFFFFFL), null)
                (w and 0x0E000000L) == 0x0A000000L -> {
                    val link = ((w shr 24) and 1L) == 1L
                    val target = addr + 8 + (signExtend(w and 0xFFFFFFL, 24) shl 2)
                    Triple(if (link) "bl" else "b", "0x${java.lang.Long.toHexString(target)}", syms[target])
                }
                (w and 0x0FE00000L) == 0x03A00000L -> Triple("mov", "r${(w shr 12) and 0xF}, #0x%x".format(w and 0xFFL), null)
                else -> Triple(".word", "0x%08x".format(w), null)
            }
            out.add(InstructionLine("0x${java.lang.Long.toHexString(addr).padStart(8, '0')}", "%08x".format(w), mnem, ops, comment))
            off += 4
        }
        return out
    }

    private fun disasmX86_64(
        bytes: ByteArray,
        start: Int,
        end: Int,
        baseAddr: Long,
        cap: Int,
        syms: Map<Long, String>
    ): List<InstructionLine> {
        val regs = arrayOf("rax", "rcx", "rdx", "rbx", "rsp", "rbp", "rsi", "rdi", "r8", "r9", "r10", "r11", "r12", "r13", "r14", "r15")
        val out = ArrayList<InstructionLine>(cap)
        var off = start
        while (off < end && out.size < cap) {
            val insnStart = off
            val addr = baseAddr + (off - start)
            if (off + 4 <= end &&
                bytes[off] == 0xF3.toByte() && bytes[off + 1] == 0x0F.toByte() &&
                bytes[off + 2] == 0x1E.toByte() && bytes[off + 3] == 0xFA.toByte()
            ) {
                off += 4
                out.add(lineX64(addr, bytes, insnStart, off, "endbr64", "", null))
                continue
            }
            var rex = -1
            val b0 = bytes[off].toInt() and 0xFF
            if (b0 in 0x40..0x4F) {
                rex = b0
                off++
                if (off >= end) break
            }
            val op = bytes[off].toInt() and 0xFF
            val rexB = if (rex >= 0) ((rex and 1) shl 3) else 0
            val rexR = if (rex >= 0) (((rex shr 2) and 1) shl 3) else 0
            val rexW = rex >= 0 && (rex and 8) != 0
            when {
                op == 0x90 -> { off++; out.add(lineX64(addr, bytes, insnStart, off, "nop", "", null)) }
                op == 0xC3 -> { off++; out.add(lineX64(addr, bytes, insnStart, off, "ret", "", null)) }
                op == 0xCC -> { off++; out.add(lineX64(addr, bytes, insnStart, off, "int3", "", null)) }
                op in 0x50..0x57 -> { off++; out.add(lineX64(addr, bytes, insnStart, off, "push", regs[(op - 0x50) or rexB], null)) }
                op in 0x58..0x5F -> { off++; out.add(lineX64(addr, bytes, insnStart, off, "pop", regs[(op - 0x58) or rexB], null)) }
                (op == 0xE8 || op == 0xE9) && off + 5 <= end -> {
                    val rel = ByteBuffer.wrap(bytes, off + 1, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong()
                    off += 5
                    val target = baseAddr + (off - start) + rel
                    out.add(lineX64(addr, bytes, insnStart, off, if (op == 0xE8) "call" else "jmp", "0x${java.lang.Long.toHexString(target)}", syms[target]))
                }
                op == 0xEB && off + 2 <= end -> {
                    val rel = bytes[off + 1].toLong()
                    off += 2
                    val target = baseAddr + (off - start) + rel
                    out.add(lineX64(addr, bytes, insnStart, off, "jmp", "0x${java.lang.Long.toHexString(target)}", syms[target]))
                }
                op == 0x0F && off + 2 <= end && (bytes[off + 1].toInt() and 0xFF) == 0x05 -> {
                    off += 2; out.add(lineX64(addr, bytes, insnStart, off, "syscall", "", null))
                }
                (op == 0x89 || op == 0x8B || op == 0x31 || op == 0x39 || op == 0x01 || op == 0x29) && off + 2 <= end -> {
                    val modrm = bytes[off + 1].toInt() and 0xFF
                    if ((modrm shr 6) == 3) {
                        val reg = regs[((modrm shr 3) and 7) or rexR]
                        val rm = regs[(modrm and 7) or rexB]
                        val m = when (op) { 0x89, 0x8B -> "mov"; 0x31 -> "xor"; 0x39 -> "cmp"; 0x01 -> "add"; else -> "sub" }
                        off += 2
                        out.add(lineX64(addr, bytes, insnStart, off, m, if (op == 0x8B) "$reg, $rm" else "$rm, $reg", null))
                    } else {
                        off += 2
                        out.add(lineX64(addr, bytes, insnStart, off, ".bytes", "op=%02x modrm=%02x".format(op, modrm), null))
                    }
                }
                op in 0xB8..0xBF && !rexW && off + 5 <= end -> {
                    val imm = readWord(bytes, off + 1, true)
                    off += 5
                    out.add(lineX64(addr, bytes, insnStart, off, "mov", "${regs[(op - 0xB8) or rexB]}, 0x%x".format(imm), null))
                }
                else -> {
                    off++
                    out.add(lineX64(addr, bytes, insnStart, off, ".byte", "0x%02x".format(op), null))
                }
            }
        }
        return out
    }

    private fun lineX64(
        addr: Long,
        bytes: ByteArray,
        start: Int,
        end: Int,
        mnem: String,
        ops: String,
        comment: String?
    ): InstructionLine {
        val hex = (start until end).joinToString("") { "%02x".format(bytes[it].toInt() and 0xFF) }
        return InstructionLine("0x${java.lang.Long.toHexString(addr).padStart(8, '0')}", hex, mnem, ops, comment)
    }

    private fun disasmHexWords(bytes: ByteArray, start: Int, end: Int, baseAddr: Long, le: Boolean, cap: Int): List<InstructionLine> {
        val out = ArrayList<InstructionLine>()
        var off = start
        while (off + 4 <= end && out.size < cap) {
            val w = readWord(bytes, off, le)
            out.add(InstructionLine("0x${java.lang.Long.toHexString(baseAddr + (off - start)).padStart(8, '0')}", "%08x".format(w), ".word", "0x%08x".format(w)))
            off += 4
        }
        return out
    }

    private fun readCStr(bytes: ByteArray, tableOff: Long, tableSize: Long, relOff: Int): String {
        if (tableOff < 0 || tableSize <= 0 || relOff < 0) return ""
        val start = tableOff + relOff
        val tableEnd = minOf(tableOff + tableSize, bytes.size.toLong())
        if (start >= tableEnd) return ""
        var end = start.toInt()
        val maxEnd = minOf(tableEnd.toInt(), start.toInt() + 192)
        while (end < maxEnd && bytes[end] != 0.toByte()) end++
        return String(bytes, start.toInt(), end - start.toInt(), Charsets.US_ASCII)
    }
}
