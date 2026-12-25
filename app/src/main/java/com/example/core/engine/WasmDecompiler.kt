package com.example.core.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * Pure-JVM WebAssembly (.wasm) binary decoder & WAT/pseudocode reconstructor.
 * Parses WASM magic/version, sections (Type, Import, Function, Table, Memory, Global,
 * Export, Start, Element, Code, Data, and Custom "name" section), and disassembles
 * stack bytecode inside function bodies into readable WAT and structured pseudocode.
 */
object WasmDecompiler {

    private const val WASM_MAGIC = 0x6D736100 // "\0asm" little-endian

    data class WasmFuncType(
        val params: List<String>,
        val results: List<String>
    ) {
        fun signatureText(): String {
            val p = params.joinToString(", ")
            val r = results.joinToString(", ")
            return if (r.isEmpty()) "($p) -> void" else "($p) -> ($r)"
        }
    }

    data class WasmImport(
        val module: String,
        val field: String,
        val kind: String,
        val typeIndex: Int
    )

    data class WasmExport(
        val name: String,
        val kind: String,
        val index: Int
    )

    data class WasmFunctionBody(
        val funcIndex: Int,
        val name: String,
        val typeIndex: Int,
        val signature: WasmFuncType?,
        val locals: List<String>,
        val instructions: List<String>,
        val pseudocode: List<String>
    )

    data class WasmModuleSummary(
        val version: Int,
        val totalBytes: Int,
        val sections: List<Pair<String, Int>>,
        val types: List<WasmFuncType>,
        val imports: List<WasmImport>,
        val functionTypeIndices: List<Int>,
        val exports: List<WasmExport>,
        val functionNames: Map<Int, String>,
        val functions: List<WasmFunctionBody>,
        val dataSegmentsCount: Int,
        val memoryPagesMin: Int?,
        val memoryPagesMax: Int?,
        val warnings: List<String>
    )

    fun isWasmBinary(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[0] == 0x00.toByte() &&
            bytes[1] == 0x61.toByte() &&
            bytes[2] == 0x73.toByte() &&
            bytes[3] == 0x6D.toByte()
    }

    fun parse(bytes: ByteArray): WasmModuleSummary {
        if (!isWasmBinary(bytes)) {
            return WasmModuleSummary(
                version = 0,
                totalBytes = bytes.size,
                sections = emptyList(),
                types = emptyList(),
                imports = emptyList(),
                functionTypeIndices = emptyList(),
                exports = emptyList(),
                functionNames = emptyMap(),
                functions = emptyList(),
                dataSegmentsCount = 0,
                memoryPagesMin = null,
                memoryPagesMax = null,
                warnings = listOf("Not a valid WebAssembly binary (missing \\0asm magic header).")
            )
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(4)
        val version = buf.int

        val sections = ArrayList<Pair<String, Int>>()
        val types = ArrayList<WasmFuncType>()
        val imports = ArrayList<WasmImport>()
        val funcTypes = ArrayList<Int>()
        val exports = ArrayList<WasmExport>()
        val funcNames = LinkedHashMap<Int, String>()
        val rawBodies = ArrayList<ByteArray>()
        val warnings = ArrayList<String>()
        var dataCount = 0
        var memMin: Int? = null
        var memMax: Int? = null

        val r = Reader(bytes, 8)
        while (r.hasRemaining() && sections.size < 128) {
            val secId = r.readByte()
            val secSize = r.readVarUInt32().coerceIn(0, r.remaining())
            val secStart = r.pos
            val secEnd = (secStart + secSize).coerceAtMost(bytes.size)
            val secName = sectionName(secId)
            sections.add(secName to secSize)

            val sub = Reader(bytes, secStart, secEnd)
            runCatching {
                when (secId) {
                    0 -> { // Custom section (check "name")
                        val customName = sub.readName()
                        if (customName == "name") {
                            parseNameSection(sub, funcNames)
                        }
                    }
                    1 -> { // Type section
                        val count = sub.readVarUInt32().coerceAtMost(4096)
                        repeat(count) {
                            val form = sub.readByte()
                            if (form == 0x60) {
                                val paramCount = sub.readVarUInt32().coerceAtMost(128)
                                val params = (0 until paramCount).map { valTypeName(sub.readByte()) }
                                val resultCount = sub.readVarUInt32().coerceAtMost(64)
                                val results = (0 until resultCount).map { valTypeName(sub.readByte()) }
                                types.add(WasmFuncType(params, results))
                            }
                        }
                    }
                    2 -> { // Import section
                        val count = sub.readVarUInt32().coerceAtMost(4096)
                        repeat(count) {
                            val mod = sub.readName()
                            val field = sub.readName()
                            val kind = sub.readByte()
                            val typeIdx = when (kind) {
                                0 -> sub.readVarUInt32() // func
                                1 -> { sub.readByte(); readLimits(sub); -1 } // table
                                2 -> { readLimits(sub); -1 } // memory
                                3 -> { sub.readByte(); sub.readByte(); -1 } // global
                                else -> -1
                            }
                            imports.add(WasmImport(mod, field, externalKindName(kind), typeIdx))
                        }
                    }
                    3 -> { // Function section
                        val count = sub.readVarUInt32().coerceAtMost(16384)
                        repeat(count) {
                            funcTypes.add(sub.readVarUInt32())
                        }
                    }
                    5 -> { // Memory section
                        val count = sub.readVarUInt32().coerceAtMost(16)
                        if (count > 0) {
                            val (minP, maxP) = readLimits(sub)
                            memMin = minP
                            memMax = maxP
                        }
                    }
                    7 -> { // Export section
                        val count = sub.readVarUInt32().coerceAtMost(8192)
                        repeat(count) {
                            val name = sub.readName()
                            val kind = sub.readByte()
                            val idx = sub.readVarUInt32()
                            exports.add(WasmExport(name, externalKindName(kind), idx))
                            if (kind == 0 && !funcNames.containsKey(idx)) {
                                funcNames[idx] = name
                            }
                        }
                    }
                    10 -> { // Code section
                        val count = sub.readVarUInt32().coerceAtMost(2048)
                        repeat(count) {
                            val bodySize = sub.readVarUInt32().coerceIn(0, sub.remaining())
                            rawBodies.add(sub.readBytes(bodySize))
                        }
                    }
                    11 -> { // Data section
                        dataCount = sub.readVarUInt32()
                    }
                }
            }.onFailure { err ->
                warnings.add("Section $secName truncated or malformed: ${err.message}")
            }

            r.pos = secEnd
        }

        val importedFuncCount = imports.count { it.kind == "func" }
        val decodedFunctions = rawBodies.take(240).mapIndexed { idx, bodyBytes ->
            val globalFuncIdx = importedFuncCount + idx
            val typeIdx = funcTypes.getOrElse(idx) { -1 }
            val sig = types.getOrNull(typeIdx)
            val resolvedName = funcNames[globalFuncIdx] ?: "func_$globalFuncIdx"
            decodeFunctionBody(
                funcIndex = globalFuncIdx,
                name = resolvedName,
                typeIndex = typeIdx,
                signature = sig,
                bodyBytes = bodyBytes,
                funcNames = funcNames,
                importedFuncs = imports.filter { it.kind == "func" }
            )
        }

        if (rawBodies.size > decodedFunctions.size) {
            warnings.add("Showing ${decodedFunctions.size} of ${rawBodies.size} function bodies to keep memory bounded.")
        }

        return WasmModuleSummary(
            version = version,
            totalBytes = bytes.size,
            sections = sections,
            types = types,
            imports = imports,
            functionTypeIndices = funcTypes,
            exports = exports,
            functionNames = funcNames,
            functions = decodedFunctions,
            dataSegmentsCount = dataCount,
            memoryPagesMin = memMin,
            memoryPagesMax = memMax,
            warnings = warnings
        )
    }

    fun renderDecompiledOutput(title: String, bytes: ByteArray, renderModeWat: Boolean = false): String {
        val summary = parse(bytes)
        val sb = StringBuilder()
        sb.append("// ByteLab WebAssembly Decompiler (WASM v${summary.version}, ${summary.totalBytes} bytes)\n")
        sb.append("// Sections: ${summary.sections.joinToString { "${it.first}(${it.second}B)" }}\n")
        if (summary.memoryPagesMin != null) {
            sb.append("// Memory: min=${summary.memoryPagesMin} pages (${summary.memoryPagesMin * 64} KB)")
            summary.memoryPagesMax?.let { sb.append(", max=$it pages") }
            sb.append('\n')
        }
        sb.append("// Imports: ${summary.imports.size} • Defined Functions: ${summary.functionTypeIndices.size} • Exports: ${summary.exports.size}\n")
        summary.warnings.forEach { sb.append("// Note: $it\n") }
        sb.append('\n')

        if (summary.imports.isNotEmpty()) {
            sb.append("// === Imports ===\n")
            summary.imports.take(64).forEachIndexed { idx, imp ->
                val sig = summary.types.getOrNull(imp.typeIndex)?.signatureText() ?: imp.kind
                sb.append("import \"${imp.module}\".\"${imp.field}\" as $idx : $sig\n")
            }
            sb.append('\n')
        }

        if (summary.exports.isNotEmpty()) {
            sb.append("// === Exports ===\n")
            summary.exports.take(64).forEach { exp ->
                sb.append("export ${exp.kind}[${exp.index}] as \"${exp.name}\"\n")
            }
            sb.append('\n')
        }

        sb.append(if (renderModeWat) "// === Disassembled WAT ===\n" else "// === Reconstructed Pseudocode ===\n")
        summary.functions.forEach { fn ->
            val sigText = fn.signature?.signatureText() ?: "()"
            sb.append("fn ${fn.name}$sigText {\n")
            if (fn.locals.isNotEmpty()) {
                sb.append("  // locals: ${fn.locals.joinToString(", ")}\n")
            }
            val lines = if (renderModeWat) fn.instructions else fn.pseudocode
            lines.forEach { line ->
                sb.append("  ").append(line).append('\n')
            }
            sb.append("}\n\n")
        }

        return sb.toString()
    }

    private fun decodeFunctionBody(
        funcIndex: Int,
        name: String,
        typeIndex: Int,
        signature: WasmFuncType?,
        bodyBytes: ByteArray,
        funcNames: Map<Int, String>,
        importedFuncs: List<WasmImport>
    ): WasmFunctionBody {
        val r = Reader(bodyBytes, 0)
        val locals = ArrayList<String>()
        val insns = ArrayList<String>()
        val pseudo = ArrayList<String>()
        val stack = ArrayList<String>()
        var indent = 0

        fun popVal(): String = if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else "stack_top"
        fun resolveFuncName(idx: Int): String {
            funcNames[idx]?.let { return it }
            if (idx < importedFuncs.size) return "${importedFuncs[idx].module}.${importedFuncs[idx].field}"
            return "func_$idx"
        }

        runCatching {
            val localDeclCount = r.readVarUInt32().coerceAtMost(256)
            repeat(localDeclCount) {
                val count = r.readVarUInt32().coerceAtMost(128)
                val vtype = valTypeName(r.readByte())
                repeat(count) { locals.add("local_${locals.size}:$vtype") }
            }

            while (r.hasRemaining() && insns.size < 220) {
                val op = r.readByte()
                val pad = "  ".repeat(indent.coerceIn(0, 6))
                when (op) {
                    0x00 -> { insns.add("${pad}unreachable"); pseudo.add("${pad}trap();") }
                    0x01 -> { insns.add("${pad}nop") }
                    0x02 -> { val bt = readBlockType(r); insns.add("${pad}block $bt"); pseudo.add("${pad}block {"); indent++ }
                    0x03 -> { val bt = readBlockType(r); insns.add("${pad}loop $bt"); pseudo.add("${pad}loop {"); indent++ }
                    0x04 -> {
                        val bt = readBlockType(r)
                        val cond = popVal()
                        insns.add("${pad}if $bt")
                        pseudo.add("${pad}if ($cond != 0) {")
                        indent++
                    }
                    0x05 -> {
                        indent = (indent - 1).coerceAtLeast(0)
                        val epad = "  ".repeat(indent.coerceIn(0, 6))
                        insns.add("${epad}else")
                        pseudo.add("${epad}} else {")
                        indent++
                    }
                    0x0B -> {
                        if (indent > 0) {
                            indent--
                            val epad = "  ".repeat(indent.coerceIn(0, 6))
                            insns.add("${epad}end")
                            pseudo.add("${epad}}")
                        } else {
                            insns.add("end")
                        }
                    }
                    0x0C -> { val lbl = r.readVarUInt32(); insns.add("${pad}br $lbl"); pseudo.add("${pad}break @$lbl;") }
                    0x0D -> { val lbl = r.readVarUInt32(); val c = popVal(); insns.add("${pad}br_if $lbl"); pseudo.add("${pad}if ($c) break @$lbl;") }
                    0x0F -> {
                        val hasRet = signature?.results?.isNotEmpty() == true
                        val ret = if (hasRet) popVal() else ""
                        insns.add("${pad}return")
                        pseudo.add(if (hasRet) "${pad}return $ret;" else "${pad}return;")
                    }
                    0x10 -> {
                        val target = r.readVarUInt32()
                        val targetName = resolveFuncName(target)
                        val arg = if (stack.isNotEmpty()) popVal() else ""
                        val res = "t_${insns.size}"
                        stack.add(res)
                        insns.add("${pad}call $targetName")
                        pseudo.add("${pad}let $res = $targetName($arg);")
                    }
                    0x11 -> {
                        val tidx = r.readVarUInt32()
                        r.readVarUInt32() // table idx
                        val fnSlot = popVal()
                        val res = "t_${insns.size}"
                        stack.add(res)
                        insns.add("${pad}call_indirect type[$tidx]")
                        pseudo.add("${pad}let $res = table_call[$fnSlot]();")
                    }
                    0x1A -> { popVal(); insns.add("${pad}drop") }
                    0x20 -> { val l = r.readVarUInt32(); stack.add("L$l"); insns.add("${pad}local.get $l") }
                    0x21 -> { val l = r.readVarUInt32(); val v = popVal(); insns.add("${pad}local.set $l"); pseudo.add("${pad}L$l = $v;") }
                    0x22 -> { val l = r.readVarUInt32(); val v = popVal(); stack.add("L$l"); insns.add("${pad}local.tee $l"); pseudo.add("${pad}L$l = $v;") }
                    0x23 -> { val g = r.readVarUInt32(); stack.add("G$g"); insns.add("${pad}global.get $g") }
                    0x24 -> { val g = r.readVarUInt32(); val v = popVal(); insns.add("${pad}global.set $g"); pseudo.add("${pad}G$g = $v;") }
                    in 0x28..0x35 -> {
                        r.readVarUInt32(); val off = r.readVarUInt32()
                        val addr = popVal()
                        val mnem = memoryLoadName(op)
                        val res = "mem[$addr+$off]"
                        stack.add(res)
                        insns.add("${pad}$mnem offset=$off")
                    }
                    in 0x36..0x3E -> {
                        r.readVarUInt32(); val off = r.readVarUInt32()
                        val v = popVal(); val addr = popVal()
                        val mnem = memoryStoreName(op)
                        insns.add("${pad}$mnem offset=$off")
                        pseudo.add("${pad}mem[$addr + $off] = $v;")
                    }
                    0x41 -> { val v = r.readVarInt32(); stack.add("$v"); insns.add("${pad}i32.const $v") }
                    0x42 -> { val v = r.readVarInt64(); stack.add("${v}L"); insns.add("${pad}i64.const $v") }
                    0x43 -> { val v = r.readFloat32(); stack.add("${v}f"); insns.add("${pad}f32.const $v") }
                    0x44 -> { val v = r.readFloat64(); stack.add("$v"); insns.add("${pad}f64.const $v") }
                    in 0x45..0xBF -> {
                        val (mnem, sym, unary) = numericOpInfo(op)
                        if (unary) {
                            val a = popVal()
                            stack.add("($sym$a)")
                        } else {
                            val b = popVal()
                            val a = popVal()
                            stack.add("($a $sym $b)")
                        }
                        insns.add("${pad}$mnem")
                    }
                    else -> {
                        insns.add(String.format(Locale.US, "%s0x%02X", pad, op))
                    }
                }
            }
            if (signature?.results?.isNotEmpty() == true && stack.isNotEmpty() &&
                pseudo.lastOrNull()?.trim()?.startsWith("return") != true
            ) {
                pseudo.add("return ${stack.last()};")
            }
        }

        return WasmFunctionBody(
            funcIndex = funcIndex,
            name = name,
            typeIndex = typeIndex,
            signature = signature,
            locals = locals,
            instructions = insns,
            pseudocode = if (pseudo.isEmpty()) listOf("// ${insns.size} stack op(s)") else pseudo
        )
    }

    private fun parseNameSection(r: Reader, outNames: MutableMap<Int, String>) {
        while (r.hasRemaining()) {
            val subId = r.readByte()
            val subSize = r.readVarUInt32().coerceIn(0, r.remaining())
            val end = (r.pos + subSize).coerceAtMost(r.limit)
            if (subId == 1) { // function names subsection
                val sub = Reader(r.data, r.pos, end)
                val count = sub.readVarUInt32().coerceAtMost(4096)
                repeat(count) {
                    val idx = sub.readVarUInt32()
                    val name = sub.readName()
                    if (name.isNotBlank()) outNames[idx] = name
                }
            }
            r.pos = end
        }
    }

    private fun readLimits(r: Reader): Pair<Int, Int?> {
        val flags = r.readByte()
        val min = r.readVarUInt32()
        val max = if ((flags and 0x01) != 0) r.readVarUInt32() else null
        return min to max
    }

    private fun readBlockType(r: Reader): String {
        val b = r.readByte()
        return when (b) {
            0x40 -> "void"
            0x7F -> "i32"
            0x7E -> "i64"
            0x7D -> "f32"
            0x7C -> "f64"
            else -> "type[$b]"
        }
    }

    private fun sectionName(id: Int): String = when (id) {
        0 -> "custom"
        1 -> "type"
        2 -> "import"
        3 -> "function"
        4 -> "table"
        5 -> "memory"
        6 -> "global"
        7 -> "export"
        8 -> "start"
        9 -> "element"
        10 -> "code"
        11 -> "data"
        12 -> "datacount"
        else -> "sec_$id"
    }

    private fun externalKindName(kind: Int): String = when (kind) {
        0 -> "func"
        1 -> "table"
        2 -> "memory"
        3 -> "global"
        else -> "ext_$kind"
    }

    private fun valTypeName(t: Int): String = when (t) {
        0x7F -> "i32"
        0x7E -> "i64"
        0x7D -> "f32"
        0x7C -> "f64"
        0x7B -> "v128"
        0x70 -> "funcref"
        0x6F -> "externref"
        else -> "t_0x${t.toString(16)}"
    }

    private fun memoryLoadName(op: Int): String = when (op) {
        0x28 -> "i32.load"
        0x29 -> "i64.load"
        0x2A -> "f32.load"
        0x2B -> "f64.load"
        0x2C -> "i32.load8_s"
        0x2D -> "i32.load8_u"
        0x2E -> "i32.load16_s"
        0x2F -> "i32.load16_u"
        else -> "load_0x${op.toString(16)}"
    }

    private fun memoryStoreName(op: Int): String = when (op) {
        0x36 -> "i32.store"
        0x37 -> "i64.store"
        0x38 -> "f32.store"
        0x39 -> "f64.store"
        0x3A -> "i32.store8"
        0x3B -> "i32.store16"
        else -> "store_0x${op.toString(16)}"
    }

    private fun numericOpInfo(op: Int): Triple<String, String, Boolean> = when (op) {
        0x45 -> Triple("i32.eqz", "==0 ", true)
        0x46 -> Triple("i32.eq", "==", false)
        0x47 -> Triple("i32.ne", "!=", false)
        0x48 -> Triple("i32.lt_s", "<", false)
        0x49 -> Triple("i32.lt_u", "<u", false)
        0x4A -> Triple("i32.gt_s", ">", false)
        0x4B -> Triple("i32.gt_u", ">u", false)
        0x4C -> Triple("i32.le_s", "<=", false)
        0x4E -> Triple("i32.ge_s", ">=", false)
        0x6A -> Triple("i32.add", "+", false)
        0x6B -> Triple("i32.sub", "-", false)
        0x6C -> Triple("i32.mul", "*", false)
        0x6D -> Triple("i32.div_s", "/", false)
        0x71 -> Triple("i32.and", "&", false)
        0x72 -> Triple("i32.or", "|", false)
        0x73 -> Triple("i32.xor", "^", false)
        0x74 -> Triple("i32.shl", "<<", false)
        0x75 -> Triple("i32.shr_s", ">>", false)
        0x7C -> Triple("i64.add", "+", false)
        0x7D -> Triple("i64.sub", "-", false)
        0x7E -> Triple("i64.mul", "*", false)
        0x92 -> Triple("f32.add", "+", false)
        0x93 -> Triple("f32.sub", "-", false)
        0x94 -> Triple("f32.mul", "*", false)
        0xA0 -> Triple("f64.add", "+", false)
        0xA1 -> Triple("f64.sub", "-", false)
        0xA2 -> Triple("f64.mul", "*", false)
        else -> Triple("op_0x${op.toString(16)}", "op", false)
    }

    private class Reader(
        val data: ByteArray,
        var pos: Int,
        val limit: Int = data.size
    ) {
        fun hasRemaining(): Boolean = pos < limit
        fun remaining(): Int = (limit - pos).coerceAtLeast(0)

        fun readByte(): Int {
            if (pos >= limit) error("EOF")
            return data[pos++].toInt() and 0xFF
        }

        fun readBytes(count: Int): ByteArray {
            val safe = count.coerceIn(0, remaining())
            val out = data.copyOfRange(pos, pos + safe)
            pos += safe
            return out
        }

        fun readVarUInt32(): Int {
            var result = 0
            var shift = 0
            while (shift < 35 && pos < limit) {
                val b = readByte()
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return result
        }

        fun readVarInt32(): Int {
            var result = 0
            var shift = 0
            var b: Int
            do {
                if (pos >= limit) return result
                b = readByte()
                result = result or ((b and 0x7F) shl shift)
                shift += 7
            } while ((b and 0x80) != 0 && shift < 35)
            if (shift < 32 && (b and 0x40) != 0) {
                result = result or (-(1 shl shift))
            }
            return result
        }

        fun readVarInt64(): Long {
            var result = 0L
            var shift = 0
            var b: Int
            do {
                if (pos >= limit) return result
                b = readByte()
                result = result or ((b and 0x7F).toLong() shl shift)
                shift += 7
            } while ((b and 0x80) != 0 && shift < 70)
            if (shift < 64 && (b and 0x40) != 0) {
                result = result or (-(1L shl shift))
            }
            return result
        }

        fun readFloat32(): Float {
            if (remaining() < 4) { pos = limit; return 0f }
            val f = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.LITTLE_ENDIAN).float
            pos += 4
            return f
        }

        fun readFloat64(): Double {
            if (remaining() < 8) { pos = limit; return 0.0 }
            val d = ByteBuffer.wrap(data, pos, 8).order(ByteOrder.LITTLE_ENDIAN).double
            pos += 8
            return d
        }

        fun readName(): String {
            val len = readVarUInt32().coerceIn(0, remaining())
            val bytes = readBytes(len)
            return String(bytes, StandardCharsets.UTF_8)
        }
    }
}
