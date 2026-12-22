package com.example.core.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin Lua 5.1 / 5.2 / 5.3 / 5.4 & LuaJIT `.luac`/`.lub` parser and register-VM decompiler.
 */
object LuaBytecodeParser {

    sealed interface LuaConst {
        data object Nil : LuaConst
        data class Bool(val value: Boolean) : LuaConst
        data class IntVal(val value: Long) : LuaConst
        data class NumVal(val value: Double) : LuaConst
        data class StrVal(val value: String) : LuaConst
    }

    data class LuaProto(
        val source: String,
        val lineDefined: Int,
        val lastLineDefined: Int,
        val numParams: Int,
        val isVararg: Int,
        val maxStackSize: Int,
        val code: IntArray,
        val constants: List<LuaConst>,
        val upvalueCount: Int,
        val localNames: List<String>,
        val children: List<LuaProto>
    )

    data class LuaParseResult(
        val isValidLuaBytecode: Boolean,
        val isLuaJit: Boolean,
        val versionLabel: String,
        val majorVersion: Int,
        val minorVersion: Int,
        val endianness: String,
        val rootProto: LuaProto?,
        val error: String? = null
    )

    fun isLuaBytecode(bytes: ByteArray): Boolean {
        if (bytes.size < 6) return false
        val isStd = bytes[0] == 0x1B.toByte() && bytes[1] == 'L'.code.toByte() &&
            bytes[2] == 'u'.code.toByte() && bytes[3] == 'a'.code.toByte()
        val isLj = bytes[0] == 0x1B.toByte() && bytes[1] == 'L'.code.toByte() && bytes[2] == 'J'.code.toByte()
        return isStd || isLj
    }

    fun parseLuaBytecode(bytes: ByteArray): LuaParseResult {
        if (bytes.size < 8) {
            return LuaParseResult(false, false, "Truncated", 0, 0, "Unknown", null, "File too small.")
        }
        if (bytes[0] == 0x1B.toByte() && bytes[1] == 'L'.code.toByte() && bytes[2] == 'J'.code.toByte()) {
            val ljVer = bytes[3].toInt() and 0xFF
            val flags = bytes[4].toInt() and 0xFF
            val verLabel = when (ljVer) {
                1 -> "LuaJIT 2.0"
                2 -> "LuaJIT 2.1"
                else -> "LuaJIT (v$ljVer)"
            }
            return LuaParseResult(
                isValidLuaBytecode = true,
                isLuaJit = true,
                versionLabel = verLabel,
                majorVersion = 2,
                minorVersion = ljVer,
                endianness = if ((flags and 0x01) != 0) "Big Endian" else "Little Endian",
                rootProto = null,
                error = null
            )
        }

        if (bytes[0] != 0x1B.toByte() || bytes[1] != 'L'.code.toByte() ||
            bytes[2] != 'u'.code.toByte() || bytes[3] != 'a'.code.toByte()
        ) {
            return LuaParseResult(false, false, "Not Lua Bytecode", 0, 0, "Unknown", null, "Missing \\x1BLua signature.")
        }

        val verByte = bytes[4].toInt() and 0xFF
        val major = (verByte ushr 4) and 0x0F
        val minor = verByte and 0x0F
        val verLabel = "Lua $major.$minor"

        return runCatching {
            val reader = ChunkReader(bytes, major, minor)
            val endian = reader.parseHeader()
            val proto = reader.readProto("")
            LuaParseResult(
                isValidLuaBytecode = true,
                isLuaJit = false,
                versionLabel = verLabel,
                majorVersion = major,
                minorVersion = minor,
                endianness = endian,
                rootProto = proto
            )
        }.getOrElse { err ->
            LuaParseResult(false, false, verLabel, major, minor, "Little Endian", null, err.message ?: "Chunk parse error")
        }
    }

    fun decompileLua(parsed: LuaParseResult, rawBytes: ByteArray): String {
        if (parsed.isLuaJit) {
            val printable = extractAsciiHints(rawBytes)
            return buildString {
                appendLine("-- Decompiled by ByteLab Lua Engine (${parsed.versionLabel})")
                appendLine("-- Binary Format: LuaJIT bytecode (${parsed.endianness}, ${rawBytes.size} bytes)")
                appendLine("-- Recovered string constants / symbols:")
                printable.take(80).forEach { appendLine("--   \"$it\"") }
            }
        }
        val root = parsed.rootProto
            ?: return "-- Unable to parse ${parsed.versionLabel} bytecode: ${parsed.error ?: "unknown error"}\n"

        return buildString {
            appendLine("-- Decompiled by ByteLab Lua Engine")
            appendLine("-- Detected Version : ${parsed.versionLabel} (${parsed.endianness})")
            if (root.source.isNotBlank()) appendLine("-- Original Chunk   : ${root.source}")
            appendLine()
            emitProto(root, parsed.minorVersion, indent = 0, isRoot = true, out = this)
        }
    }

    private fun emitProto(
        proto: LuaProto,
        luaMinor: Int,
        indent: Int,
        isRoot: Boolean,
        out: StringBuilder
    ) {
        val pad = "  ".repeat(indent)
        val regs = HashMap<Int, String>()
        for (p in 0 until proto.numParams) {
            regs[p] = proto.localNames.getOrNull(p) ?: "arg$p"
        }
        fun regName(r: Int): String = regs[r] ?: proto.localNames.getOrNull(r) ?: "r$r"
        fun constExpr(k: LuaConst?): String = when (k) {
            null, LuaConst.Nil -> "nil"
            is LuaConst.Bool -> k.value.toString()
            is LuaConst.IntVal -> k.value.toString()
            is LuaConst.NumVal -> k.value.toString()
            is LuaConst.StrVal -> "\"${k.value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")}\""
        }
        fun constRawKey(k: LuaConst?): String? = (k as? LuaConst.StrVal)?.value
        fun rk(valIdx: Int): String {
            return if (luaMinor >= 4) {
                constExpr(proto.constants.getOrNull(valIdx))
            } else {
                val bit = if (luaMinor <= 2) 256 else 256
                if ((valIdx and bit) != 0) constExpr(proto.constants.getOrNull(valIdx and (bit - 1)))
                else regName(valIdx)
            }
        }

        val stmts = ArrayList<String>()
        val isLua54 = luaMinor >= 4
        val maskOp = if (isLua54) 0x7F else 0x3F
        val posA = if (isLua54) 7 else 6
        val posC = if (isLua54) 16 else 14
        val posB = if (isLua54) 24 else 23
        val posBx = if (isLua54) 15 else 14
        val biasBx = if (isLua54) 65535 else 131071

        val code = proto.code
        var pc = 0
        while (pc < code.size) {
            val ins = code[pc]
            val op = ins and maskOp
            val a = (ins ushr posA) and 0xFF
            val c = (ins ushr posC) and (if (isLua54) 0xFF else 0x1FF)
            val b = (ins ushr posB) and (if (isLua54) 0xFF else 0x1FF)
            val bx = ins ushr posBx
            val sbx = bx - biasBx
            val kFlag = isLua54 && ((ins ushr 15) and 1) != 0

            val opName = decodeOpName(luaMinor, op)
            when (opName) {
                "MOVE" -> {
                    val rhs = regName(b)
                    val lhs = proto.localNames.getOrNull(a) ?: "local_$a"
                    regs[a] = lhs
                    stmts.add("local $lhs = $rhs")
                }
                "LOADK" -> {
                    val expr = constExpr(proto.constants.getOrNull(bx))
                    regs[a] = expr
                }
                "LOADI" -> regs[a] = sbx.toString()
                "LOADF" -> regs[a] = sbx.toDouble().toString()
                "LOADBOOL" -> {
                    regs[a] = (b != 0).toString()
                    if (c != 0) pc++
                }
                "LOADTRUE" -> regs[a] = "true"
                "LOADFALSE", "LFALSESKIP" -> {
                    regs[a] = "false"
                    if (opName == "LFALSESKIP") pc++
                }
                "LOADNIL" -> {
                    for (r in a..(a + b)) regs[r] = "nil"
                }
                "GETGLOBAL" -> {
                    val name = constRawKey(proto.constants.getOrNull(bx)) ?: "G_$bx"
                    regs[a] = name
                }
                "SETGLOBAL" -> {
                    val name = constRawKey(proto.constants.getOrNull(bx)) ?: "G_$bx"
                    stmts.add("$name = ${regName(a)}")
                }
                "GETUPVAL" -> regs[a] = "upval_$b"
                "SETUPVAL" -> stmts.add("upval_$b = ${regName(a)}")
                "GETTABUP" -> {
                    val key = if (isLua54) constRawKey(proto.constants.getOrNull(c)) ?: "k$c"
                    else constRawKey(proto.constants.getOrNull(c and 0xFF)) ?: rk(c)
                    val base = if (b == 0) "" else "upval_$b."
                    regs[a] = if (base.isEmpty()) key else "$base$key"
                }
                "SETTABUP" -> {
                    val key = if (isLua54) constRawKey(proto.constants.getOrNull(b)) ?: "k$b"
                    else constRawKey(proto.constants.getOrNull(b and 0xFF)) ?: rk(b)
                    val v = if (isLua54) (if (kFlag) constExpr(proto.constants.getOrNull(c)) else regName(c)) else rk(c)
                    val target = if (a == 0) key else "upval_$a[$key]"
                    stmts.add("$target = $v")
                }
                "GETTABLE" -> regs[a] = "${regName(b)}[${if (isLua54) regName(c) else rk(c)}]"
                "GETFIELD" -> {
                    val fld = constRawKey(proto.constants.getOrNull(c)) ?: "f$c"
                    regs[a] = "${regName(b)}.$fld"
                }
                "GETI" -> regs[a] = "${regName(b)}[$c]"
                "SETTABLE" -> stmts.add("${regName(a)}[${if (isLua54) regName(b) else rk(b)}] = ${if (isLua54 && kFlag) constExpr(proto.constants.getOrNull(c)) else regName(c)}")
                "SETFIELD" -> {
                    val fld = constRawKey(proto.constants.getOrNull(b)) ?: "f$b"
                    val v = if (kFlag) constExpr(proto.constants.getOrNull(c)) else regName(c)
                    stmts.add("${regName(a)}.$fld = $v")
                }
                "NEWTABLE" -> {
                    val tblName = proto.localNames.getOrNull(a) ?: "tbl_$a"
                    regs[a] = tblName
                    stmts.add("local $tblName = {}")
                }
                "SELF" -> {
                    val key = if (isLua54) (constRawKey(proto.constants.getOrNull(c)) ?: "m$c") else (constRawKey(proto.constants.getOrNull(c and 0xFF)) ?: rk(c))
                    regs[a + 1] = regName(b)
                    regs[a] = "${regName(b)}:$key"
                }
                "ADD", "SUB", "MUL", "DIV", "MOD", "POW", "IDIV" -> {
                    val sym = when (opName) {
                        "ADD" -> "+"; "SUB" -> "-"; "MUL" -> "*"; "DIV" -> "/"; "MOD" -> "%"; "POW" -> "^"; else -> "//"
                    }
                    val left = regName(b)
                    val right = if (isLua54) regName(c) else rk(c)
                    regs[a] = "($left $sym $right)"
                }
                "ADDI" -> {
                    val imm = c - 128
                    regs[a] = "(${regName(b)} + $imm)"
                }
                "CONCAT" -> {
                    val count = if (isLua54) b else (c - b + 1).coerceAtLeast(1)
                    val parts = if (isLua54) (a until a + count).map { regName(it) } else (b..c).map { regName(it) }
                    regs[a] = parts.joinToString(" .. ")
                }
                "CALL", "TAILCALL" -> {
                    val fnExpr = regName(a)
                    val nArgs = if (b > 0) b - 1 else 0
                    val args = (1..nArgs).map { regName(a + it) }
                    val callExpr = "$fnExpr(${args.joinToString(", ")})"
                    val nRes = if (b >= 0) c - 1 else 1
                    if (opName == "TAILCALL") {
                        stmts.add("return $callExpr")
                    } else if (nRes <= 0) {
                        stmts.add(callExpr)
                    } else {
                        val dest = proto.localNames.getOrNull(a) ?: "res_$a"
                        regs[a] = dest
                        stmts.add("local $dest = $callExpr")
                    }
                }
                "CLOSURE" -> {
                    val child = proto.children.getOrNull(bx)
                    val fnName = proto.localNames.getOrNull(a) ?: "fn_$bx"
                    if (child != null) {
                        val params = (0 until child.numParams).map { child.localNames.getOrNull(it) ?: "arg$it" }
                        val childSb = StringBuilder()
                        childSb.appendLine("function(${params.joinToString(", ")}${if (child.isVararg != 0) (if (params.isEmpty()) "..." else ", ...") else ""})")
                        emitProto(child, luaMinor, indent = 1, isRoot = false, out = childSb)
                        childSb.append("end")
                        regs[a] = childSb.toString()
                        stmts.add("local $fnName = ${regs[a]}")
                    } else {
                        regs[a] = "function() end"
                    }
                }
                "FORPREP" -> {
                    val idxName = proto.localNames.getOrNull(a + 3) ?: "i"
                    regs[a + 3] = idxName
                    stmts.add("for $idxName = ${regName(a)}, ${regName(a + 1)}, ${regName(a + 2)} do")
                }
                "FORLOOP" -> stmts.add("end")
                "RETURN", "RETURN0", "RETURN1" -> {
                    when (opName) {
                        "RETURN0" -> if (!isRoot) stmts.add("return")
                        "RETURN1" -> stmts.add("return ${regName(a)}")
                        else -> {
                            val count = if (b > 0) b - 1 else 0
                            if (count > 0) {
                                val vals = (0 until count).map { regName(a + it) }
                                stmts.add("return ${vals.joinToString(", ")}")
                            } else if (!isRoot) {
                                stmts.add("return")
                            }
                        }
                    }
                }
            }
            pc++
        }

        if (stmts.isEmpty()) {
            out.appendLine("$pad-- empty chunk")
            return
        }
        stmts.forEach { s ->
            s.lines().forEach { line -> out.appendLine("$pad$line") }
        }
    }

    private fun decodeOpName(minor: Int, op: Int): String {
        return when (minor) {
            1 -> when (op) {
                0 -> "MOVE"; 1 -> "LOADK"; 2 -> "LOADBOOL"; 3 -> "LOADNIL"; 4 -> "GETUPVAL"
                5 -> "GETGLOBAL"; 6 -> "GETTABLE"; 7 -> "SETGLOBAL"; 8 -> "SETUPVAL"; 9 -> "SETTABLE"
                10 -> "NEWTABLE"; 11 -> "SELF"; 12 -> "ADD"; 13 -> "SUB"; 14 -> "MUL"
                15 -> "DIV"; 16 -> "MOD"; 17 -> "POW"; 21 -> "CONCAT"; 22 -> "JMP"
                28 -> "CALL"; 29 -> "TAILCALL"; 30 -> "RETURN"; 31 -> "FORLOOP"; 32 -> "FORPREP"
                36 -> "CLOSURE"
                else -> "OP_$op"
            }
            2, 3 -> when (op) {
                0 -> "MOVE"; 1 -> "LOADK"; 3 -> "LOADBOOL"; 4 -> "LOADNIL"; 5 -> "GETUPVAL"
                6 -> "GETTABUP"; 7 -> "GETTABLE"; 8 -> "SETTABUP"; 9 -> "SETUPVAL"; 10 -> "SETTABLE"
                11 -> "NEWTABLE"; 12 -> "SELF"; 13 -> "ADD"; 14 -> "SUB"; 15 -> "MUL"
                16 -> "DIV"; 17 -> "MOD"; 18 -> "POW"; 22 -> "CONCAT"; 23 -> "JMP"
                29 -> "CALL"; 30 -> "TAILCALL"; 31 -> "RETURN"; 32 -> "FORLOOP"; 33 -> "FORPREP"
                37 -> "CLOSURE"
                else -> "OP_$op"
            }
            else -> when (op) { // Lua 5.4
                0 -> "MOVE"; 1 -> "LOADI"; 2 -> "LOADF"; 3 -> "LOADK"; 5 -> "LOADFALSE"
                6 -> "LFALSESKIP"; 7 -> "LOADTRUE"; 8 -> "LOADNIL"; 9 -> "GETUPVAL"; 10 -> "SETUPVAL"
                11 -> "GETTABUP"; 12 -> "GETTABLE"; 13 -> "GETI"; 14 -> "GETFIELD"; 15 -> "SETTABUP"
                16 -> "SETTABLE"; 17 -> "SETI"; 18 -> "SETFIELD"; 19 -> "NEWTABLE"; 20 -> "SELF"
                21 -> "ADDI"; 34 -> "ADD"; 35 -> "SUB"; 36 -> "MUL"; 37 -> "MOD"; 38 -> "POW"
                39 -> "DIV"; 40 -> "IDIV"; 55 -> "CONCAT"; 68 -> "CALL"; 69 -> "TAILCALL"
                70 -> "RETURN"; 71 -> "RETURN0"; 72 -> "RETURN1"; 73 -> "FORLOOP"; 74 -> "FORPREP"
                79 -> "CLOSURE"
                else -> "OP_$op"
            }
        }
    }

    private fun extractAsciiHints(bytes: ByteArray): List<String> {
        val out = LinkedHashSet<String>()
        val sb = StringBuilder()
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) sb.append(c.toChar())
            else {
                if (sb.length >= 4) out.add(sb.toString())
                sb.clear()
            }
        }
        return out.toList()
    }

    private class ChunkReader(
        private val bytes: ByteArray,
        private val major: Int,
        private val minor: Int
    ) {
        private var pos = 5
        private var order = ByteOrder.LITTLE_ENDIAN
        private var intSize = 4
        private var sizeTSize = 8
        private var instrSize = 4
        private var numSize = 8

        private fun u8(): Int = bytes[pos++].toInt() and 0xFF
        private fun u32(): Int {
            val v = ByteBuffer.wrap(bytes, pos, 4).order(order).int
            pos += 4
            return v
        }
        private fun u64(): Long {
            val v = ByteBuffer.wrap(bytes, pos, 8).order(order).long
            pos += 8
            return v
        }
        private fun f64(): Double {
            val v = ByteBuffer.wrap(bytes, pos, 8).order(order).double
            pos += 8
            return v
        }
        private fun readIntVar(): Int = if (intSize == 8) u64().toInt() else u32()
        private fun readSizeT(): Long = if (sizeTSize == 4) (u32().toLong() and 0xFFFFFFFFL) else u64()

        // Lua 5.4 varint encoding (high bit 0x80 terminates)
        private fun readUnsigned54(): Long {
            var x = 0L
            var limit = 0
            while (limit < 10) {
                val b = u8()
                x = (x shl 7) or (b and 0x7F).toLong()
                if ((b and 0x80) != 0) break
                limit++
            }
            return x
        }

        private fun readString51to52(): String {
            val size = readSizeT().toInt()
            if (size <= 0) return ""
            val actual = (size - 1).coerceAtMost(bytes.size - pos)
            val s = String(bytes, pos, actual.coerceAtLeast(0), Charsets.UTF_8)
            pos += size.coerceAtMost(bytes.size - pos)
            return s
        }

        private fun readString53(): String {
            var size = u8()
            if (size == 0xFF) size = readSizeT().toInt()
            if (size <= 1) return ""
            val len = (size - 1).coerceAtMost(bytes.size - pos)
            val s = String(bytes, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        private fun readString54(): String {
            val size = readUnsigned54().toInt()
            if (size <= 1) return ""
            val len = (size - 1).coerceAtMost(bytes.size - pos)
            val s = String(bytes, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }

        private fun readStr(): String = when {
            minor <= 2 -> readString51to52()
            minor == 3 -> readString53()
            else -> readString54()
        }

        fun parseHeader(): String {
            val format = u8()
            val isLittle = if (minor <= 2) u8() != 0 else true
            order = if (isLittle) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
            if (minor >= 3) {
                // skip LUAC_DATA 6 bytes
                pos += 6
            }
            if (minor <= 3) {
                intSize = u8()
                sizeTSize = u8()
                instrSize = u8()
                numSize = u8()
                if (minor == 3) {
                    val luaIntSize = u8()
                    pos += luaIntSize // check LUAC_INT
                    pos += numSize // check LUAC_NUM
                } else {
                    u8() // integral flag
                    if (minor == 2) pos += 6 // LUAC_TAIL
                }
            } else {
                // Lua 5.4: instruction size, lua_Integer size, lua_Number size + LUAC_INT + LUAC_NUM
                instrSize = u8()
                val intSz = u8()
                numSize = u8()
                pos += intSz + numSize
            }
            if (minor == 3) {
                u8() // sizeupvalues in 5.3 top chunk
            } else if (minor >= 4) {
                u8() // sizeupvalues in 5.4 top chunk
            }
            return if (isLittle) "Little Endian (fmt=$format)" else "Big Endian (fmt=$format)"
        }

        fun readProto(parentSource: String): LuaProto {
            var source = parentSource
            var lineDefined = 0
            var lastLineDefined = 0
            var numParams = 0
            var isVararg = 0
            var maxStack = 2

            if (minor >= 4) {
                val src = readStr()
                if (src.isNotBlank()) source = src
                lineDefined = readUnsigned54().toInt()
                lastLineDefined = readUnsigned54().toInt()
                numParams = u8()
                isVararg = u8()
                maxStack = u8()
            } else if (minor == 3) {
                val src = readStr()
                if (src.isNotBlank()) source = src
                lineDefined = readIntVar()
                lastLineDefined = readIntVar()
                numParams = u8()
                isVararg = u8()
                maxStack = u8()
            } else {
                if (minor == 1) {
                    val src = readStr()
                    if (src.isNotBlank()) source = src
                }
                lineDefined = readIntVar()
                lastLineDefined = readIntVar()
                if (minor == 1) {
                    val nUp = u8()
                }
                numParams = u8()
                isVararg = u8()
                maxStack = u8()
            }

            // Code array
            val codeCount = if (minor >= 4) readUnsigned54().toInt() else readIntVar()
            val codeArr = IntArray(codeCount.coerceIn(0, 65536))
            for (i in codeArr.indices) codeArr[i] = u32()

            // Constants
            val constCount = if (minor >= 4) readUnsigned54().toInt() else readIntVar()
            val consts = ArrayList<LuaConst>(constCount.coerceIn(0, 16384))
            repeat(constCount.coerceIn(0, 16384)) {
                val tag = u8()
                val c: LuaConst = when {
                    minor >= 4 -> when (tag) {
                        0x00, 0x10 -> LuaConst.Nil
                        0x01 -> LuaConst.Bool(false)
                        0x11 -> LuaConst.Bool(true)
                        0x03 -> LuaConst.IntVal(u64())
                        0x13 -> LuaConst.NumVal(f64())
                        0x04, 0x14 -> LuaConst.StrVal(readString54())
                        else -> LuaConst.Nil
                    }
                    minor == 3 -> when (tag) {
                        0 -> LuaConst.Nil
                        1 -> LuaConst.Bool(u8() != 0)
                        3 -> LuaConst.NumVal(f64())
                        0x13 -> LuaConst.IntVal(u64())
                        4, 0x14 -> LuaConst.StrVal(readString53())
                        else -> LuaConst.Nil
                    }
                    else -> when (tag) {
                        0 -> LuaConst.Nil
                        1 -> LuaConst.Bool(u8() != 0)
                        3 -> LuaConst.NumVal(f64())
                        4 -> LuaConst.StrVal(readString51to52())
                        else -> LuaConst.Nil
                    }
                }
                consts.add(c)
            }

            // Upvalues (Lua 5.2+ puts them here)
            var upvalCount = 0
            if (minor >= 2) {
                upvalCount = if (minor >= 4) readUnsigned54().toInt() else readIntVar()
                repeat(upvalCount.coerceIn(0, 4096)) {
                    u8(); u8() // instack, idx
                    if (minor >= 4) u8() // kind
                }
            }

            // Nested protos
            val protoCount = if (minor >= 4) readUnsigned54().toInt() else readIntVar()
            val children = ArrayList<LuaProto>(protoCount.coerceIn(0, 2048))
            repeat(protoCount.coerceIn(0, 2048)) {
                children.add(readProto(source))
            }

            // Debug info (lineinfo, locvars, upvalue names)
            if (minor == 2) {
                val dbgSrc = readStr()
                if (dbgSrc.isNotBlank()) source = dbgSrc
            }
            val lineCount = if (minor >= 4) readUnsigned54().toInt() else readIntVar()
            if (minor >= 4) {
                pos += lineCount
                val absLineCount = readUnsigned54().toInt()
                repeat(absLineCount) {
                    readUnsigned54(); readUnsigned54()
                }
            } else {
                pos += lineCount * 4
            }

            val locCount = if (minor >= 4) readUnsigned54().toInt() else readIntVar()
            val locals = ArrayList<String>(locCount.coerceIn(0, 2048))
            repeat(locCount.coerceIn(0, 2048)) {
                locals.add(readStr())
                if (minor >= 4) {
                    readUnsigned54(); readUnsigned54()
                } else {
                    readIntVar(); readIntVar()
                }
            }

            val upNameCount = if (minor >= 4) readUnsigned54().toInt() else readIntVar()
            repeat(upNameCount.coerceIn(0, 2048)) {
                readStr()
            }

            return LuaProto(
                source = source,
                lineDefined = lineDefined,
                lastLineDefined = lastLineDefined,
                numParams = numParams,
                isVararg = isVararg,
                maxStackSize = maxStack,
                code = codeArr,
                constants = consts,
                upvalueCount = upvalCount,
                localNames = locals,
                children = children
            )
        }
    }
}
