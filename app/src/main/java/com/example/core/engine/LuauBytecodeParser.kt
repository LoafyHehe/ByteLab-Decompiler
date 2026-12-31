package com.example.core.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Pure-Kotlin static Luau (.luau / compiled Luau bytecode v3-v6) parser, disassembler,
 * and structured pseudocode reconstructor.
 *
 * Strictly offline static inspection for legitimate reverse engineering and script analysis.
 */
object LuauBytecodeParser {

    const val MIN_VERSION = 3
    const val MAX_VERSION = 6
    private const val MAX_STRINGS = 16_384
    private const val MAX_PROTOS = 4_096
    private const val MAX_INSNS_PER_PROTO = 16_384
    private const val MAX_CONSTANTS_PER_PROTO = 8_192

    data class LuauConstant(
        val kind: String,
        val displayValue: String
    )

    data class LuauInstruction(
        val pc: Int,
        val rawWord: Int,
        val opcode: Int,
        val mnemonic: String,
        val a: Int,
        val b: Int,
        val c: Int,
        val d: Int,
        val e: Int,
        val aux: Int?,
        val comment: String
    )

    data class LuauProto(
        val index: Int,
        val maxStackSize: Int,
        val numParams: Int,
        val numUpvalues: Int,
        val isVararg: Boolean,
        val debugName: String?,
        val instructions: List<LuauInstruction>,
        val constants: List<LuauConstant>,
        val childProtoIds: List<Int>
    )

    data class LuauChunkResult(
        val isValidLuauBytecode: Boolean,
        val version: Int,
        val typesVersion: Int,
        val stringTable: List<String>,
        val protos: List<LuauProto>,
        val mainProtoId: Int,
        val notes: List<String> = emptyList()
    )

    private val OPCODES = arrayOf(
        "NOP", "BREAK", "LOADNIL", "LOADB", "LOADN", "LOADK", "MOVE",
        "GETGLOBAL", "SETGLOBAL", "GETUPVAL", "SETUPVAL", "CLOSEUPVALS",
        "GETIMPORT", "GETTABLE", "SETTABLE", "GETTABLEKS", "SETTABLEKS",
        "GETTABLEN", "SETTABLEN", "NEWCLOSURE", "NAMECALL", "CALL", "RETURN",
        "JUMP", "JUMPBACK", "JUMPIF", "JUMPIFNOT", "JUMPIFEQ", "JUMPIFLE",
        "JUMPIFLT", "JUMPIFNOTEQ", "JUMPIFNOTLE", "JUMPIFNOTLT",
        "ADD", "SUB", "MUL", "DIV", "MOD", "POW",
        "ADDK", "SUBK", "MULK", "DIVK", "MODK", "POWK",
        "AND", "OR", "ANDK", "ORK", "CONCAT", "NOT", "MINUS", "LENGTH",
        "NEWTABLE", "DUPTABLE", "SETLIST", "FORNPREP", "FORNLOOP", "FORGLOOP",
        "FORGPREP_INEXT", "FASTCALL3", "FORGPREP_NEXT", "NATIVECALL",
        "GETVARARGS", "DUPCLOSURE", "PREPVARARGS", "LOADKX", "JUMPX",
        "FASTCALL", "COVERAGE", "CAPTURE", "SUBRK", "DIVRK",
        "FASTCALL1", "FASTCALL2", "FASTCALL2K", "FORGPREP",
        "JUMPXEQKNIL", "JUMPXEQKB", "JUMPXEQKN", "JUMPXEQKS", "IDIV", "IDIVK"
    )

    private fun hasAuxWord(opcode: Int): Boolean = when (opcode) {
        7, 8,       // GETGLOBAL, SETGLOBAL
        12,         // GETIMPORT
        15, 16,     // GETTABLEKS, SETTABLEKS
        20,         // NAMECALL
        27, 28, 29, // JUMPIFEQ, JUMPIFLE, JUMPIFLT
        30, 31, 32, // JUMPIFNOTEQ, JUMPIFNOTLE, JUMPIFNOTLT
        53,         // NEWTABLE
        55,         // SETLIST
        58,         // FORGLOOP
        60,         // FASTCALL3
        66,         // LOADKX
        74, 75,     // FASTCALL2, FASTCALL2K
        77, 78, 79, 80 // JUMPXEQKNIL, JUMPXEQKB, JUMPXEQKN, JUMPXEQKS
        -> true
        else -> false
    }

    /**
     * Heuristic check for compiled Luau bytecode (not Lua 5.x `0x1B Lua` or LuaJIT `0x1B LJ`).
     * Version byte is 3..6; for version >= 4 the next byte is typesVersion (1..3).
     * Rejects printable ASCII text so plain `.luau` source scripts are not misclassified.
     */
    fun isLuauBytecode(bytes: ByteArray): Boolean {
        if (bytes.size < 4) return false
        if (bytes[0] == 0x1B.toByte()) return false
        val version = bytes[0].toInt() and 0xFF
        if (version !in MIN_VERSION..MAX_VERSION) return false
        if (version >= 4) {
            val typesVer = bytes[1].toInt() and 0xFF
            if (typesVer !in 1..3) return false
        }
        return true
    }

    private class Reader(val bytes: ByteArray) {
        var pos: Int = 0
        val remaining: Int get() = (bytes.size - pos).coerceAtLeast(0)

        fun readU8(): Int {
            if (pos >= bytes.size) return 0
            return bytes[pos++].toInt() and 0xFF
        }

        fun readVarInt(): Int {
            var result = 0
            var shift = 0
            while (pos < bytes.size && shift < 35) {
                val b = readU8()
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        fun readI32LE(): Int {
            if (remaining < 4) {
                pos = bytes.size
                return 0
            }
            val value = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
            pos += 4
            return value
        }

        fun readF64LE(): Double {
            if (remaining < 8) {
                pos = bytes.size
                return 0.0
            }
            val value = ByteBuffer.wrap(bytes, pos, 8).order(ByteOrder.LITTLE_ENDIAN).double
            pos += 8
            return value
        }

        fun readString(len: Int): String {
            if (len <= 0 || remaining <= 0) return ""
            val actual = min(len, remaining)
            val str = String(bytes, pos, actual, Charsets.UTF_8)
            pos += actual
            return str
        }

        fun skip(n: Int) {
            pos = (pos + n.coerceAtLeast(0)).coerceAtMost(bytes.size)
        }
    }

    fun parseLuauBytecode(bytes: ByteArray): LuauChunkResult {
        if (!isLuauBytecode(bytes)) {
            return LuauChunkResult(
                isValidLuauBytecode = false,
                version = 0,
                typesVersion = 0,
                stringTable = emptyList(),
                protos = emptyList(),
                mainProtoId = -1,
                notes = listOf("Header does not match Luau bytecode versions $MIN_VERSION..$MAX_VERSION.")
            )
        }

        val r = Reader(bytes)
        val version = r.readU8()
        val typesVersion = if (version >= 4) r.readU8() else 0
        val notes = mutableListOf<String>()

        return try {
            val stringCount = r.readVarInt().coerceIn(0, MAX_STRINGS)
            val strings = ArrayList<String>(stringCount)
            for (i in 0 until stringCount) {
                if (r.remaining == 0) break
                val len = r.readVarInt()
                strings.add(r.readString(len))
            }

            // Skip optional userdata type remapping table introduced in Luau v6 / typesVersion 3
            if (typesVersion == 3) {
                var guard = 0
                while (r.remaining > 0 && guard++ < 1024) {
                    val idx = r.readU8()
                    if (idx == 0) break
                    r.readVarInt()
                }
            }

            val protoCount = r.readVarInt().coerceIn(0, MAX_PROTOS)
            val protos = ArrayList<LuauProto>(protoCount)

            for (protoIdx in 0 until protoCount) {
                if (r.remaining < 4) break
                val maxStack = r.readU8()
                val numParams = r.readU8()
                val numUpvalues = r.readU8()
                val isVararg = r.readU8() != 0

                if (version >= 4) {
                    val _flags = r.readU8()
                    val typeInfoSize = r.readVarInt()
                    if (typeInfoSize in 1..r.remaining) {
                        r.skip(typeInfoSize)
                    }
                }

                val codeSize = r.readVarInt().coerceIn(0, MAX_INSNS_PER_PROTO)
                val rawWords = IntArray(codeSize) { r.readI32LE() }

                val constCount = r.readVarInt().coerceIn(0, MAX_CONSTANTS_PER_PROTO)
                val constants = ArrayList<LuauConstant>(constCount)
                for (c in 0 until constCount) {
                    if (r.remaining == 0) break
                    val tag = r.readU8()
                    when (tag) {
                        0 -> constants.add(LuauConstant("nil", "nil"))
                        1 -> constants.add(LuauConstant("bool", if (r.readU8() != 0) "true" else "false"))
                        2 -> {
                            val d = r.readF64LE()
                            val label = if (d % 1.0 == 0.0 && d in -1e15..1e15) d.toLong().toString() else d.toString()
                            constants.add(LuauConstant("number", label))
                        }
                        3 -> {
                            val sid = r.readVarInt()
                            val text = strings.getOrNull(sid - 1) ?: "<str#$sid>"
                            constants.add(LuauConstant("string", "\"${escapeLua(text)}\""))
                        }
                        4 -> {
                            val importId = r.readI32LE()
                            val resolved = resolveImportName(importId, constants)
                            constants.add(LuauConstant("import", resolved))
                        }
                        5 -> {
                            val keyCount = r.readVarInt().coerceIn(0, 1024)
                            val keys = (0 until keyCount).map {
                                val ki = r.readVarInt()
                                constants.getOrNull(ki)?.displayValue ?: "k$ki"
                            }
                            constants.add(LuauConstant("table", "{ ${keys.take(6).joinToString(", ")} }"))
                        }
                        6 -> {
                            val fid = r.readVarInt()
                            constants.add(LuauConstant("closure", "proto_$fid"))
                        }
                        7 -> {
                            val x = r.readF64LE()
                            val y = r.readF64LE()
                            val z = r.readF64LE()
                            r.readF64LE() // padding w
                            constants.add(LuauConstant("vector", "Vector3.new($x, $y, $z)"))
                        }
                        else -> constants.add(LuauConstant("tag_$tag", "?"))
                    }
                }

                val childCount = r.readVarInt().coerceIn(0, MAX_PROTOS)
                val childProtos = ArrayList<Int>(childCount)
                for (i in 0 until childCount) {
                    if (r.remaining == 0) break
                    childProtos.add(r.readVarInt())
                }

                val _lineDefined = r.readVarInt()
                val debugNameIdx = r.readVarInt()
                val debugName = if (debugNameIdx > 0) strings.getOrNull(debugNameIdx - 1) else null

                // Optional lineinfo section
                if (r.remaining > 0 && r.readU8() != 0) {
                    val lineGapLog2 = r.readU8()
                    val intervals = ((codeSize - 1) ushr lineGapLog2.coerceIn(0, 24)) + 1
                    r.skip(codeSize)
                    r.skip(intervals * 4)
                }

                // Optional debuginfo section
                if (r.remaining > 0 && r.readU8() != 0) {
                    val localCount = r.readVarInt().coerceIn(0, 1024)
                    for (i in 0 until localCount) {
                        r.readVarInt(); r.readVarInt(); r.readVarInt(); r.readU8()
                    }
                    val upvalCount = r.readVarInt().coerceIn(0, 256)
                    for (i in 0 until upvalCount) {
                        r.readVarInt()
                    }
                }

                val instructions = decodeInstructions(rawWords, constants)
                protos.add(
                    LuauProto(
                        index = protoIdx,
                        maxStackSize = maxStack,
                        numParams = numParams,
                        numUpvalues = numUpvalues,
                        isVararg = isVararg,
                        debugName = debugName,
                        instructions = instructions,
                        constants = constants,
                        childProtoIds = childProtos
                    )
                )
            }

            val mainId = if (r.remaining > 0) r.readVarInt().coerceIn(0, (protos.size - 1).coerceAtLeast(0)) else (protos.size - 1)
            LuauChunkResult(
                isValidLuauBytecode = true,
                version = version,
                typesVersion = typesVersion,
                stringTable = strings,
                protos = protos,
                mainProtoId = mainId,
                notes = notes
            )
        } catch (t: Exception) {
            notes.add("Truncated or non-standard Luau chunk: ${t.message ?: t::class.simpleName}")
            LuauChunkResult(
                isValidLuauBytecode = true,
                version = version,
                typesVersion = typesVersion,
                stringTable = emptyList(),
                protos = emptyList(),
                mainProtoId = -1,
                notes = notes
            )
        }
    }

    private fun resolveImportName(importId: Int, constants: List<LuauConstant>): String {
        val count = (importId ushr 30) and 3
        if (count == 0) return "<import>"
        val ids = listOf(
            (importId ushr 20) and 0x3FF,
            (importId ushr 10) and 0x3FF,
            importId and 0x3FF
        )
        return ids.take(count)
            .map { constants.getOrNull(it)?.displayValue?.trim('"') ?: "k$it" }
            .joinToString(".")
    }

    private fun decodeInstructions(rawWords: IntArray, constants: List<LuauConstant>): List<LuauInstruction> {
        val out = ArrayList<LuauInstruction>(rawWords.size)
        var pc = 0
        while (pc < rawWords.size) {
            val word = rawWords[pc]
            val op = word and 0xFF
            val a = (word ushr 8) and 0xFF
            val b = (word ushr 16) and 0xFF
            val c = (word ushr 24) and 0xFF
            val d = (word shr 16) // signed 16-bit
            val e = (word shr 8)  // signed 24-bit
            val mnemonic = OPCODES.getOrElse(op) { "OP_$op" }
            val aux = if (hasAuxWord(op) && pc + 1 < rawWords.size) rawWords[pc + 1] else null

            val comment = buildComment(op, mnemonic, a, b, c, d, aux, constants)
            out.add(LuauInstruction(pc, word, op, mnemonic, a, b, c, d, e, aux, comment))
            pc += if (aux != null) 2 else 1
        }
        return out
    }

    private fun buildComment(
        op: Int,
        mnemonic: String,
        a: Int,
        b: Int,
        c: Int,
        d: Int,
        aux: Int?,
        constants: List<LuauConstant>
    ): String = when (op) {
        2 -> "r$a = nil"
        3 -> "r$a = ${b != 0}" + if (c != 0) " ; skip next" else ""
        4 -> "r$a = $d"
        5 -> "r$a = ${constants.getOrNull(d)?.displayValue ?: "K[$d]"}"
        6 -> "r$a = r$b"
        7 -> "r$a = _ENV[${aux?.let { constants.getOrNull(it)?.displayValue } ?: "aux"}]"
        8 -> "_ENV[${aux?.let { constants.getOrNull(it)?.displayValue } ?: "aux"}] = r$a"
        12 -> "r$a = ${constants.getOrNull(d)?.displayValue ?: "import[$d]"}"
        15 -> "r$a = r$b[${aux?.let { constants.getOrNull(it)?.displayValue } ?: "aux"}]"
        16 -> "r$b[${aux?.let { constants.getOrNull(it)?.displayValue } ?: "aux"}] = r$a"
        20 -> "r$a = r$b; r${a + 1} = r$b:${aux?.let { constants.getOrNull(it)?.displayValue?.trim('"') } ?: "method"}"
        21 -> {
            val nArgs = if (b == 0) "..." else "${b - 1}"
            val nRet = if (c == 0) "..." else "${c - 1}"
            "r$a($nArgs args) -> $nRet ret"
        }
        22 -> if (b == 1) "return" else "return r$a.. (${if (b == 0) "..." else "${b - 1}"})"
        23, 24 -> "goto pc+${d + 1}"
        33 -> "r$a = r$b + r$c"
        34 -> "r$a = r$b - r$c"
        35 -> "r$a = r$b * r$c"
        36 -> "r$a = r$b / r$c"
        37 -> "r$a = r$b % r$c"
        38 -> "r$a = r$b ^ r$c"
        49 -> "r$a = r$b .. r$c"
        53 -> "r$a = {}"
        else -> "$mnemonic A=$a B=$b C=$c"
    }

    private fun escapeLua(s: String): String =
        s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
            .take(160)

    /**
     * Generates readable Luau pseudocode plus optional disassembly listing for ByteLab's editor.
     */
    fun decompileLuau(parsed: LuauChunkResult): String = buildString {
        if (!parsed.isValidLuauBytecode) {
            appendLine("-- Invalid or unsupported Luau bytecode chunk")
            parsed.notes.forEach { appendLine("-- Note: $it") }
            return@buildString
        }

        appendLine("-- ByteLab Static Luau Decompiler")
        appendLine("-- Bytecode Version : v${parsed.version} (types v${parsed.typesVersion})")
        appendLine("-- Strings          : ${parsed.stringTable.size}")
        appendLine("-- Prototypes       : ${parsed.protos.size} (main = proto_${parsed.mainProtoId})")
        parsed.notes.forEach { appendLine("-- Note: $it") }
        appendLine()

        for (proto in parsed.protos) {
            val name = proto.debugName?.takeIf { it.isNotBlank() } ?: if (proto.index == parsed.mainProtoId) "main" else "proto_${proto.index}"
            val params = (0 until proto.numParams).joinToString(", ") { "arg$it" }
                .let { if (proto.isVararg) if (it.isEmpty()) "..." else "$it, ..." else it }

            appendLine("local function $name($params) -- stack=${proto.maxStackSize}, upvals=${proto.numUpvalues}")
            val bodyLines = proto.instructions.take(256)
            for (ins in bodyLines) {
                if (ins.comment.isNotBlank() && ins.opcode in setOf(2, 3, 4, 5, 6, 7, 8, 12, 15, 16, 20, 21, 22, 23, 24, 33, 34, 35, 36, 37, 38, 49, 53)) {
                    appendLine("    ${ins.comment} -- [${ins.pc}] ${ins.mnemonic}")
                } else {
                    appendLine("    -- [${ins.pc}] ${ins.mnemonic} A=${ins.a} B=${ins.b} C=${ins.c}" + (ins.aux?.let { " AUX=0x${it.toUInt().toString(16)}" } ?: ""))
                }
            }
            if (proto.instructions.size > 256) {
                appendLine("    -- ... (${proto.instructions.size - 256} more instructions truncated)")
            }
            appendLine("end")
            appendLine()
        }

        if (parsed.stringTable.isNotEmpty()) {
            appendLine("-- Extracted String Table (top 64)")
            parsed.stringTable.take(64).forEachIndexed { idx, s ->
                appendLine("--   [$idx] \"${escapeLua(s)}\"")
            }
        }
    }
}
