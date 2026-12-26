package com.example.core.engine

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.min

/**
 * Pure-JVM Godot (.pck / .res / .tscn / .tres) and Unity (.assets / UnityFS) inspector (#11 & #12).
 */
object GodotAndUnityParser {

    // ───────── Godot PCK ─────────

    data class GodotPckEntry(
        val path: String,
        val offset: Long,
        val sizeBytes: Long,
        val md5Hex: String,
        val flags: Int
    )

    data class GodotPckCatalog(
        val packVersion: Int,
        val engineVersion: String,
        val fileBaseOffset: Long,
        val totalFiles: Int,
        val entries: List<GodotPckEntry>,
        val error: String? = null
    )

    fun parseGodotPck(file: File, maxEntries: Int = 500): GodotPckCatalog {
        if (!file.exists() || file.length() < 32L) {
            return GodotPckCatalog(0, "Unknown", 0L, 0, emptyList(), "File too small for Godot PCK")
        }
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                if (String(magic, StandardCharsets.US_ASCII) != "GDPC") {
                    return GodotPckCatalog(0, "Unknown", 0L, 0, emptyList(), "Missing GDPC magic header")
                }
                val hdr = ByteArray(28)
                raf.readFully(hdr)
                val hb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
                val packVersion = hb.int
                val major = hb.int
                val minor = hb.int
                val patch = hb.int
                val engineVer = "$major.$minor.$patch"

                var fileBase = 0L
                if (packVersion >= 2) {
                    val flags = hb.int
                    fileBase = hb.long
                    // Reserved 16 ints (64 bytes)
                    raf.skipBytes(16 * 4)
                    if ((flags and 2) != 0) {
                        return GodotPckCatalog(
                            packVersion = packVersion,
                            engineVersion = engineVer,
                            fileBaseOffset = fileBase,
                            totalFiles = 0,
                            entries = emptyList(),
                            error = "PCK directory is encrypted"
                        )
                    }
                } else {
                    // PCK v1 has 16 reserved ints right after patch version
                    raf.seek(20L + 16L * 4L)
                }

                val countBuf = ByteArray(4)
                raf.readFully(countBuf)
                val fileCount = ByteBuffer.wrap(countBuf).order(ByteOrder.LITTLE_ENDIAN).int.coerceAtLeast(0)
                val readCount = min(fileCount, maxEntries)
                val entries = ArrayList<GodotPckEntry>(readCount)

                for (i in 0 until readCount) {
                    if (raf.filePointer + 4 > raf.length()) break
                    val lenBuf = ByteArray(4)
                    raf.readFully(lenBuf)
                    val pathLen = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
                    if (pathLen <= 0 || pathLen > 4096 || raf.filePointer + pathLen + 32 > raf.length()) break
                    val pathBytes = ByteArray(pathLen)
                    raf.readFully(pathBytes)
                    val cleanPath = String(pathBytes, StandardCharsets.UTF_8).trimEnd('\u0000')

                    val metaBuf = ByteArray(if (packVersion >= 2) 36 else 32)
                    raf.readFully(metaBuf)
                    val mb = ByteBuffer.wrap(metaBuf).order(ByteOrder.LITTLE_ENDIAN)
                    val entryOffset = mb.long + fileBase
                    val entrySize = mb.long
                    val md5 = ByteArray(16)
                    mb.get(md5)
                    val entryFlags = if (packVersion >= 2) mb.int else 0
                    val md5Hex = md5.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }

                    entries.add(
                        GodotPckEntry(
                            path = cleanPath,
                            offset = entryOffset,
                            sizeBytes = entrySize.coerceAtLeast(0L),
                            md5Hex = md5Hex,
                            flags = entryFlags
                        )
                    )
                }

                GodotPckCatalog(
                    packVersion = packVersion,
                    engineVersion = engineVer,
                    fileBaseOffset = fileBase,
                    totalFiles = fileCount,
                    entries = entries
                )
            }
        }.getOrElse { e ->
            GodotPckCatalog(0, "Unknown", 0L, 0, emptyList(), e.message ?: "Failed to parse PCK")
        }
    }

    fun extractGodotPckEntry(pckFile: File, entry: GodotPckEntry, destFile: File): Boolean {
        if (!pckFile.exists() || entry.offset < 0 || entry.offset + entry.sizeBytes > pckFile.length()) {
            return false
        }
        return runCatching {
            destFile.parentFile?.mkdirs()
            RandomAccessFile(pckFile, "r").use { raf ->
                raf.seek(entry.offset)
                destFile.outputStream().use { out ->
                    var remaining = entry.sizeBytes
                    val buf = ByteArray(8192)
                    while (remaining > 0L) {
                        val toRead = min(buf.size.toLong(), remaining).toInt()
                        val got = raf.read(buf, 0, toRead)
                        if (got <= 0) break
                        out.write(buf, 0, got)
                        remaining -= got
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    // ───────── Godot .tscn / .tres / .res ─────────

    data class GodotSceneNode(
        val name: String,
        val type: String?,
        val parent: String?,
        val properties: List<Pair<String, String>>
    )

    data class GodotSceneSummary(
        val headerKind: String,
        val formatVersion: Int?,
        val uid: String?,
        val extResources: List<String>,
        val subResources: List<String>,
        val nodes: List<GodotSceneNode>
    )

    fun parseGodotTextResource(text: String): GodotSceneSummary {
        var headerKind = "Godot Resource"
        var formatVersion: Int? = null
        var uid: String? = null
        val extResources = mutableListOf<String>()
        val subResources = mutableListOf<String>()
        val nodes = mutableListOf<GodotSceneNode>()

        var curNodeName: String? = null
        var curNodeType: String? = null
        var curNodeParent: String? = null
        var curProps = mutableListOf<Pair<String, String>>()

        fun flushNode() {
            val n = curNodeName ?: return
            nodes.add(GodotSceneNode(n, curNodeType, curNodeParent, curProps.toList()))
            curNodeName = null
            curNodeType = null
            curNodeParent = null
            curProps = mutableListOf()
        }

        val attrRegex = Regex("""(\w+)\s*=\s*(?:"([^"]*)"|([^\s\]]+))""")
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                flushNode()
                val inner = line.substring(1, line.length - 1).trim()
                val tag = inner.substringBefore(' ')
                val attrs = attrRegex.findAll(inner).associate { m ->
                    m.groupValues[1] to (m.groupValues[2].ifEmpty { m.groupValues[3] })
                }
                when (tag) {
                    "gd_scene" -> {
                        headerKind = "Godot Scene (.tscn)"
                        formatVersion = attrs["format"]?.toIntOrNull()
                        uid = attrs["uid"]
                    }
                    "gd_resource" -> {
                        headerKind = "Godot Resource (.tres)"
                        formatVersion = attrs["format"]?.toIntOrNull()
                        uid = attrs["uid"]
                    }
                    "ext_resource" -> {
                        val path = attrs["path"] ?: ""
                        val type = attrs["type"] ?: "Resource"
                        extResources.add("$type: $path")
                    }
                    "sub_resource" -> {
                        val id = attrs["id"] ?: ""
                        val type = attrs["type"] ?: "SubResource"
                        subResources.add("$type ($id)")
                    }
                    "node" -> {
                        curNodeName = attrs["name"] ?: "Node"
                        curNodeType = attrs["type"]
                        curNodeParent = attrs["parent"]
                    }
                }
            } else if (curNodeName != null && line.contains("=")) {
                val k = line.substringBefore('=').trim()
                val v = line.substringAfter('=').trim()
                if (curProps.size < 16) curProps.add(k to v)
            }
        }
        flushNode()
        return GodotSceneSummary(
            headerKind = headerKind,
            formatVersion = formatVersion,
            uid = uid,
            extResources = extResources,
            subResources = subResources,
            nodes = nodes
        )
    }

    fun formatGodotResourcePreview(text: String): String {
        val summary = parseGodotTextResource(text)
        val sb = StringBuilder()
        sb.appendLine("── ${summary.headerKind} ──")
        summary.formatVersion?.let { sb.appendLine("Format version: $it") }
        summary.uid?.let { sb.appendLine("UID: $it") }
        if (summary.extResources.isNotEmpty()) {
            sb.appendLine("\nExternal Resources (${summary.extResources.size}):")
            summary.extResources.take(40).forEach { sb.appendLine("  • $it") }
        }
        if (summary.subResources.isNotEmpty()) {
            sb.appendLine("\nSub-Resources (${summary.subResources.size}):")
            summary.subResources.take(40).forEach { sb.appendLine("  • $it") }
        }
        if (summary.nodes.isNotEmpty()) {
            sb.appendLine("\nScene Tree (${summary.nodes.size} nodes):")
            for (n in summary.nodes.take(120)) {
                val indent = if (n.parent == null) "" else if (n.parent == ".") "  " else "    "
                val typeStr = n.type?.let { " ($it)" } ?: ""
                sb.appendLine("$indent├─ ${n.name}$typeStr")
            }
        }
        return sb.toString().trimEnd()
    }

    fun parseGodotBinaryResHeader(bytes: ByteArray): String {
        if (bytes.size < 16) return "Godot binary resource (truncated header)"
        val magic = String(bytes, 0, 4, StandardCharsets.US_ASCII)
        if (magic != "RSRC" && magic != "RSCC") {
            return "Not a Godot binary resource (magic=$magic)"
        }
        val buf = ByteBuffer.wrap(bytes, 4, min(bytes.size - 4, 32)).order(ByteOrder.LITTLE_ENDIAN)
        return if (magic == "RSRC") {
            val bigEndian = buf.int != 0
            val useReal64 = buf.int != 0
            val major = buf.int
            val minor = buf.int
            val format = buf.int
            buildString {
                appendLine("Godot Binary Resource (RSRC)")
                appendLine("Engine version: $major.$minor  •  Format v$format")
                appendLine("Endianness: ${if (bigEndian) "Big-Endian" else "Little-Endian"}  •  Float64: $useReal64")
            }.trimEnd()
        } else {
            val mode = buf.int
            val blockSize = buf.int
            val readTotal = buf.int
            buildString {
                appendLine("Godot Compressed Binary Resource (RSCC)")
                appendLine("Compression mode: $mode  •  Block size: $blockSize B  •  Uncompressed: $readTotal B")
            }.trimEnd()
        }
    }

    // ───────── Unity .assets & UnityFS ─────────

    data class UnityAssetSummary(
        val formatLabel: String,
        val unityVersion: String?,
        val formatVersion: Int?,
        val metadataSize: Long,
        val fileSize: Long,
        val isBigEndian: Boolean,
        val previewStrings: List<String>
    )

    fun parseUnityHeader(bytes: ByteArray, totalSize: Long = bytes.size.toLong()): UnityAssetSummary {
        val ascii = String(bytes, 0, min(bytes.size, 96), StandardCharsets.US_ASCII)
        if (ascii.startsWith("UnityFS") || ascii.startsWith("UnityWeb") || ascii.startsWith("UnityRaw")) {
            val parts = ascii.split('\u0000').filter { it.isNotBlank() }
            val sig = parts.getOrNull(0) ?: "UnityFS"
            val playerVer = parts.getOrNull(1)?.takeIf { it.contains('.') }
            val unityVer = parts.getOrNull(2)?.takeIf { it.any { c -> c.isDigit() } } ?: playerVer
            val fmtVer = if (bytes.size >= 12) {
                // After null-terminated signature string
                val afterSig = bytes.indexOf(0.toByte())
                if (afterSig > 0 && afterSig + 5 <= bytes.size) {
                    ByteBuffer.wrap(bytes, afterSig + 1, 4).order(ByteOrder.BIG_ENDIAN).int
                } else null
            } else null
            val strings = extractPrintableAssetStrings(bytes, 24)
            return UnityAssetSummary(
                formatLabel = "Unity AssetBundle ($sig)",
                unityVersion = unityVer,
                formatVersion = fmtVer,
                metadataSize = 0L,
                fileSize = totalSize,
                isBigEndian = true,
                previewStrings = strings
            )
        }

        // Serialized Unity .assets header (big-endian v1..v22+)
        if (bytes.size >= 20) {
            val be = ByteBuffer.wrap(bytes, 0, 20).order(ByteOrder.BIG_ENDIAN)
            val metadataSize = be.int.toLong() and 0xFFFFFFFFL
            val fileSize = be.int.toLong() and 0xFFFFFFFFL
            val formatVersion = be.int
            val dataOffset = be.int.toLong() and 0xFFFFFFFFL
            val endian = bytes[16].toInt() != 0
            val strings = extractPrintableAssetStrings(bytes, 28)
            val verHint = strings.firstOrNull { Regex("""20\d\d\.\d+\.\d+""").containsMatchIn(it) || Regex("""6000\.\d+\.\d+""").containsMatchIn(it) }
            val valid = formatVersion in 5..30 && dataOffset <= totalSize.coerceAtLeast(fileSize)
            return UnityAssetSummary(
                formatLabel = if (valid) "Unity Serialized .assets (v$formatVersion)" else "Unity Binary / Resource Stream",
                unityVersion = verHint,
                formatVersion = formatVersion.takeIf { valid },
                metadataSize = if (valid) metadataSize else 0L,
                fileSize = if (valid && fileSize > 0L) fileSize else totalSize,
                isBigEndian = endian,
                previewStrings = strings
            )
        }

        return UnityAssetSummary(
            formatLabel = "Unity Data Blob",
            unityVersion = null,
            formatVersion = null,
            metadataSize = 0L,
            fileSize = totalSize,
            isBigEndian = false,
            previewStrings = emptyList()
        )
    }

    fun formatUnitySummary(summary: UnityAssetSummary): String = buildString {
        appendLine("── ${summary.formatLabel} ──")
        summary.unityVersion?.let { appendLine("Unity version: $it") }
        summary.formatVersion?.let { appendLine("Format version: $it") }
        if (summary.metadataSize > 0L) appendLine("Metadata size: ${summary.metadataSize} bytes")
        appendLine("File size: ${summary.fileSize} bytes  •  Endian: ${if (summary.isBigEndian) "Big" else "Little"}")
        if (summary.previewStrings.isNotEmpty()) {
            appendLine("\nEmbedded Identifiers / Asset Names:")
            summary.previewStrings.forEach { appendLine("  • $it") }
        }
    }.trimEnd()

    private fun extractPrintableAssetStrings(bytes: ByteArray, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val cur = StringBuilder()
        val scanLimit = min(bytes.size, 65_536)
        for (i in 0 until scanLimit) {
            val b = bytes[i].toInt() and 0xFF
            if (b in 32..126) {
                cur.append(b.toChar())
            } else {
                if (cur.length >= 4) {
                    val s = cur.toString().trim()
                    if (s.any { it.isLetterOrDigit() } && !s.all { it == ' ' }) {
                        out.add(s.take(80))
                        if (out.size >= limit) return out.toList()
                    }
                }
                cur.setLength(0)
            }
        }
        if (cur.length >= 4 && out.size < limit) {
            val s = cur.toString().trim()
            if (s.any { it.isLetterOrDigit() } && !s.all { it == ' ' }) {
                out.add(s.take(80))
            }
        }
        return out.toList()
    }
}
