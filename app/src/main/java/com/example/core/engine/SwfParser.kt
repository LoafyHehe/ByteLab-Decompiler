package com.example.core.engine

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Pure-Kotlin Adobe Flash `.swf` parser, ActionScript 1/2/3 (DoAction & DoABC/AVM2)
 * bytecode decompiler, and embedded media/binary asset extractor.
 */
object SwfParser {

    data class SwfAbcScriptSummary(
        val className: String,
        val superName: String,
        val packageName: String,
        val methods: List<String>,
        val sourceCode: String
    )

    data class SwfEmbeddedAsset(
        val characterId: Int,
        val tagName: String,
        val fileName: String,
        val kind: String,
        val data: ByteArray
    )

    data class SwfParseResult(
        val isValidSwf: Boolean,
        val signature: String,
        val compression: String,
        val version: Int,
        val uncompressedLength: Int,
        val widthPx: Int,
        val heightPx: Int,
        val frameRate: Float,
        val frameCount: Int,
        val usesActionScript3: Boolean,
        val metadataXml: String?,
        val symbolMappings: List<Pair<Int, String>>,
        val abcScripts: List<SwfAbcScriptSummary>,
        val as12Scripts: List<Pair<String, String>>,
        val embeddedAssets: List<SwfEmbeddedAsset>,
        val tagSummary: List<String>,
        val error: String? = null
    )

    fun isSwfBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val b0 = bytes[0].toInt().toChar()
        val b1 = bytes[1].toInt().toChar()
        val b2 = bytes[2].toInt().toChar()
        return (b0 == 'F' || b0 == 'C' || b0 == 'Z') && b1 == 'W' && b2 == 'S'
    }

    fun parseSwf(rawBytes: ByteArray): SwfParseResult {
        if (!isSwfBytes(rawBytes)) {
            return SwfParseResult(
                false, "", "Unknown", 0, 0, 0, 0, 0f, 0, false,
                null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                "Missing FWS/CWS/ZWS Flash header."
            )
        }
        val sig = String(rawBytes, 0, 3, Charsets.US_ASCII)
        val swfVersion = rawBytes[3].toInt() and 0xFF
        val declLen = ByteBuffer.wrap(rawBytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val compression = when (sig) {
            "FWS" -> "Uncompressed (FWS)"
            "CWS" -> "ZLIB Compressed (CWS)"
            "ZWS" -> "LZMA Compressed (ZWS)"
            else -> sig
        }

        val body: ByteArray = when (sig) {
            "FWS" -> rawBytes.copyOfRange(8, rawBytes.size)
            "CWS" -> runCatching { decompressZlib(rawBytes, 8, maxOut = 16 * 1024 * 1024) }
                .getOrElse { err ->
                    return SwfParseResult(
                        true, sig, compression, swfVersion, declLen, 0, 0, 0f, 0, false,
                        null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
                        "ZLIB inflate error: ${err.message}"
                    )
                }
            "ZWS" -> {
                // Header info is intact; return clean LZMA container report without fabricating streams
                return SwfParseResult(
                    true, sig, compression, swfVersion, declLen, 0, 0, 0f, 0, true,
                    null, emptyList(), emptyList(), emptyList(), emptyList(),
                    listOf("ZWS LZMA payload (${rawBytes.size - 8} compressed bytes)"),
                    "LZMA (ZWS) compressed SWF header parsed; decompress requires external LZMA decoder."
                )
            }
            else -> ByteArray(0)
        }

        if (body.size < 10) {
            return SwfParseResult(true, sig, compression, swfVersion, declLen, 0, 0, 0f, 0, false, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), "Truncated SWF RECT header.")
        }

        // Parse RECT bitfield
        val nBits = (body[0].toInt() and 0xFF) ushr 3
        val totalRectBits = 5 + nBits * 4
        val rectByteLen = (totalRectBits + 7) / 8
        if (rectByteLen + 4 > body.size) {
            return SwfParseResult(true, sig, compression, swfVersion, declLen, 0, 0, 0f, 0, false, null, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), "Truncated SWF frame header.")
        }

        val rectVals = readSignedBits(body, 5, nBits, 4)
        val widthPx = ((rectVals[1] - rectVals[0]) / 20).coerceAtLeast(0)
        val heightPx = ((rectVals[3] - rectVals[2]) / 20).coerceAtLeast(0)
        val frameRateFrac = (body[rectByteLen].toInt() and 0xFF) / 256f
        val frameRateInt = body[rectByteLen + 1].toInt() and 0xFF
        val frameRate = frameRateInt + frameRateFrac
        val frameCount = (body[rectByteLen + 2].toInt() and 0xFF) or ((body[rectByteLen + 3].toInt() and 0xFF) shl 8)

        var pos = rectByteLen + 4
        var isAs3 = false
        var metaXml: String? = null
        val symbolMappings = ArrayList<Pair<Int, String>>()
        val abcScripts = ArrayList<SwfAbcScriptSummary>()
        val as12Scripts = ArrayList<Pair<String, String>>()
        val embeddedAssets = ArrayList<SwfEmbeddedAsset>()
        val tagSummary = ArrayList<String>()

        while (pos + 2 <= body.size && tagSummary.size < 400) {
            val tagCodeAndLen = (body[pos].toInt() and 0xFF) or ((body[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            val tagType = tagCodeAndLen ushr 6
            var tagLen = tagCodeAndLen and 0x3F
            if (tagLen == 0x3F) {
                if (pos + 4 > body.size) break
                tagLen = ByteBuffer.wrap(body, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
                pos += 4
            }
            if (tagLen < 0 || pos + tagLen > body.size) break
            val payload = body.copyOfRange(pos, pos + tagLen)
            pos += tagLen

            val tagName = tagNameFor(tagType)
            if (tagType == 0) {
                tagSummary.add("End (0)")
                break
            }
            tagSummary.add("$tagName ($tagType, ${payload.size} B)")

            when (tagType) {
                69 -> { // FileAttributes
                    if (payload.isNotEmpty()) isAs3 = (payload[0].toInt() and 0x08) != 0
                }
                77 -> { // Metadata
                    metaXml = String(payload, Charsets.UTF_8).trimEnd('\u0000')
                }
                76 -> { // SymbolClass
                    if (payload.size >= 2) {
                        val cnt = (payload[0].toInt() and 0xFF) or ((payload[1].toInt() and 0xFF) shl 8)
                        var sp = 2
                        repeat(cnt.coerceAtMost(200)) {
                            if (sp + 2 <= payload.size) {
                                val charId = (payload[sp].toInt() and 0xFF) or ((payload[sp + 1].toInt() and 0xFF) shl 8)
                                sp += 2
                                val endZero = (sp until payload.size).firstOrNull { payload[it] == 0.toByte() } ?: payload.size
                                val symName = String(payload, sp, endZero - sp, Charsets.UTF_8)
                                sp = (endZero + 1).coerceAtMost(payload.size)
                                symbolMappings.add(charId to symName)
                            }
                        }
                    }
                }
                12, 59 -> { // DoAction / DoInitAction (AS1/AS2)
                    val offset = if (tagType == 59 && payload.size >= 2) 2 else 0
                    val spriteId = if (tagType == 59 && payload.size >= 2) {
                        (payload[0].toInt() and 0xFF) or ((payload[1].toInt() and 0xFF) shl 8)
                    } else 0
                    val code = decompileAs12Actions(payload, offset)
                    val title = if (tagType == 59) "DoInitAction_sprite_${spriteId}.as" else "DoAction_frame_${as12Scripts.size + 1}.as"
                    as12Scripts.add(title to code)
                }
                72, 82 -> { // DoABC / DoABC2 (AS3)
                    isAs3 = true
                    var abcStart = 0
                    var abcName = "abc_${abcScripts.size + 1}"
                    if (tagType == 82 && payload.size > 5) {
                        abcStart = 4
                        val z = (4 until payload.size).firstOrNull { payload[it] == 0.toByte() } ?: 4
                        abcName = String(payload, 4, z - 4, Charsets.UTF_8).ifBlank { abcName }
                        abcStart = (z + 1).coerceAtMost(payload.size)
                    }
                    abcScripts.addAll(parseAbcBlock(payload, abcStart, abcName))
                }
                21, 35, 90 -> { // DefineBitsJPEG2 / 3 / 4
                    if (payload.size >= 6) {
                        val id = (payload[0].toInt() and 0xFF) or ((payload[1].toInt() and 0xFF) shl 8)
                        val dataStart = when (tagType) {
                            35 -> 6
                            90 -> 8
                            else -> 2
                        }
                        if (dataStart < payload.size) {
                            val imgData = payload.copyOfRange(dataStart, payload.size)
                            val ext = when {
                                imgData.size >= 4 && imgData[0] == 0x89.toByte() && imgData[1] == 0x50.toByte() -> "png"
                                imgData.size >= 3 && imgData[0] == 'G'.code.toByte() -> "gif"
                                else -> "jpg"
                            }
                            embeddedAssets.add(SwfEmbeddedAsset(id, tagName, "image_$id.$ext", "IMAGE", imgData))
                        }
                    }
                }
                20, 36 -> { // DefineBitsLossless / 2
                    if (payload.size >= 7) {
                        val id = (payload[0].toInt() and 0xFF) or ((payload[1].toInt() and 0xFF) shl 8)
                        embeddedAssets.add(SwfEmbeddedAsset(id, tagName, "bitmap_$id.zlib", "BITMAP", payload))
                    }
                }
                14 -> { // DefineSound
                    if (payload.size >= 8) {
                        val id = (payload[0].toInt() and 0xFF) or ((payload[1].toInt() and 0xFF) shl 8)
                        val fmt = (payload[2].toInt() and 0xF0) ushr 4
                        val ext = when (fmt) { 2 -> "mp3"; 0, 3 -> "pcm"; else -> "snd" }
                        embeddedAssets.add(SwfEmbeddedAsset(id, tagName, "sound_$id.$ext", "AUDIO", payload.copyOfRange(7, payload.size)))
                    }
                }
                87 -> { // DefineBinaryData
                    if (payload.size >= 6) {
                        val id = (payload[0].toInt() and 0xFF) or ((payload[1].toInt() and 0xFF) shl 8)
                        embeddedAssets.add(SwfEmbeddedAsset(id, tagName, "binary_$id.bin", "BINARY", payload.copyOfRange(6, payload.size)))
                    }
                }
            }
        }

        return SwfParseResult(
            isValidSwf = true,
            signature = sig,
            compression = compression,
            version = swfVersion,
            uncompressedLength = declLen,
            widthPx = widthPx,
            heightPx = heightPx,
            frameRate = frameRate,
            frameCount = frameCount,
            usesActionScript3 = isAs3 || abcScripts.isNotEmpty(),
            metadataXml = metaXml,
            symbolMappings = symbolMappings,
            abcScripts = abcScripts,
            as12Scripts = as12Scripts,
            embeddedAssets = embeddedAssets,
            tagSummary = tagSummary
        )
    }

    private fun parseAbcBlock(bytes: ByteArray, startOffset: Int, tagLabel: String): List<SwfAbcScriptSummary> {
        if (startOffset + 8 > bytes.size) return emptyList()
        return runCatching {
            val r = AbcReader(bytes, startOffset)
            val minor = r.u16()
            val major = r.u16()
            if (major != 46 && minor != 16) return emptyList()

            // Constant Pool
            val intCount = r.u30().coerceAtLeast(1)
            repeat((intCount - 1).coerceAtMost(8192)) { r.s32() }
            val uintCount = r.u30().coerceAtLeast(1)
            repeat((uintCount - 1).coerceAtMost(8192)) { r.u32() }
            val dblCount = r.u30().coerceAtLeast(1)
            repeat((dblCount - 1).coerceAtMost(8192)) { r.skip(8) }

            val strCount = r.u30().coerceAtLeast(1)
            val strings = ArrayList<String>(strCount)
            strings.add("")
            repeat((strCount - 1).coerceAtMost(16384)) { strings.add(r.utf8()) }

            val nsCount = r.u30().coerceAtLeast(1)
            val namespaces = ArrayList<String>(nsCount)
            namespaces.add("")
            repeat((nsCount - 1).coerceAtMost(4096)) {
                r.u8() // kind
                val nameIdx = r.u30()
                namespaces.add(strings.getOrElse(nameIdx) { "" })
            }

            val nsSetCount = r.u30().coerceAtLeast(1)
            repeat((nsSetCount - 1).coerceAtMost(4096)) {
                val c = r.u30()
                repeat(c.coerceAtMost(64)) { r.u30() }
            }

            val mnCount = r.u30().coerceAtLeast(1)
            val multinames = ArrayList<String>(mnCount)
            multinames.add("*")
            repeat((mnCount - 1).coerceAtMost(16384)) {
                val kind = r.u8()
                val mn = when (kind) {
                    0x07, 0x0D -> { // QName / QNameA
                        val ns = namespaces.getOrElse(r.u30()) { "" }
                        val n = strings.getOrElse(r.u30()) { "" }
                        if (ns.isNotBlank()) "$ns:$n" else n
                    }
                    0x0F, 0x10 -> strings.getOrElse(r.u30()) { "" } // RTQName
                    0x11, 0x12 -> "rt_name"
                    0x09, 0x0E -> { // Multiname
                        val n = strings.getOrElse(r.u30()) { "" }
                        r.u30() // ns_set
                        n
                    }
                    0x1B, 0x1C -> { r.u30(); "multinameL" }
                    0x1D -> { // TypeName (Vector.<T>)
                        val base = r.u30()
                        val pc = r.u30()
                        val params = (0 until pc.coerceAtMost(4)).map { r.u30() }
                        "Vector<${params.size}>#$base"
                    }
                    else -> "mn_$kind"
                }
                multinames.add(mn)
            }

            // method_info
            val methodCount = r.u30()
            val methodSigs = ArrayList<AbcMethodSig>(methodCount.coerceAtMost(4096))
            repeat(methodCount.coerceAtMost(4096)) {
                val paramCount = r.u30()
                val retIdx = r.u30()
                val paramTypes = (0 until paramCount.coerceAtMost(32)).map {
                    formatTypeName(multinames.getOrElse(r.u30()) { "*" })
                }
                val nameIdx = r.u30()
                val flags = r.u8()
                if ((flags and 0x08) != 0) { // HAS_OPTIONAL
                    val optCount = r.u30()
                    repeat(optCount.coerceAtMost(32)) { r.u30(); r.u8() }
                }
                if ((flags and 0x80) != 0) { // HAS_PARAM_NAMES
                    repeat(paramCount.coerceAtMost(32)) { r.u30() }
                }
                methodSigs.add(
                    AbcMethodSig(
                        name = strings.getOrElse(nameIdx) { "" },
                        returnType = formatTypeName(multinames.getOrElse(retIdx) { "*" }),
                        paramTypes = paramTypes
                    )
                )
            }

            // metadata_info
            val metaCount = r.u30()
            repeat(metaCount.coerceAtMost(2048)) {
                r.u30()
                val ic = r.u30()
                repeat(ic.coerceAtMost(64) * 2) { r.u30() }
            }

            // instance_info & class_info
            val classCount = r.u30()
            val instances = ArrayList<AbcInstanceInfo>(classCount.coerceAtMost(1024))
            repeat(classCount.coerceAtMost(1024)) {
                val nameIdx = r.u30()
                val superIdx = r.u30()
                val flags = r.u8()
                if ((flags and 0x08) != 0) r.u30() // protectedNs
                val ifaceCount = r.u30()
                val ifaces = (0 until ifaceCount.coerceAtMost(32)).map { formatTypeName(multinames.getOrElse(r.u30()) { "" }) }
                val iinitIdx = r.u30()
                val traitCount = r.u30()
                val methods = ArrayList<Pair<String, Int>>()
                val fields = ArrayList<Pair<String, String>>()
                repeat(traitCount.coerceAtMost(512)) {
                    val tName = multinames.getOrElse(r.u30()) { "member" }.substringAfterLast(':')
                    val kindByte = r.u8()
                    val tKind = kindByte and 0x0F
                    when (tKind) {
                        0, 6 -> { // Slot / Const
                            r.u30()
                            val tType = formatTypeName(multinames.getOrElse(r.u30()) { "*" })
                            val vIdx = r.u30()
                            if (vIdx != 0) r.u8()
                            fields.add(tName to tType)
                        }
                        1, 2, 3 -> { // Method / Getter / Setter
                            r.u30()
                            val mIdx = r.u30()
                            methods.add(tName to mIdx)
                        }
                        4 -> { r.u30(); r.u30() }
                        5 -> { r.u30(); r.u30() }
                    }
                    if ((kindByte and 0x40) != 0) {
                        val mc = r.u30()
                        repeat(mc.coerceAtMost(32)) { r.u30() }
                    }
                }
                val fullQName = multinames.getOrElse(nameIdx) { "ScriptClass" }
                val pkg = fullQName.substringBefore(':', "").takeIf { fullQName.contains(':') } ?: ""
                val clsSimple = fullQName.substringAfterLast(':').ifBlank { "ScriptClass" }
                instances.add(
                    AbcInstanceInfo(
                        packageName = pkg,
                        className = clsSimple,
                        superName = formatTypeName(multinames.getOrElse(superIdx) { "Object" }),
                        interfaces = ifaces,
                        isInterface = (flags and 0x04) != 0,
                        iinitMethodIdx = iinitIdx,
                        methods = methods,
                        fields = fields
                    )
                )
            }

            // class_info (static traits)
            repeat(classCount.coerceAtMost(1024)) {
                r.u30() // cinit
                val tc = r.u30()
                repeat(tc.coerceAtMost(512)) {
                    r.u30()
                    val kb = r.u8()
                    when (kb and 0x0F) {
                        0, 6 -> { r.u30(); r.u30(); if (r.u30() != 0) r.u8() }
                        1, 2, 3 -> { r.u30(); r.u30() }
                        4, 5 -> { r.u30(); r.u30() }
                    }
                    if ((kb and 0x40) != 0) {
                        val mc = r.u30()
                        repeat(mc.coerceAtMost(32)) { r.u30() }
                    }
                }
            }

            // script_info
            val scriptCount = r.u30()
            repeat(scriptCount.coerceAtMost(1024)) {
                r.u30()
                val tc = r.u30()
                repeat(tc.coerceAtMost(512)) {
                    r.u30()
                    val kb = r.u8()
                    when (kb and 0x0F) {
                        0, 6 -> { r.u30(); r.u30(); if (r.u30() != 0) r.u8() }
                        1, 2, 3 -> { r.u30(); r.u30() }
                        4, 5 -> { r.u30(); r.u30() }
                    }
                    if ((kb and 0x40) != 0) {
                        val mc = r.u30()
                        repeat(mc.coerceAtMost(32)) { r.u30() }
                    }
                }
            }

            // method_body_info
            val bodyCount = r.u30()
            val bodyByMethodIdx = HashMap<Int, ByteArray>(bodyCount.coerceAtMost(4096))
            repeat(bodyCount.coerceAtMost(4096)) {
                val mIdx = r.u30()
                r.u30(); r.u30(); r.u30(); r.u30() // max_stack, local_count, init_scope, max_scope
                val codeLen = r.u30().coerceIn(0, 1024 * 1024)
                bodyByMethodIdx[mIdx] = r.bytes(codeLen)
                val excCount = r.u30()
                repeat(excCount.coerceAtMost(512)) {
                    r.u30(); r.u30(); r.u30(); r.u30(); r.u30()
                }
                val tc = r.u30()
                repeat(tc.coerceAtMost(256)) {
                    r.u30()
                    val kb = r.u8()
                    when (kb and 0x0F) {
                        0, 6 -> { r.u30(); r.u30(); if (r.u30() != 0) r.u8() }
                        1, 2, 3 -> { r.u30(); r.u30() }
                        4, 5 -> { r.u30(); r.u30() }
                    }
                    if ((kb and 0x40) != 0) {
                        val mc = r.u30()
                        repeat(mc.coerceAtMost(32)) { r.u30() }
                    }
                }
            }

            instances.map { inst ->
                val src = buildString {
                    appendLine("// Decompiled ActionScript 3 from SWF ABC ($tagLabel)")
                    appendLine("package ${inst.packageName}")
                    appendLine("{")
                    val kindKw = if (inst.isInterface) "interface" else "class"
                    val ext = if (!inst.isInterface && inst.superName.isNotBlank() && inst.superName != "Object") " extends ${inst.superName}" else ""
                    val impl = if (inst.interfaces.isNotEmpty()) " implements ${inst.interfaces.joinToString(", ")}" else ""
                    appendLine("    public $kindKw ${inst.className}$ext$impl")
                    appendLine("    {")
                    for ((fName, fType) in inst.fields) {
                        appendLine("        public var $fName:$fType;")
                    }
                    if (inst.fields.isNotEmpty()) appendLine()
                    val allMethods = listOf(inst.className to inst.iinitMethodIdx) + inst.methods
                    for ((mName, mIdx) in allMethods) {
                        val sig = methodSigs.getOrNull(mIdx)
                        val params = sig?.paramTypes?.mapIndexed { idx, t -> "arg$idx:$t" }?.joinToString(", ").orEmpty()
                        val ret = if (mName == inst.className) "" else ":${sig?.returnType ?: "*"}"
                        appendLine("        public function $mName($params)$ret")
                        appendLine("        {")
                        val code = bodyByMethodIdx[mIdx]
                        if (code != null && code.isNotEmpty()) {
                            decompileAvm2Method(code, strings, multinames, methodSigs).forEach { line ->
                                appendLine("            $line")
                            }
                        } else {
                            appendLine("            // interface / external method")
                        }
                        appendLine("        }")
                        appendLine()
                    }
                    appendLine("    }")
                    appendLine("}")
                }
                SwfAbcScriptSummary(
                    className = inst.className,
                    superName = inst.superName,
                    packageName = inst.packageName,
                    methods = inst.methods.map { it.first },
                    sourceCode = src
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun decompileAvm2Method(
        code: ByteArray,
        strings: List<String>,
        multinames: List<String>,
        methodSigs: List<AbcMethodSig>
    ): List<String> {
        val stmts = ArrayList<String>()
        val stack = ArrayDeque<String>()
        val r = AbcReader(code, 0)
        fun popOr(fb: String): String = if (stack.isNotEmpty()) stack.removeLast() else fb

        while (r.hasMore() && stmts.size < 400) {
            val op = r.u8()
            when (op) {
                0x03 -> Unit // throw/bkpt
                0x08 -> { val idx = r.u30(); stmts.add("var local_$idx = undefined;") }
                0x09 -> Unit // label
                0x10 -> { val off = r.s24(); stmts.add("// jump offset $off") }
                0x11 -> { val off = r.s24(); val b = popOr("b"); val a = popOr("a"); stmts.add("if ($a < $b) { /* br $off */ }") }
                0x13 -> { val off = r.s24(); val b = popOr("b"); val a = popOr("a"); stmts.add("if ($a == $b) { /* br $off */ }") }
                0x14 -> { val off = r.s24(); val b = popOr("b"); val a = popOr("a"); stmts.add("if ($a != $b) { /* br $off */ }") }
                0x12, 0x1A -> { val off = r.s24(); stmts.add("if (!${popOr("cond")}) { /* br $off */ }") }
                0x1D -> popOr("v") // pop
                0x20 -> stack.addLast("null")
                0x21 -> stack.addLast("undefined")
                0x24 -> stack.addLast(r.u8().toByte().toInt().toString())
                0x25 -> stack.addLast(r.s32().toString())
                0x26 -> stack.addLast("true")
                0x27 -> stack.addLast("false")
                0x28 -> stack.addLast("NaN")
                0x2A -> stack.addLast("this")
                0x2C -> {
                    val s = strings.getOrElse(r.u30()) { "" }
                    stack.addLast("\"${s.replace("\"", "\\\"")}\"")
                }
                0x2D, 0x2E, 0x2F -> stack.addLast("const#${r.u30()}")
                0x30 -> popOr("scope") // pushscope
                0x40 -> {
                    val mIdx = r.u30()
                    stack.addLast("function ${methodSigs.getOrNull(mIdx)?.name ?: "fn_$mIdx"}() { ... }")
                }
                0x46, 0x4A -> { // callproperty / constructprop
                    val mn = multinames.getOrElse(r.u30()) { "prop" }.substringAfterLast(':')
                    val argc = r.u30()
                    val args = (0 until argc.coerceAtMost(32)).map { popOr("arg") }.reversed()
                    val recv = popOr("this")
                    val prefix = if (op == 0x4A) "new " else if (recv == "this" || recv == "scope") "" else "$recv."
                    stack.addLast("$prefix$mn(${args.joinToString(", ")})")
                }
                0x49 -> { // constructsuper
                    val argc = r.u30()
                    val args = (0 until argc.coerceAtMost(32)).map { popOr("arg") }.reversed()
                    popOr("this")
                    stmts.add("super(${args.joinToString(", ")});")
                }
                0x4E, 0x4F -> { // callpropvoid
                    val mn = multinames.getOrElse(r.u30()) { "prop" }.substringAfterLast(':')
                    val argc = r.u30()
                    val args = (0 until argc.coerceAtMost(32)).map { popOr("arg") }.reversed()
                    val recv = popOr("this")
                    val prefix = if (recv == "this" || recv == "scope") "" else "$recv."
                    stmts.add("$prefix$mn(${args.joinToString(", ")});")
                }
                0x47 -> stmts.add("return;") // returnvoid
                0x48 -> stmts.add("return ${popOr("null")};") // returnvalue
                0x5D, 0x5E, 0x60 -> { // findpropstrict / findproperty / getlex
                    val mn = multinames.getOrElse(r.u30()) { "prop" }.substringAfterLast(':')
                    stack.addLast(mn)
                }
                0x61, 0x68 -> { // setproperty / initproperty
                    val mn = multinames.getOrElse(r.u30()) { "prop" }.substringAfterLast(':')
                    val v = popOr("val")
                    val obj = popOr("this")
                    val prefix = if (obj == "this" || obj == "scope" || obj == mn) "" else "$obj."
                    stmts.add("$prefix$mn = $v;")
                }
                0x62 -> { // getlocal
                    val idx = r.u30()
                    stack.addLast(if (idx == 0) "this" else "local_$idx")
                }
                0x63 -> { // setlocal
                    val idx = r.u30()
                    stmts.add("local_$idx = ${popOr("null")};")
                }
                0x66 -> { // getproperty
                    val mn = multinames.getOrElse(r.u30()) { "prop" }.substringAfterLast(':')
                    val obj = popOr("this")
                    stack.addLast(if (obj == "this" || obj == "scope") mn else "$obj.$mn")
                }
                0xA0 -> binOp(stack, "+")
                0xA1 -> binOp(stack, "-")
                0xA2 -> binOp(stack, "*")
                0xA3 -> binOp(stack, "/")
                0xD0 -> stack.addLast("this")
                0xD1, 0xD2, 0xD3 -> stack.addLast("local_${op - 0xD0}")
                0xD4, 0xD5, 0xD6, 0xD7 -> stmts.add("local_${op - 0xD4} = ${popOr("null")};")
                else -> {
                    // Skip immediate for single-u30 opcodes if needed; return if unknown high-risk
                    if (op in setOf(0x04, 0x05, 0x06, 0x2F, 0x55, 0x58, 0x65, 0x6A, 0x6D, 0x6E, 0x80, 0x82, 0x86, 0xEF)) {
                        r.u30()
                    }
                }
            }
        }
        return stmts
    }

    private fun decompileAs12Actions(bytes: ByteArray, start: Int): String {
        val stmts = ArrayList<String>()
        val stack = ArrayDeque<String>()
        var cpool = emptyList<String>()
        var pos = start
        fun popOr(fb: String) = if (stack.isNotEmpty()) stack.removeLast() else fb

        while (pos < bytes.size && stmts.size < 400) {
            val code = bytes[pos++].toInt() and 0xFF
            if (code == 0) break
            var len = 0
            if (code >= 0x80) {
                if (pos + 2 > bytes.size) break
                len = (bytes[pos].toInt() and 0xFF) or ((bytes[pos + 1].toInt() and 0xFF) shl 8)
                pos += 2
            }
            val nextPos = (pos + len).coerceAtMost(bytes.size)
            when (code) {
                0x0A -> { val b = popOr("0"); val a = popOr("0"); stack.addLast("($a + $b)") }
                0x0B -> { val b = popOr("0"); val a = popOr("0"); stack.addLast("($a - $b)") }
                0x0C -> { val b = popOr("0"); val a = popOr("0"); stack.addLast("($a * $b)") }
                0x17 -> { val expr = popOr(""); if (expr.isNotBlank()) stmts.add("$expr;") }
                0x1C -> stack.addLast(popOr("var").trim('"'))
                0x1D -> { val v = popOr("undefined"); val name = popOr("v").trim('"'); stmts.add("$name = $v;") }
                0x26 -> stmts.add("trace(${popOr("\"\"")});")
                0x3D -> {
                    val fn = popOr("fn").trim('"')
                    val nArgs = popOr("0").toIntOrNull()?.coerceIn(0, 16) ?: 0
                    val args = (0 until nArgs).map { popOr("arg") }
                    stack.addLast("$fn(${args.joinToString(", ")})")
                }
                0x3E -> stmts.add("return ${popOr("")};")
                0x88 -> { // ConstantPool
                    if (pos + 2 <= nextPos) {
                        val cnt = (bytes[pos].toInt() and 0xFF) or ((bytes[pos + 1].toInt() and 0xFF) shl 8)
                        var cpPos = pos + 2
                        val pool = ArrayList<String>(cnt.coerceAtMost(512))
                        repeat(cnt.coerceAtMost(512)) {
                            if (cpPos < nextPos) {
                                val endZ = (cpPos until nextPos).firstOrNull { bytes[it] == 0.toByte() } ?: nextPos
                                pool.add(String(bytes, cpPos, endZ - cpPos, Charsets.UTF_8))
                                cpPos = (endZ + 1).coerceAtMost(nextPos)
                            }
                        }
                        cpool = pool
                    }
                }
                0x96 -> { // Push
                    var pp = pos
                    while (pp < nextPos) {
                        val pType = bytes[pp++].toInt() and 0xFF
                        when (pType) {
                            0 -> {
                                val endZ = (pp until nextPos).firstOrNull { bytes[it] == 0.toByte() } ?: nextPos
                                stack.addLast("\"${String(bytes, pp, endZ - pp, Charsets.UTF_8)}\"")
                                pp = (endZ + 1).coerceAtMost(nextPos)
                            }
                            4 -> {
                                if (pp < nextPos) { stack.addLast("reg_${bytes[pp++].toInt() and 0xFF}") }
                            }
                            5 -> {
                                if (pp < nextPos) { stack.addLast(if (bytes[pp++].toInt() != 0) "true" else "false") }
                            }
                            7 -> {
                                if (pp + 4 <= nextPos) {
                                    val v = ByteBuffer.wrap(bytes, pp, 4).order(ByteOrder.LITTLE_ENDIAN).int
                                    stack.addLast(v.toString()); pp += 4
                                } else pp = nextPos
                            }
                            8 -> {
                                if (pp < nextPos) {
                                    val idx = bytes[pp++].toInt() and 0xFF
                                    val s = cpool.getOrElse(idx) { "cp_$idx" }
                                    stack.addLast("\"$s\"")
                                }
                            }
                            else -> pp = nextPos
                        }
                    }
                }
                0x9B -> { // DefineFunction
                    val endZ = (pos until nextPos).firstOrNull { bytes[it] == 0.toByte() } ?: nextPos
                    val fnName = String(bytes, pos, endZ - pos, Charsets.UTF_8).ifBlank { "anonymous" }
                    stmts.add("function $fnName() { /* ActionScript 1/2 body */ }")
                }
            }
            pos = nextPos
        }

        return buildString {
            appendLine("// Decompiled ActionScript 1/2 (SWF DoAction)")
            if (stmts.isEmpty()) appendLine("// (empty action block)")
            else stmts.forEach { appendLine(it) }
        }
    }

    private fun binOp(stack: ArrayDeque<String>, op: String) {
        val r = if (stack.isNotEmpty()) stack.removeLast() else "0"
        val l = if (stack.isNotEmpty()) stack.removeLast() else "0"
        stack.addLast("($l $op $r)")
    }

    private fun formatTypeName(raw: String): String {
        val clean = raw.substringAfterLast(':')
        return if (clean.isBlank()) "*" else clean
    }

    private fun decompressZlib(raw: ByteArray, offset: Int, maxOut: Int): ByteArray {
        val inflater = Inflater()
        inflater.setInput(raw, offset, raw.size - offset)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        try {
            while (!inflater.finished() && out.size() < maxOut) {
                val n = inflater.inflate(buf)
                if (n <= 0) {
                    if (inflater.needsInput()) break
                } else {
                    out.write(buf, 0, n)
                }
            }
        } finally {
            inflater.end()
        }
        return out.toByteArray()
    }

    private fun readSignedBits(bytes: ByteArray, startBit: Int, bitsPerVal: Int, count: Int): IntArray {
        val res = IntArray(count)
        if (bitsPerVal <= 0) return res
        var bitPos = startBit
        for (i in 0 until count) {
            var v = 0
            for (b in 0 until bitsPerVal) {
                val byteIdx = bitPos ushr 3
                val bitInByte = 7 - (bitPos and 7)
                val bit = if (byteIdx < bytes.size) (bytes[byteIdx].toInt() ushr bitInByte) and 1 else 0
                v = (v shl 1) or bit
                bitPos++
            }
            val signBit = 1 shl (bitsPerVal - 1)
            if ((v and signBit) != 0) {
                v = v or (-1 shl bitsPerVal)
            }
            res[i] = v
        }
        return res
    }

    private fun tagNameFor(tagType: Int): String = when (tagType) {
        0 -> "End"
        1 -> "ShowFrame"
        9 -> "SetBackgroundColor"
        12 -> "DoAction"
        14 -> "DefineSound"
        20 -> "DefineBitsLossless"
        21 -> "DefineBitsJPEG2"
        35 -> "DefineBitsJPEG3"
        36 -> "DefineBitsLossless2"
        56 -> "ExportAssets"
        59 -> "DoInitAction"
        69 -> "FileAttributes"
        72 -> "DoABC"
        76 -> "SymbolClass"
        77 -> "Metadata"
        82 -> "DoABC2"
        87 -> "DefineBinaryData"
        90 -> "DefineBitsJPEG4"
        else -> "Tag_$tagType"
    }

    private data class AbcMethodSig(val name: String, val returnType: String, val paramTypes: List<String>)
    private data class AbcInstanceInfo(
        val packageName: String,
        val className: String,
        val superName: String,
        val interfaces: List<String>,
        val isInterface: Boolean,
        val iinitMethodIdx: Int,
        val methods: List<Pair<String, Int>>,
        val fields: List<Pair<String, String>>
    )

    private class AbcReader(private val bytes: ByteArray, private var pos: Int) {
        fun hasMore(): Boolean = pos < bytes.size
        fun u8(): Int = if (pos < bytes.size) bytes[pos++].toInt() and 0xFF else 0
        fun u16(): Int {
            val b0 = u8(); val b1 = u8()
            return b0 or (b1 shl 8)
        }
        fun s24(): Int {
            val b0 = u8(); val b1 = u8(); val b2 = u8()
            var v = b0 or (b1 shl 8) or (b2 shl 16)
            if ((v and 0x800000) != 0) v = v or -0x1000000
            return v
        }
        fun u30(): Int = u32() and 0x3FFFFFFF
        fun u32(): Int {
            var result = 0
            var shift = 0
            for (i in 0 until 5) {
                val b = u8()
                result = result or ((b and 0x7F) shl shift)
                if ((b and 0x80) == 0) break
                shift += 7
            }
            return result
        }
        fun s32(): Int = u32()
        fun skip(n: Int) { pos = (pos + n).coerceAtMost(bytes.size) }
        fun bytes(n: Int): ByteArray {
            val len = n.coerceIn(0, (bytes.size - pos).coerceAtLeast(0))
            val out = bytes.copyOfRange(pos, pos + len)
            pos += len
            return out
        }
        fun utf8(): String {
            val len = u30()
            val b = bytes(len)
            return String(b, Charsets.UTF_8)
        }
    }
}
