package com.example.core.engine

import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Lightweight Android Binary XML (AXML) decoder for AndroidManifest.xml and res/xml XML files.
 * Operates directly on a bounded ByteArray slice with zero heavyweight DOM allocation.
 */
object AxmlDecoder {
    private const val RES_XML_TYPE = 0x0003
    private const val RES_STRING_POOL_TYPE = 0x0001
    private const val RES_XML_RESOURCE_MAP_TYPE = 0x0180
    private const val RES_XML_START_NAMESPACE_TYPE = 0x0100
    private const val RES_XML_END_NAMESPACE_TYPE = 0x0101
    private const val RES_XML_START_ELEMENT_TYPE = 0x0102
    private const val RES_XML_END_ELEMENT_TYPE = 0x0103
    private const val RES_XML_CDATA_TYPE = 0x0104

    private const val TYPE_STRING = 0x03
    private const val TYPE_REFERENCE = 0x01
    private const val TYPE_ATTRIBUTE = 0x02
    private const val TYPE_FLOAT = 0x04
    private const val TYPE_INT_DEC = 0x10
    private const val TYPE_INT_HEX = 0x11
    private const val TYPE_INT_BOOLEAN = 0x12

    fun isBinaryXml(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val type = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
        return type == RES_XML_TYPE
    }

    fun decode(bytes: ByteArray, maxOutputChars: Int = 180_000): String {
        if (bytes.size < 8) return "<!-- Empty or malformed AXML -->"
        if (!isBinaryXml(bytes)) {
            if (isPlainTextXml(bytes)) {
                return String(bytes, Charsets.UTF_8)
            }
            decodeProtoXml(bytes, maxOutputChars)?.let { return it }
            return String(bytes, Charsets.UTF_8)
        }
        if (NativeBridge.isAvailable) {
            val rawHeader = NativeBridge.inspectAxmlHeaderJson(bytes)
            if (rawHeader != null) {
                val isNativeAxml = runCatching {
                    Json.parseToJsonElement(rawHeader).jsonObject["is_axml"]?.jsonPrimitive?.booleanOrNull
                }.getOrNull()
                if (isNativeAxml == false) {
                    decodeProtoXml(bytes, maxOutputChars)?.let { return it }
                    return String(bytes, Charsets.UTF_8)
                }
            }
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val fileType = buf.short.toInt() and 0xFFFF
        val fileHeaderSize = buf.short.toInt() and 0xFFFF
        val fileSize = buf.int.coerceAtMost(bytes.size)
        if (fileType != RES_XML_TYPE) return String(bytes, Charsets.UTF_8)

        var pos = fileHeaderSize
        var strings: List<String> = emptyList()
        val namespaces = LinkedHashMap<String, String>() // uri -> prefix
        val pendingNamespaces = LinkedHashMap<String, String>()
        val sb = StringBuilder(minOf(bytes.size * 2, 32_768))
        sb.appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        var indent = 0
        var truncated = false

        while (pos + 8 <= fileSize) {
            if (sb.length >= maxOutputChars) {
                truncated = true
                break
            }
            buf.position(pos)
            val chunkType = buf.short.toInt() and 0xFFFF
            val chunkHeaderSize = buf.short.toInt() and 0xFFFF
            val chunkSize = buf.int
            if (chunkSize < 8 || pos + chunkSize > bytes.size) break

            when (chunkType) {
                RES_STRING_POOL_TYPE -> {
                    strings = parseStringPool(bytes, pos, chunkHeaderSize, chunkSize)
                }

                RES_XML_RESOURCE_MAP_TYPE -> {
                    // Resource ID map present; skipped for lean decode
                }

                RES_XML_START_NAMESPACE_TYPE -> {
                    if (pos + 24 <= bytes.size) {
                        buf.position(pos + 16)
                        val prefixIdx = buf.int
                        val uriIdx = buf.int
                        val prefix = strings.getOrNull(prefixIdx).orEmpty()
                        val uri = strings.getOrNull(uriIdx).orEmpty()
                        if (prefix.isNotEmpty() && uri.isNotEmpty()) {
                            namespaces[uri] = prefix
                            pendingNamespaces[prefix] = uri
                        }
                    }
                }

                RES_XML_END_NAMESPACE_TYPE -> {
                    if (pos + 24 <= bytes.size) {
                        buf.position(pos + 20)
                        val uriIdx = buf.int
                        strings.getOrNull(uriIdx)?.let { namespaces.remove(it) }
                    }
                }

                RES_XML_START_ELEMENT_TYPE -> {
                    if (pos + 36 <= bytes.size) {
                        buf.position(pos + 16)
                        val nsIdx = buf.int
                        val nameIdx = buf.int
                        val attrStart = buf.short.toInt() and 0xFFFF
                        val attrSize = (buf.short.toInt() and 0xFFFF).coerceAtLeast(20)
                        val attrCount = buf.short.toInt() and 0xFFFF

                        val elemName = qualifyName(strings, namespaces, nsIdx, nameIdx)
                        sb.appendIndent(indent).append('<').append(elemName)

                        if (pendingNamespaces.isNotEmpty()) {
                            pendingNamespaces.forEach { (p, u) ->
                                sb.append(" xmlns:").append(p).append("=\"").append(escapeXml(u)).append('"')
                            }
                            pendingNamespaces.clear()
                        }

                        var attrPos = pos + 16 + attrStart
                        for (i in 0 until attrCount) {
                            if (attrPos + 20 > pos + chunkSize || attrPos + 20 > bytes.size) break
                            buf.position(attrPos)
                            val aNs = buf.int
                            val aName = buf.int
                            val aRawVal = buf.int
                            buf.short // typedValue.size
                            buf.get() // typedValue.res0
                            val aType = buf.get().toInt() and 0xFF
                            val aData = buf.int

                            val qName = qualifyName(strings, namespaces, aNs, aName)
                            val valText = formatAttributeValue(strings, aRawVal, aType, aData)
                            sb.append(' ')
                            sb.append(qName)
                            sb.append("=\"")
                            sb.append(escapeXml(valText))
                            sb.append('"')
                            attrPos += attrSize
                        }
                        sb.appendLine(">")
                        indent++
                    }
                }

                RES_XML_END_ELEMENT_TYPE -> {
                    if (pos + 24 <= bytes.size) {
                        buf.position(pos + 16)
                        val nsIdx = buf.int
                        val nameIdx = buf.int
                        indent = (indent - 1).coerceAtLeast(0)
                        val elemName = qualifyName(strings, namespaces, nsIdx, nameIdx)
                        sb.appendIndent(indent).append("</").append(elemName).appendLine(">")
                    }
                }

                RES_XML_CDATA_TYPE -> {
                    if (pos + 20 <= bytes.size) {
                        buf.position(pos + 16)
                        val dataIdx = buf.int
                        strings.getOrNull(dataIdx)?.takeIf { it.isNotBlank() }?.let { txt ->
                            sb.appendIndent(indent).appendLine(escapeXml(txt))
                        }
                    }
                }
            }

            pos += chunkSize
        }

        if (truncated) {
            sb.appendLine("<!-- Output truncated to protect device memory budget -->")
        }
        return sb.toString()
    }

    /**
     * Extracts package name, versionName, versionCode, and SDK hints from decoded manifest text.
     */
    fun extractManifestSummary(xml: String): ManifestInfo {
        val pkg = Regex("""package="([^"]+)"""").find(xml)?.groupValues?.get(1)
        val verName = Regex("""versionName="([^"]+)"""").find(xml)?.groupValues?.get(1)
        val verCode = Regex("""versionCode="([^"]+)"""").find(xml)?.groupValues?.get(1)
        val minSdk = Regex("""minSdkVersion="([^"]+)"""").find(xml)?.groupValues?.get(1)
        val targetSdk = Regex("""targetSdkVersion="([^"]+)"""").find(xml)?.groupValues?.get(1)
        val perms = Regex("""<uses-permission[^>]*android:name="([^"]+)"""")
            .findAll(xml).map { it.groupValues[1] }.distinct().take(40).toList()
        val activities = Regex("""<activity[^>]*android:name="([^"]+)"""")
            .findAll(xml).map { it.groupValues[1] }.distinct().take(30).toList()
        return ManifestInfo(pkg, verName, verCode, minSdk, targetSdk, perms, activities)
    }

    private fun parseStringPool(bytes: ByteArray, start: Int, headerSize: Int, chunkSize: Int): List<String> {
        if (start + 28 > bytes.size) return emptyList()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(start + 8)
        val stringCount = buf.int.coerceIn(0, 50_000)
        buf.int // styleCount
        val flags = buf.int
        val stringsStart = buf.int
        val isUtf8 = (flags and (1 shl 8)) != 0
        val offsetsStart = start + headerSize
        val poolDataStart = start + stringsStart
        val result = ArrayList<String>(minOf(stringCount, 2048))

        for (i in 0 until stringCount) {
            val offPos = offsetsStart + i * 4
            if (offPos + 4 > start + chunkSize || offPos + 4 > bytes.size) break
            buf.position(offPos)
            val relOff = buf.int
            val sPos = poolDataStart + relOff
            if (sPos < 0 || sPos >= bytes.size) {
                result.add("")
                continue
            }
            val decoded = if (isUtf8) readUtf8String(bytes, sPos) else readUtf16String(bytes, sPos)
            result.add(decoded)
        }
        return result
    }

    private fun readUtf8String(bytes: ByteArray, offset: Int): String {
        var pos = offset
        // Skip UTF-16 length varint
        if (pos >= bytes.size) return ""
        val u16 = bytes[pos].toInt() and 0xFF
        pos += if ((u16 and 0x80) != 0) 2 else 1
        if (pos >= bytes.size) return ""
        var byteLen = bytes[pos].toInt() and 0xFF
        pos++
        if ((byteLen and 0x80) != 0 && pos < bytes.size) {
            byteLen = ((byteLen and 0x7F) shl 8) or (bytes[pos].toInt() and 0xFF)
            pos++
        }
        val safeLen = byteLen.coerceIn(0, (bytes.size - pos).coerceAtLeast(0))
        return String(bytes, pos, safeLen, Charsets.UTF_8)
    }

    private fun readUtf16String(bytes: ByteArray, offset: Int): String {
        if (offset + 2 > bytes.size) return ""
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.position(offset)
        var charLen = buf.short.toInt() and 0xFFFF
        if ((charLen and 0x8000) != 0 && buf.position() + 2 <= bytes.size) {
            val low = buf.short.toInt() and 0xFFFF
            charLen = ((charLen and 0x7FFF) shl 16) or low
        }
        val byteLen = (charLen * 2).coerceIn(0, (bytes.size - buf.position()).coerceAtLeast(0))
        return String(bytes, buf.position(), byteLen, Charsets.UTF_16LE)
    }

    private fun qualifyName(
        strings: List<String>,
        namespaces: Map<String, String>,
        nsIdx: Int,
        nameIdx: Int
    ): String {
        val name = strings.getOrNull(nameIdx).orEmpty().ifEmpty { "node" }
        val nsUri = if (nsIdx >= 0) strings.getOrNull(nsIdx) else null
        val prefix = nsUri?.let { namespaces[it] }
        return if (!prefix.isNullOrEmpty()) "$prefix:$name" else name
    }

    private fun formatAttributeValue(strings: List<String>, rawValIdx: Int, type: Int, data: Int): String {
        if (rawValIdx >= 0) {
            strings.getOrNull(rawValIdx)?.let { return it }
        }
        return when (type) {
            TYPE_STRING -> strings.getOrNull(data).orEmpty()
            TYPE_REFERENCE -> "@0x%08x".format(data)
            TYPE_ATTRIBUTE -> "?0x%08x".format(data)
            TYPE_INT_DEC -> data.toString()
            TYPE_INT_HEX -> "0x%x".format(data)
            TYPE_INT_BOOLEAN -> if (data != 0) "true" else "false"
            TYPE_FLOAT -> java.lang.Float.intBitsToFloat(data).toString()
            else -> "0x%x".format(data)
        }
    }

    private fun escapeXml(input: String): String {
        return input
            .replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun isPlainTextXml(bytes: ByteArray): Boolean {
        val sample = bytes.take(64)
        var i = 0
        while (i < sample.size && sample[i].toInt() in listOf(0x20, 0x09, 0x0A, 0x0D)) i++
        if (i + 1 < sample.size && sample[i] == '<'.code.toByte()) return true
        // UTF-8 BOM + '<'
        if (i + 3 < sample.size && sample[i] == 0xEF.toByte() && sample[i + 1] == 0xBB.toByte() &&
            sample[i + 2] == 0xBF.toByte() && sample[i + 3] == '<'.code.toByte()
        ) return true
        return false
    }

    /**
     * Decodes Android App Bundle (.aab) aapt2 Protobuf XML (`aapt.pb.XmlNode`) into readable XML.
     * Returns null if [bytes] does not match a valid Protobuf XmlNode root.
     */
    internal fun decodeProtoXml(bytes: ByteArray, maxOutputChars: Int = 180_000): String? {
        if (bytes.size < 4 || (bytes[0].toInt() and 0xFF) != 0x0A) return null
        return runCatching {
            val sb = StringBuilder(minOf(bytes.size * 2, 32_768))
            sb.appendLine("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
            val nsMap = LinkedHashMap<String, String>()
            val parsedRoot = parseProtoXmlNode(bytes, 0, bytes.size, depth = 0, nsMap = nsMap, sb = sb, maxOutputChars = maxOutputChars)
            if (parsedRoot && sb.length > 44) sb.toString() else null
        }.getOrNull()
    }

    private data class ProtoAttr(val nsUri: String, val name: String, val value: String)
    private data class ProtoNs(val prefix: String, val uri: String)

    private fun parseProtoXmlNode(
        data: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
        nsMap: MutableMap<String, String>,
        sb: StringBuilder,
        maxOutputChars: Int
    ): Boolean {
        if (depth > 48 || sb.length >= maxOutputChars) return false
        var pos = start
        var didRender = false
        while (pos < end) {
            val tagRes = readVarint(data, pos, end) ?: break
            val tag = tagRes.first
            pos = tagRes.second
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            when (wireType) {
                2 -> {
                    val lenRes = readVarint(data, pos, end) ?: break
                    val len = lenRes.first.toInt().coerceAtLeast(0)
                    pos = lenRes.second
                    if (pos + len > end) break
                    when (fieldNum) {
                        1 -> if (parseProtoXmlElement(data, pos, pos + len, depth, nsMap, sb, maxOutputChars)) didRender = true
                        2 -> {
                            val txt = String(data, pos, len, Charsets.UTF_8).trim()
                            if (txt.isNotEmpty()) {
                                sb.appendIndent(depth).appendLine(escapeXml(txt))
                                didRender = true
                            }
                        }
                    }
                    pos += len
                }
                0 -> pos = readVarint(data, pos, end)?.second ?: break
                1 -> pos += 8
                5 -> pos += 4
                else -> break
            }
        }
        return didRender
    }

    private fun parseProtoXmlElement(
        data: ByteArray,
        start: Int,
        end: Int,
        depth: Int,
        nsMap: MutableMap<String, String>,
        sb: StringBuilder,
        maxOutputChars: Int
    ): Boolean {
        if (depth > 48 || sb.length >= maxOutputChars) return false
        val decls = ArrayList<ProtoNs>()
        var nsUri = ""
        var elemName = ""
        val attrs = ArrayList<ProtoAttr>()
        val childRanges = ArrayList<IntRange>()

        var pos = start
        while (pos < end) {
            val tagRes = readVarint(data, pos, end) ?: break
            val tag = tagRes.first
            pos = tagRes.second
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x7).toInt()
            when (wireType) {
                2 -> {
                    val lenRes = readVarint(data, pos, end) ?: break
                    val len = lenRes.first.toInt().coerceAtLeast(0)
                    pos = lenRes.second
                    if (pos + len > end) break
                    when (fieldNum) {
                        1 -> parseProtoNamespace(data, pos, pos + len)?.let { decls.add(it) }
                        2 -> nsUri = String(data, pos, len, Charsets.UTF_8)
                        3 -> elemName = String(data, pos, len, Charsets.UTF_8)
                        4 -> parseProtoAttribute(data, pos, pos + len)?.let { attrs.add(it) }
                        5 -> childRanges.add(pos until (pos + len))
                    }
                    pos += len
                }
                0 -> pos = readVarint(data, pos, end)?.second ?: break
                1 -> pos += 8
                5 -> pos += 4
                else -> break
            }
        }

        if (elemName.isBlank()) return false
        val prevNs = LinkedHashMap<String, String?>()
        for (ns in decls) {
            prevNs[ns.uri] = nsMap[ns.uri]
            nsMap[ns.uri] = ns.prefix
        }

        val qElem = nsMap[nsUri]?.takeIf { it.isNotBlank() }?.let { "$it:$elemName" } ?: elemName
        sb.appendIndent(depth).append('<').append(qElem)
        for (ns in decls) {
            sb.append(" xmlns:").append(ns.prefix).append("=\"").append(escapeXml(ns.uri)).append('"')
        }
        for (a in attrs) {
            val aPrefix = nsMap[a.nsUri]?.takeIf { it.isNotBlank() }
                ?: if (a.nsUri.contains("android", ignoreCase = true)) "android" else null
            val qAttr = if (aPrefix != null) "$aPrefix:${a.name}" else a.name
            sb.append(' ').append(qAttr).append("=\"").append(escapeXml(a.value)).append('"')
        }

        if (childRanges.isEmpty()) {
            sb.appendLine(" />")
        } else {
            sb.appendLine(">")
            for (r in childRanges) {
                if (sb.length >= maxOutputChars) break
                parseProtoXmlNode(data, r.first, r.last + 1, depth + 1, nsMap, sb, maxOutputChars)
            }
            sb.appendIndent(depth).append("</").append(qElem).appendLine(">")
        }

        for ((u, old) in prevNs) {
            if (old == null) nsMap.remove(u) else nsMap[u] = old
        }
        return true
    }

    private fun parseProtoNamespace(data: ByteArray, start: Int, end: Int): ProtoNs? {
        var prefix = ""
        var uri = ""
        var pos = start
        while (pos < end) {
            val tagRes = readVarint(data, pos, end) ?: break
            val fieldNum = (tagRes.first ushr 3).toInt()
            val wireType = (tagRes.first and 0x7).toInt()
            pos = tagRes.second
            when (wireType) {
                2 -> {
                    val lenRes = readVarint(data, pos, end) ?: break
                    val len = lenRes.first.toInt().coerceAtLeast(0)
                    pos = lenRes.second
                    if (pos + len > end) break
                    if (fieldNum == 1) prefix = String(data, pos, len, Charsets.UTF_8)
                    else if (fieldNum == 2) uri = String(data, pos, len, Charsets.UTF_8)
                    pos += len
                }
                0 -> pos = readVarint(data, pos, end)?.second ?: break
                1 -> pos += 8
                5 -> pos += 4
                else -> break
            }
        }
        return if (prefix.isNotEmpty() && uri.isNotEmpty()) ProtoNs(prefix, uri) else null
    }

    private fun parseProtoAttribute(data: ByteArray, start: Int, end: Int): ProtoAttr? {
        var nsUri = ""
        var name = ""
        var value = ""
        var resId = 0
        var pos = start
        while (pos < end) {
            val tagRes = readVarint(data, pos, end) ?: break
            val fieldNum = (tagRes.first ushr 3).toInt()
            val wireType = (tagRes.first and 0x7).toInt()
            pos = tagRes.second
            when (wireType) {
                2 -> {
                    val lenRes = readVarint(data, pos, end) ?: break
                    val len = lenRes.first.toInt().coerceAtLeast(0)
                    pos = lenRes.second
                    if (pos + len > end) break
                    when (fieldNum) {
                        1 -> nsUri = String(data, pos, len, Charsets.UTF_8)
                        2 -> name = String(data, pos, len, Charsets.UTF_8)
                        3 -> value = String(data, pos, len, Charsets.UTF_8)
                        6 -> if (value.isEmpty()) value = parseProtoCompiledItemHint(data, pos, pos + len).orEmpty()
                    }
                    pos += len
                }
                0 -> {
                    val vRes = readVarint(data, pos, end) ?: break
                    if (fieldNum == 5) resId = vRes.first.toInt()
                    pos = vRes.second
                }
                1 -> pos += 8
                5 -> pos += 4
                else -> break
            }
        }
        if (name.isBlank()) return null
        val resolvedVal = value.ifEmpty { if (resId != 0) "@0x%08x".format(resId) else "" }
        return ProtoAttr(nsUri, name, resolvedVal)
    }

    private fun parseProtoCompiledItemHint(data: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos < end) {
            val tagRes = readVarint(data, pos, end) ?: break
            val fieldNum = (tagRes.first ushr 3).toInt()
            val wireType = (tagRes.first and 0x7).toInt()
            pos = tagRes.second
            when (wireType) {
                2 -> {
                    val lenRes = readVarint(data, pos, end) ?: break
                    val len = lenRes.first.toInt().coerceAtLeast(0)
                    pos = lenRes.second
                    if (pos + len > end) break
                    if (fieldNum == 1) { // ref
                        val inner = parseProtoRefId(data, pos, pos + len)
                        if (inner != null) return "@0x%08x".format(inner)
                    } else if (fieldNum == 2 || fieldNum == 3) { // str / raw_str
                        val s = String(data, pos, len, Charsets.UTF_8)
                        if (s.isNotEmpty() && !s.startsWith("\u0000")) return s
                    } else if (fieldNum == 4) { // prim
                        parseProtoPrimHint(data, pos, pos + len)?.let { return it }
                    }
                    pos += len
                }
                0 -> pos = readVarint(data, pos, end)?.second ?: break
                1 -> pos += 8
                5 -> pos += 4
                else -> break
            }
        }
        return null
    }

    private fun parseProtoRefId(data: ByteArray, start: Int, end: Int): Int? {
        var pos = start
        while (pos < end) {
            val tagRes = readVarint(data, pos, end) ?: break
            val fieldNum = (tagRes.first ushr 3).toInt()
            val wireType = (tagRes.first and 0x7).toInt()
            pos = tagRes.second
            when (wireType) {
                0 -> {
                    val v = readVarint(data, pos, end) ?: break
                    if (fieldNum == 1) return v.first.toInt()
                    pos = v.second
                }
                2 -> {
                    val l = readVarint(data, pos, end) ?: break
                    pos = l.second + l.first.toInt().coerceAtLeast(0)
                }
                1 -> pos += 8
                5 -> pos += 4
                else -> break
            }
        }
        return null
    }

    private fun parseProtoPrimHint(data: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos < end) {
            val tagRes = readVarint(data, pos, end) ?: break
            val fieldNum = (tagRes.first ushr 3).toInt()
            val wireType = (tagRes.first and 0x7).toInt()
            pos = tagRes.second
            when (wireType) {
                0 -> {
                    val v = readVarint(data, pos, end) ?: break
                    when (fieldNum) {
                        11 -> return if (v.first != 0L) "true" else "false"
                        4 -> return v.first.toInt().toString()
                        5 -> return "0x%x".format(v.first.toInt())
                    }
                    pos = v.second
                }
                2 -> {
                    val l = readVarint(data, pos, end) ?: break
                    pos = l.second + l.first.toInt().coerceAtLeast(0)
                }
                1 -> pos += 8
                5 -> pos += 4
                else -> break
            }
        }
        return null
    }

    private fun readVarint(data: ByteArray, start: Int, end: Int): Pair<Long, Int>? {
        var pos = start
        var result = 0L
        var shift = 0
        while (pos < end && shift <= 63) {
            val b = data[pos].toInt() and 0xFF
            pos++
            result = result or ((b.toLong() and 0x7FL) shl shift)
            if ((b and 0x80) == 0) return result to pos
            shift += 7
        }
        return null
    }

    private fun StringBuilder.appendIndent(depth: Int): StringBuilder {
        repeat(depth.coerceAtMost(16)) { append("  ") }
        return this
    }

    data class ManifestInfo(
        val packageName: String?,
        val versionName: String?,
        val versionCode: String?,
        val minSdk: String?,
        val targetSdk: String?,
        val permissions: List<String>,
        val activities: List<String>
    )
}
