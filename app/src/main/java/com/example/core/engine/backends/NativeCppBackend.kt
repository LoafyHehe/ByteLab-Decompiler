package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.ElfCppLifter
import com.example.core.engine.ElfInspection
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Structured ELF32/ELF64 binary parser for native Android shared libraries (.so).
 * Parses headers, program headers, section headers, .shstrtab, .dynamic (DT_NEEDED/DT_SONAME),
 * .dynsym (exported vs imported symbols), JNI entrypoints, and debug sections with strict bounds checks.
 * Never fabricates C/C++ implementation bodies from machine code.
 */
class NativeCppBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.NATIVE_CPP

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.NATIVE_LIB || node.rawArchivePath?.endsWith(".so") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()

        val bytes = when {
            node.rawArchivePath != null && archiveReader.isZipArchive(workspaceArchive) ->
                archiveReader.readEntryBounded(workspaceArchive, node.rawArchivePath, MAX_ELF_READ_BYTES).bytes
            workspaceArchive.name.endsWith(".so") ->
                workspaceArchive.inputStream().use { inp ->
                    val cap = minOf(workspaceArchive.length(), MAX_ELF_READ_BYTES.toLong()).toInt()
                    val buf = ByteArray(cap)
                    val read = inp.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            else -> ByteArray(0)
        }

        val info = inspectElf(bytes)
        val elfLift = if (info != null) ElfCppLifter.analyzeAndLift(bytes, maxFunctionsToLift = 18) else null
        val text = if (info == null) {
            "// Not a valid ELF binary or truncated before ELF header.\n// Path: ${node.rawArchivePath ?: node.virtualPath}"
        } else {
            buildString {
                appendLine("// ByteLab NativeCppBackend — STRUCTURED ELF & C++ RECONSTRUCTION REPORT")
                appendLine("// Library       : ${node.displayName}")
                appendLine("// Archive Path  : ${node.rawArchivePath ?: node.virtualPath}")
                appendLine("// Format        : ${info.elfClass} (${info.endianness}), ${info.fileType}")
                appendLine("// Architecture  : ${info.architecture} (ABI: ${info.abiName})")
                appendLine("// Parse Mode    : ${if (info.isStructuredParse) "Structured ELF Section/Dynamic Tables" else "Header + bounded fallback"}")
                appendLine("// Program Hdrs  : ${info.programHeaderCount}   Section Hdrs: ${info.sectionHeaderCount}")
                info.soname?.let { appendLine("// DT_SONAME     : $it") }
                appendLine("// Debug Symbols : ${if (info.hasDebugSymbols) "PRESENT (.debug_* / .symtab)" else "STRIPPED"}")
                appendLine()
                appendLine("// --- Shared Library Dependencies (DT_NEEDED: ${info.neededLibraries.size}) ---")
                if (info.neededLibraries.isEmpty()) {
                    appendLine("// (none detected)")
                } else {
                    info.neededLibraries.forEach { appendLine("//   DT_NEEDED: $it") }
                }
                appendLine()
                appendLine("// --- JNI Entrypoints (${info.jniEntrypoints.size}) ---")
                if (info.jniEntrypoints.isEmpty()) {
                    appendLine("// (none matched Java_* or JNI_OnLoad)")
                } else {
                    info.jniEntrypoints.forEach { sym ->
                        appendLine("extern \"C\" /* JNI symbol stub */ void $sym();")
                    }
                }
                appendLine()
                appendLine("// --- Exported Symbols (${info.exportedSymbols.size}) ---")
                info.exportedSymbols.take(100).forEach { sym ->
                    val dem = com.example.core.engine.pe.CppSymbolDemangler.demangle(sym)
                    val note = if (dem.displayName != sym) "  -> ${dem.displayName}" else ""
                    appendLine("//   EXP: $sym$note")
                }
                appendLine()
                appendLine("// --- Imported Symbols (${info.importedSymbols.size}) ---")
                info.importedSymbols.take(80).forEach { sym ->
                    val dem = com.example.core.engine.pe.CppSymbolDemangler.demangle(sym)
                    val note = if (dem.displayName != sym) "  -> ${dem.displayName}" else ""
                    appendLine("//   IMP: $sym$note")
                }
                if (info.sections.isNotEmpty()) {
                    appendLine()
                    appendLine("// --- Section Headers (${info.sections.size}) ---")
                    appendLine("//   ${info.sections.joinToString(", ")}")
                }
                if (elfLift != null && elfLift.ok && (elfLift.recoveredClasses.isNotEmpty() || elfLift.recoveredFunctions.isNotEmpty())) {
                    appendLine()
                    append(elfLift.renderCppSection(maxFunctions = 18).trimEnd())
                    appendLine()
                }
                val disasm = com.example.core.engine.ElfDisassembler.disassembleBytes(bytes, maxInstructions = 220)
                if (disasm.ok && disasm.listing.isNotBlank()) {
                    appendLine()
                    appendLine("// --- ${disasm.textSection} Disassembly (${disasm.instructionCount} instructions @ 0x${java.lang.Long.toHexString(disasm.textVaddr)}, ${disasm.symbolCount} symbols) ---")
                    appendLine(disasm.listing.trimEnd())
                }
            }
        }

        val hasLiftedCpp = elfLift?.ok == true && (elfLift.recoveredFunctions.isNotEmpty() || elfLift.recoveredClasses.isNotEmpty())
        return ReconstructionOutput(
            backend = type,
            title = "${node.displayName}.elf.cpp",
            virtualPath = node.virtualPath,
            content = text,
            provenance = if (hasLiftedCpp) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.GENERATED_APPROXIMATION,
            confidence = when {
                info == null -> 0.25f
                hasLiftedCpp && info.isStructuredParse -> 0.94f
                info.isStructuredParse -> 0.90f
                else -> 0.78f
            },
            metadataNotes = buildList {
                if (info?.isStructuredParse == true) {
                    add("Parsed ELF headers, section table, DT_NEEDED dynamic entries, and .dynsym symbols.")
                } else {
                    add("Section table unavailable/truncated; fell back to bounds-checked header & token scan.")
                }
                if (elfLift?.ok == true) {
                    add("Lifted ${elfLift.recoveredFunctions.size} native functions (${elfLift.recoveredClasses.size} RTTI vtable classes, ${elfLift.rodataStringCount} .rodata strings).")
                }
            },
            availableBackends = listOf(BackendType.NATIVE_CPP, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L),
            isFallbackStub = info?.isStructuredParse != true
        )
    }

    fun inspectElf(bytes: ByteArray): ElfInspection? {
        if (bytes.size < 52) return null
        if (bytes[0] != 0x7F.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) return null

        val eiClass = bytes[4].toInt() and 0xFF
        val eiData = bytes[5].toInt() and 0xFF
        val is64 = eiClass == 2
        if (is64 && bytes.size < 64) return null
        if (eiClass != 1 && eiClass != 2) return null
        val isLittle = eiData == 1
        val buf = ByteBuffer.wrap(bytes).order(if (isLittle) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)

        val eType = buf.getShort(16).toInt() and 0xFFFF
        val eMachine = buf.getShort(18).toInt() and 0xFFFF
        val ePhoff = if (is64) buf.getLong(32) else (buf.getInt(28).toLong() and 0xFFFFFFFFL)
        val eShoff = if (is64) buf.getLong(40) else (buf.getInt(32).toLong() and 0xFFFFFFFFL)
        val ePhentsize = (if (is64) buf.getShort(54) else buf.getShort(42)).toInt() and 0xFFFF
        val ePhnum = (if (is64) buf.getShort(56) else buf.getShort(44)).toInt() and 0xFFFF
        val eShentsize = (if (is64) buf.getShort(58) else buf.getShort(46)).toInt() and 0xFFFF
        val eShnum = (if (is64) buf.getShort(60) else buf.getShort(48)).toInt() and 0xFFFF
        val eShstrndx = (if (is64) buf.getShort(62) else buf.getShort(50)).toInt() and 0xFFFF

        val (arch, abi) = when (eMachine) {
            183 -> "ARM64 (AArch64)" to "arm64-v8a"
            40 -> "ARM32" to "armeabi-v7a"
            62 -> "x86-64 (AMD64)" to "x86_64"
            3 -> "x86 (i386)" to "x86"
            243 -> "RISC-V" to "riscv64"
            else -> "Machine ID $eMachine" to "unknown"
        }
        val fileType = when (eType) {
            1 -> "ET_REL (Relocatable)"
            2 -> "ET_EXEC (Executable)"
            3 -> "ET_DYN (Shared Object)"
            else -> "ELF Type $eType"
        }

        val validPhCount = if (ePhentsize > 0 && ePhoff >= 0 && ePhoff + ePhentsize.toLong() * ePhnum <= bytes.size) ePhnum else 0
        val minShSize = if (is64) 64 else 40
        val hasSectionTable = eShoff > 0 && eShnum in 1..256 && eShentsize >= minShSize &&
            eShoff + eShentsize.toLong() * eShnum <= bytes.size

        if (hasSectionTable) {
            val sections = ArrayList<SectionHdr>(eShnum)
            for (i in 0 until eShnum) {
                val base = (eShoff + i.toLong() * eShentsize).toInt()
                val nameOff = buf.getInt(base)
                val shType = buf.getInt(base + 4)
                val shOffset = if (is64) buf.getLong(base + 24) else (buf.getInt(base + 16).toLong() and 0xFFFFFFFFL)
                val shSize = if (is64) buf.getLong(base + 32) else (buf.getInt(base + 20).toLong() and 0xFFFFFFFFL)
                val shLink = buf.getInt(if (is64) base + 40 else base + 24)
                val shEntsize = if (is64) buf.getLong(base + 56) else (buf.getInt(base + 36).toLong() and 0xFFFFFFFFL)
                sections.add(SectionHdr(nameOff, shType, shOffset, shSize, shLink, shEntsize))
            }

            val shstr = sections.getOrNull(eShstrndx)
            val sectionNames = sections.map { sh ->
                if (shstr != null) readCString(bytes, shstr.offset, shstr.size, sh.nameOff) else ""
            }
            val cleanSectionNames = sectionNames.filter { it.isNotBlank() }.distinct()
            val hasDebug = cleanSectionNames.any { it.startsWith(".debug_") || it == ".symtab" }

            // Parse .dynamic for DT_NEEDED (1) and DT_SONAME (14)
            var soname: String? = null
            val needed = LinkedHashSet<String>()
            val dynIdx = sections.indexOfFirst { it.type == SHT_DYNAMIC }
            if (dynIdx >= 0) {
                val dyn = sections[dynIdx]
                val strSec = sections.getOrNull(dyn.link)
                val entSize = (if (dyn.entsize > 0) dyn.entsize else if (is64) 16L else 8L).toInt()
                if (strSec != null && dyn.offset >= 0 && dyn.size >= 0 && dyn.offset + dyn.size <= bytes.size) {
                    var pos = dyn.offset.toInt()
                    val end = (dyn.offset + dyn.size).toInt()
                    var guard = 0
                    while (pos + entSize <= end && guard < 1024) {
                        val tag = if (is64) buf.getLong(pos) else buf.getInt(pos).toLong()
                        val value = if (is64) buf.getLong(pos + 8) else (buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL)
                        if (tag == 0L) break
                        when (tag) {
                            1L -> {
                                val s = readCString(bytes, strSec.offset, strSec.size, value.toInt())
                                if (s.isNotBlank()) needed.add(s)
                            }
                            14L -> {
                                val s = readCString(bytes, strSec.offset, strSec.size, value.toInt())
                                if (s.isNotBlank()) soname = s
                            }
                        }
                        pos += entSize
                        guard++
                    }
                }
            }

            // Parse .dynsym for exported vs imported symbols
            val exported = LinkedHashSet<String>()
            val imported = LinkedHashSet<String>()
            val dynsymIdx = sections.indexOfFirst { it.type == SHT_DYNSYM }
            if (dynsymIdx >= 0) {
                val symSec = sections[dynsymIdx]
                val strSec = sections.getOrNull(symSec.link)
                val entSize = (if (symSec.entsize > 0) symSec.entsize else if (is64) 24L else 16L).toInt()
                if (strSec != null && symSec.offset >= 0 && symSec.size >= 0 && symSec.offset + symSec.size <= bytes.size) {
                    var pos = symSec.offset.toInt()
                    val end = (symSec.offset + symSec.size).toInt()
                    var count = 0
                    while (pos + entSize <= end && count < 2000) {
                        val stName = buf.getInt(pos)
                        val stShndx = (if (is64) buf.getShort(pos + 6) else buf.getShort(pos + 14)).toInt() and 0xFFFF
                        if (stName > 0) {
                            val name = readCString(bytes, strSec.offset, strSec.size, stName)
                            if (name.isNotBlank()) {
                                if (stShndx == 0) {
                                    if (imported.size < 250) imported.add(name)
                                } else {
                                    if (exported.size < 300) exported.add(name)
                                }
                            }
                        }
                        pos += entSize
                        count++
                    }
                }
            }

            val jni = (exported + imported)
                .filter { it == "JNI_OnLoad" || it == "JNI_OnUnload" || it.startsWith("Java_") }
                .distinct()

            return ElfInspection(
                architecture = arch,
                abiName = abi,
                elfClass = if (is64) "ELF64" else "ELF32",
                endianness = if (isLittle) "Little Endian" else "Big Endian",
                fileType = fileType,
                programHeaderCount = validPhCount,
                sectionHeaderCount = eShnum,
                soname = soname,
                neededLibraries = needed.toList(),
                jniEntrypoints = jni,
                exportedSymbols = exported.toList(),
                importedSymbols = imported.toList(),
                hasDebugSymbols = hasDebug,
                sections = cleanSectionNames,
                isStructuredParse = true
            )
        }

        // Bounded fallback when section table lies beyond the 2 MB slice or is stripped
        val tokens = extractPrintableStrings(bytes, minLen = 5, maxTokens = 4000)
        val needed = tokens.filter { it.matches(SO_LIB_NAME_REGEX) }.distinct().take(40)
        val jni = tokens.filter { it == "JNI_OnLoad" || it == "JNI_OnUnload" || it.startsWith("Java_") }.distinct().take(80)
        val exported = tokens.filter { it.startsWith("_Z") || it.startsWith("Java_") || it.contains("JNI_") || it.startsWith("il2cpp_") || it.startsWith("Dart_") }.distinct().take(150)
        val knownSec = tokens.filter { it in setOf(".text", ".rodata", ".data", ".bss", ".dynsym", ".dynstr", ".dynamic", ".debug_info", ".symtab") }.distinct()

        return ElfInspection(
            architecture = arch,
            abiName = abi,
            elfClass = if (is64) "ELF64" else "ELF32",
            endianness = if (isLittle) "Little Endian" else "Big Endian",
            fileType = fileType,
            programHeaderCount = validPhCount,
            sectionHeaderCount = eShnum,
            soname = null,
            neededLibraries = needed,
            jniEntrypoints = jni,
            exportedSymbols = exported,
            importedSymbols = emptyList(),
            hasDebugSymbols = tokens.any { it.startsWith(".debug_") || it == ".symtab" },
            sections = knownSec,
            isStructuredParse = false
        )
    }

    private fun readCString(bytes: ByteArray, tableOff: Long, tableSize: Long, relOff: Int): String {
        if (tableOff < 0 || tableSize <= 0 || relOff < 0) return ""
        val start = tableOff + relOff
        val tableEnd = minOf(tableOff + tableSize, bytes.size.toLong())
        if (start >= tableEnd) return ""
        var end = start.toInt()
        val maxEnd = minOf(tableEnd.toInt(), start.toInt() + 256)
        while (end < maxEnd && bytes[end] != 0.toByte()) end++
        return String(bytes, start.toInt(), end - start.toInt(), Charsets.US_ASCII)
    }

    private fun extractPrintableStrings(bytes: ByteArray, minLen: Int, maxTokens: Int): List<String> {
        val result = ArrayList<String>(256)
        val current = StringBuilder(48)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) {
                if (current.length < 120) current.append(c.toChar())
            } else {
                if (current.length >= minLen) {
                    result.add(current.toString())
                    if (result.size >= maxTokens) return result
                }
                current.setLength(0)
            }
        }
        return result
    }

    private data class SectionHdr(
        val nameOff: Int,
        val type: Int,
        val offset: Long,
        val size: Long,
        val link: Int,
        val entsize: Long
    )

    companion object {
        private const val SHT_DYNAMIC = 6
        private const val SHT_DYNSYM = 11
        private const val MAX_ELF_READ_BYTES = 2 * 1024 * 1024 // 2 MB cap keeps low-memory safety while fitting full section tables
        private val SO_LIB_NAME_REGEX = Regex("""[A-Za-z0-9._+-]+\.so(\.\d+)*""")
    }
}
