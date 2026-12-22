package com.example.core.engine.pe

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin Microsoft MSF 7.0 `.pdb` (Program Database) reader.
 * Extracts source file paths, public/global/local procedure symbols (mapped to PE section + RVA),
 * and TPI struct/class/enum definitions from companion `.pdb` files.
 */
object PdbReader {

    private val MSF7_MAGIC = "Microsoft C/C++ MSF 7.00\r\n\u001aDS\u0000\u0000\u0000".toByteArray(Charsets.ISO_8859_1)

    data class PdbSymbol(
        val name: String,
        val sectionIndex: Int, // 1-based COFF section
        val offsetInSection: Long,
        val rva: Long?,
        val length: Int = 0
    )

    data class PdbTypeRecord(
        val kind: String, // "struct", "class", "enum", "union"
        val name: String,
        val fieldCount: Int
    )

    data class PdbInfo(
        val guid: String,
        val age: Int,
        val sourceFiles: List<String>,
        val symbols: List<PdbSymbol>,
        val types: List<PdbTypeRecord>
    )

    fun isMsf7Pdb(bytes: ByteArray): Boolean {
        if (bytes.size < 64) return false
        return MSF7_MAGIC.indices.all { bytes[it] == MSF7_MAGIC[it] }
    }

    fun parse(bytes: ByteArray, peInfo: PeBinaryAnalyzer.PeBinaryInfo?): PdbInfo? {
        if (!isMsf7Pdb(bytes)) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        val blockSize = buf.getInt(32)
        if (blockSize !in listOf(512, 1024, 2048, 4096, 8192)) return null
        val numBlocks = buf.getInt(40)
        val numDirBytes = buf.getInt(44)
        val blockMapAddr = buf.getInt(52)
        if (numDirBytes <= 0 || numDirBytes > 16 * 1024 * 1024 || blockMapAddr <= 0) return null

        val dirBlocksCount = (numDirBytes + blockSize - 1) / blockSize
        val blockMapOff = blockMapAddr.toLong() * blockSize
        if (blockMapOff + dirBlocksCount * 4L > bytes.size) return null

        val dirBlocks = IntArray(dirBlocksCount) { idx ->
            buf.getInt(blockMapOff.toInt() + idx * 4)
        }
        val dirBytes = readStreamBlocks(bytes, blockSize, numBlocks, dirBlocks, numDirBytes)
        if (dirBytes.size < 4) return null

        val dirBuf = ByteBuffer.wrap(dirBytes).order(ByteOrder.LITTLE_ENDIAN)
        val numStreams = dirBuf.getInt(0).coerceIn(0, 4096)
        if (4 + numStreams * 4 > dirBytes.size) return null

        val streamSizes = IntArray(numStreams) { i -> dirBuf.getInt(4 + i * 4) }
        val streams = ArrayList<ByteArray>(numStreams)
        var cursor = 4 + numStreams * 4
        for (sIdx in 0 until numStreams) {
            val sSize = streamSizes[sIdx]
            if (sSize <= 0 || sSize == -1) {
                streams += ByteArray(0)
                continue
            }
            val nBlocks = (sSize + blockSize - 1) / blockSize
            if (cursor + nBlocks * 4 > dirBytes.size) {
                streams += ByteArray(0)
                cursor += nBlocks * 4
                continue
            }
            val blocks = IntArray(nBlocks) { b -> dirBuf.getInt(cursor + b * 4) }
            cursor += nBlocks * 4
            // Only materialize streams we actually inspect to keep memory bounded
            val needed = sIdx in 1..4 || sIdx < 64
            streams += if (needed) readStreamBlocks(bytes, blockSize, numBlocks, blocks, sSize) else ByteArray(0)
        }

        // Stream 1: PDB Info Header (GUID + Age)
        var guid = ""
        var age = 0
        if (streams.size > 1 && streams[1].size >= 28) {
            val s1 = ByteBuffer.wrap(streams[1]).order(ByteOrder.LITTLE_ENDIAN)
            age = s1.getInt(8)
            val d1 = s1.getInt(12)
            val d2 = s1.getShort(16).toInt() and 0xFFFF
            val d3 = s1.getShort(18).toInt() and 0xFFFF
            val tail = (0 until 8).joinToString("") { "%02X".format(streams[1][20 + it].toInt() and 0xFF) }
            guid = "%08X%04X%04X%s".format(d1, d2, d3, tail)
        }

        // Stream 2: TPI (Types)
        val types = if (streams.size > 2 && streams[2].size >= 56) {
            parseTpiStream(streams[2])
        } else {
            emptyList()
        }

        // Stream 3: DBI Header -> SymRecordStream index & FileInfo strings
        val sourceFiles = LinkedHashSet<String>()
        var symRecordStreamIdx = -1
        if (streams.size > 3 && streams[3].size >= 64) {
            val dbi = streams[3]
            val dbuf = ByteBuffer.wrap(dbi).order(ByteOrder.LITTLE_ENDIAN)
            symRecordStreamIdx = dbuf.getShort(20).toInt() and 0xFFFF
            val modInfoSize = dbuf.getInt(24).coerceAtLeast(0)
            val secConSize = dbuf.getInt(28).coerceAtLeast(0)
            val secMapSize = dbuf.getInt(32).coerceAtLeast(0)
            val fileInfoSize = dbuf.getInt(36).coerceAtLeast(0)
            val fileInfoOff = 64 + modInfoSize + secConSize + secMapSize
            if (fileInfoSize > 4 && fileInfoOff > 0 && fileInfoOff + fileInfoSize <= dbi.size) {
                extractDbiSourceFiles(dbi, fileInfoOff, fileInfoSize, sourceFiles)
            }
            // Also scan ModInfo obj/src strings as fallback
            extractPrintablePaths(dbi, 64, minOf(dbi.size, 64 + modInfoSize), sourceFiles)
        }

        // Global / Public / Module symbol streams
        val symbols = ArrayList<PdbSymbol>(512)
        val seenNames = HashSet<String>()
        if (symRecordStreamIdx in streams.indices && streams[symRecordStreamIdx].isNotEmpty()) {
            parseSymbolStream(streams[symRecordStreamIdx], peInfo, symbols, seenNames)
        }
        // Fallback: also inspect early non-header streams for S_PUB32 / S_GPROC32 records
        for (idx in 4 until minOf(streams.size, 32)) {
            if (idx == symRecordStreamIdx || streams[idx].size < 12) continue
            parseSymbolStream(streams[idx], peInfo, symbols, seenNames)
            if (symbols.size >= 4000) break
        }

        return PdbInfo(
            guid = guid,
            age = age,
            sourceFiles = sourceFiles.take(512),
            symbols = symbols.sortedBy { it.rva ?: Long.MAX_VALUE },
            types = types
        )
    }

    private fun readStreamBlocks(
        bytes: ByteArray,
        blockSize: Int,
        numBlocks: Int,
        blocks: IntArray,
        totalBytes: Int
    ): ByteArray {
        val out = ByteArray(totalBytes)
        var written = 0
        for (blk in blocks) {
            if (written >= totalBytes) break
            if (blk < 0 || blk >= numBlocks) break
            val srcOff = blk.toLong() * blockSize
            if (srcOff >= bytes.size) break
            val toCopy = minOf(blockSize, totalBytes - written, (bytes.size - srcOff).toInt())
            if (toCopy <= 0) break
            System.arraycopy(bytes, srcOff.toInt(), out, written, toCopy)
            written += toCopy
        }
        return if (written == totalBytes) out else out.copyOf(written)
    }

    private fun parseTpiStream(stream: ByteArray): List<PdbTypeRecord> {
        val buf = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        val hdrSize = buf.getInt(4).coerceIn(56, 256)
        val hashSize = buf.getInt(16)
        val end = minOf(stream.size, hdrSize + hashSize)
        val out = ArrayList<PdbTypeRecord>(128)
        var pos = hdrSize
        while (pos + 4 <= end && out.size < 512) {
            val recLen = buf.getShort(pos).toInt() and 0xFFFF
            if (recLen < 2 || pos + 2 + recLen > end) break
            val leaf = buf.getShort(pos + 2).toInt() and 0xFFFF
            when (leaf) {
                0x1504, 0x1505, 0x1506 -> { // LF_CLASS, LF_STRUCTURE, LF_UNION
                    // count (2), property (2), field (4), ... then numeric size + name
                    if (recLen >= 18) {
                        val fieldCount = buf.getShort(pos + 4).toInt() and 0xFFFF
                        val name = findTrailingCString(stream, pos + 16, pos + 2 + recLen)
                        if (name.isNotBlank() && !name.startsWith("<unnamed") && fieldCount > 0) {
                            val kind = when (leaf) {
                                0x1504 -> "class"
                                0x1506 -> "union"
                                else -> "struct"
                            }
                            out += PdbTypeRecord(kind, name, fieldCount)
                        }
                    }
                }
                0x1507 -> { // LF_ENUM
                    if (recLen >= 14) {
                        val fieldCount = buf.getShort(pos + 4).toInt() and 0xFFFF
                        val name = findTrailingCString(stream, pos + 12, pos + 2 + recLen)
                        if (name.isNotBlank()) {
                            out += PdbTypeRecord("enum", name, fieldCount)
                        }
                    }
                }
            }
            pos += 2 + recLen
        }
        return out.distinctBy { "${it.kind}:${it.name}" }
    }

    private fun parseSymbolStream(
        stream: ByteArray,
        peInfo: PeBinaryAnalyzer.PeBinaryInfo?,
        out: MutableList<PdbSymbol>,
        seen: MutableSet<String>
    ) {
        val buf = ByteBuffer.wrap(stream).order(ByteOrder.LITTLE_ENDIAN)
        // Module symbol streams start with CV_SIGNATURE_C13 (4), SymRecordStream starts directly at 0
        var pos = if (stream.size >= 4 && buf.getInt(0) == 4) 4 else 0
        while (pos + 4 <= stream.size && out.size < 4000) {
            val recLen = buf.getShort(pos).toInt() and 0xFFFF
            if (recLen < 2 || pos + 2 + recLen > stream.size) break
            val recType = buf.getShort(pos + 2).toInt() and 0xFFFF
            when (recType) {
                0x110E -> { // S_PUB32
                    if (recLen >= 14) {
                        val offset = buf.getInt(pos + 8).toLong() and 0xFFFFFFFFL
                        val seg = buf.getShort(pos + 12).toInt() and 0xFFFF
                        val name = readCString(stream, pos + 14, pos + 2 + recLen)
                        addPdbSymbol(name, seg, offset, 0, peInfo, out, seen)
                    }
                }
                0x110F, 0x1110, 0x1147, 0x1148 -> { // S_LPROC32, S_GPROC32, S_LPROC32_ID, S_GPROC32_ID
                    if (recLen >= 38) {
                        val len = buf.getInt(pos + 16)
                        val offset = buf.getInt(pos + 28).toLong() and 0xFFFFFFFFL
                        val seg = buf.getShort(pos + 32).toInt() and 0xFFFF
                        val name = readCString(stream, pos + 39, pos + 2 + recLen)
                        addPdbSymbol(name, seg, offset, len, peInfo, out, seen)
                    }
                }
            }
            pos += 2 + recLen
        }
    }

    private fun addPdbSymbol(
        name: String,
        seg: Int,
        offset: Long,
        len: Int,
        peInfo: PeBinaryAnalyzer.PeBinaryInfo?,
        out: MutableList<PdbSymbol>,
        seen: MutableSet<String>
    ) {
        if (name.isBlank() || seg <= 0) return
        val rva = peInfo?.sections?.getOrNull(seg - 1)?.let { it.virtualAddress + offset }
        val key = "$seg:$offset:$name"
        if (!seen.add(key)) return
        out += PdbSymbol(name = name, sectionIndex = seg, offsetInSection = offset, rva = rva, length = len)
    }

    private fun extractDbiSourceFiles(
        dbi: ByteArray,
        offset: Int,
        size: Int,
        out: MutableSet<String>
    ) {
        // FileInfo sub-stream ends with a packed null-terminated Names table
        extractPrintablePaths(dbi, offset, offset + size, out)
    }

    private fun extractPrintablePaths(
        bytes: ByteArray,
        start: Int,
        end: Int,
        out: MutableSet<String>
    ) {
        var i = start.coerceAtLeast(0)
        val limit = end.coerceAtMost(bytes.size)
        while (i < limit && out.size < 512) {
            val b = bytes[i].toInt() and 0xFF
            if (b in 0x20..0x7E) {
                val s = i
                while (i < limit && (bytes[i].toInt() and 0xFF) in 0x20..0x7E) i++
                val str = String(bytes, s, i - s, Charsets.UTF_8)
                val lower = str.lowercase()
                if ((lower.endsWith(".cpp") || lower.endsWith(".cc") || lower.endsWith(".c") ||
                        lower.endsWith(".cxx") || lower.endsWith(".h") || lower.endsWith(".hpp") ||
                        lower.endsWith(".rs") || lower.endsWith(".go")) &&
                    (str.contains('\\') || str.contains('/'))
                ) {
                    out += str
                }
            } else {
                i++
            }
        }
    }

    private fun findTrailingCString(bytes: ByteArray, start: Int, end: Int): String {
        val safeEnd = minOf(end, bytes.size)
        if (start >= safeEnd) return ""
        // Walk backwards past trailing alignment padding / null byte to locate the record's final C string
        var strEnd = safeEnd
        while (strEnd > start && bytes[strEnd - 1] == 0.toByte()) strEnd--
        if (strEnd <= start) return ""
        var strStart = strEnd - 1
        while (strStart >= start && (bytes[strStart].toInt() and 0xFF) in 0x20..0x7E) strStart--
        strStart++
        val len = strEnd - strStart
        return if (len in 2..180) String(bytes, strStart, len, Charsets.UTF_8) else ""
    }

    private fun readCString(bytes: ByteArray, start: Int, end: Int): String {
        if (start < 0 || start >= bytes.size) return ""
        val limit = minOf(end, bytes.size)
        var i = start
        while (i < limit && bytes[i] != 0.toByte()) i++
        return String(bytes, start, i - start, Charsets.UTF_8)
    }
}
