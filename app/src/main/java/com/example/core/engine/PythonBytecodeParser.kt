package com.example.core.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin CPython `.pyc` / `.pyo` header, `marshal` reader, and Python 3.6–3.13 bytecode decompiler.
 */
object PythonBytecodeParser {

    sealed interface MarshalObj {
        data object PyNull : MarshalObj
        data object PyNone : MarshalObj
        data class PyBool(val value: Boolean) : MarshalObj
        data class PyInt(val value: Long) : MarshalObj
        data class PyFloat(val value: Double) : MarshalObj
        data class PyStr(val value: String) : MarshalObj
        data class PyBytes(val value: ByteArray) : MarshalObj
        data class PyTuple(val items: List<MarshalObj>) : MarshalObj
        data class PyList(val items: List<MarshalObj>) : MarshalObj
        data class PyDict(val entries: List<Pair<MarshalObj, MarshalObj>>) : MarshalObj
        data class PyCode(
            val argCount: Int,
            val posOnlyArgCount: Int,
            val kwOnlyArgCount: Int,
            val nLocals: Int,
            val stackSize: Int,
            val flags: Int,
            val code: ByteArray,
            val consts: List<MarshalObj>,
            val names: List<String>,
            val varNames: List<String>,
            val freeVars: List<String>,
            val cellVars: List<String>,
            val filename: String,
            val name: String,
            val qualName: String,
            val firstLineNo: Int
        ) : MarshalObj
    }

    data class PycParseResult(
        val isValidPyc: Boolean,
        val magicNumber: Int,
        val pythonVersion: String,
        val majorMinor: Pair<Int, Int>,
        val bitField: Int,
        val timestampOrHash: Long,
        val sourceSize: Long,
        val rootCode: MarshalObj.PyCode?,
        val error: String? = null
    )

    fun isPycHeader(bytes: ByteArray): Boolean {
        if (bytes.size < 12) return false
        return bytes[2] == 0x0D.toByte() && bytes[3] == 0x0A.toByte() &&
            detectVersionFromMagic((bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)).second.first > 0
    }

    fun detectVersionFromMagic(magic: Int): Pair<String, Pair<Int, Int>> = when (magic) {
        in 62200..62220 -> "Python 2.7" to (2 to 7)
        in 3300..3320 -> "Python 3.4" to (3 to 4)
        in 3340..3360 -> "Python 3.5" to (3 to 5)
        in 3361..3385 -> "Python 3.6" to (3 to 6)
        in 3390..3405 -> "Python 3.7" to (3 to 7)
        in 3406..3420 -> "Python 3.8" to (3 to 8)
        in 3421..3435 -> "Python 3.9" to (3 to 9)
        in 3436..3455 -> "Python 3.10" to (3 to 10)
        in 3456..3505 -> "Python 3.11" to (3 to 11)
        in 3506..3550 -> "Python 3.12" to (3 to 12)
        in 3551..3599 -> "Python 3.13" to (3 to 13)
        in 3600..3649 -> "Python 3.14" to (3 to 14)
        in 3650..3720 -> "Python 3.15" to (3 to 15)
        in 3721..9999 -> "Python 3.16+" to (3 to 16)
        else -> "Unknown Python (magic=$magic)" to (0 to 0)
    }

    fun parsePyc(bytes: ByteArray): PycParseResult {
        if (bytes.size < 12) {
            return PycParseResult(false, 0, "Truncated", 0 to 0, 0, 0L, 0L, null, "File smaller than 12 bytes.")
        }
        val magic = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
        val (verLabel, verPair) = detectVersionFromMagic(magic)
        val validCrlf = bytes[2] == 0x0D.toByte() && bytes[3] == 0x0A.toByte()
        if (!validCrlf || verPair.first == 0) {
            return PycParseResult(false, magic, verLabel, verPair, 0, 0L, 0L, null, "Invalid CPython .pyc magic header.")
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val headerSize = when {
            verPair.first == 2 -> 8
            verPair.first == 3 && verPair.second >= 7 -> 16
            verPair.first == 3 && verPair.second >= 3 -> 12
            else -> 8
        }
        if (bytes.size <= headerSize) {
            return PycParseResult(false, magic, verLabel, verPair, 0, 0L, 0L, null, "Missing marshal payload after header.")
        }

        var bitField = 0
        var tsOrHash = 0L
        var srcSize = 0L
        when (headerSize) {
            16 -> {
                bitField = buf.getInt(4)
                tsOrHash = buf.getInt(8).toLong() and 0xFFFFFFFFL
                srcSize = buf.getInt(12).toLong() and 0xFFFFFFFFL
            }
            12 -> {
                tsOrHash = buf.getInt(4).toLong() and 0xFFFFFFFFL
                srcSize = buf.getInt(8).toLong() and 0xFFFFFFFFL
            }
            8 -> {
                tsOrHash = buf.getInt(4).toLong() and 0xFFFFFFFFL
            }
        }

        return runCatching {
            val reader = MarshalReader(bytes, headerSize, verPair)
            val obj = reader.readObject() as? MarshalObj.PyCode
            PycParseResult(
                isValidPyc = obj != null,
                magicNumber = magic,
                pythonVersion = verLabel,
                majorMinor = verPair,
                bitField = bitField,
                timestampOrHash = tsOrHash,
                sourceSize = srcSize,
                rootCode = obj,
                error = if (obj == null) "Top-level marshal object was not a PyCodeObject." else null
            )
        }.getOrElse { err ->
            PycParseResult(false, magic, verLabel, verPair, bitField, tsOrHash, srcSize, null, err.message ?: "Marshal parse error")
        }
    }

    fun decompilePyc(parsed: PycParseResult): String {
        val code = parsed.rootCode
            ?: return "# Failed to parse .pyc marshal payload: ${parsed.error ?: "unknown error"}\n"
        return buildString {
            appendLine("# Decompiled by ByteLab Python Bytecode Engine")
            appendLine("# Detected Version : ${parsed.pythonVersion} (magic ${parsed.magicNumber})")
            if (code.filename.isNotBlank()) appendLine("# Source Filename  : ${code.filename}")
            appendLine()
            emitCodeBlock(code, parsed.majorMinor, indent = 0, isModule = true, out = this)
        }
    }

    fun disassemblePyc(parsed: PycParseResult): String {
        val code = parsed.rootCode
            ?: return "# Invalid .pyc: ${parsed.error}"
        return buildString {
            appendLine("# Python Bytecode Disassembly (${parsed.pythonVersion}, magic ${parsed.magicNumber})")
            appendLine("# File: ${code.filename}  Consts: ${code.consts.size}  Names: ${code.names.size}")
            appendLine()
            disassembleCodeObj(code, parsed.majorMinor, indent = 0, out = this)
        }
    }

    private fun disassembleCodeObj(
        code: MarshalObj.PyCode,
        ver: Pair<Int, Int>,
        indent: Int,
        out: StringBuilder
    ) {
        val pad = "  ".repeat(indent)
        out.appendLine("${pad}Code <${code.name}> args=${code.argCount} locals=${code.varNames.joinToString(", ")}")
        val opNames = opcodeTableFor(ver)
        val raw = code.code
        var i = 0
        while (i + 1 < raw.size) {
            val op = raw[i].toInt() and 0xFF
            val arg = raw[i + 1].toInt() and 0xFF
            val opName = opNames[op] ?: "OP_$op"
            val extra = when (opName) {
                "LOAD_CONST", "RETURN_CONST" -> " (${formatConst(code.consts.getOrNull(arg))})"
                "LOAD_FAST", "STORE_FAST", "DELETE_FAST", "LOAD_FAST_CHECK" -> " (${code.varNames.getOrNull(arg) ?: "local_$arg"})"
                "LOAD_NAME", "STORE_NAME", "LOAD_GLOBAL", "STORE_GLOBAL", "LOAD_ATTR", "STORE_ATTR", "LOAD_METHOD", "IMPORT_NAME", "IMPORT_FROM" ->
                    " (${code.names.getOrNull(arg) ?: code.names.getOrNull(arg ushr 1) ?: "name_$arg"})"
                else -> ""
            }
            out.appendLine("$pad  %4d  %-22s %3d%s".format(i, opName, arg, extra))
            i += 2
            val cacheSlots = inlineCacheSlots(ver, opName)
            i += cacheSlots * 2
        }
        code.consts.filterIsInstance<MarshalObj.PyCode>().forEach { child ->
            out.appendLine()
            disassembleCodeObj(child, ver, indent + 1, out)
        }
    }

    private fun emitCodeBlock(
        code: MarshalObj.PyCode,
        ver: Pair<Int, Int>,
        indent: Int,
        isModule: Boolean,
        out: StringBuilder
    ) {
        val pad = "    ".repeat(indent)
        val stack = ArrayDeque<String>()
        val opNames = opcodeTableFor(ver)
        val raw = code.code
        var i = 0
        var extendedArg = 0
        var lastKwNames: List<String> = emptyList()
        var jumpBackSeen = false

        val lines = ArrayList<String>()
        while (i + 1 < raw.size) {
            val op = raw[i].toInt() and 0xFF
            val rawArg = raw[i + 1].toInt() and 0xFF
            val arg = (extendedArg shl 8) or rawArg
            val opName = opNames[op] ?: "OP_$op"
            if (opName == "EXTENDED_ARG") {
                extendedArg = arg
                i += 2
                continue
            }
            extendedArg = 0

            fun popOr(fallback: String): String =
                if (stack.isNotEmpty()) stack.removeLast() else fallback

            when (opName) {
                "RESUME", "NOP", "PUSH_NULL", "PRECALL" -> Unit
                "LOAD_CONST" -> {
                    val obj = code.consts.getOrNull(arg)
                    stack.addLast(formatConst(obj))
                }
                "RETURN_CONST" -> {
                    val c = formatConst(code.consts.getOrNull(arg))
                    if (!isModule || c != "None") {
                        lines.add("return $c")
                    }
                }
                "LOAD_FAST", "LOAD_FAST_CHECK", "LOAD_FAST_AND_CLEAR" -> {
                    stack.addLast(code.varNames.getOrNull(arg) ?: "var_$arg")
                }
                "STORE_FAST" -> {
                    val name = code.varNames.getOrNull(arg) ?: "var_$arg"
                    val valExpr = popOr("None")
                    lines.add("$name = $valExpr")
                }
                "LOAD_GLOBAL" -> {
                    val idx = if (ver.first == 3 && ver.second >= 11) arg ushr 1 else arg
                    stack.addLast(code.names.getOrNull(idx) ?: "global_$idx")
                }
                "LOAD_NAME" -> {
                    stack.addLast(code.names.getOrNull(arg) ?: "name_$arg")
                }
                "STORE_NAME", "STORE_GLOBAL" -> {
                    val name = code.names.getOrNull(arg) ?: "name_$arg"
                    val valExpr = popOr("None")
                    if (valExpr.startsWith("def ") || valExpr.startsWith("class ")) {
                        lines.add(valExpr.replaceFirst("def <lambda>", "def $name").replaceFirst("def __anon__", "def $name"))
                    } else {
                        lines.add("$name = $valExpr")
                    }
                }
                "LOAD_ATTR" -> {
                    val idx = if (ver.first == 3 && ver.second >= 12) arg ushr 1 else arg
                    val attr = code.names.getOrNull(idx) ?: "attr_$idx"
                    val obj = popOr("obj")
                    stack.addLast("$obj.$attr")
                }
                "LOAD_METHOD", "LOAD_SUPER_ATTR" -> {
                    val idx = if (ver.first == 3 && ver.second >= 12) arg ushr 1 else arg
                    val attr = code.names.getOrNull(idx) ?: "method_$idx"
                    val obj = popOr("obj")
                    stack.addLast("$obj.$attr")
                }
                "STORE_ATTR" -> {
                    val attr = code.names.getOrNull(arg) ?: "attr_$arg"
                    val obj = popOr("obj")
                    val valExpr = popOr("None")
                    lines.add("$obj.$attr = $valExpr")
                }
                "BINARY_SUBSCR" -> {
                    val key = popOr("0")
                    val container = popOr("arr")
                    stack.addLast("$container[$key]")
                }
                "STORE_SUBSCR" -> {
                    val key = popOr("0")
                    val container = popOr("arr")
                    val value = popOr("None")
                    lines.add("$container[$key] = $value")
                }
                "BINARY_ADD", "INPLACE_ADD" -> binOp(stack, "+")
                "BINARY_SUBTRACT", "INPLACE_SUBTRACT" -> binOp(stack, "-")
                "BINARY_MULTIPLY", "INPLACE_MULTIPLY" -> binOp(stack, "*")
                "BINARY_TRUE_DIVIDE", "INPLACE_TRUE_DIVIDE" -> binOp(stack, "/")
                "BINARY_FLOOR_DIVIDE", "INPLACE_FLOOR_DIVIDE" -> binOp(stack, "//")
                "BINARY_MODULO", "INPLACE_MODULO" -> binOp(stack, "%")
                "BINARY_POWER", "INPLACE_POWER" -> binOp(stack, "**")
                "BINARY_OP" -> binOp(stack, binaryOpSymbol(arg))
                "UNARY_NEGATIVE" -> stack.addLast("-${popOr("0")}")
                "UNARY_NOT" -> stack.addLast("not ${popOr("False")}")
                "COMPARE_OP" -> {
                    val ops = listOf("<", "<=", "==", "!=", ">", ">=")
                    val sym = ops.getOrElse(if (ver.first == 3 && ver.second >= 12) arg ushr 4 else arg) { "==" }
                    binOp(stack, sym)
                }
                "IS_OP" -> binOp(stack, if (arg == 1) "is not" else "is")
                "CONTAINS_OP" -> binOp(stack, if (arg == 1) "not in" else "in")
                "BUILD_LIST", "BUILD_TUPLE", "BUILD_SET" -> {
                    val elems = (0 until arg).map { popOr("...") }.reversed()
                    val (open, close) = when (opName) {
                        "BUILD_LIST" -> "[" to "]"
                        "BUILD_SET" -> "{" to "}"
                        else -> "(" to ")"
                    }
                    stack.addLast("$open${elems.joinToString(", ")}$close")
                }
                "BUILD_MAP" -> {
                    val pairs = ArrayList<String>(arg)
                    repeat(arg) {
                        val v = popOr("None")
                        val k = popOr("'k'")
                        pairs.add("$k: $v")
                    }
                    stack.addLast("{${pairs.reversed().joinToString(", ")}}")
                }
                "BUILD_STRING" -> {
                    val parts = (0 until arg).map { popOr("''") }.reversed()
                    stack.addLast(parts.joinToString(" + "))
                }
                "FORMAT_VALUE" -> {
                    val v = popOr("val")
                    stack.addLast("str($v)")
                }
                "KW_NAMES" -> {
                    val c = code.consts.getOrNull(arg) as? MarshalObj.PyTuple
                    lastKwNames = c?.items?.map { (it as? MarshalObj.PyStr)?.value ?: "kw" }.orEmpty()
                }
                "CALL", "CALL_FUNCTION", "CALL_METHOD" -> {
                    val argsList = (0 until arg).map { popOr("arg") }.reversed()
                    val formattedArgs = if (lastKwNames.isNotEmpty() && lastKwNames.size <= argsList.size) {
                        val posCount = argsList.size - lastKwNames.size
                        val pos = argsList.take(posCount)
                        val kw = argsList.drop(posCount).zip(lastKwNames).map { (v, k) -> "$k=$v" }
                        lastKwNames = emptyList()
                        (pos + kw).joinToString(", ")
                    } else {
                        argsList.joinToString(", ")
                    }
                    val target = popOr("func")
                    stack.addLast("$target($formattedArgs)")
                }
                "CALL_FUNCTION_KW" -> {
                    val kwTuple = popOr("()")
                    val argsList = (0 until arg).map { popOr("arg") }.reversed()
                    val target = popOr("func")
                    stack.addLast("$target(${argsList.joinToString(", ")}, **${kwTuple})")
                }
                "POP_TOP" -> {
                    val expr = popOr("")
                    if (expr.isNotBlank() && expr != "None" && !expr.startsWith("<code ")) {
                        lines.add(expr)
                    }
                }
                "IMPORT_NAME" -> {
                    val mod = code.names.getOrNull(arg) ?: "module"
                    if (stack.size >= 2) {
                        popOr("()"); popOr("0")
                    }
                    lines.add("import $mod")
                    stack.addLast(mod.substringBefore('.'))
                }
                "IMPORT_FROM" -> {
                    val sym = code.names.getOrNull(arg) ?: "sym"
                    val mod = stack.lastOrNull() ?: "module"
                    lines.add("from $mod import $sym")
                    stack.addLast(sym)
                }
                "MAKE_FUNCTION" -> {
                    val funcName = if (ver.first == 3 && ver.second < 11) popOr("__anon__").trim('\'', '"') else "__anon__"
                    val codeRef = popOr("<code __anon__>")
                    val childObj = findCodeByLabel(code.consts, codeRef)
                    if (childObj != null) {
                        val fnSb = StringBuilder()
                        val params = childObj.varNames.take(childObj.argCount)
                        val defName = childObj.name.takeIf { it != "<lambda>" } ?: funcName
                        fnSb.appendLine("def $defName(${params.joinToString(", ")}):")
                        emitCodeBlock(childObj, ver, indent = 1, isModule = false, out = fnSb)
                        stack.addLast(fnSb.toString().trimEnd())
                    } else {
                        stack.addLast("def $funcName(): pass")
                    }
                }
                "POP_JUMP_IF_FALSE", "POP_JUMP_FORWARD_IF_FALSE", "POP_JUMP_BACKWARD_IF_FALSE" -> {
                    val cond = popOr("cond")
                    lines.add("if $cond:  # conditional branch (offset ${i + 2 + arg * 2})")
                }
                "POP_JUMP_IF_TRUE", "POP_JUMP_FORWARD_IF_TRUE" -> {
                    val cond = popOr("cond")
                    lines.add("if not ($cond):  # branch")
                }
                "FOR_ITER" -> {
                    val iterExpr = stack.lastOrNull() ?: "iterable"
                    lines.add("for item in $iterExpr:")
                }
                "JUMP_BACKWARD", "JUMP_ABSOLUTE" -> {
                    if (!jumpBackSeen) {
                        jumpBackSeen = true
                        lines.add("# loop back-edge")
                    }
                }
                "RAISE_VARARGS" -> {
                    val exc = if (arg > 0) popOr("Exception()") else ""
                    lines.add("raise $exc".trimEnd())
                }
                "RETURN_VALUE" -> {
                    val ret = popOr("None")
                    if (!isModule || ret != "None") {
                        lines.add("return $ret")
                    }
                }
            }

            i += 2
            i += inlineCacheSlots(ver, opName) * 2
        }

        if (lines.isEmpty()) {
            out.appendLine("${pad}pass")
            return
        }
        var activeIndent = 0
        for (line in lines) {
            for (subLine in line.lines()) {
                if (subLine.startsWith("def ")) {
                    if (isModule && out.isNotEmpty()) out.appendLine()
                    out.appendLine("$pad$subLine")
                } else {
                    out.appendLine("$pad${"    ".repeat(activeIndent)}$subLine")
                }
                if (subLine.startsWith("for ") || (subLine.startsWith("if ") && subLine.contains(":"))) {
                    if (activeIndent < 3) activeIndent++
                } else if (subLine.startsWith("# loop back-edge") && activeIndent > 0) {
                    activeIndent--
                }
            }
        }
    }

    private fun binOp(stack: ArrayDeque<String>, sym: String) {
        val right = if (stack.isNotEmpty()) stack.removeLast() else "0"
        val left = if (stack.isNotEmpty()) stack.removeLast() else "0"
        stack.addLast("($left $sym $right)")
    }

    private fun findCodeByLabel(consts: List<MarshalObj>, label: String): MarshalObj.PyCode? {
        val target = label.removePrefix("<code ").removeSuffix(">")
        return consts.filterIsInstance<MarshalObj.PyCode>().firstOrNull {
            it.qualName == target || it.name == target
        }
    }

    private fun formatConst(obj: MarshalObj?): String = when (obj) {
        null, MarshalObj.PyNone, MarshalObj.PyNull -> "None"
        is MarshalObj.PyBool -> if (obj.value) "True" else "False"
        is MarshalObj.PyInt -> obj.value.toString()
        is MarshalObj.PyFloat -> obj.value.toString()
        is MarshalObj.PyStr -> "\"${obj.value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")}\""
        is MarshalObj.PyBytes -> "b\"${obj.value.decodeToString()}\""
        is MarshalObj.PyTuple -> "(${obj.items.joinToString(", ") { formatConst(it) }})"
        is MarshalObj.PyList -> "[${obj.items.joinToString(", ") { formatConst(it) }}]"
        is MarshalObj.PyCode -> "<code ${obj.qualName.ifBlank { obj.name }}>"
        is MarshalObj.PyDict -> "{${obj.entries.joinToString(", ") { (k, v) -> "${formatConst(k)}: ${formatConst(v)}" }}}"
    }

    private fun binaryOpSymbol(opArg: Int): String = when (opArg) {
        0, 13 -> "+"
        1, 14 -> "&"
        2, 15 -> "//"
        3, 16 -> "<<"
        4, 17 -> "@"
        5, 18 -> "*"
        6, 19 -> "%"
        7, 20 -> "|"
        8, 21 -> "**"
        9, 22 -> ">>"
        10, 23 -> "-"
        11, 24 -> "/"
        12, 25 -> "^"
        else -> "+"
    }

    private fun inlineCacheSlots(ver: Pair<Int, Int>, opName: String): Int {
        if (ver.first < 3 || ver.second < 11) return 0
        return when (opName) {
            "BINARY_OP", "COMPARE_OP", "CONTAINS_OP" -> 1
            "LOAD_GLOBAL" -> 4
            "LOAD_ATTR" -> if (ver.second == 11) 4 else 9
            "LOAD_METHOD" -> 10
            "STORE_ATTR" -> 4
            "BINARY_SUBSCR" -> if (ver.second == 11) 4 else 1
            "STORE_SUBSCR" -> 1
            "CALL" -> if (ver.second == 11) 4 else 3
            "PRECALL" -> 1
            "FOR_ITER" -> if (ver.second >= 12) 1 else 0
            "LOAD_SUPER_ATTR" -> 1
            else -> 0
        }
    }

    private fun opcodeTableFor(ver: Pair<Int, Int>): Map<Int, String> {
        // Core opcode table covering Python 3.8–3.10 and 3.11–3.13
        return if (ver.first == 3 && ver.second >= 11) {
            mapOf(
                1 to "POP_TOP", 9 to "NOP", 11 to "UNARY_NEGATIVE", 12 to "UNARY_NOT",
                25 to "BINARY_SUBSCR", 60 to "STORE_SUBSCR", 68 to "GET_ITER",
                83 to "RETURN_VALUE", 87 to "POP_EXCEPT", 90 to "STORE_NAME",
                91 to "DELETE_NAME", 92 to "UNPACK_SEQUENCE", 93 to "FOR_ITER",
                95 to "STORE_ATTR", 97 to "STORE_GLOBAL", 100 to "LOAD_CONST",
                101 to "LOAD_NAME", 102 to "BUILD_TUPLE", 103 to "BUILD_LIST",
                104 to "BUILD_SET", 105 to "BUILD_MAP", 106 to "LOAD_ATTR",
                107 to "COMPARE_OP", 108 to "IMPORT_NAME", 109 to "IMPORT_FROM",
                110 to "JUMP_FORWARD", 114 to "POP_JUMP_FORWARD_IF_FALSE",
                115 to "POP_JUMP_FORWARD_IF_TRUE", 116 to "LOAD_GLOBAL",
                117 to "IS_OP", 118 to "CONTAINS_OP", 121 to "RETURN_CONST",
                122 to "BINARY_OP", 124 to "LOAD_FAST", 125 to "STORE_FAST",
                126 to "DELETE_FAST", 130 to "RAISE_VARARGS", 132 to "MAKE_FUNCTION",
                140 to "JUMP_BACKWARD", 144 to "EXTENDED_ARG", 151 to "RESUME",
                155 to "FORMAT_VALUE", 157 to "BUILD_STRING", 160 to "LOAD_METHOD",
                166 to "PRECALL", 171 to "CALL", 172 to "KW_NAMES",
                2 to "PUSH_NULL"
            )
        } else {
            mapOf(
                1 to "POP_TOP", 9 to "NOP", 11 to "UNARY_NEGATIVE", 12 to "UNARY_NOT",
                19 to "BINARY_POWER", 20 to "BINARY_MULTIPLY", 22 to "BINARY_MODULO",
                23 to "BINARY_ADD", 24 to "BINARY_SUBTRACT", 25 to "BINARY_SUBSCR",
                26 to "BINARY_FLOOR_DIVIDE", 27 to "BINARY_TRUE_DIVIDE", 55 to "INPLACE_ADD",
                56 to "INPLACE_SUBTRACT", 60 to "STORE_SUBSCR", 68 to "GET_ITER",
                83 to "RETURN_VALUE", 90 to "STORE_NAME", 93 to "FOR_ITER",
                95 to "STORE_ATTR", 97 to "STORE_GLOBAL", 100 to "LOAD_CONST",
                101 to "LOAD_NAME", 102 to "BUILD_TUPLE", 103 to "BUILD_LIST",
                104 to "BUILD_SET", 105 to "BUILD_MAP", 106 to "LOAD_ATTR",
                107 to "COMPARE_OP", 108 to "IMPORT_NAME", 109 to "IMPORT_FROM",
                110 to "JUMP_FORWARD", 113 to "JUMP_ABSOLUTE", 114 to "POP_JUMP_IF_FALSE",
                115 to "POP_JUMP_IF_TRUE", 116 to "LOAD_GLOBAL", 124 to "LOAD_FAST",
                125 to "STORE_FAST", 130 to "RAISE_VARARGS", 131 to "CALL_FUNCTION",
                132 to "MAKE_FUNCTION", 141 to "CALL_FUNCTION_KW", 144 to "EXTENDED_ARG",
                155 to "FORMAT_VALUE", 157 to "BUILD_STRING", 160 to "LOAD_METHOD",
                161 to "CALL_METHOD"
            )
        }
    }

    private class MarshalReader(
        private val bytes: ByteArray,
        private var pos: Int,
        private val ver: Pair<Int, Int>
    ) {
        private val refs = ArrayList<MarshalObj>(64)

        private fun readUByte(): Int {
            if (pos >= bytes.size) throw IndexOutOfBoundsException("EOF in marshal stream")
            return bytes[pos++].toInt() and 0xFF
        }

        private fun readInt(): Int {
            if (pos + 4 > bytes.size) throw IndexOutOfBoundsException("EOF reading int32")
            val v = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
            pos += 4
            return v
        }

        private fun readLong64(): Long {
            if (pos + 8 > bytes.size) throw IndexOutOfBoundsException("EOF reading int64")
            val v = ByteBuffer.wrap(bytes, pos, 8).order(ByteOrder.LITTLE_ENDIAN).long
            pos += 8
            return v
        }

        private fun readDouble64(): Double {
            if (pos + 8 > bytes.size) throw IndexOutOfBoundsException("EOF reading float64")
            val v = ByteBuffer.wrap(bytes, pos, 8).order(ByteOrder.LITTLE_ENDIAN).double
            pos += 8
            return v
        }

        private fun readBytes(len: Int): ByteArray {
            val safe = len.coerceIn(0, (bytes.size - pos).coerceAtLeast(0))
            val slice = bytes.copyOfRange(pos, pos + safe)
            pos += safe
            return slice
        }

        fun readObject(): MarshalObj {
            val code = readUByte()
            val flagRef = (code and 0x80) != 0
            val type = code and 0x7F
            val refSlot = if (flagRef) {
                refs.add(MarshalObj.PyNone)
                refs.lastIndex
            } else -1

            val obj: MarshalObj = when (type) {
                '0'.code -> MarshalObj.PyNull
                'N'.code -> MarshalObj.PyNone
                'F'.code -> MarshalObj.PyBool(false)
                'T'.code -> MarshalObj.PyBool(true)
                '.'.code -> MarshalObj.PyStr("...")
                'i'.code -> MarshalObj.PyInt(readInt().toLong())
                'I'.code -> MarshalObj.PyInt(readLong64())
                'g'.code -> MarshalObj.PyFloat(readDouble64())
                'f'.code -> {
                    val len = readUByte()
                    MarshalObj.PyFloat(String(readBytes(len), Charsets.US_ASCII).toDoubleOrNull() ?: 0.0)
                }
                's'.code -> MarshalObj.PyBytes(readBytes(readInt()))
                'a'.code, 'A'.code, 't'.code, 'u'.code -> {
                    val len = readInt()
                    MarshalObj.PyStr(String(readBytes(len), Charsets.UTF_8))
                }
                'z'.code, 'Z'.code -> {
                    val len = readUByte()
                    MarshalObj.PyStr(String(readBytes(len), Charsets.UTF_8))
                }
                'r'.code -> {
                    val idx = readInt()
                    return refs.getOrElse(idx) { MarshalObj.PyNone }
                }
                ')'.code -> {
                    val n = readUByte()
                    MarshalObj.PyTuple((0 until n).map { readObject() })
                }
                '('.code -> {
                    val n = readInt()
                    MarshalObj.PyTuple((0 until n.coerceAtMost(4096)).map { readObject() })
                }
                '['.code, '<'.code, '>'.code -> {
                    val n = readInt()
                    MarshalObj.PyList((0 until n.coerceAtMost(4096)).map { readObject() })
                }
                '{'.code -> {
                    val pairs = ArrayList<Pair<MarshalObj, MarshalObj>>()
                    while (true) {
                        val k = readObject()
                        if (k == MarshalObj.PyNull) break
                        val v = readObject()
                        pairs.add(k to v)
                    }
                    MarshalObj.PyDict(pairs)
                }
                'c'.code -> readCodeObject()
                else -> MarshalObj.PyNone
            }

            if (refSlot >= 0) refs[refSlot] = obj
            return obj
        }

        private fun readStringList(obj: MarshalObj): List<String> = when (obj) {
            is MarshalObj.PyTuple -> obj.items.mapNotNull { (it as? MarshalObj.PyStr)?.value }
            is MarshalObj.PyList -> obj.items.mapNotNull { (it as? MarshalObj.PyStr)?.value }
            else -> emptyList()
        }

        private fun readCodeObject(): MarshalObj.PyCode {
            val isPy311Plus = ver.first == 3 && ver.second >= 11
            val isPy38Plus = ver.first == 3 && ver.second >= 8
            val argCount = readInt()
            val posOnly = if (isPy38Plus) readInt() else 0
            val kwOnly = if (ver.first >= 3) readInt() else 0
            val nLocals = if (!isPy311Plus) readInt() else 0
            val stackSize = readInt()
            val flags = readInt()
            val codeBytes = (readObject() as? MarshalObj.PyBytes)?.value ?: ByteArray(0)
            val consts = (readObject() as? MarshalObj.PyTuple)?.items.orEmpty()
            val names = readStringList(readObject())

            val varNames: List<String>
            val freeVars: List<String>
            val cellVars: List<String>
            if (isPy311Plus) {
                varNames = readStringList(readObject()) // co_localsplusnames
                readObject() // co_localspluskinds
                freeVars = emptyList()
                cellVars = emptyList()
            } else {
                varNames = readStringList(readObject())
                freeVars = readStringList(readObject())
                cellVars = readStringList(readObject())
            }

            val filename = (readObject() as? MarshalObj.PyStr)?.value.orEmpty()
            val name = (readObject() as? MarshalObj.PyStr)?.value.orEmpty()
            val qualName = if (isPy311Plus) (readObject() as? MarshalObj.PyStr)?.value ?: name else name
            val firstLine = readInt()
            readObject() // co_linetable / co_lnotab
            if (isPy311Plus) {
                readObject() // co_exceptiontable
            }

            return MarshalObj.PyCode(
                argCount = argCount,
                posOnlyArgCount = posOnly,
                kwOnlyArgCount = kwOnly,
                nLocals = if (isPy311Plus) varNames.size else nLocals,
                stackSize = stackSize,
                flags = flags,
                code = codeBytes,
                consts = consts,
                names = names,
                varNames = varNames,
                freeVars = freeVars,
                cellVars = cellVars,
                filename = filename,
                name = name,
                qualName = qualName,
                firstLineNo = firstLine
            )
        }
    }
}
