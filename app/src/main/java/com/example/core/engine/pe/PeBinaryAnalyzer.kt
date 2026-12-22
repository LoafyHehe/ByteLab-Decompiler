package com.example.core.engine.pe

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Deep PE32 / PE32+ binary analyzer for Windows `.exe` and `.dll` files.
 * Extracts section mappings, imports (with IAT slot RVAs for call resolution),
 * exports, CodeView RSDS/NB10 debug directories, `.pdata` x64 function tables,
 * and RVA-indexed ASCII / UTF-16LE strings.
 */
object PeBinaryAnalyzer {

    const val MAX_NATIVE_PE_BYTES = 48 * 1024 * 1024

    data class PeSection(
        val name: String,
        val virtualSize: Int,
        val virtualAddress: Long,
        val rawSize: Int,
        val rawOffset: Int,
        val characteristics: Int,
        val entropy: Double = 0.0
    ) {
        val isExecutable: Boolean get() = (characteristics and 0x20000000) != 0
        val isReadable: Boolean get() = (characteristics and 0x40000000) != 0
        val isWritable: Boolean get() = (characteristics and 0x80000000.toInt()) != 0
        val isRwx: Boolean get() = isExecutable && isWritable
    }

    data class PeImport(
        val dllName: String,
        val functionName: String,
        val ordinal: Int?,
        val iatSlotRva: Long
    )

    data class PeExport(
        val name: String,
        val ordinal: Int,
        val rva: Long
    )

    data class DebugPdbInfo(
        val signatureType: String, // "RSDS" or "NB10"
        val guid: String,
        val age: Int,
        val pdbPath: String
    )

    data class RuntimeFunction(
        val beginRva: Long,
        val endRva: Long,
        val unwindRva: Long
    )

    data class PeProtectionHints(
        val suspectedProtectors: List<String>,
        val hasHighEntropySections: Boolean,
        val hasRwxSections: Boolean,
        val tlsCallbackCount: Int,
        val antiDebugImports: List<String>,
        val hasSparseIat: Boolean,
        val maxCodeEntropy: Double = 0.0,
        val isTruncatedSlice: Boolean = false
    )

    data class PeBinaryInfo(
        val isValidPe: Boolean,
        val is64Bit: Boolean,
        val isDll: Boolean,
        val machine: Int,
        val machineLabel: String,
        val imageBase: Long,
        val entryPointRva: Long,
        val sections: List<PeSection>,
        val imports: List<PeImport>,
        val exports: List<PeExport>,
        val debugPdb: DebugPdbInfo?,
        val runtimeFunctions: List<RuntimeFunction>,
        val stringsByRva: Map<Long, String>,
        val hasClrHeader: Boolean,
        val protectionHints: PeProtectionHints? = null
    ) {
        fun rvaToOffset(rva: Long): Int? {
            if (rva < 0) return null
            for (sec in sections) {
                val span = maxOf(sec.virtualSize, sec.rawSize).toLong()
                if (rva >= sec.virtualAddress && rva < sec.virtualAddress + span) {
                    val delta = (rva - sec.virtualAddress).toInt()
                    if (delta in 0 until sec.rawSize) {
                        return sec.rawOffset + delta
                    }
                }
            }
            return if (rva < 0x1000) rva.toInt() else null
        }

        fun offsetToRva(offset: Int): Long? {
            for (sec in sections) {
                if (offset >= sec.rawOffset && offset < sec.rawOffset + sec.rawSize) {
                    return sec.virtualAddress + (offset - sec.rawOffset)
                }
            }
            return null
        }

        fun vaToRva(va: Long): Long? {
            val delta = va - imageBase
            return if (delta in 0..0x7FFF_FFFFL) delta else null
        }
    }

    private val ANTI_DEBUG_APIS = setOf(
        "IsDebuggerPresent", "CheckRemoteDebuggerPresent", "NtQueryInformationProcess",
        "ZwQueryInformationProcess", "NtSetInformationThread", "ZwSetInformationThread",
        "OutputDebugStringA", "OutputDebugStringW", "AddVectoredExceptionHandler",
        "GetThreadContext", "SetThreadContext", "QueryPerformanceCounter"
    )

    fun analyze(bytes: ByteArray): PeBinaryInfo? {
        if (bytes.size < 0x40 || bytes[0] != 'M'.code.toByte() || bytes[1] != 'Z'.code.toByte()) {
            return null
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val lfanew = buf.getInt(0x3C)
        if (lfanew < 0x40 || lfanew + 24 > bytes.size) return null
        if (bytes[lfanew] != 'P'.code.toByte() || bytes[lfanew + 1] != 'E'.code.toByte() ||
            bytes[lfanew + 2] != 0.toByte() || bytes[lfanew + 3] != 0.toByte()
        ) {
            return null
        }

        val coffOff = lfanew + 4
        val machine = buf.getShort(coffOff).toInt() and 0xFFFF
        val numSections = buf.getShort(coffOff + 2).toInt() and 0xFFFF
        val optSize = buf.getShort(coffOff + 16).toInt() and 0xFFFF
        val characteristics = buf.getShort(coffOff + 18).toInt() and 0xFFFF
        val isDll = (characteristics and 0x2000) != 0

        val optOff = coffOff + 20
        if (optOff + 2 > bytes.size) return null
        val optMagic = buf.getShort(optOff).toInt() and 0xFFFF
        val is64 = optMagic == 0x20B

        val entryPointRva = if (optOff + 20 <= bytes.size) buf.getInt(optOff + 16).toLong() and 0xFFFFFFFFL else 0L
        val imageBase = if (is64 && optOff + 32 <= bytes.size) {
            buf.getLong(optOff + 24)
        } else if (!is64 && optOff + 32 <= bytes.size) {
            buf.getInt(optOff + 28).toLong() and 0xFFFFFFFFL
        } else {
            if (is64) 0x140000000L else 0x00400000L
        }

        val dataDirOff = optOff + if (is64) 112 else 96
        val numRvaAndSizes = if (optOff + (if (is64) 108 else 92) + 4 <= bytes.size) {
            buf.getInt(optOff + if (is64) 108 else 92).coerceIn(0, 16)
        } else {
            0
        }

        fun readDataDir(index: Int): Pair<Long, Int> {
            if (index >= numRvaAndSizes) return 0L to 0
            val off = dataDirOff + index * 8
            if (off + 8 > bytes.size) return 0L to 0
            val rva = buf.getInt(off).toLong() and 0xFFFFFFFFL
            val size = buf.getInt(off + 4)
            return rva to size
        }

        val secOff = optOff + optSize
        val sections = ArrayList<PeSection>(minOf(numSections, 64))
        for (i in 0 until minOf(numSections, 64)) {
            val s = secOff + i * 40
            if (s + 40 > bytes.size) break
            val nameBytes = bytes.copyOfRange(s, s + 8)
            val name = nameBytes.takeWhile { it != 0.toByte() }.toByteArray().toString(Charsets.US_ASCII)
            val rawSz = buf.getInt(s + 16)
            val rawOff = buf.getInt(s + 20)
            sections += PeSection(
                name = name,
                virtualSize = buf.getInt(s + 8),
                virtualAddress = buf.getInt(s + 12).toLong() and 0xFFFFFFFFL,
                rawSize = rawSz,
                rawOffset = rawOff,
                characteristics = buf.getInt(s + 36),
                entropy = shannonEntropy(bytes, rawOff, rawSz)
            )
        }

        val (exportRva, exportSize) = readDataDir(0)
        val (importRva, _) = readDataDir(1)
        val (pdataRva, pdataSize) = readDataDir(3)
        val (debugRva, debugSize) = readDataDir(6)
        val (tlsRva, tlsSize) = readDataDir(9)
        val (delayImportRva, _) = readDataDir(13)
        val (clrRva, clrSize) = readDataDir(14)

        val tempInfo = PeBinaryInfo(
            isValidPe = true,
            is64Bit = is64,
            isDll = isDll,
            machine = machine,
            machineLabel = machineName(machine),
            imageBase = imageBase,
            entryPointRva = entryPointRva,
            sections = sections,
            imports = emptyList(),
            exports = emptyList(),
            debugPdb = null,
            runtimeFunctions = emptyList(),
            stringsByRva = emptyMap(),
            hasClrHeader = clrRva > 0 && clrSize > 0
        )

        val exports = parseExports(bytes, buf, tempInfo, exportRva, exportSize)
        val stdImports = parseImports(bytes, buf, tempInfo, importRva, is64)
        val delayImports = parseDelayImports(bytes, buf, tempInfo, delayImportRva, is64)
        val imports = (stdImports + delayImports).distinctBy { it.iatSlotRva to it.functionName }
        val debugPdb = parseDebugPdb(bytes, buf, tempInfo, debugRva, debugSize)
        val runtimeFunctions = parsePdata(bytes, buf, tempInfo, pdataRva, pdataSize, is64)
        val strings = extractRvaStrings(bytes, sections)
        val tlsCount = countTlsCallbacks(bytes, buf, tempInfo, tlsRva, tlsSize, is64)
        val expectedRawEnd = sections.maxOfOrNull { it.rawOffset.toLong() + it.rawSize.toLong() } ?: 0L
        val isTruncated = expectedRawEnd > bytes.size.toLong()
        val protectionHints = detectProtectors(bytes.size, sections, imports, tlsCount, isTruncated)

        return tempInfo.copy(
            imports = imports,
            exports = exports,
            debugPdb = debugPdb,
            runtimeFunctions = runtimeFunctions,
            stringsByRva = strings,
            protectionHints = protectionHints
        )
    }

    private fun shannonEntropy(bytes: ByteArray, offset: Int, rawSize: Int): Double {
        if (offset < 0 || rawSize <= 0 || offset >= bytes.size) return 0.0
        val availEnd = minOf(bytes.size, offset + rawSize)
        val availLen = availEnd - offset
        if (availLen <= 0) return 0.0
        val counts = IntArray(256)
        var totalSampled = 0
        if (availLen <= 512 * 1024) {
            for (i in offset until availEnd) {
                counts[bytes[i].toInt() and 0xFF]++
            }
            totalSampled = availLen
        } else {
            // Sample start, middle, and tail windows so packed/VM stubs late in a large .text section are caught in O(1)
            val win = 192 * 1024
            val wStarts = intArrayOf(
                offset,
                offset + (availLen - win) / 2,
                availEnd - win
            )
            for (ws in wStarts) {
                val we = minOf(availEnd, ws + win)
                for (i in ws until we) {
                    counts[bytes[i].toInt() and 0xFF]++
                }
                totalSampled += (we - ws)
            }
        }
        if (totalSampled <= 0) return 0.0
        var ent = 0.0
        val invLen = 1.0 / totalSampled.toDouble()
        for (c in counts) {
            if (c == 0) continue
            val p = c * invLen
            ent -= p * (kotlin.math.ln(p) / kotlin.math.ln(2.0))
        }
        return ent
    }

    private fun countTlsCallbacks(
        bytes: ByteArray,
        buf: ByteBuffer,
        info: PeBinaryInfo,
        tlsRva: Long,
        tlsSize: Int,
        is64: Boolean
    ): Int {
        if (tlsRva <= 0L || tlsSize < 16) return 0
        val off = info.rvaToOffset(tlsRva) ?: return 0
        val callbacksPtrVa = if (is64 && off + 32 <= bytes.size) {
            buf.getLong(off + 24)
        } else if (!is64 && off + 16 <= bytes.size) {
            buf.getInt(off + 12).toLong() and 0xFFFFFFFFL
        } else {
            return 0
        }
        val callbacksRva = info.vaToRva(callbacksPtrVa) ?: return 0
        val cbOff = info.rvaToOffset(callbacksRva) ?: return 0
        val stride = if (is64) 8 else 4
        var count = 0
        while (cbOff + count * stride + stride <= bytes.size && count < 32) {
            val v = if (is64) buf.getLong(cbOff + count * 8) else buf.getInt(cbOff + count * 4).toLong()
            if (v == 0L) break
            count++
        }
        return count
    }

    private fun detectProtectors(
        fileSize: Int,
        sections: List<PeSection>,
        imports: List<PeImport>,
        tlsCount: Int,
        isTruncatedSlice: Boolean = false
    ): PeProtectionHints {
        val detected = LinkedHashSet<String>()
        var highEnt = false
        var hasRwx = false
        var maxEnt = 0.0
        for (s in sections) {
            val lower = s.name.lowercase()
            if (s.rawSize >= 256 && (s.isExecutable || s.entropy > maxEnt)) {
                if (s.entropy > maxEnt) maxEnt = s.entropy
            }
            if (s.entropy >= 7.15 && s.rawSize >= 1024) highEnt = true
            if (s.isRwx) hasRwx = true
            when {
                lower.startsWith(".vmp") -> detected += "VMProtect (${s.name})"
                lower.contains("themida") || lower.contains("oreans") || lower == ".winlic" -> detected += "Themida / WinLicense (${s.name})"
                lower.startsWith("upx") || lower == ".upx" -> detected += "UPX Packer (${s.name})"
                lower.startsWith(".enigma") -> detected += "Enigma Protector (${s.name})"
                lower == ".aspack" || lower == ".adata" -> detected += "ASPack (${s.name})"
                lower in listOf(".obf", ".ollvm", ".fla", ".mba", ".hikari") -> detected += "LLVM Obfuscator Section (${s.name})"
            }
        }
        if (highEnt && hasRwx) detected += "Packed / Self-Decrypting RWX Stub"
        val antiDbg = imports.map { it.functionName }.filter { it in ANTI_DEBUG_APIS }.distinct()
        val sparseIat = !isTruncatedSlice && fileSize >= 64 * 1024 && imports.size <= 6
        if (sparseIat) detected += "Sparse IAT (Likely Dynamic API Hashing / PEB Walk)"
        if (tlsCount > 0) detected += "TLS Pre-Main Callbacks ($tlsCount)"
        return PeProtectionHints(
            suspectedProtectors = detected.toList(),
            hasHighEntropySections = highEnt,
            hasRwxSections = hasRwx,
            tlsCallbackCount = tlsCount,
            antiDebugImports = antiDbg,
            hasSparseIat = sparseIat,
            maxCodeEntropy = maxEnt,
            isTruncatedSlice = isTruncatedSlice
        )
    }

    private fun parseExports(
        bytes: ByteArray,
        buf: ByteBuffer,
        info: PeBinaryInfo,
        exportRva: Long,
        exportSize: Int
    ): List<PeExport> {
        if (exportRva <= 0L || exportSize < 40) return emptyList()
        val dirOff = info.rvaToOffset(exportRva) ?: return emptyList()
        if (dirOff + 40 > bytes.size) return emptyList()
        val baseOrdinal = buf.getInt(dirOff + 16)
        val numFunctions = buf.getInt(dirOff + 20).coerceIn(0, 8192)
        val numNames = buf.getInt(dirOff + 24).coerceIn(0, 8192)
        val funcsRva = buf.getInt(dirOff + 28).toLong() and 0xFFFFFFFFL
        val namesRva = buf.getInt(dirOff + 32).toLong() and 0xFFFFFFFFL
        val ordsRva = buf.getInt(dirOff + 36).toLong() and 0xFFFFFFFFL

        val funcsOff = info.rvaToOffset(funcsRva) ?: return emptyList()
        val namesOff = info.rvaToOffset(namesRva)
        val ordsOff = info.rvaToOffset(ordsRva)

        val namedOrdinals = HashMap<Int, String>()
        if (namesOff != null && ordsOff != null) {
            for (i in 0 until numNames) {
                if (namesOff + i * 4 + 4 > bytes.size || ordsOff + i * 2 + 2 > bytes.size) break
                val nameRva = buf.getInt(namesOff + i * 4).toLong() and 0xFFFFFFFFL
                val ordIdx = buf.getShort(ordsOff + i * 2).toInt() and 0xFFFF
                val nameOff = info.rvaToOffset(nameRva) ?: continue
                val name = readCString(bytes, nameOff, 256)
                if (name.isNotEmpty()) {
                    namedOrdinals[ordIdx] = name
                }
            }
        }

        val out = ArrayList<PeExport>(numFunctions.coerceAtMost(2048))
        for (i in 0 until minOf(numFunctions, 2048)) {
            if (funcsOff + i * 4 + 4 > bytes.size) break
            val fnRva = buf.getInt(funcsOff + i * 4).toLong() and 0xFFFFFFFFL
            if (fnRva == 0L) continue
            val name = namedOrdinals[i] ?: "Ordinal_${baseOrdinal + i}"
            out += PeExport(name = name, ordinal = baseOrdinal + i, rva = fnRva)
        }
        return out
    }

    private fun parseImports(
        bytes: ByteArray,
        buf: ByteBuffer,
        info: PeBinaryInfo,
        importRva: Long,
        is64: Boolean
    ): List<PeImport> {
        if (importRva <= 0L) return emptyList()
        var descOff = info.rvaToOffset(importRva) ?: return emptyList()
        val out = ArrayList<PeImport>(256)
        var guard = 0
        while (descOff + 20 <= bytes.size && guard++ < 256) {
            val origFirstThunk = buf.getInt(descOff).toLong() and 0xFFFFFFFFL
            val nameRva = buf.getInt(descOff + 12).toLong() and 0xFFFFFFFFL
            val firstThunk = buf.getInt(descOff + 16).toLong() and 0xFFFFFFFFL
            if (origFirstThunk == 0L && nameRva == 0L && firstThunk == 0L) break

            val dllNameOff = info.rvaToOffset(nameRva)
            val dllName = if (dllNameOff != null) readCString(bytes, dllNameOff, 128) else "unknown.dll"
            val thunkTableRva = if (origFirstThunk != 0L) origFirstThunk else firstThunk
            val thunkOff = info.rvaToOffset(thunkTableRva)
            if (thunkOff != null && firstThunk != 0L) {
                val stride = if (is64) 8 else 4
                var idx = 0
                while (thunkOff + idx * stride + stride <= bytes.size && idx < 1024 && out.size < 4096) {
                    val slotRva = firstThunk + idx * stride
                    val entry = if (is64) {
                        buf.getLong(thunkOff + idx * 8)
                    } else {
                        buf.getInt(thunkOff + idx * 4).toLong() and 0xFFFFFFFFL
                    }
                    if (entry == 0L) break
                    val isOrdinal = if (is64) (entry ushr 63) != 0L else (entry and 0x80000000L) != 0L
                    if (isOrdinal) {
                        val ord = (entry and 0xFFFFL).toInt()
                        out += PeImport(dllName, "Ordinal_$ord", ord, slotRva)
                    } else {
                        val hintRva = entry and 0x7FFFFFFFL
                        val hintOff = info.rvaToOffset(hintRva)
                        if (hintOff != null && hintOff + 2 < bytes.size) {
                            val fnName = readCString(bytes, hintOff + 2, 256)
                            if (fnName.isNotEmpty()) {
                                out += PeImport(dllName, fnName, null, slotRva)
                            }
                        }
                    }
                    idx++
                }
            }
            descOff += 20
        }
        return out
    }

    private fun parseDelayImports(
        bytes: ByteArray,
        buf: ByteBuffer,
        info: PeBinaryInfo,
        delayRva: Long,
        is64: Boolean
    ): List<PeImport> {
        if (delayRva <= 0L) return emptyList()
        var descOff = info.rvaToOffset(delayRva) ?: return emptyList()
        val out = ArrayList<PeImport>(64)
        var guard = 0
        while (descOff + 32 <= bytes.size && guard++ < 128) {
            val attrs = buf.getInt(descOff)
            val dllNameVal = buf.getInt(descOff + 4).toLong() and 0xFFFFFFFFL
            val iatVal = buf.getInt(descOff + 12).toLong() and 0xFFFFFFFFL
            val intVal = buf.getInt(descOff + 16).toLong() and 0xFFFFFFFFL
            if (dllNameVal == 0L && iatVal == 0L && intVal == 0L) break

            val isRva = (attrs and 1) != 0
            fun resolveField(v: Long): Long = if (isRva) v else (info.vaToRva(v) ?: v)
            val dllNameRva = resolveField(dllNameVal)
            val iatRva = resolveField(iatVal)
            val intRva = resolveField(intVal)

            val dllNameOff = info.rvaToOffset(dllNameRva)
            val dllName = if (dllNameOff != null) readCString(bytes, dllNameOff, 128) else "delay.dll"
            val intOff = info.rvaToOffset(intRva)
            if (intOff != null && iatRva != 0L) {
                val stride = if (is64) 8 else 4
                var idx = 0
                while (intOff + idx * stride + stride <= bytes.size && idx < 512 && out.size < 2048) {
                    val slotRva = iatRva + idx * stride
                    val entry = if (is64) buf.getLong(intOff + idx * 8) else (buf.getInt(intOff + idx * 4).toLong() and 0xFFFFFFFFL)
                    if (entry == 0L) break
                    val isOrdinal = if (is64) (entry ushr 63) != 0L else (entry and 0x80000000L) != 0L
                    if (isOrdinal) {
                        val ord = (entry and 0xFFFFL).toInt()
                        out += PeImport(dllName, "Ordinal_$ord", ord, slotRva)
                    } else {
                        val hintRva = resolveField(entry and 0x7FFFFFFFL)
                        val hintOff = info.rvaToOffset(hintRva)
                        if (hintOff != null && hintOff + 2 < bytes.size) {
                            val fnName = readCString(bytes, hintOff + 2, 256)
                            if (fnName.isNotEmpty()) {
                                out += PeImport(dllName, fnName, null, slotRva)
                            }
                        }
                    }
                    idx++
                }
            }
            descOff += 32
        }
        return out
    }

    private fun parseDebugPdb(
        bytes: ByteArray,
        buf: ByteBuffer,
        info: PeBinaryInfo,
        debugRva: Long,
        debugSize: Int
    ): DebugPdbInfo? {
        if (debugRva <= 0L || debugSize < 28) return null
        val off = info.rvaToOffset(debugRva) ?: return null
        val count = minOf(debugSize / 28, 16)
        for (i in 0 until count) {
            val d = off + i * 28
            if (d + 28 > bytes.size) break
            val type = buf.getInt(d + 12)
            if (type != 2) continue // IMAGE_DEBUG_TYPE_CODEVIEW
            val ptrToRawData = buf.getInt(d + 24)
            val dataSize = buf.getInt(d + 20)
            if (ptrToRawData <= 0 || ptrToRawData + 24 > bytes.size || dataSize < 24) continue
            val sig = String(bytes, ptrToRawData, 4, Charsets.US_ASCII)
            if (sig == "RSDS" && ptrToRawData + 24 <= bytes.size) {
                val d1 = buf.getInt(ptrToRawData + 4)
                val d2 = buf.getShort(ptrToRawData + 8).toInt() and 0xFFFF
                val d3 = buf.getShort(ptrToRawData + 10).toInt() and 0xFFFF
                val tail = (0 until 8).joinToString("") { idx ->
                    "%02X".format(bytes[ptrToRawData + 12 + idx].toInt() and 0xFF)
                }
                val guid = "%08X%04X%04X%s".format(d1, d2, d3, tail)
                val age = buf.getInt(ptrToRawData + 20)
                val pdbPath = readCString(bytes, ptrToRawData + 24, 260)
                return DebugPdbInfo("RSDS", guid, age, pdbPath)
            } else if (sig == "NB10" && ptrToRawData + 16 <= bytes.size) {
                val sigHex = "%08X".format(buf.getInt(ptrToRawData + 8))
                val age = buf.getInt(ptrToRawData + 12)
                val pdbPath = readCString(bytes, ptrToRawData + 16, 260)
                return DebugPdbInfo("NB10", sigHex, age, pdbPath)
            }
        }
        return null
    }

    private fun parsePdata(
        bytes: ByteArray,
        buf: ByteBuffer,
        info: PeBinaryInfo,
        pdataRva: Long,
        pdataSize: Int,
        is64: Boolean
    ): List<RuntimeFunction> {
        if (!is64 || pdataRva <= 0L || pdataSize < 12) return emptyList()
        val off = info.rvaToOffset(pdataRva) ?: return emptyList()
        val count = minOf(pdataSize / 12, 65_536)
        val out = ArrayList<RuntimeFunction>(count)
        for (i in 0 until count) {
            val e = off + i * 12
            if (e + 12 > bytes.size) break
            val begin = buf.getInt(e).toLong() and 0xFFFFFFFFL
            val end = buf.getInt(e + 4).toLong() and 0xFFFFFFFFL
            val unwind = buf.getInt(e + 8).toLong() and 0xFFFFFFFFL
            if (begin == 0L || end <= begin) continue
            out += RuntimeFunction(begin, end, unwind)
        }
        return out
    }

    private fun extractRvaStrings(bytes: ByteArray, sections: List<PeSection>): Map<Long, String> {
        val out = LinkedHashMap<Long, String>(1024)
        for (sec in sections) {
            if (sec.rawSize <= 0 || sec.rawOffset < 0 || sec.rawOffset >= bytes.size) continue
            // Scan read-only / initialized data sections and code sections (skip huge .rsrc)
            if (sec.name == ".rsrc" || sec.name == ".reloc") continue
            val start = sec.rawOffset
            val end = minOf(bytes.size, start + sec.rawSize, start + 8 * 1024 * 1024)
            var i = start
            while (i < end && out.size < 8192) {
                val b = bytes[i].toInt() and 0xFF
                if (b in 0x20..0x7E) {
                    val runStart = i
                    while (i < end && (bytes[i].toInt() and 0xFF).let { it in 0x20..0x7E || it == 0x09 || it == 0x0A || it == 0x0D }) {
                        i++
                    }
                    val len = i - runStart
                    if (len in 4..240 && (i >= end || bytes[i] == 0.toByte())) {
                        val s = String(bytes, runStart, len, Charsets.UTF_8).replace("\n", "\\n").replace("\r", "")
                        val rva = sec.virtualAddress + (runStart - sec.rawOffset)
                        out[rva] = s
                    }
                } else {
                    i++
                }
            }
            // Scan UTF-16LE strings in .rdata/.data
            if (sec.name == ".rdata" || sec.name == ".data") {
                var j = start
                while (j + 8 < end && out.size < 5000) {
                    val ch = bytes[j].toInt() and 0xFF
                    val hi = bytes[j + 1].toInt() and 0xFF
                    if (ch in 0x20..0x7E && hi == 0) {
                        val runStart = j
                        val sb = StringBuilder()
                        while (j + 1 < end && sb.length < 180) {
                            val c = bytes[j].toInt() and 0xFF
                            val h = bytes[j + 1].toInt() and 0xFF
                            if (h == 0 && c in 0x20..0x7E) {
                                sb.append(c.toChar())
                                j += 2
                            } else {
                                break
                            }
                        }
                        if (sb.length >= 4 && j + 1 < end && bytes[j] == 0.toByte() && bytes[j + 1] == 0.toByte()) {
                            val rva = sec.virtualAddress + (runStart - sec.rawOffset)
                            out.putIfAbsent(rva, sb.toString())
                        }
                    } else {
                        j += 2
                    }
                }
            }
        }
        return out
    }

    private fun readCString(bytes: ByteArray, offset: Int, maxLen: Int): String {
        if (offset < 0 || offset >= bytes.size) return ""
        val end = minOf(bytes.size, offset + maxLen)
        var i = offset
        while (i < end && bytes[i] != 0.toByte()) i++
        return String(bytes, offset, i - offset, Charsets.UTF_8)
    }

    private fun machineName(machine: Int): String = when (machine) {
        0x014C -> "x86 (32-bit)"
        0x8664 -> "x64 (AMD64)"
        0xAA64 -> "ARM64"
        0x01C0, 0x01C4 -> "ARM"
        else -> "0x${machine.toString(16)}"
    }
}
