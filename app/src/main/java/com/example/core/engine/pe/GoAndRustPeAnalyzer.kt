package com.example.core.engine.pe

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Specialized PE analyzers for compiled Windows Go (`.go.buildinfo` + `.gopclntab`)
 * and Windows Rust (`rust_begin_unwind` + crate paths + v0/legacy symbol demangling) binaries.
 */
object GoAndRustPeAnalyzer {

    data class GoFunction(
        val fullName: String,
        val packageName: String,
        val funcName: String,
        val entryRva: Long
    )

    data class GoAnalysis(
        val isGoBinary: Boolean,
        val goVersion: String?,
        val buildModule: String?,
        val functions: List<GoFunction>,
        val sourceFiles: List<String>
    )

    data class RustAnalysis(
        val isRustBinary: Boolean,
        val crates: List<String>,
        val sourceFiles: List<String>,
        val recoveredSymbols: List<CppSymbolDemangler.DemangledSymbol>
    )

    private val GO_BUILDINF_MAGIC = "\u00ff Go buildinf:".toByteArray(Charsets.ISO_8859_1)

    fun analyzeGo(bytes: ByteArray, pe: PeBinaryAnalyzer.PeBinaryInfo): GoAnalysis {
        var goVersion: String? = null
        var buildModule: String? = null
        val functions = ArrayList<GoFunction>()
        val sourceFiles = LinkedHashSet<String>()

        // 1. Scan for Go buildinfo header
        val buildInfOff = indexOfBytes(bytes, GO_BUILDINF_MAGIC)
        var hasBuildInfo = false
        if (buildInfOff >= 0 && buildInfOff + 32 < bytes.size) {
            hasBuildInfo = true
            // Go 1.18+ embeds inline varint-prefixed version string at offset 32 when flags & 2 != 0
            val flags = bytes[buildInfOff + 15].toInt() and 0xFF
            if ((flags and 0x02) != 0) {
                val verLen = bytes[buildInfOff + 32].toInt() and 0x7F
                if (verLen in 3..48 && buildInfOff + 33 + verLen <= bytes.size) {
                    val ver = String(bytes, buildInfOff + 33, verLen, Charsets.UTF_8)
                    if (ver.startsWith("go")) goVersion = ver
                }
            }
        }

        // Check extracted strings for go1.x and .go paths
        for ((_, s) in pe.stringsByRva) {
            if (goVersion == null && Regex("""^go1\.\d+(\.\d+)?$""").matches(s)) {
                goVersion = s
            }
            if (s.endsWith(".go") && s.contains('/') && sourceFiles.size < 400) {
                sourceFiles += s
            }
            if (buildModule == null && s.startsWith("path\t")) {
                buildModule = s.removePrefix("path\t").trim()
            }
        }

        // 2. Locate and parse .gopclntab magic (0xFFFFFFFA / 0xFFFFFFF0 / 0xFFFFFFF1)
        val pcln = findAndParseGopclntab(bytes, pe)
        if (pcln != null) {
            functions += pcln.first
            sourceFiles += pcln.second
        }

        val isGo = hasBuildInfo || functions.isNotEmpty() ||
            pe.stringsByRva.values.any { it.contains("runtime.gopanic") || it.contains("runtime.main") }

        return GoAnalysis(
            isGoBinary = isGo,
            goVersion = goVersion,
            buildModule = buildModule,
            functions = functions.distinctBy { "${it.entryRva}:${it.fullName}" }.sortedBy { it.entryRva },
            sourceFiles = sourceFiles.toList().sorted()
        )
    }

    private fun findAndParseGopclntab(
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo
    ): Pair<List<GoFunction>, List<String>>? {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        for (sec in pe.sections) {
            if (sec.rawSize < 64 || sec.rawOffset < 0 || sec.rawOffset + sec.rawSize > bytes.size) continue
            val start = sec.rawOffset
            val end = minOf(bytes.size - 64, start + sec.rawSize)
            var off = start
            while (off < end) {
                val magic = buf.getInt(off).toLong() and 0xFFFFFFFFL
                val pad = buf.getShort(off + 4).toInt() and 0xFFFF
                val minLc = bytes[off + 6].toInt() and 0xFF
                val ptrSize = bytes[off + 7].toInt() and 0xFF
                if ((magic == 0xFFFFFFFAL || magic == 0xFFFFFFF0L || magic == 0xFFFFFFF1L) &&
                    pad == 0 && (minLc == 1 || minLc == 2 || minLc == 4) && (ptrSize == 4 || ptrSize == 8)
                ) {
                    val parsed = parseGopclntabAt(bytes, buf, off, magic, ptrSize, pe)
                    if (parsed != null && parsed.first.isNotEmpty()) return parsed
                }
                off += 4
            }
        }
        return null
    }

    private fun parseGopclntabAt(
        bytes: ByteArray,
        buf: ByteBuffer,
        base: Int,
        magic: Long,
        ptrSize: Int,
        pe: PeBinaryAnalyzer.PeBinaryInfo
    ): Pair<List<GoFunction>, List<String>>? {
        fun readWord(off: Int): Long {
            if (off < 0 || off + ptrSize > bytes.size) return 0L
            return if (ptrSize == 8) buf.getLong(off) else (buf.getInt(off).toLong() and 0xFFFFFFFFL)
        }

        val funcs = ArrayList<GoFunction>()
        val files = ArrayList<String>()

        if (magic == 0xFFFFFFF0L || magic == 0xFFFFFFF1L) {
            // Go 1.16+ / 1.18+ pclntab header layout
            val nfunc = readWord(base + 8).toInt().coerceIn(0, 20_000)
            val nfiles = readWord(base + 8 + ptrSize).toInt().coerceIn(0, 10_000)
            if (nfunc <= 0) return null

            val textStart = if (magic == 0xFFFFFFF1L) readWord(base + 8 + 2 * ptrSize) else 0L
            val funcnameOff = if (magic == 0xFFFFFFF1L) readWord(base + 8 + 3 * ptrSize).toInt() else readWord(base + 8 + 2 * ptrSize).toInt()
            val cuOff = if (magic == 0xFFFFFFF1L) readWord(base + 8 + 4 * ptrSize).toInt() else readWord(base + 8 + 3 * ptrSize).toInt()
            val filetabOff = if (magic == 0xFFFFFFF1L) readWord(base + 8 + 5 * ptrSize).toInt() else readWord(base + 8 + 4 * ptrSize).toInt()
            val pclnOff = if (magic == 0xFFFFFFF1L) readWord(base + 8 + 7 * ptrSize).toInt() else readWord(base + 8 + 6 * ptrSize).toInt()

            val funcnameBase = base + funcnameOff
            val functabBase = base + pclnOff
            if (funcnameBase in base until bytes.size && functabBase in base until bytes.size) {
                val entryStride = if (magic == 0xFFFFFFF1L) 8 else 2 * ptrSize
                for (i in 0 until minOf(nfunc, 2000)) {
                    val row = functabBase + i * entryStride
                    if (row + entryStride > bytes.size) break
                    val entryOffVal = if (magic == 0xFFFFFFF1L) buf.getInt(row).toLong() and 0xFFFFFFFFL else readWord(row)
                    val infoOffVal = if (magic == 0xFFFFFFF1L) buf.getInt(row + 4) else readWord(row + ptrSize).toInt()
                    val funcStructOff = functabBase + infoOffVal
                    if (funcStructOff + 8 > bytes.size) continue
                    val nameOffsetInTable = buf.getInt(funcStructOff + if (magic == 0xFFFFFFF1L) 4 else ptrSize)
                    val nameOff = funcnameBase + nameOffsetInTable
                    val fullName = readCString(bytes, nameOff, 180)
                    if (fullName.isBlank() || fullName.any { it.code < 0x20 }) continue
                    val entryRva = if (magic == 0xFFFFFFF1L && textStart >= pe.imageBase) {
                        (textStart - pe.imageBase) + entryOffVal
                    } else if (entryOffVal >= pe.imageBase) {
                        entryOffVal - pe.imageBase
                    } else {
                        entryOffVal
                    }
                    val (pkg, fn) = splitGoSymbol(fullName)
                    funcs += GoFunction(fullName, pkg, fn, entryRva)
                }
            }

            // Read filetab null-terminated paths
            if (nfiles > 0 && filetabOff > 0 && base + filetabOff < bytes.size) {
                var pos = base + filetabOff
                var readCount = 0
                while (pos < bytes.size && readCount < minOf(nfiles, 400)) {
                    val s = readCString(bytes, pos, 220)
                    if (s.isEmpty()) break
                    if (s.endsWith(".go") || s.contains('/')) files += s
                    pos += s.toByteArray(Charsets.UTF_8).size + 1
                    readCount++
                }
            }
            return funcs to files
        }

        // Go 1.2–1.15 (0xFFFFFFFA)
        val nfunc = readWord(base + 8).toInt().coerceIn(0, 10_000)
        if (nfunc <= 0) return null
        val tableStart = base + 8 + ptrSize
        val stride = ptrSize * 2
        for (i in 0 until minOf(nfunc, 1500)) {
            val row = tableStart + i * stride
            if (row + stride > bytes.size) break
            val entryVa = readWord(row)
            val funcOff = readWord(row + ptrSize).toInt()
            val fOff = base + funcOff
            if (fOff + ptrSize + 4 > bytes.size) continue
            val nameOff = base + buf.getInt(fOff + ptrSize)
            val fullName = readCString(bytes, nameOff, 180)
            if (fullName.isBlank()) continue
            val entryRva = if (entryVa >= pe.imageBase) entryVa - pe.imageBase else entryVa
            val (pkg, fn) = splitGoSymbol(fullName)
            funcs += GoFunction(fullName, pkg, fn, entryRva)
        }
        return funcs to files
    }

    private fun splitGoSymbol(full: String): Pair<String, String> {
        val lastSlash = full.lastIndexOf('/')
        val dotAfterSlash = full.indexOf('.', startIndex = (lastSlash + 1).coerceAtLeast(0))
        return if (dotAfterSlash > 0) {
            full.substring(0, dotAfterSlash) to full.substring(dotAfterSlash + 1)
        } else {
            "main" to full
        }
    }

    fun analyzeRust(
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        pdb: PdbReader.PdbInfo?
    ): RustAnalysis {
        val crates = LinkedHashSet<String>()
        val sourceFiles = LinkedHashSet<String>()
        val recovered = ArrayList<CppSymbolDemangler.DemangledSymbol>()

        val strings = pe.stringsByRva.values
        val hasRustMarkers = strings.any {
            it.contains("rust_begin_unwind") ||
                it.contains("core::panicking") ||
                it.contains("RUST_BACKTRACE") ||
                it.contains("called `Option::unwrap()`") ||
                it.contains("called `Result::unwrap()`") ||
                it.contains(".cargo/registry/src") ||
                it.contains(".cargo\\registry\\src") ||
                it.contains("/rustc/") ||
                it.contains("\\rustc\\")
        }

        val crateRegex = Regex("""(?:registry[/\\]src[/\\][^/\\]+[/\\]|library[/\\])([A-Za-z0-9_.-]+)[/\\](?:src[/\\])?([^:\r\n]+\.rs)""")
        val rsRegex = Regex("""([A-Za-z0-9_./\\-]+\.rs)\b""")

        for (s in strings) {
            crateRegex.findAll(s).forEach { m ->
                val crateDir = m.groupValues[1]
                if (crateDir.isNotBlank()) crates += crateDir
                val file = m.groupValues[2]
                if (file.isNotBlank()) sourceFiles += "$crateDir/src/$file"
            }
            if (s.endsWith(".rs") && (s.contains('/') || s.contains('\\'))) {
                rsRegex.find(s)?.groupValues?.getOrNull(1)?.let { sourceFiles += it.replace('\\', '/') }
            }
            if (s.startsWith("_RN") || (s.startsWith("_ZN") && Regex(""".*17h[0-9a-f]{16}E$""").matches(s))) {
                recovered += CppSymbolDemangler.demangle(s)
            }
        }

        pdb?.symbols?.forEach { sym ->
            if (sym.name.startsWith("_R") || sym.name.contains("::") || sym.name.contains("17h")) {
                val dem = CppSymbolDemangler.demangle(sym.name)
                if (dem.scheme == "Rust" || sym.name.contains("::")) {
                    recovered += dem
                    dem.ownerClass?.substringBefore("::")?.takeIf { it.isNotBlank() }?.let { crates += it }
                }
            }
        }
        pdb?.sourceFiles?.filter { it.endsWith(".rs", ignoreCase = true) }?.forEach {
            sourceFiles += it.replace('\\', '/')
        }

        pe.exports.forEach { exp ->
            if (exp.name.startsWith("_R") || exp.name.startsWith("_Z")) {
                val dem = CppSymbolDemangler.demangle(exp.name)
                if (dem.scheme == "Rust") recovered += dem
            }
        }

        return RustAnalysis(
            isRustBinary = hasRustMarkers || crates.isNotEmpty() || recovered.any { it.scheme == "Rust" },
            crates = crates.toList().sorted(),
            sourceFiles = sourceFiles.toList().sorted(),
            recoveredSymbols = recovered.distinctBy { it.raw }
        )
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun readCString(bytes: ByteArray, start: Int, maxLen: Int): String {
        if (start < 0 || start >= bytes.size) return ""
        val end = minOf(bytes.size, start + maxLen)
        var i = start
        while (i < end && bytes[i] != 0.toByte()) i++
        return String(bytes, start, i - start, Charsets.UTF_8)
    }
}
