package com.example.core.engine

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.min

/**
 * Pure-Kotlin Unity AssetBundle (`UnityFS` / `UnityWeb` / `UnityRaw`) and SerializedFile
 * (`.assets`, `globalgamemanagers`, `level*`, `sharedassets*.assets`) decoder.
 *
 * Supports:
 * - UnityFS v6/v7/v8+ header, 16-byte alignment, trailing or inline blocks info.
 * - Pure-Kotlin LZ4/LZ4HC block decompression for `blocksInfo` and first data block(s) (bounded).
 * - Internal CAB / `.resS` / scene directory listing with sizes and flags.
 * - SerializedFile v15–v22+ header decoding (Unity version, platform, endianness, script/asset names).
 */
object UnityAssetBundleParser {

    data class BundleNodeEntry(
        val path: String,
        val offset: Long,
        val sizeBytes: Long,
        val flags: Int
    )

    data class BundleBlockInfo(
        val uncompressedSize: Long,
        val compressedSize: Long,
        val flags: Int
    ) {
        val compressionName: String
            get() = when (flags and 0x3F) {
                0 -> "None"
                1 -> "LZMA"
                2 -> "LZ4"
                3 -> "LZ4HC"
                4 -> "LZHAM"
                else -> "Unknown(${flags and 0x3F})"
            }
    }

    data class SerializedFileInfo(
        val formatVersion: Int,
        val metadataSize: Long,
        val fileSize: Long,
        val dataOffset: Long,
        val isBigEndian: Boolean,
        val unityVersion: String?,
        val targetPlatform: Int?,
        val platformName: String,
        val typeCount: Int,
        val objectCount: Int
    )

    data class UnityBundleReport(
        val ok: Boolean,
        val formatLabel: String,
        val signature: String,
        val formatVersion: Int?,
        val playerVersion: String?,
        val engineVersion: String?,
        val totalFileSize: Long,
        val compressionMode: String,
        val directoryEntries: List<BundleNodeEntry>,
        val blocks: List<BundleBlockInfo>,
        val serializedHeader: SerializedFileInfo?,
        val scriptHints: List<String>,
        val assetNames: List<String>,
        val formattedReport: String
    )

    fun isUnityBundleMagic(bytes: ByteArray): Boolean =
        UnityScriptOrganizer.isUnityAssetBundleMagic(bytes)

    fun parseAndFormat(path: String, bytes: ByteArray, declaredSize: Long = bytes.size.toLong()): UnityBundleReport {
        if (bytes.size < 16) {
            return emptyReport(path, "Unity Asset (Truncated)", declaredSize, "Header too short (${bytes.size} bytes).")
        }
        val ascii = String(bytes, 0, min(bytes.size, 16), StandardCharsets.US_ASCII)
        return when {
            ascii.startsWith("UnityFS") -> parseUnityFs(path, bytes, declaredSize)
            ascii.startsWith("UnityWeb") || ascii.startsWith("UnityRaw") -> parseLegacyBundle(path, bytes, declaredSize)
            else -> parseSerializedAsset(path, bytes, declaredSize)
        }
    }

    private fun parseUnityFs(path: String, bytes: ByteArray, declaredSize: Long): UnityBundleReport {
        var pos = 0
        fun readCString(): String {
            val start = pos
            while (pos < bytes.size && bytes[pos] != 0.toByte() && pos - start < 128) pos++
            val s = String(bytes, start, pos - start, StandardCharsets.UTF_8)
            if (pos < bytes.size && bytes[pos] == 0.toByte()) pos++
            return s
        }

        val sig = readCString()
        if (pos + 4 > bytes.size) {
            return emptyReport(path, "UnityFS Bundle (Truncated)", declaredSize, "Missing format version.")
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val formatVersion = buf.getInt(pos); pos += 4
        val playerVer = readCString().ifBlank { null }
        val engineVer = readCString().ifBlank { null }

        if (pos + 20 > bytes.size) {
            return emptyReport(path, "UnityFS Bundle (Truncated)", declaredSize, "Truncated UnityFS size/flags header.")
        }
        val fileSize = buf.getLong(pos); pos += 8
        val compBlocksInfoSize = buf.getInt(pos).toLong() and 0xFFFFFFFFL; pos += 4
        val uncompBlocksInfoSize = buf.getInt(pos).toLong() and 0xFFFFFFFFL; pos += 4
        val flags = buf.getInt(pos); pos += 4

        val compType = flags and 0x3F
        val blocksInfoAtEnd = (flags and 0x80) != 0
        val compressionName = when (compType) {
            0 -> "None (Uncompressed)"
            1 -> "LZMA"
            2 -> "LZ4"
            3 -> "LZ4HC"
            4 -> "LZHAM"
            else -> "Unknown ($compType)"
        }

        // Format >= 7 (or >= 2019.4) aligns blocks info start to 16 bytes
        if (formatVersion >= 7) {
            pos = (pos + 15) and 15.inv()
        }

        val blocksInfoOffset = if (blocksInfoAtEnd && fileSize in compBlocksInfoSize..bytes.size.toLong()) {
            (fileSize - compBlocksInfoSize).toInt()
        } else {
            pos
        }

        val dataStartOffset = if (blocksInfoAtEnd) {
            pos
        } else {
            val endOfInfo = blocksInfoOffset + compBlocksInfoSize.toInt()
            if ((flags and 0x200) != 0) (endOfInfo + 15) and 15.inv() else endOfInfo
        }

        var blocks = emptyList<BundleBlockInfo>()
        var dirEntries = emptyList<BundleNodeEntry>()
        var blocksInfoNote: String? = null

        if (compBlocksInfoSize in 1..4_000_000 &&
            uncompBlocksInfoSize in 1..8_000_000 &&
            blocksInfoOffset in 0 until bytes.size &&
            blocksInfoOffset + compBlocksInfoSize.toInt() <= bytes.size
        ) {
            val infoRaw = when (compType) {
                0 -> bytes.copyOfRange(blocksInfoOffset, blocksInfoOffset + compBlocksInfoSize.toInt())
                2, 3 -> decompressLz4Block(
                    src = bytes,
                    srcOffset = blocksInfoOffset,
                    srcLength = compBlocksInfoSize.toInt(),
                    dstLength = uncompBlocksInfoSize.toInt()
                )
                else -> {
                    blocksInfoNote = "Directory blocks compressed with $compressionName (cannot decompress inline without external codec)."
                    null
                }
            }
            if (infoRaw != null && infoRaw.size >= 20) {
                val parsedDir = parseBlocksInfo(infoRaw)
                blocks = parsedDir.first
                dirEntries = parsedDir.second
            }
        } else if (blocksInfoAtEnd && fileSize > bytes.size.toLong()) {
            blocksInfoNote = "Blocks directory sits at end of file (${formatBytes(fileSize)}); only first ${formatBytes(bytes.size.toLong())} were buffered."
        }

        // Decompress up to 4 MB of first data block(s) to expose real SerializedFile object names & scripts
        val previewPayload = decompressFirstBlocks(
            bytes = bytes,
            dataStartOffset = dataStartOffset,
            blocks = blocks,
            maxOutBytes = 4 * 1024 * 1024
        ) ?: if (compType == 0 && dataStartOffset < bytes.size) {
            bytes.copyOfRange(dataStartOffset, min(bytes.size, dataStartOffset + 2 * 1024 * 1024))
        } else {
            null
        }

        val serializedInfo = previewPayload?.let { parseSerializedHeaderIfValid(it, it.size.toLong()) }
        val scanBytes = previewPayload ?: bytes
        val allStrings = extractReadableStrings(scanBytes, maxScanBytes = 2 * 1024 * 1024, limit = 300)
        val scriptHints = allStrings.filter { s ->
            s.endsWith(".cs", ignoreCase = true) ||
                s.contains("Assets/", ignoreCase = true) ||
                s.contains("Scripts/", ignoreCase = true) ||
                s.contains("Player", ignoreCase = true) ||
                s.contains("Controller", ignoreCase = true) ||
                s.contains("Locomotion", ignoreCase = true) ||
                s.contains("Movement", ignoreCase = true) ||
                s.contains("Manager", ignoreCase = true)
        }.distinct().take(80)
        val assetNames = allStrings.filter { it !in scriptHints && it.length in 4..96 }.distinct().take(120)

        val reportText = buildString {
            appendLine("// ==========================================================================")
            appendLine("// ByteLab Unity AssetBundle Decoder (UnityFS)")
            appendLine("// Path           : $path (${formatBytes(declaredSize)})")
            appendLine("// Signature      : $sig (Format v$formatVersion)")
            playerVer?.let { appendLine("// Player Version : $it") }
            engineVer?.let { appendLine("// Engine Version : $it") }
            appendLine("// Compression    : $compressionName (flags=0x${Integer.toHexString(flags).uppercase(Locale.US)})")
            appendLine("// Declared Size  : ${formatBytes(fileSize)} | Blocks Info: ${if (blocksInfoAtEnd) "Trailing" else "Inline"} ($compBlocksInfoSize B -> $uncompBlocksInfoSize B)")
            if (blocks.isNotEmpty()) {
                appendLine("// Data Blocks    : ${blocks.size} block(s)")
            }
            if (blocksInfoNote != null) {
                appendLine("// Note           : $blocksInfoNote")
            }
            appendLine("// ==========================================================================")
            appendLine()

            if (dirEntries.isNotEmpty()) {
                appendLine("// Internal Bundle Directory (${dirEntries.size} file(s)):")
                dirEntries.take(200).forEach { e ->
                    val role = when {
                        e.path.endsWith(".resS", true) -> " [Streamed Resource]"
                        e.path.endsWith(".resource", true) -> " [Audio/Video Resource]"
                        (e.flags and 4) != 0 -> " [SerializedFile]"
                        else -> ""
                    }
                    appendLine("//   ${e.path}$role — ${formatBytes(e.sizeBytes)} @ offset 0x${e.offset.toString(16).uppercase(Locale.US)}")
                }
                appendLine()
            }

            if (serializedInfo != null) {
                appendLine("// Primary SerializedFile Inside Bundle:")
                appendLine("//   Format v${serializedInfo.formatVersion} | Unity ${serializedInfo.unityVersion ?: engineVer ?: "Unknown"} | Platform: ${serializedInfo.platformName}")
                appendLine("//   Metadata Size: ${formatBytes(serializedInfo.metadataSize)} | Objects: ${serializedInfo.objectCount} | Types: ${serializedInfo.typeCount}")
                appendLine()
            }

            if (blocks.isNotEmpty()) {
                appendLine("// Storage Block Summary (first ${min(blocks.size, 24)} of ${blocks.size}):")
                blocks.take(24).forEachIndexed { idx, b ->
                    appendLine("//   [Block $idx] ${b.compressionName}: ${formatBytes(b.compressedSize)} -> ${formatBytes(b.uncompressedSize)}")
                }
                appendLine()
            }

            if (scriptHints.isNotEmpty()) {
                appendLine("// Embedded Script / Prefab / Path References (${scriptHints.size}):")
                scriptHints.forEach { appendLine("    // $it") }
                appendLine()
            }

            if (assetNames.isNotEmpty()) {
                appendLine("// Embedded Asset & Object Names (${assetNames.size}):")
                assetNames.forEach { appendLine("    // $it") }
            } else if (dirEntries.isEmpty() && scriptHints.isEmpty()) {
                appendLine("// (No uncompressed object strings found in preview slice. Try exporting the bundle for AssetStudio / UnityPy.)")
            }
        }

        return UnityBundleReport(
            ok = true,
            formatLabel = "UnityFS AssetBundle (v$formatVersion)",
            signature = sig,
            formatVersion = formatVersion,
            playerVersion = playerVer,
            engineVersion = engineVer,
            totalFileSize = if (fileSize > 0L) fileSize else declaredSize,
            compressionMode = compressionName,
            directoryEntries = dirEntries,
            blocks = blocks,
            serializedHeader = serializedInfo,
            scriptHints = scriptHints,
            assetNames = assetNames,
            formattedReport = reportText
        )
    }

    private fun parseLegacyBundle(path: String, bytes: ByteArray, declaredSize: Long): UnityBundleReport {
        val sig = String(bytes, 0, min(bytes.size, 12), StandardCharsets.US_ASCII).substringBefore('\u0000')
        val strings = extractReadableStrings(bytes, 512 * 1024, 150)
        val engineVer = strings.firstOrNull { Regex("""(20\d\d|6000|5)\.\d+\.\d+""").containsMatchIn(it) }
        val text = buildString {
            appendLine("// ByteLab Unity Legacy AssetBundle ($sig)")
            appendLine("// Path   : $path (${formatBytes(declaredSize)})")
            engineVer?.let { appendLine("// Engine : $it") }
            appendLine()
            strings.take(80).forEach { appendLine("//   $it") }
        }
        return UnityBundleReport(
            ok = true,
            formatLabel = "Legacy Unity Bundle ($sig)",
            signature = sig,
            formatVersion = null,
            playerVersion = null,
            engineVersion = engineVer,
            totalFileSize = declaredSize,
            compressionMode = if (sig == "UnityWeb") "LZMA" else "None",
            directoryEntries = emptyList(),
            blocks = emptyList(),
            serializedHeader = null,
            scriptHints = emptyList(),
            assetNames = strings.take(80),
            formattedReport = text
        )
    }

    private fun parseSerializedAsset(path: String, bytes: ByteArray, declaredSize: Long): UnityBundleReport {
        val info = parseSerializedHeaderIfValid(bytes, declaredSize)
        val strings = extractReadableStrings(bytes, maxScanBytes = 2 * 1024 * 1024, limit = 300)
        val scriptHints = strings.filter { s ->
            s.endsWith(".cs", true) || s.contains("Assets/", true) ||
                s.contains("Player", true) || s.contains("Movement", true) ||
                s.contains("Locomotion", true) || s.contains("Controller", true) ||
                s.contains("Manager", true) || s.contains("Scene", true)
        }.distinct().take(80)
        val assets = strings.filter { it !in scriptHints }.take(120)

        val text = buildString {
            appendLine("// ==========================================================================")
            if (info != null) {
                appendLine("// ByteLab Unity Serialized Asset File (v${info.formatVersion})")
                appendLine("// Path           : $path (${formatBytes(declaredSize)})")
                appendLine("// Unity Version  : ${info.unityVersion ?: "Unknown"}")
                appendLine("// Platform       : ${info.platformName}")
                appendLine("// Endianness     : ${if (info.isBigEndian) "Big-Endian" else "Little-Endian"}")
                appendLine("// Metadata Size  : ${formatBytes(info.metadataSize)} | Data Offset: 0x${info.dataOffset.toString(16).uppercase(Locale.US)}")
                if (info.objectCount > 0 || info.typeCount > 0) {
                    appendLine("// Serialized     : Types=${info.typeCount} | Objects=${info.objectCount}")
                }
            } else {
                appendLine("// ByteLab Unity Binary / Resource Stream")
                appendLine("// Path           : $path (${formatBytes(declaredSize)})")
            }
            appendLine("// ==========================================================================")
            appendLine()
            if (scriptHints.isNotEmpty()) {
                appendLine("// MonoScript / Scene / Gameplay Hints (${scriptHints.size}):")
                scriptHints.forEach { appendLine("    // $it") }
                appendLine()
            }
            if (assets.isNotEmpty()) {
                appendLine("// Embedded Asset & Object Names (${assets.size}):")
                assets.forEach { appendLine("    // $it") }
            }
        }
        return UnityBundleReport(
            ok = info != null || assets.isNotEmpty(),
            formatLabel = info?.let { "Unity SerializedFile (v${it.formatVersion})" } ?: "Unity Resource Blob",
            signature = "Serialized",
            formatVersion = info?.formatVersion,
            playerVersion = null,
            engineVersion = info?.unityVersion,
            totalFileSize = declaredSize,
            compressionMode = "None",
            directoryEntries = emptyList(),
            blocks = emptyList(),
            serializedHeader = info,
            scriptHints = scriptHints,
            assetNames = assets,
            formattedReport = text
        )
    }

    private fun parseBlocksInfo(info: ByteArray): Pair<List<BundleBlockInfo>, List<BundleNodeEntry>> {
        if (info.size < 20) return emptyList<BundleBlockInfo>() to emptyList()
        val buf = ByteBuffer.wrap(info).order(ByteOrder.BIG_ENDIAN)
        // Skip 16-byte MD4/uncompressed data hash
        var pos = 16
        val blockCount = buf.getInt(pos); pos += 4
        if (blockCount < 0 || blockCount > 100_000) return emptyList<BundleBlockInfo>() to emptyList()

        val blocks = ArrayList<BundleBlockInfo>(min(blockCount, 4096))
        for (i in 0 until blockCount) {
            if (pos + 10 > info.size) break
            val uncomp = buf.getInt(pos).toLong() and 0xFFFFFFFFL; pos += 4
            val comp = buf.getInt(pos).toLong() and 0xFFFFFFFFL; pos += 4
            val fl = buf.getShort(pos).toInt() and 0xFFFF; pos += 2
            if (blocks.size < 4096) blocks.add(BundleBlockInfo(uncomp, comp, fl))
        }

        val entries = ArrayList<BundleNodeEntry>()
        if (pos + 4 <= info.size) {
            val nodeCount = buf.getInt(pos); pos += 4
            if (nodeCount in 0..50_000) {
                for (i in 0 until nodeCount) {
                    if (pos + 20 > info.size) break
                    val off = buf.getLong(pos); pos += 8
                    val sz = buf.getLong(pos); pos += 8
                    val fl = buf.getInt(pos); pos += 4
                    val sStart = pos
                    while (pos < info.size && info[pos] != 0.toByte() && pos - sStart < 512) pos++
                    val name = String(info, sStart, pos - sStart, StandardCharsets.UTF_8)
                    if (pos < info.size && info[pos] == 0.toByte()) pos++
                    if (entries.size < 2000) entries.add(BundleNodeEntry(name, off, sz, fl))
                }
            }
        }
        return blocks to entries
    }

    private fun decompressFirstBlocks(
        bytes: ByteArray,
        dataStartOffset: Int,
        blocks: List<BundleBlockInfo>,
        maxOutBytes: Int
    ): ByteArray? {
        if (blocks.isEmpty() || dataStartOffset <= 0 || dataStartOffset >= bytes.size) return null
        val out = java.io.ByteArrayOutputStream()
        var srcPos = dataStartOffset
        for (b in blocks) {
            if (out.size() >= maxOutBytes) break
            val compSz = b.compressedSize.toInt()
            val uncompSz = b.uncompressedSize.toInt()
            if (compSz <= 0 || uncompSz <= 0 || uncompSz > maxOutBytes || srcPos + compSz > bytes.size) break
            val chunk = when (b.flags and 0x3F) {
                0 -> bytes.copyOfRange(srcPos, srcPos + compSz)
                2, 3 -> decompressLz4Block(bytes, srcPos, compSz, uncompSz)
                else -> null
            } ?: break
            out.write(chunk)
            srcPos += compSz
        }
        return if (out.size() > 0) out.toByteArray() else null
    }

    internal fun parseSerializedHeaderIfValid(bytes: ByteArray, declaredSize: Long): SerializedFileInfo? {
        if (bytes.size < 24) return null
        val be = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val metaSizeLegacy = be.getInt(0).toLong() and 0xFFFFFFFFL
        val fileSizeLegacy = be.getInt(4).toLong() and 0xFFFFFFFFL
        val formatVersion = be.getInt(8)
        if (formatVersion !in 5..35) return null

        val metaSize: Long
        val fileSize: Long
        val dataOffset: Long
        val endianByte: Byte
        var posAfterHdr: Int

        if (formatVersion >= 22 && bytes.size >= 48) {
            endianByte = bytes[16]
            metaSize = be.getInt(20).toLong() and 0xFFFFFFFFL
            fileSize = be.getLong(24)
            dataOffset = be.getLong(32)
            posAfterHdr = 48
        } else {
            metaSize = metaSizeLegacy
            fileSize = fileSizeLegacy
            dataOffset = be.getInt(12).toLong() and 0xFFFFFFFFL
            endianByte = bytes[16]
            posAfterHdr = 20
        }

        if (dataOffset <= 0 || dataOffset > maxOf(declaredSize, fileSize, bytes.size.toLong()) * 2L) return null
        val isBigEndian = endianByte.toInt() != 0
        val order = if (isBigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val ob = ByteBuffer.wrap(bytes).order(order)

        var unityVer: String? = null
        if (formatVersion >= 7 && posAfterHdr < bytes.size) {
            val sStart = posAfterHdr
            while (posAfterHdr < bytes.size && bytes[posAfterHdr] != 0.toByte() && posAfterHdr - sStart < 64) posAfterHdr++
            val cand = String(bytes, sStart, posAfterHdr - sStart, StandardCharsets.US_ASCII)
            if (cand.any { it.isDigit() } && cand.contains('.')) unityVer = cand
            if (posAfterHdr < bytes.size && bytes[posAfterHdr] == 0.toByte()) posAfterHdr++
        }

        var platform: Int? = null
        if (formatVersion >= 8 && posAfterHdr + 4 <= bytes.size) {
            platform = ob.getInt(posAfterHdr)
            posAfterHdr += 4
        }
        var typeCount = 0
        var objectCount = 0
        if (formatVersion >= 13 && posAfterHdr + 5 <= bytes.size) {
            // enableTypeTree byte
            posAfterHdr += 1
            typeCount = ob.getInt(posAfterHdr).takeIf { it in 0..50_000 } ?: 0
            // Skip counting types blindly since type tree entries vary by Unity version
        }
        if (unityVer == null) {
            val verMatch = Regex("""(20\d\d\.\d+\.\d+[a-z0-9]*|6000\.\d+\.\d+[a-z0-9]*)""")
                .find(String(bytes, 0, min(bytes.size, 256), StandardCharsets.ISO_8859_1))
            unityVer = verMatch?.value
        }

        return SerializedFileInfo(
            formatVersion = formatVersion,
            metadataSize = metaSize,
            fileSize = if (fileSize > 0L) fileSize else declaredSize,
            dataOffset = dataOffset,
            isBigEndian = isBigEndian,
            unityVersion = unityVer,
            targetPlatform = platform,
            platformName = mapUnityPlatform(platform),
            typeCount = typeCount,
            objectCount = objectCount
        )
    }

    private fun mapUnityPlatform(code: Int?): String = when (code) {
        13 -> "Android"
        9 -> "iOS"
        19 -> "Windows (Standalone64)"
        5 -> "Windows (Standalone)"
        2 -> "macOS"
        24 -> "Linux64"
        20 -> "WebGL"
        37 -> "Standalone (OSX/Win)"
        null -> "Unknown"
        else -> "Platform #$code"
    }

    /**
     * Pure-Kotlin bounds-safe LZ4 raw block decompressor (used by UnityFS LZ4 / LZ4HC blocks).
     */
    internal fun decompressLz4Block(
        src: ByteArray,
        srcOffset: Int,
        srcLength: Int,
        dstLength: Int
    ): ByteArray? {
        if (srcOffset < 0 || srcLength <= 0 || dstLength <= 0 || srcOffset + srcLength > src.size) return null
        val dst = ByteArray(dstLength)
        var s = srcOffset
        val sEnd = srcOffset + srcLength
        var d = 0

        while (s < sEnd) {
            val token = src[s++].toInt() and 0xFF
            var litLen = token ushr 4
            if (litLen == 15) {
                while (s < sEnd) {
                    val b = src[s++].toInt() and 0xFF
                    litLen += b
                    if (b != 255) break
                }
            }
            if (litLen < 0 || s + litLen > sEnd || d + litLen > dstLength) return null
            System.arraycopy(src, s, dst, d, litLen)
            s += litLen
            d += litLen
            if (s >= sEnd) break

            if (s + 2 > sEnd) return null
            val matchOffset = (src[s].toInt() and 0xFF) or ((src[s + 1].toInt() and 0xFF) shl 8)
            s += 2
            if (matchOffset == 0 || matchOffset > d) return null

            var matchLen = (token and 0x0F) + 4
            if ((token and 0x0F) == 15) {
                while (s < sEnd) {
                    val b = src[s++].toInt() and 0xFF
                    matchLen += b
                    if (b != 255) break
                }
            }
            if (matchLen < 0 || d + matchLen > dstLength) return null
            var matchPos = d - matchOffset
            repeat(matchLen) {
                dst[d++] = dst[matchPos++]
            }
        }
        return if (d == dstLength) dst else dst.copyOf(d)
    }

    private fun extractReadableStrings(bytes: ByteArray, maxScanBytes: Int, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val cur = StringBuilder(64)
        val end = min(bytes.size, maxScanBytes)
        for (i in 0 until end) {
            val b = bytes[i].toInt() and 0xFF
            if (b in 32..126) {
                if (cur.length < 120) cur.append(b.toChar())
            } else {
                if (cur.length >= 4) {
                    val s = cur.toString().trim()
                    if (s.length >= 4 && s.any(Char::isLetter) &&
                        !s.all { it == ' ' || it == '_' || it == '-' } &&
                        s.count { it.isLetterOrDigit() || it == '_' || it == '.' || it == '/' } >= s.length * 0.7
                    ) {
                        out.add(s)
                        if (out.size >= limit) return out.toList()
                    }
                }
                cur.setLength(0)
            }
        }
        if (cur.length >= 4 && out.size < limit) {
            val s = cur.toString().trim()
            if (s.any(Char::isLetter)) out.add(s)
        }
        return out.toList()
    }

    private fun emptyReport(path: String, label: String, size: Long, note: String): UnityBundleReport =
        UnityBundleReport(
            ok = false,
            formatLabel = label,
            signature = "Unknown",
            formatVersion = null,
            playerVersion = null,
            engineVersion = null,
            totalFileSize = size,
            compressionMode = "Unknown",
            directoryEntries = emptyList(),
            blocks = emptyList(),
            serializedHeader = null,
            scriptHints = emptyList(),
            assetNames = emptyList(),
            formattedReport = "// $label\n// Path: $path (${formatBytes(size)})\n// $note"
        )

    private fun formatBytes(n: Long): String = when {
        n >= 1024L * 1024L -> String.format(Locale.US, "%.2f MB", n / (1024.0 * 1024.0))
        n >= 1024L -> String.format(Locale.US, "%.1f KB", n / 1024.0)
        else -> "$n B"
    }
}
