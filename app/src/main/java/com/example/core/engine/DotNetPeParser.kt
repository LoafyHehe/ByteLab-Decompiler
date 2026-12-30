package com.example.core.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Full ECMA-335 PE32/PE32+ & .NET CLR Metadata + CIL-to-C# Pseudocode Parser.
 *
 * - Distinguishes managed .NET/C# assemblies (CLI runtime header + BSJB metadata)
 *   from unmanaged C/C++ Win32 PE binaries (reports architecture, subsystem, imports,
 *   exports, and sections honestly without fabricating C++ source bodies).
 * - Decodes #~, #Strings, #US (UTF-16LE user strings), and #Blob type/method signatures.
 * - Decompiles CIL Tiny/Fat method bodies using a symbolic evaluation stack into readable C#.
 */
class DotNetPeParser {

    data class PeSection(
        val name: String,
        val virtualSize: Int,
        val virtualAddress: Int,
        val rawSize: Int,
        val rawPointer: Int,
        val characteristics: Int
    )

    data class DotNetFieldInfo(
        val token: Int,
        val flags: Int,
        val name: String,
        val typeName: String,
        val isStatic: Boolean,
        val isLiteral: Boolean,
        val constantValue: String? = null
    )

    data class DotNetParamInfo(
        val sequence: Int,
        val flags: Int,
        val name: String
    )

    data class DotNetMethodInfo(
        val token: Int,
        val rowIndex: Int,
        val rva: Int,
        val flags: Int,
        val implFlags: Int,
        val name: String,
        val returnType: String,
        val params: List<Pair<String, String>>,
        val isStatic: Boolean,
        val customAttributes: List<String> = emptyList()
    )

    data class DotNetPropertyInfo(
        val token: Int,
        val name: String,
        val typeName: String,
        val getterToken: Int? = null,
        val setterToken: Int? = null,
        val customAttributes: List<String> = emptyList()
    )

    data class DotNetTypeInfo(
        val rowIndex: Int,
        val token: Int,
        val flags: Int,
        val namespace: String,
        val name: String,
        val fullName: String,
        val baseTypeName: String,
        val isInterface: Boolean,
        val isEnum: Boolean,
        val isValueType: Boolean,
        val fields: List<DotNetFieldInfo>,
        val methods: List<DotNetMethodInfo>,
        val properties: List<DotNetPropertyInfo> = emptyList(),
        val customAttributes: List<String> = emptyList()
    ) {
        val isCompilerGenerated: Boolean
            get() = name.startsWith("<") || name.startsWith("<>") || namespace.startsWith("System.") && false
    }

    data class PeInspectionResult(
        val isValidPe: Boolean,
        val isPe32Plus: Boolean,
        val isDll: Boolean,
        val machineLabel: String,
        val subsystemLabel: String,
        val sections: List<PeSection>,
        val importedDlls: List<String>,
        val exportedSymbols: List<String>,
        val isManagedDotNet: Boolean,
        val clrVersion: String,
        val assemblyName: String,
        val assemblyVersion: String,
        val entryPointToken: Int,
        val streamNames: List<String>,
        val referencedAssemblies: List<String>,
        val types: List<DotNetTypeInfo>,
        val printableStrings: List<String>,
        val diagnostics: List<String> = emptyList(),
        val hasCliDirectory: Boolean = false
    )

    class PreparedAssembly internal constructor(
        val bytes: ByteArray,
        val parsed: PeInspectionResult,
        internal val rvaToOffset: (Int) -> Int,
        internal val tokenResolver: TokenResolver?
    )

    private data class StreamSlice(val name: String, val offset: Int, val size: Int)

    private data class RawTypeDef(
        val flags: Int,
        val nameIdx: Int,
        val nsIdx: Int,
        val extendsCoded: Int,
        val fieldList: Int,
        val methodList: Int
    )

    private data class RawField(val flags: Int, val nameIdx: Int, val sigIdx: Int)

    private data class RawMethodDef(
        val rva: Int,
        val implFlags: Int,
        val flags: Int,
        val nameIdx: Int,
        val sigIdx: Int,
        val paramList: Int
    )

    private data class RawParam(val flags: Int, val sequence: Int, val nameIdx: Int)

    private data class RawTypeRef(val scopeCoded: Int, val nameIdx: Int, val nsIdx: Int)

    private data class RawMemberRef(val classCoded: Int, val nameIdx: Int, val sigIdx: Int)

    private data class RawConstant(val typeCode: Int, val parentCoded: Int, val valueBlobIdx: Int)

    private data class RawCustomAttr(val parentCoded: Int, val typeCoded: Int, val valueBlobIdx: Int)

    private data class RawPropertyMap(val parentTypeRow: Int, val propertyList: Int)

    private data class RawProperty(val flags: Int, val nameIdx: Int, val sigIdx: Int)

    private data class RawMethodSemantics(val semantics: Int, val methodRow: Int, val associationCoded: Int)

    private data class RawMethodSpec(val methodCoded: Int, val instBlobIdx: Int)

    fun isPeBinary(bytes: ByteArray): Boolean =
        bytes.size >= 64 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()

    fun isPeFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 64) return false
        return runCatching {
            val head = ByteArray(2)
            file.inputStream().use { it.read(head) == 2 } &&
                head[0] == 'M'.code.toByte() && head[1] == 'Z'.code.toByte()
        }.getOrDefault(false)
    }

    fun parseBoundedFile(file: File, maxBytes: Int = MAX_PE_INSPECT_BYTES): PeInspectionResult {
        val len = file.length().coerceAtMost(maxBytes.toLong()).toInt()
        val bytes = ByteArray(len)
        file.inputStream().use { input ->
            var off = 0
            while (off < len) {
                val read = input.read(bytes, off, len - off)
                if (read <= 0) break
                off += read
            }
            return parseBytes(if (off == len) bytes else bytes.copyOf(off))
        }
    }

    fun parseBytes(bytes: ByteArray): PeInspectionResult =
        parseBytesInternal(bytes, buildResolver = false).parsed

    fun prepareAssembly(bytes: ByteArray): PreparedAssembly =
        parseBytesInternal(bytes, buildResolver = true)

    private fun parseBytesInternal(bytes: ByteArray, buildResolver: Boolean): PreparedAssembly {
        if (!isPeBinary(bytes)) {
            val res = PeInspectionResult(
                isValidPe = false, isPe32Plus = false, isDll = false,
                machineLabel = "Not a PE binary", subsystemLabel = "Unknown",
                sections = emptyList(), importedDlls = emptyList(), exportedSymbols = emptyList(),
                isManagedDotNet = false, clrVersion = "", assemblyName = "", assemblyVersion = "",
                entryPointToken = 0, streamNames = emptyList(), referencedAssemblies = emptyList(),
                types = emptyList(), printableStrings = emptyList(),
                diagnostics = listOf("Missing MZ DOS signature.")
            )
            return PreparedAssembly(bytes, res, { -1 }, null)
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val peOff = buf.getInt(0x3C)
        if (peOff < 0 || peOff + 24 > bytes.size ||
            bytes[peOff] != 'P'.code.toByte() || bytes[peOff + 1] != 'E'.code.toByte() ||
            bytes[peOff + 2] != 0.toByte() || bytes[peOff + 3] != 0.toByte()
        ) {
            val res = PeInspectionResult(
                isValidPe = false, isPe32Plus = false, isDll = false,
                machineLabel = "DOS Stub / Invalid PE", subsystemLabel = "Unknown",
                sections = emptyList(), importedDlls = emptyList(), exportedSymbols = emptyList(),
                isManagedDotNet = false, clrVersion = "", assemblyName = "", assemblyVersion = "",
                entryPointToken = 0, streamNames = emptyList(), referencedAssemblies = emptyList(),
                types = emptyList(), printableStrings = emptyList(),
                diagnostics = listOf("Invalid PE\\0\\0 signature at offset 0x${Integer.toHexString(peOff)}.")
            )
            return PreparedAssembly(bytes, res, { -1 }, null)
        }

        val machine = buf.getShort(peOff + 4).toInt() and 0xFFFF
        val numSections = (buf.getShort(peOff + 6).toInt() and 0xFFFF).coerceAtMost(64)
        val optHdrSize = buf.getShort(peOff + 20).toInt() and 0xFFFF
        val characteristics = buf.getShort(peOff + 22).toInt() and 0xFFFF
        val isDll = (characteristics and 0x2000) != 0

        val machineLabel = when (machine) {
            0x014C -> "x86 (32-bit / AnyCPU)"
            0x8664 -> "x86_64 (AMD64)"
            0xAA64 -> "ARM64 (AArch64)"
            0x01C0, 0x01C4 -> "ARM (Thumb-2)"
            else -> "Machine 0x${machine.toString(16).uppercase()}"
        }

        val optOff = peOff + 24
        val optMagic = if (optOff + 2 <= bytes.size) buf.getShort(optOff).toInt() and 0xFFFF else 0
        val isPe32Plus = optMagic == 0x20B
        val subsystem = if (optOff + 70 <= bytes.size) buf.getShort(optOff + 68).toInt() and 0xFFFF else 0
        val subsystemLabel = when (subsystem) {
            1 -> "Native / Driver"
            2 -> "Windows GUI"
            3 -> "Windows Console"
            9 -> "Windows CE GUI"
            10 -> "EFI Application"
            else -> if (isDll) "Dynamic-Link Library (DLL)" else "Subsystem $subsystem"
        }

        // Section table starts right after Optional Header
        val secTableOff = optOff + optHdrSize
        val sections = ArrayList<PeSection>(numSections)
        for (i in 0 until numSections) {
            val sOff = secTableOff + i * 40
            if (sOff + 40 > bytes.size) break
            val secName = String(bytes, sOff, 8, Charsets.US_ASCII).trimEnd('\u0000')
            sections.add(
                PeSection(
                    name = secName.ifBlank { ".sec$i" },
                    virtualSize = buf.getInt(sOff + 8),
                    virtualAddress = buf.getInt(sOff + 12),
                    rawSize = buf.getInt(sOff + 16),
                    rawPointer = buf.getInt(sOff + 20),
                    characteristics = buf.getInt(sOff + 36)
                )
            )
        }

        fun rvaToOffset(rva: Int): Int {
            if (rva <= 0) return -1
            for (s in sections) {
                val span = max(s.virtualSize, s.rawSize)
                if (rva >= s.virtualAddress && rva < s.virtualAddress + span) {
                    val fileOff = s.rawPointer + (rva - s.virtualAddress)
                    if (fileOff in bytes.indices) return fileOff
                }
            }
            return if (rva in bytes.indices) rva else -1
        }

        val ddCountOff = optOff + if (isPe32Plus) 108 else 92
        val ddOff = optOff + if (isPe32Plus) 112 else 96
        val numDirs = if (ddCountOff + 4 <= bytes.size) buf.getInt(ddCountOff).coerceIn(0, 16) else 0

        fun readDataDir(index: Int): Pair<Int, Int> {
            if (index >= numDirs || ddOff + (index + 1) * 8 > bytes.size) return 0 to 0
            return buf.getInt(ddOff + index * 8) to buf.getInt(ddOff + index * 8 + 4)
        }

        val (exportRva, exportSize) = readDataDir(0)
        val (importRva, importSize) = readDataDir(1)
        val (cliRva, cliSize) = readDataDir(14)

        val importedDlls = parseImports(bytes, buf, importRva, importSize, ::rvaToOffset)
        val exportedSymbols = parseExports(bytes, buf, exportRva, exportSize, ::rvaToOffset)

        val printable = extractPrintableStrings(bytes, minLen = 5, limit = 80)

        // Locate CLI Runtime Header and BSJB metadata
        val hasCliDirectory = cliRva > 0 && cliSize >= 16
        val cliOff = if (hasCliDirectory) rvaToOffset(cliRva) else -1
        val metaRva = if (cliOff >= 0 && cliOff + 16 <= bytes.size) buf.getInt(cliOff + 8) else 0
        val entryPointTok = if (cliOff >= 0 && cliOff + 24 <= bytes.size) buf.getInt(cliOff + 20) else 0
        val bsjbOff = when {
            metaRva > 0 -> rvaToOffset(metaRva).takeIf {
                it >= 0 && it + 16 <= bytes.size && matchesBsjb(bytes, it)
            } ?: findBytes(bytes, BSJB_MAGIC)
            else -> findBytes(bytes, BSJB_MAGIC)
        }

        if (bsjbOff < 0 || bsjbOff + 16 > bytes.size) {
            val missingNotes = if (hasCliDirectory) {
                listOf(
                    "CLR DataDirectory[14] present (RVA=0x${Integer.toHexString(cliRva)}, " +
                        "metaRVA=0x${Integer.toHexString(metaRva)}), but BSJB metadata was not within the ${bytes.size}-byte inspected slice."
                )
            } else {
                emptyList()
            }
            val res = PeInspectionResult(
                isValidPe = true,
                isPe32Plus = isPe32Plus,
                isDll = isDll,
                machineLabel = machineLabel,
                subsystemLabel = subsystemLabel,
                sections = sections,
                importedDlls = importedDlls,
                exportedSymbols = exportedSymbols,
                isManagedDotNet = false,
                clrVersion = "",
                assemblyName = "",
                assemblyVersion = "",
                entryPointToken = 0,
                streamNames = emptyList(),
                referencedAssemblies = emptyList(),
                types = emptyList(),
                printableStrings = printable,
                diagnostics = missingNotes,
                hasCliDirectory = hasCliDirectory
            )
            return PreparedAssembly(bytes, res, ::rvaToOffset, null)
        }

        return parseManagedMetadata(
            bytes = bytes,
            buf = buf,
            bsjbOff = bsjbOff,
            isPe32Plus = isPe32Plus,
            isDll = isDll,
            machineLabel = machineLabel,
            subsystemLabel = subsystemLabel,
            sections = sections,
            importedDlls = importedDlls,
            exportedSymbols = exportedSymbols,
            entryPointToken = entryPointTok,
            printableStrings = printable,
            hasCliDirectory = hasCliDirectory || metaRva > 0,
            buildResolver = buildResolver,
            rvaToOffset = ::rvaToOffset
        )
    }

    private fun parseImports(
        bytes: ByteArray,
        buf: ByteBuffer,
        importRva: Int,
        importSize: Int,
        rvaToOffset: (Int) -> Int
    ): List<String> {
        if (importRva <= 0 || importSize <= 0) return emptyList()
        val startOff = rvaToOffset(importRva)
        if (startOff < 0) return emptyList()
        val out = ArrayList<String>(16)
        var cursor = startOff
        var count = 0
        while (cursor + 20 <= bytes.size && count < 64) {
            val origFirstThunk = buf.getInt(cursor)
            val nameRva = buf.getInt(cursor + 12)
            val firstThunk = buf.getInt(cursor + 16)
            if (origFirstThunk == 0 && nameRva == 0 && firstThunk == 0) break
            val nameOff = rvaToOffset(nameRva)
            if (nameOff in bytes.indices) {
                val dllName = readNullAscii(bytes, nameOff, 128)
                if (dllName.isNotBlank()) out.add(dllName)
            }
            cursor += 20
            count++
        }
        return out
    }

    private fun parseExports(
        bytes: ByteArray,
        buf: ByteBuffer,
        exportRva: Int,
        exportSize: Int,
        rvaToOffset: (Int) -> Int
    ): List<String> {
        if (exportRva <= 0 || exportSize <= 0) return emptyList()
        val expOff = rvaToOffset(exportRva)
        if (expOff < 0 || expOff + 40 > bytes.size) return emptyList()
        val numNames = buf.getInt(expOff + 24).coerceIn(0, 256)
        val addrOfNamesRva = buf.getInt(expOff + 32)
        val namesOff = rvaToOffset(addrOfNamesRva)
        if (namesOff < 0) return emptyList()
        val out = ArrayList<String>(numNames)
        for (i in 0 until numNames) {
            val p = namesOff + i * 4
            if (p + 4 > bytes.size) break
            val symNameOff = rvaToOffset(buf.getInt(p))
            if (symNameOff in bytes.indices) {
                val sym = readNullAscii(bytes, symNameOff, 160)
                if (sym.isNotBlank()) out.add(sym)
            }
        }
        return out
    }

    private fun parseManagedMetadata(
        bytes: ByteArray,
        buf: ByteBuffer,
        bsjbOff: Int,
        isPe32Plus: Boolean,
        isDll: Boolean,
        machineLabel: String,
        subsystemLabel: String,
        sections: List<PeSection>,
        importedDlls: List<String>,
        exportedSymbols: List<String>,
        entryPointToken: Int,
        printableStrings: List<String>,
        hasCliDirectory: Boolean,
        buildResolver: Boolean,
        rvaToOffset: (Int) -> Int
    ): PreparedAssembly {
        val verLen = buf.getInt(bsjbOff + 12).coerceIn(0, 128)
        val clrVersion = if (bsjbOff + 16 + verLen <= bytes.size && verLen > 0) {
            String(bytes, bsjbOff + 16, verLen, Charsets.UTF_8).trimEnd('\u0000')
        } else "CLR"
        val alignedVer = (verLen + 3) and 3.inv()
        var pos = bsjbOff + 16 + alignedVer
        val streams = ArrayList<StreamSlice>()
        if (pos + 4 <= bytes.size) {
            val streamCount = (buf.getShort(pos + 2).toInt() and 0xFFFF).coerceAtMost(16)
            pos += 4
            repeat(streamCount) {
                if (pos + 8 > bytes.size) return@repeat
                val relOff = buf.getInt(pos)
                val size = buf.getInt(pos + 4)
                pos += 8
                val nameStart = pos
                while (pos < bytes.size && bytes[pos] != 0.toByte() && pos - nameStart < 32) pos++
                val sName = String(bytes, nameStart, pos - nameStart, Charsets.US_ASCII)
                pos++ // skip NUL
                while ((pos - bsjbOff) % 4 != 0 && pos < bytes.size) pos++
                streams.add(StreamSlice(sName, bsjbOff + relOff, size))
            }
        }

        val tablesStream = streams.firstOrNull { it.name == "#~" || it.name == "#-" }
        val stringsStream = streams.firstOrNull { it.name == "#Strings" }
        val blobStream = streams.firstOrNull { it.name == "#Blob" }
        val usStream = streams.firstOrNull { it.name == "#US" }

        if (tablesStream == null || tablesStream.offset < 0 || tablesStream.offset + 24 > bytes.size) {
            val res = PeInspectionResult(
                isValidPe = true, isPe32Plus = isPe32Plus, isDll = isDll,
                machineLabel = machineLabel, subsystemLabel = subsystemLabel,
                sections = sections, importedDlls = importedDlls, exportedSymbols = exportedSymbols,
                isManagedDotNet = true, clrVersion = clrVersion,
                assemblyName = "", assemblyVersion = "", entryPointToken = entryPointToken,
                streamNames = streams.map { it.name },
                referencedAssemblies = emptyList(), types = emptyList(),
                printableStrings = printableStrings,
                diagnostics = listOf("BSJB metadata found, but #~ tables stream is missing or outside inspected slice."),
                hasCliDirectory = true
            )
            return PreparedAssembly(bytes, res, rvaToOffset, null)
        }

        fun getStr(idx: Int): String {
            if (stringsStream == null || idx <= 0) return ""
            val start = stringsStream.offset + idx
            if (start !in bytes.indices) return ""
            var end = start
            val limit = minOf(bytes.size, stringsStream.offset + stringsStream.size)
            while (end < limit && bytes[end] != 0.toByte()) end++
            return String(bytes, start, end - start, Charsets.UTF_8)
        }

        val tOff = tablesStream.offset
        val heapSizes = bytes[tOff + 6].toInt() and 0xFF
        val strSize = if ((heapSizes and 0x01) != 0) 4 else 2
        val guidSize = if ((heapSizes and 0x02) != 0) 4 else 2
        val blobSize = if ((heapSizes and 0x04) != 0) 4 else 2

        val validMask = buf.getLong(tOff + 8)
        val rowCounts = IntArray(64)
        var cursor = tOff + 24
        for (tbl in 0 until 64) {
            if (((validMask ushr tbl) and 1L) != 0L) {
                if (cursor + 4 > bytes.size) break
                rowCounts[tbl] = buf.getInt(cursor).coerceAtLeast(0)
                cursor += 4
            }
        }

        fun simpleSize(tbl: Int): Int = if (rowCounts[tbl] < 65536) 2 else 4
        fun codedSize(tagBits: Int, vararg tables: Int): Int {
            val maxRows = tables.maxOfOrNull { rowCounts[it] } ?: 0
            val threshold = 1 shl (16 - tagBits)
            return if (maxRows < threshold) 2 else 4
        }

        fun readUInt(off: Int, width: Int): Int {
            if (off + width > bytes.size) return 0
            return if (width == 2) buf.getShort(off).toInt() and 0xFFFF else buf.getInt(off)
        }

        val szTypeDefOrRef = codedSize(2, 0x02, 0x01, 0x1B)
        val szHasConstant = codedSize(2, 0x04, 0x08, 0x17)
        val szHasCustomAttr = codedSize(5, 0x06, 0x04, 0x01, 0x02, 0x08, 0x09, 0x0A, 0x00, 0x0E, 0x17, 0x14, 0x11, 0x1A, 0x1B, 0x20, 0x23, 0x26, 0x27, 0x28)
        val szHasFieldMarshal = codedSize(1, 0x04, 0x08)
        val szHasDeclSecurity = codedSize(2, 0x02, 0x06, 0x20)
        val szMemberRefParent = codedSize(3, 0x02, 0x01, 0x1A, 0x06, 0x1B)
        val szHasSemantics = codedSize(1, 0x14, 0x17)
        val szMethodDefOrRef = codedSize(1, 0x06, 0x0A)
        val szMemberForwarded = codedSize(1, 0x04, 0x06)
        val szImplementation = codedSize(2, 0x26, 0x23, 0x27)
        val szCustomAttrType = codedSize(3, 0x06, 0x0A)
        val szResolutionScope = codedSize(2, 0x00, 0x1A, 0x23, 0x01)
        val szTypeOrMethodDef = codedSize(1, 0x02, 0x06)

        val rawTypeRefs = ArrayList<RawTypeRef>(rowCounts[0x01].coerceAtMost(2000))
        val rawTypeDefs = ArrayList<RawTypeDef>(rowCounts[0x02].coerceAtMost(4000))
        val rawFields = ArrayList<RawField>(rowCounts[0x04].coerceAtMost(8000))
        val rawMethods = ArrayList<RawMethodDef>(rowCounts[0x06].coerceAtMost(12000))
        val rawParams = ArrayList<RawParam>(rowCounts[0x08].coerceAtMost(16000))
        val rawMemberRefs = ArrayList<RawMemberRef>(rowCounts[0x0A].coerceAtMost(8000))
        val rawConstants = ArrayList<RawConstant>(rowCounts[0x0B].coerceAtMost(8000))
        val rawCustomAttrs = ArrayList<RawCustomAttr>(rowCounts[0x0C].coerceAtMost(12000))
        val rawPropMaps = ArrayList<RawPropertyMap>(rowCounts[0x15].coerceAtMost(4000))
        val rawProperties = ArrayList<RawProperty>(rowCounts[0x17].coerceAtMost(8000))
        val rawMethodSemantics = ArrayList<RawMethodSemantics>(rowCounts[0x18].coerceAtMost(12000))
        val rawMethodSpecs = ArrayList<RawMethodSpec>(rowCounts[0x2B].coerceAtMost(4000))
        var assemblyName = ""
        var assemblyVersion = ""
        val refAssemblies = ArrayList<String>()

        fun rowSizeFor(tbl: Int): Int = when (tbl) {
            0x00 -> 2 + strSize + guidSize * 3
            0x01 -> szResolutionScope + strSize * 2
            0x02 -> 4 + strSize * 2 + szTypeDefOrRef + simpleSize(0x04) + simpleSize(0x06)
            0x03 -> simpleSize(0x04)
            0x04 -> 2 + strSize + blobSize
            0x05 -> simpleSize(0x06)
            0x06 -> 4 + 2 + 2 + strSize + blobSize + simpleSize(0x08)
            0x07 -> simpleSize(0x08)
            0x08 -> 2 + 2 + strSize
            0x09 -> simpleSize(0x02) + szTypeDefOrRef
            0x0A -> szMemberRefParent + strSize + blobSize
            0x0B -> 2 + szHasConstant + blobSize
            0x0C -> szHasCustomAttr + szCustomAttrType + blobSize
            0x0D -> szHasFieldMarshal + blobSize
            0x0E -> 2 + szHasDeclSecurity + blobSize
            0x0F -> 2 + 4 + simpleSize(0x02)
            0x10 -> 4 + simpleSize(0x04)
            0x11 -> blobSize
            0x12 -> simpleSize(0x02) + simpleSize(0x14)
            0x13 -> simpleSize(0x14)
            0x14 -> 2 + strSize + szTypeDefOrRef
            0x15 -> simpleSize(0x02) + simpleSize(0x17)
            0x16 -> simpleSize(0x17)
            0x17 -> 2 + strSize + blobSize
            0x18 -> 2 + simpleSize(0x06) + szHasSemantics
            0x19 -> simpleSize(0x02) + szMethodDefOrRef * 2
            0x1A -> strSize
            0x1B -> blobSize
            0x1C -> 2 + szMemberForwarded + strSize + simpleSize(0x1A)
            0x1D -> 4 + simpleSize(0x04)
            0x1E -> 8
            0x1F -> 4
            0x20 -> 4 + 8 + 4 + blobSize + strSize * 2
            0x21 -> 4
            0x22 -> 12
            0x23 -> 8 + 4 + blobSize + strSize * 2 + blobSize
            0x24 -> 4 + simpleSize(0x23)
            0x25 -> 12 + simpleSize(0x23)
            0x26 -> 4 + strSize + blobSize
            0x27 -> 4 + 4 + strSize * 2 + szImplementation
            0x28 -> 4 + 4 + strSize + szImplementation
            0x29 -> simpleSize(0x02) * 2
            0x2A -> 2 + 2 + szTypeOrMethodDef + strSize
            0x2B -> szMethodDefOrRef + blobSize
            0x2C -> simpleSize(0x2A) + szTypeDefOrRef
            else -> 0
        }

        val tablesEnd = minOf(bytes.size, tOff + tablesStream.size)
        for (tbl in 0 until 64) {
            val rows = rowCounts[tbl]
            if (rows == 0) continue
            val rSize = rowSizeFor(tbl)
            if (rSize <= 0) break
            val maxReadable = minOf(rows, (tablesEnd - cursor) / rSize)
            if (maxReadable < 0) break

            for (r in 0 until maxReadable) {
                val p = cursor + r * rSize
                when (tbl) {
                    0x01 -> {
                        val scope = readUInt(p, szResolutionScope)
                        val name = readUInt(p + szResolutionScope, strSize)
                        val ns = readUInt(p + szResolutionScope + strSize, strSize)
                        if (rawTypeRefs.size < 2000) rawTypeRefs.add(RawTypeRef(scope, name, ns))
                    }
                    0x02 -> {
                        val flags = buf.getInt(p)
                        val name = readUInt(p + 4, strSize)
                        val ns = readUInt(p + 4 + strSize, strSize)
                        val ext = readUInt(p + 4 + strSize * 2, szTypeDefOrRef)
                        val fList = readUInt(p + 4 + strSize * 2 + szTypeDefOrRef, simpleSize(0x04))
                        val mList = readUInt(p + 4 + strSize * 2 + szTypeDefOrRef + simpleSize(0x04), simpleSize(0x06))
                        if (rawTypeDefs.size < 4000) rawTypeDefs.add(RawTypeDef(flags, name, ns, ext, fList, mList))
                    }
                    0x04 -> {
                        val flags = buf.getShort(p).toInt() and 0xFFFF
                        val name = readUInt(p + 2, strSize)
                        val sig = readUInt(p + 2 + strSize, blobSize)
                        if (rawFields.size < 8000) rawFields.add(RawField(flags, name, sig))
                    }
                    0x06 -> {
                        val rva = buf.getInt(p)
                        val impl = buf.getShort(p + 4).toInt() and 0xFFFF
                        val flags = buf.getShort(p + 6).toInt() and 0xFFFF
                        val name = readUInt(p + 8, strSize)
                        val sig = readUInt(p + 8 + strSize, blobSize)
                        val pList = readUInt(p + 8 + strSize + blobSize, simpleSize(0x08))
                        if (rawMethods.size < 12000) rawMethods.add(RawMethodDef(rva, impl, flags, name, sig, pList))
                    }
                    0x08 -> {
                        val flags = buf.getShort(p).toInt() and 0xFFFF
                        val seq = buf.getShort(p + 2).toInt() and 0xFFFF
                        val name = readUInt(p + 4, strSize)
                        if (rawParams.size < 16000) rawParams.add(RawParam(flags, seq, name))
                    }
                    0x0A -> {
                        val parent = readUInt(p, szMemberRefParent)
                        val name = readUInt(p + szMemberRefParent, strSize)
                        val sig = readUInt(p + szMemberRefParent + strSize, blobSize)
                        if (rawMemberRefs.size < 8000) rawMemberRefs.add(RawMemberRef(parent, name, sig))
                    }
                    0x0B -> {
                        val typeCode = bytes[p].toInt() and 0xFF
                        val parent = readUInt(p + 2, szHasConstant)
                        val valBlob = readUInt(p + 2 + szHasConstant, blobSize)
                        if (rawConstants.size < 8000) rawConstants.add(RawConstant(typeCode, parent, valBlob))
                    }
                    0x0C -> {
                        val parent = readUInt(p, szHasCustomAttr)
                        val type = readUInt(p + szHasCustomAttr, szCustomAttrType)
                        val valBlob = readUInt(p + szHasCustomAttr + szCustomAttrType, blobSize)
                        if (rawCustomAttrs.size < 12000) rawCustomAttrs.add(RawCustomAttr(parent, type, valBlob))
                    }
                    0x15 -> {
                        val parentType = readUInt(p, simpleSize(0x02))
                        val propList = readUInt(p + simpleSize(0x02), simpleSize(0x17))
                        if (rawPropMaps.size < 4000) rawPropMaps.add(RawPropertyMap(parentType, propList))
                    }
                    0x17 -> {
                        val flags = buf.getShort(p).toInt() and 0xFFFF
                        val name = readUInt(p + 2, strSize)
                        val sig = readUInt(p + 2 + strSize, blobSize)
                        if (rawProperties.size < 8000) rawProperties.add(RawProperty(flags, name, sig))
                    }
                    0x18 -> {
                        val sem = buf.getShort(p).toInt() and 0xFFFF
                        val methodRow = readUInt(p + 2, simpleSize(0x06))
                        val assoc = readUInt(p + 2 + simpleSize(0x06), szHasSemantics)
                        if (rawMethodSemantics.size < 12000) rawMethodSemantics.add(RawMethodSemantics(sem, methodRow, assoc))
                    }
                    0x20 -> {
                        val maj = buf.getShort(p + 4).toInt() and 0xFFFF
                        val min = buf.getShort(p + 6).toInt() and 0xFFFF
                        val bld = buf.getShort(p + 8).toInt() and 0xFFFF
                        val rev = buf.getShort(p + 10).toInt() and 0xFFFF
                        assemblyVersion = "$maj.$min.$bld.$rev"
                        assemblyName = getStr(readUInt(p + 16 + blobSize, strSize))
                    }
                    0x23 -> {
                        val maj = buf.getShort(p).toInt() and 0xFFFF
                        val min = buf.getShort(p + 2).toInt() and 0xFFFF
                        val bld = buf.getShort(p + 4).toInt() and 0xFFFF
                        val rev = buf.getShort(p + 6).toInt() and 0xFFFF
                        val rName = getStr(readUInt(p + 12 + blobSize, strSize))
                        if (rName.isNotBlank() && refAssemblies.size < 64) {
                            refAssemblies.add("$rName v$maj.$min.$bld.$rev")
                        }
                    }
                    0x2B -> {
                        val meth = readUInt(p, szMethodDefOrRef)
                        val inst = readUInt(p + szMethodDefOrRef, blobSize)
                        if (rawMethodSpecs.size < 4000) rawMethodSpecs.add(RawMethodSpec(meth, inst))
                    }
                }
            }
            cursor += rows * rSize
        }

        fun resolveTypeDefOrRefName(coded: Int): String {
            if (coded == 0) return ""
            val tag = coded and 0x03
            val row = coded ushr 2
            if (row <= 0) return ""
            return when (tag) {
                0 -> rawTypeDefs.getOrNull(row - 1)?.let { td ->
                    val n = getStr(td.nameIdx)
                    val ns = getStr(td.nsIdx)
                    if (ns.isNotBlank()) "$ns.$n" else n
                }.orEmpty()
                1 -> rawTypeRefs.getOrNull(row - 1)?.let { tr ->
                    val n = getStr(tr.nameIdx)
                    val ns = getStr(tr.nsIdx)
                    if (ns.isNotBlank()) "$ns.$n" else n
                }.orEmpty()
                else -> "TypeSpec#$row"
            }
        }

        val blobHelper = BlobSigReader(bytes, blobStream, ::resolveTypeDefOrRefName)

        // Decode Constant table values for fields (0x04 -> HasConstant tag 0)
        val fieldConstants = HashMap<Int, String>()
        for (rc in rawConstants) {
            val tag = rc.parentCoded and 0x03
            val row = rc.parentCoded ushr 2
            if (tag == 0 && row > 0) {
                val decoded = blobHelper.readConstantValue(rc.typeCode, rc.valueBlobIdx)
                if (decoded != null) fieldConstants[0x04000000 or row] = decoded
            }
        }

        // Map CustomAttributes (HasCustomAttribute tag: 0=MethodDef, 1=Field, 2=TypeRef, 3=TypeDef, 9=Property)
        val customAttrsByToken = HashMap<Int, MutableList<String>>()
        for (ca in rawCustomAttrs) {
            val pTag = ca.parentCoded and 0x1F
            val pRow = ca.parentCoded ushr 5
            val targetToken = when (pTag) {
                0 -> 0x06000000 or pRow
                1 -> 0x04000000 or pRow
                3 -> 0x02000000 or pRow
                9 -> 0x17000000 or pRow
                else -> 0
            }
            if (targetToken != 0) {
                val cTag = ca.typeCoded and 0x07
                val cRow = ca.typeCoded ushr 3
                val attrTypeName = when (cTag) {
                    2 -> { // MethodDef -> owning TypeDef name
                        val mRow = cRow - 1
                        val ownerIdx = rawTypeDefs.indices.lastOrNull { rawTypeDefs[it].methodList - 1 <= mRow }
                        if (ownerIdx != null) getStr(rawTypeDefs[ownerIdx].nameIdx) else "Attribute"
                    }
                    3 -> { // MemberRef -> parent TypeRef/TypeDef name
                        val rm = rawMemberRefs.getOrNull(cRow - 1)
                        val mTag = (rm?.classCoded ?: 0) and 0x07
                        val mRow = (rm?.classCoded ?: 0) ushr 3
                        when (mTag) {
                            0 -> rawTypeDefs.getOrNull(mRow - 1)?.let { getStr(it.nameIdx) }
                            1 -> rawTypeRefs.getOrNull(mRow - 1)?.let { getStr(it.nameIdx) }
                            else -> null
                        } ?: "Attribute"
                    }
                    else -> "Attribute"
                }.removeSuffix("Attribute").ifBlank { "Attribute" }
                val list = customAttrsByToken.getOrPut(targetToken) { ArrayList(2) }
                if (list.size < 6 && attrTypeName !in list) list.add(attrTypeName)
            }
        }

        // Map MethodSemantics for properties (HasSemantics tag 1 = Property 0x17)
        val getterByPropRow = HashMap<Int, Int>()
        val setterByPropRow = HashMap<Int, Int>()
        for (ms in rawMethodSemantics) {
            if ((ms.associationCoded and 0x01) == 1) {
                val propRow = ms.associationCoded ushr 1
                val methodTok = 0x06000000 or ms.methodRow
                if ((ms.semantics and 0x0002) != 0) getterByPropRow[propRow] = methodTok
                if ((ms.semantics and 0x0001) != 0) setterByPropRow[propRow] = methodTok
            }
        }
        val propsByTypeRow = HashMap<Int, List<DotNetPropertyInfo>>()
        for (idx in rawPropMaps.indices) {
            val pm = rawPropMaps[idx]
            val pStart = (pm.propertyList - 1).coerceAtLeast(0)
            val pEnd = if (idx + 1 < rawPropMaps.size) {
                (rawPropMaps[idx + 1].propertyList - 1).coerceIn(pStart, rawProperties.size)
            } else rawProperties.size
            val props = ArrayList<DotNetPropertyInfo>((pEnd - pStart).coerceAtLeast(0))
            for (pi in pStart until pEnd) {
                val rp = rawProperties[pi]
                val pTok = 0x17000000 or (pi + 1)
                val pType = blobHelper.readMethodSig(rp.sigIdx).first.let { if (it == "void") "object" else it }
                props.add(
                    DotNetPropertyInfo(
                        token = pTok,
                        name = getStr(rp.nameIdx).ifBlank { "Prop_${pi + 1}" },
                        typeName = pType,
                        getterToken = getterByPropRow[pi + 1],
                        setterToken = setterByPropRow[pi + 1],
                        customAttributes = customAttrsByToken[pTok].orEmpty()
                    )
                )
            }
            propsByTypeRow[pm.parentTypeRow] = props
        }

        // Assemble TypeDefs with their contiguous ranges of Fields, Methods, and Params
        val types = ArrayList<DotNetTypeInfo>(rawTypeDefs.size)
        for (i in rawTypeDefs.indices) {
            val td = rawTypeDefs[i]
            val name = getStr(td.nameIdx).ifBlank { "UnnamedType_${i + 1}" }
            val ns = getStr(td.nsIdx)
            val fullName = if (ns.isNotBlank()) "$ns.$name" else name
            val baseName = resolveTypeDefOrRefName(td.extendsCoded)

            // Skip synthetic <Module> pseudo-type if it has no methods/fields
            val fStart = (td.fieldList - 1).coerceAtLeast(0)
            val fEnd = if (i + 1 < rawTypeDefs.size) (rawTypeDefs[i + 1].fieldList - 1).coerceIn(fStart, rawFields.size) else rawFields.size
            val mStart = (td.methodList - 1).coerceAtLeast(0)
            val mEnd = if (i + 1 < rawTypeDefs.size) (rawTypeDefs[i + 1].methodList - 1).coerceIn(mStart, rawMethods.size) else rawMethods.size

            if (name == "<Module>" && fStart == fEnd && mStart == mEnd) continue

            val fields = ArrayList<DotNetFieldInfo>((fEnd - fStart).coerceAtLeast(0))
            for (fi in fStart until fEnd) {
                val rf = rawFields[fi]
                val fToken = 0x04000000 or (fi + 1)
                fields.add(
                    DotNetFieldInfo(
                        token = fToken,
                        flags = rf.flags,
                        name = getStr(rf.nameIdx).ifBlank { "field_${fi + 1}" },
                        typeName = blobHelper.readFieldType(rf.sigIdx),
                        isStatic = (rf.flags and 0x0010) != 0,
                        isLiteral = (rf.flags and 0x0040) != 0,
                        constantValue = fieldConstants[fToken]
                    )
                )
            }

            val methods = ArrayList<DotNetMethodInfo>((mEnd - mStart).coerceAtLeast(0))
            for (mi in mStart until mEnd) {
                val rm = rawMethods[mi]
                val mToken = 0x06000000 or (mi + 1)
                val pStart = (rm.paramList - 1).coerceAtLeast(0)
                val pEnd = if (mi + 1 < rawMethods.size) (rawMethods[mi + 1].paramList - 1).coerceIn(pStart, rawParams.size) else rawParams.size
                val paramNamesBySeq = HashMap<Int, String>()
                for (pi in pStart until pEnd) {
                    val rp = rawParams[pi]
                    if (rp.sequence > 0) {
                        paramNamesBySeq[rp.sequence] = getStr(rp.nameIdx)
                    }
                }
                val (retType, paramTypes) = blobHelper.readMethodSig(rm.sigIdx)
                val params = paramTypes.mapIndexed { idx, pType ->
                    val pName = paramNamesBySeq[idx + 1]?.takeIf { it.isNotBlank() } ?: "arg$idx"
                    pType to pName
                }
                methods.add(
                    DotNetMethodInfo(
                        token = mToken,
                        rowIndex = mi + 1,
                        rva = rm.rva,
                        flags = rm.flags,
                        implFlags = rm.implFlags,
                        name = getStr(rm.nameIdx).ifBlank { "Method_${mi + 1}" },
                        returnType = retType,
                        params = params,
                        isStatic = (rm.flags and 0x0010) != 0,
                        customAttributes = customAttrsByToken[mToken].orEmpty()
                    )
                )
            }

            val typeTok = 0x02000000 or (i + 1)
            val isInterface = (td.flags and 0x00000020) != 0
            val isEnum = baseName == "System.Enum"
            val isValueType = baseName == "System.ValueType"
            types.add(
                DotNetTypeInfo(
                    rowIndex = i + 1,
                    token = typeTok,
                    flags = td.flags,
                    namespace = ns,
                    name = name,
                    fullName = fullName,
                    baseTypeName = baseName,
                    isInterface = isInterface,
                    isEnum = isEnum,
                    isValueType = isValueType,
                    fields = fields,
                    methods = methods,
                    properties = propsByTypeRow[i + 1].orEmpty(),
                    customAttributes = customAttrsByToken[typeTok].orEmpty()
                )
            )
        }

        // Build lookup helpers attached via a tiny token map on demand during decompilation
        val result = PeInspectionResult(
            isValidPe = true,
            isPe32Plus = isPe32Plus,
            isDll = isDll,
            machineLabel = machineLabel,
            subsystemLabel = subsystemLabel,
            sections = sections,
            importedDlls = importedDlls,
            exportedSymbols = exportedSymbols,
            isManagedDotNet = true,
            clrVersion = clrVersion,
            assemblyName = assemblyName.ifBlank { "UnnamedAssembly" },
            assemblyVersion = assemblyVersion.ifBlank { "1.0.0.0" },
            entryPointToken = entryPointToken,
            streamNames = streams.map { it.name },
            referencedAssemblies = refAssemblies,
            types = types,
            printableStrings = printableStrings,
            hasCliDirectory = hasCliDirectory
        )

        val resolver = if (buildResolver) {
            buildTokenResolverFromParsed(
                types = types,
                rawTypeRefs = rawTypeRefs,
                rawMemberRefs = rawMemberRefs,
                rawMethodSpecs = rawMethodSpecs,
                blobHelper = blobHelper,
                usStream = usStream,
                stringsStream = stringsStream,
                getStr = ::getStr
            )
        } else {
            null
        }
        return PreparedAssembly(bytes, result, rvaToOffset, resolver)
    }

    /**
     * Reconstructs a full C# class source view (with decompiled CIL method bodies)
     * directly from the PE bytes and a selected [DotNetTypeInfo].
     */
    fun decompileTypeToCSharp(bytes: ByteArray, typeFullName: String): String =
        decompileTypeToCSharp(prepareAssembly(bytes), typeFullName)

    fun decompileTypeToCSharp(prepared: PreparedAssembly, typeFullName: String): String {
        val bytes = prepared.bytes
        val parsed = prepared.parsed
        val type = parsed.types.firstOrNull { it.fullName == typeFullName }
            ?: parsed.types.firstOrNull { it.name == typeFullName }
            ?: return renderPeOverview(bytes, parsed, "(unknown type: $typeFullName)")

        val tokenResolver = prepared.tokenResolver ?: buildTokenResolver(bytes)
        val rvaToOffset = prepared.rvaToOffset

        return buildString {
            appendLine("// ByteLab .NET CIL -> C# Decompiler")
            appendLine("// Assembly   : ${parsed.assemblyName} (${parsed.assemblyVersion})")
            appendLine("// CLR        : ${parsed.clrVersion} • ${parsed.machineLabel}")
            appendLine("// Provenance : Reconstructed from .NET #~ metadata & CIL bytecode")
            appendLine()
            if (parsed.referencedAssemblies.isNotEmpty()) {
                appendLine("using System;")
                if (parsed.referencedAssemblies.any { it.contains("Collections") }) {
                    appendLine("using System.Collections.Generic;")
                }
                appendLine()
            }

            val hasNs = type.namespace.isNotBlank()
            val indent = if (hasNs) "    " else ""
            if (hasNs) {
                appendLine("namespace ${type.namespace}")
                appendLine("{")
            }

            val vis = when (type.flags and 0x07) {
                0x01, 0x02 -> "public "
                0x03 -> "private "
                0x04 -> "protected "
                else -> "internal "
            }
            val abstractMod = if (!type.isInterface && (type.flags and 0x0080) != 0 && (type.flags and 0x0100) == 0) "abstract " else ""
            val sealedMod = if (!type.isInterface && !type.isEnum && !type.isValueType && (type.flags and 0x0100) != 0 && (type.flags and 0x0080) == 0) "sealed " else ""
            val staticClassMod = if (!type.isInterface && (type.flags and 0x0180) == 0x0180) "static " else ""
            val kindKw = when {
                type.isInterface -> "interface"
                type.isEnum -> "enum"
                type.isValueType -> "struct"
                else -> "class"
            }
            val baseSuffix = if (type.baseTypeName.isNotBlank() &&
                type.baseTypeName != "System.Object" &&
                type.baseTypeName != "System.ValueType" &&
                type.baseTypeName != "System.Enum"
            ) {
                " : ${shortenTypeName(type.baseTypeName)}"
            } else ""

            type.customAttributes.forEach { attr ->
                appendLine("${indent}[$attr]")
            }
            appendLine("${indent}${vis}${staticClassMod}${abstractMod}${sealedMod}$kindKw ${type.name}$baseSuffix")
            appendLine("${indent}{")

            if (type.isEnum) {
                val enumEntries = type.fields.filter { it.isLiteral || it.isStatic }
                enumEntries.forEachIndexed { idx, f ->
                    val comma = if (idx < enumEntries.lastIndex) "," else ""
                    val init = f.constantValue?.let { " = $it" } ?: ""
                    appendLine("${indent}    ${f.name}$init$comma")
                }
                appendLine("${indent}}")
                if (hasNs) appendLine("}")
                return@buildString
            }

            if (type.fields.isNotEmpty()) {
                for (f in type.fields) {
                    val fVis = fieldVisibility(f.flags)
                    val fStat = if (f.isStatic && !f.isLiteral) "static " else if (f.isLiteral) "const " else ""
                    val ro = if (!f.isLiteral && (f.flags and 0x0020) != 0) "readonly " else ""
                    val init = if (f.constantValue != null) " = ${f.constantValue}" else ""
                    appendLine("${indent}    ${fVis}${fStat}${ro}${shortenTypeName(f.typeName)} ${f.name}$init;")
                }
                if (type.properties.isNotEmpty() || type.methods.isNotEmpty()) appendLine()
            }

            val accessorTokens = HashSet<Int>()
            val methodByToken = type.methods.associateBy { it.token }
            if (type.properties.isNotEmpty()) {
                for (prop in type.properties) {
                    prop.customAttributes.forEach { appendLine("${indent}    [$it]") }
                    prop.getterToken?.let { accessorTokens.add(it) }
                    prop.setterToken?.let { accessorTokens.add(it) }
                    val repMethod = methodByToken[prop.getterToken] ?: methodByToken[prop.setterToken]
                    val pVis = repMethod?.let { methodVisibility(it.flags) } ?: "public "
                    val pStat = if (repMethod?.isStatic == true) "static " else ""
                    val accParts = buildList {
                        if (prop.getterToken != null) add("get;")
                        if (prop.setterToken != null) add("set;")
                    }.joinToString(" ")
                    appendLine("${indent}    ${pVis}${pStat}${shortenTypeName(prop.typeName)} ${prop.name} { ${accParts.ifBlank { "get;" }} }")
                }
                if (type.methods.any { it.token !in accessorTokens }) appendLine()
            }

            for (m in type.methods) {
                if (m.token in accessorTokens) continue
                m.customAttributes.forEach { attr ->
                    appendLine("${indent}    [$attr]")
                }
                val mVis = methodVisibility(m.flags)
                val mStat = if (m.isStatic) "static " else ""
                val virt = if (!m.isStatic && (m.flags and 0x0040) != 0) {
                    if ((m.flags and 0x0100) != 0) "virtual " else "override "
                } else ""
                val abs = if ((m.flags and 0x0400) != 0) "abstract " else ""
                val paramStr = m.params.joinToString(", ") { (t, n) -> "${shortenTypeName(t)} $n" }
                val sigHeader = if (m.name == ".ctor" || m.name == ".cctor") {
                    "${indent}    ${mVis}${if (m.name == ".cctor") "static " else ""}${type.name}($paramStr)"
                } else {
                    "${indent}    ${mVis}${mStat}${virt}${abs}${shortenTypeName(m.returnType)} ${m.name}($paramStr)"
                }

                if ((m.flags and 0x0400) != 0 || m.rva == 0) {
                    appendLine("$sigHeader;")
                } else {
                    appendLine(sigHeader)
                    appendLine("${indent}    {")
                    val bodyLines = decompileCilMethodBody(
                        bytes = bytes,
                        rva = m.rva,
                        isInstance = !m.isStatic,
                        paramNames = m.params.map { it.second },
                        returnType = m.returnType,
                        rvaToOffset = rvaToOffset,
                        tokenResolver = tokenResolver
                    )
                    bodyLines.forEach { line ->
                        appendLine("${indent}        $line")
                    }
                    appendLine("${indent}    }")
                }
                appendLine()
            }

            appendLine("${indent}}")
            if (hasNs) appendLine("}")
        }
    }

    fun renderPeOverview(bytes: ByteArray, parsed: PeInspectionResult = parseBytes(bytes), label: String = parsed.assemblyName.ifBlank { "PE Binary" }): String {
        return buildString {
            if (!parsed.isManagedDotNet) {
                if (parsed.hasCliDirectory) {
                    appendLine("// ByteLab .NET / Windows PE Inspector (CLR Metadata Incomplete)")
                    appendLine("// Target      : $label (${bytes.size} bytes)")
                    appendLine("// Valid PE    : ${parsed.isValidPe}")
                    appendLine("// Format      : ${if (parsed.isPe32Plus) "PE32+ (64-bit)" else "PE32 (32-bit)"} • ${parsed.machineLabel}")
                    appendLine("// Subsystem   : ${parsed.subsystemLabel}")
                    appendLine("// Type        : ${if (parsed.isDll) ".NET / Mixed-Mode DLL" else ".NET / Mixed-Mode Executable (.exe)"}")
                    appendLine()
                    appendLine("// Note: PE CLR DataDirectory[14] indicates a .NET assembly, but the BSJB metadata header")
                    appendLine("//       was outside the inspected slice or packed/obfuscated.")
                    parsed.diagnostics.forEach { appendLine("//       $it") }
                } else {
                    appendLine("// ByteLab Native Windows PE Inspector (Unmanaged C/C++ Binary)")
                    appendLine("// Target      : $label (${bytes.size} bytes)")
                    appendLine("// Valid PE    : ${parsed.isValidPe}")
                    appendLine("// Format      : ${if (parsed.isPe32Plus) "PE32+ (64-bit)" else "PE32 (32-bit)"} • ${parsed.machineLabel}")
                    appendLine("// Subsystem   : ${parsed.subsystemLabel}")
                    appendLine("// Type        : ${if (parsed.isDll) "Unmanaged DLL" else "Unmanaged Executable (.exe)"}")
                    appendLine()
                    appendLine("// Note: No .NET CLR (BSJB) metadata header present.")
                    appendLine("//       Native C/C++ machine code is NOT fabricated into fake C++ source.")
                }
            } else {
                appendLine("// ByteLab .NET Managed Assembly Summary (PE/CLI)")
                appendLine("// Assembly    : ${parsed.assemblyName} v${parsed.assemblyVersion}")
                appendLine("// CLR Version : ${parsed.clrVersion}")
                appendLine("// Arch / Mode : ${parsed.machineLabel} • ${parsed.subsystemLabel}")
                appendLine("// Metadata    : Streams ${parsed.streamNames.joinToString(", ")}")
                appendLine("// Types Found : ${parsed.types.size} managed class/struct/enum definitions")
            }

            if (parsed.sections.isNotEmpty()) {
                appendLine()
                appendLine("// PE Sections (${parsed.sections.size}):")
                parsed.sections.forEach { s ->
                    appendLine("//   %-10s VA=0x%06X RawOff=0x%06X RawSize=%d".format(s.name, s.virtualAddress, s.rawPointer, s.rawSize))
                }
            }

            if (parsed.referencedAssemblies.isNotEmpty()) {
                appendLine()
                appendLine("// Referenced .NET Assemblies (${parsed.referencedAssemblies.size}):")
                parsed.referencedAssemblies.forEach { appendLine("//   using $it") }
            }

            if (parsed.importedDlls.isNotEmpty()) {
                appendLine()
                appendLine("// Imported Native DLLs (${parsed.importedDlls.size}):")
                parsed.importedDlls.forEach { appendLine("//   import \"$it\"") }
            }

            if (parsed.exportedSymbols.isNotEmpty()) {
                appendLine()
                appendLine("// Exported Native Symbols (${parsed.exportedSymbols.size}):")
                parsed.exportedSymbols.take(60).forEach { appendLine("extern \"C\" void $it();") }
            }

            if (parsed.types.isNotEmpty()) {
                appendLine()
                appendLine("// Reconstructed C# Types (select any .cs file in Explorer for full CIL decompilation):")
                parsed.types.take(50).forEach { t ->
                    appendLine("//   ${t.fullName} (${t.methods.size} methods, ${t.fields.size} fields)")
                }
            }

            if (parsed.printableStrings.isNotEmpty()) {
                appendLine()
                appendLine("// Interesting String Hints (${minOf(parsed.printableStrings.size, 30)}):")
                parsed.printableStrings.take(30).forEach { appendLine("//   \"${it.replace("\"", "\\\"")}\"") }
            }
        }
    }

    private fun buildRvaMapper(bytes: ByteArray): (Int) -> Int {
        if (!isPeBinary(bytes)) return { -1 }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val peOff = buf.getInt(0x3C)
        if (peOff < 0 || peOff + 24 > bytes.size) return { -1 }
        val numSections = (buf.getShort(peOff + 6).toInt() and 0xFFFF).coerceAtMost(64)
        val optHdrSize = buf.getShort(peOff + 20).toInt() and 0xFFFF
        val secTableOff = peOff + 24 + optHdrSize
        val sections = ArrayList<PeSection>(numSections)
        for (i in 0 until numSections) {
            val sOff = secTableOff + i * 40
            if (sOff + 40 > bytes.size) break
            sections.add(
                PeSection(
                    name = "",
                    virtualSize = buf.getInt(sOff + 8),
                    virtualAddress = buf.getInt(sOff + 12),
                    rawSize = buf.getInt(sOff + 16),
                    rawPointer = buf.getInt(sOff + 20),
                    characteristics = 0
                )
            )
        }
        return { rva ->
            var matched = -1
            for (s in sections) {
                val span = max(s.virtualSize, s.rawSize)
                if (rva >= s.virtualAddress && rva < s.virtualAddress + span) {
                    val fileOff = s.rawPointer + (rva - s.virtualAddress)
                    if (fileOff in bytes.indices) {
                        matched = fileOff
                        break
                    }
                }
            }
            if (matched >= 0) matched else if (rva in bytes.indices) rva else -1
        }
    }

    internal class TokenResolver(
        val usOffset: Int,
        val usSize: Int,
        val stringsOffset: Int,
        val stringsSize: Int,
        val fieldNames: Map<Int, String>,
        val methodNames: Map<Int, String>,
        val typeNames: Map<Int, String>,
        val memberRefNames: Map<Int, String>,
        val methodSpecNames: Map<Int, String> = emptyMap(),
        val methodArgCounts: Map<Int, Int> = emptyMap(),
        val methodReturnsVoid: Set<Int> = emptySet()
    ) {
        fun readUserString(bytes: ByteArray, token: Int): String {
            if (usOffset < 0 || (token ushr 24) != 0x70) return ""
            val rel = token and 0x00FFFFFF
            val pos = usOffset + rel
            if (pos !in bytes.indices || pos >= usOffset + usSize) return ""
            val (byteLen, lenBytes) = decodeCompressedUInt(bytes, pos)
            val dataStart = pos + lenBytes
            if (byteLen <= 1 || dataStart + byteLen - 1 > bytes.size) return ""
            // Last byte is terminal char-flags byte; preceding bytes are UTF-16LE chars
            val charBytes = (byteLen - 1) and 1.inv()
            return String(bytes, dataStart, charBytes, Charsets.UTF_16LE)
        }

        fun resolveToken(token: Int): String {
            val tbl = token ushr 24
            val row = token and 0x00FFFFFF
            return when (tbl) {
                0x02 -> typeNames[0x02000000 or row] ?: "Type_$row"
                0x01 -> typeNames[0x01000000 or row] ?: "TypeRef_$row"
                0x04 -> fieldNames[0x04000000 or row] ?: "field_$row"
                0x06 -> methodNames[0x06000000 or row] ?: "Method_$row"
                0x0A -> memberRefNames[0x0A000000 or row] ?: "MemberRef_$row"
                0x2B -> methodSpecNames[0x2B000000 or row] ?: "GenericMethod_$row"
                else -> "tok_0x${Integer.toHexString(token)}"
            }
        }
    }

    private fun buildTokenResolverFromParsed(
        types: List<DotNetTypeInfo>,
        rawTypeRefs: List<RawTypeRef>,
        rawMemberRefs: List<RawMemberRef>,
        rawMethodSpecs: List<RawMethodSpec>,
        blobHelper: BlobSigReader,
        usStream: StreamSlice?,
        stringsStream: StreamSlice?,
        getStr: (Int) -> String
    ): TokenResolver {
        val fieldNames = HashMap<Int, String>(types.sumOf { it.fields.size } + 16)
        val methodNames = HashMap<Int, String>(types.sumOf { it.methods.size } + 16)
        val typeNames = HashMap<Int, String>(types.size + rawTypeRefs.size + 16)
        val methodArgCounts = HashMap<Int, Int>(types.sumOf { it.methods.size } + rawMemberRefs.size + 16)
        val methodReturnsVoid = HashSet<Int>()

        for (t in types) {
            typeNames[t.token] = t.name
            for (f in t.fields) fieldNames[f.token] = "${t.name}.${f.name}"
            for (m in t.methods) {
                methodNames[m.token] = "${t.name}.${m.name}"
                methodArgCounts[m.token] = m.params.size + if (m.isStatic) 0 else 1
                if (m.returnType == "void") methodReturnsVoid.add(m.token)
            }
        }
        val typeRefNames = HashMap<Int, String>(rawTypeRefs.size + 16)
        for (i in rawTypeRefs.indices) {
            val nm = getStr(rawTypeRefs[i].nameIdx)
            if (nm.isNotBlank()) {
                typeRefNames[i + 1] = nm
                typeNames[0x01000000 or (i + 1)] = nm
            }
        }
        val memberRefNames = HashMap<Int, String>(rawMemberRefs.size + 16)
        for (i in rawMemberRefs.indices) {
            val rm = rawMemberRefs[i]
            val parentTag = rm.classCoded and 0x07
            val parentRow = rm.classCoded ushr 3
            val owner = when (parentTag) {
                0 -> typeNames[0x02000000 or parentRow]
                1 -> typeRefNames[parentRow]
                else -> null
            }
            val mName = getStr(rm.nameIdx)
            val tok = 0x0A000000 or (i + 1)
            if (mName.isNotBlank()) {
                memberRefNames[tok] = if (!owner.isNullOrBlank()) "$owner.$mName" else mName
            }
            val (retType, params, hasThis) = blobHelper.readMethodSigWithHasThis(rm.sigIdx)
            methodArgCounts[tok] = params.size + if (hasThis) 1 else 0
            if (retType == "void") methodReturnsVoid.add(tok)
        }
        val methodSpecNames = HashMap<Int, String>(rawMethodSpecs.size)
        for (i in rawMethodSpecs.indices) {
            val ms = rawMethodSpecs[i]
            val baseTok = if ((ms.methodCoded and 0x01) == 0) {
                0x06000000 or (ms.methodCoded ushr 1)
            } else {
                0x0A000000 or (ms.methodCoded ushr 1)
            }
            val baseName = methodNames[baseTok] ?: memberRefNames[baseTok] ?: "Method"
            val genArgs = blobHelper.readMethodSpecArgs(ms.instBlobIdx)
            val specTok = 0x2B000000 or (i + 1)
            methodSpecNames[specTok] = if (genArgs.isNotEmpty()) "$baseName<${genArgs.joinToString(", ")}>" else baseName
            methodArgCounts[baseTok]?.let { methodArgCounts[specTok] = it }
            if (baseTok in methodReturnsVoid) methodReturnsVoid.add(specTok)
        }
        return TokenResolver(
            usOffset = usStream?.offset ?: -1,
            usSize = usStream?.size ?: 0,
            stringsOffset = stringsStream?.offset ?: -1,
            stringsSize = stringsStream?.size ?: 0,
            fieldNames = fieldNames,
            methodNames = methodNames,
            typeNames = typeNames,
            memberRefNames = memberRefNames,
            methodSpecNames = methodSpecNames,
            methodArgCounts = methodArgCounts,
            methodReturnsVoid = methodReturnsVoid
        )
    }

    private fun buildTokenResolver(bytes: ByteArray): TokenResolver {
        val parsed = parseBytes(bytes)
        val fieldNames = HashMap<Int, String>()
        val methodNames = HashMap<Int, String>()
        val typeNames = HashMap<Int, String>()
        for (t in parsed.types) {
            typeNames[t.token] = t.name
            for (f in t.fields) fieldNames[f.token] = "${t.name}.${f.name}"
            for (m in t.methods) methodNames[m.token] = "${t.name}.${m.name}"
        }

        // Locate BSJB + #US + MemberRef table cheaply
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val peOff = buf.getInt(0x3C)
        val optOff = peOff + 24
        val optMagic = if (optOff + 2 <= bytes.size) buf.getShort(optOff).toInt() and 0xFFFF else 0
        val isPe32Plus = optMagic == 0x20B
        val ddOff = optOff + if (isPe32Plus) 112 else 96
        val rvaToOffset = buildRvaMapper(bytes)
        val cliRva = if (ddOff + 15 * 8 <= bytes.size) buf.getInt(ddOff + 14 * 8) else 0
        val cliOff = if (cliRva > 0) rvaToOffset(cliRva) else -1
        val metaRva = if (cliOff >= 0 && cliOff + 12 <= bytes.size) buf.getInt(cliOff + 8) else 0
        val bsjbOff = if (metaRva > 0) rvaToOffset(metaRva) else findBytes(bytes, BSJB_MAGIC)

        var usOff = -1
        var usSize = 0
        var strOff = -1
        var strSize = 0
        val memberRefNames = HashMap<Int, String>()
        var tablesOff = -1
        var tablesSize = 0

        if (bsjbOff >= 0 && bsjbOff + 16 <= bytes.size) {
            val verLen = buf.getInt(bsjbOff + 12).coerceIn(0, 128)
            var pos = bsjbOff + 16 + ((verLen + 3) and 3.inv())
            if (pos + 4 <= bytes.size) {
                val count = (buf.getShort(pos + 2).toInt() and 0xFFFF).coerceAtMost(16)
                pos += 4
                repeat(count) {
                    if (pos + 8 > bytes.size) return@repeat
                    val relOff = buf.getInt(pos)
                    val sSize = buf.getInt(pos + 4)
                    pos += 8
                    val ns = pos
                    while (pos < bytes.size && bytes[pos] != 0.toByte() && pos - ns < 32) pos++
                    val name = String(bytes, ns, pos - ns, Charsets.US_ASCII)
                    pos++
                    while ((pos - bsjbOff) % 4 != 0 && pos < bytes.size) pos++
                    when (name) {
                        "#US" -> { usOff = bsjbOff + relOff; usSize = sSize }
                        "#Strings" -> { strOff = bsjbOff + relOff; strSize = sSize }
                        "#~", "#-" -> { tablesOff = bsjbOff + relOff; tablesSize = sSize }
                    }
                }
            }
        }

        if (tablesOff >= 0 && tablesOff + 24 <= bytes.size && strOff >= 0) {
            fun getStr(idx: Int): String {
                if (idx <= 0) return ""
                val s = strOff + idx
                if (s !in bytes.indices) return ""
                var e = s
                while (e < minOf(bytes.size, strOff + strSize) && bytes[e] != 0.toByte()) e++
                return String(bytes, s, e - s, Charsets.UTF_8)
            }
            val heapSizes = bytes[tablesOff + 6].toInt() and 0xFF
            val strW = if ((heapSizes and 0x01) != 0) 4 else 2
            val guidW = if ((heapSizes and 0x02) != 0) 4 else 2
            val blobW = if ((heapSizes and 0x04) != 0) 4 else 2
            val valid = buf.getLong(tablesOff + 8)
            val counts = IntArray(64)
            var cur = tablesOff + 24
            for (t in 0 until 64) {
                if (((valid ushr t) and 1L) != 0L && cur + 4 <= bytes.size) {
                    counts[t] = buf.getInt(cur).coerceAtLeast(0)
                    cur += 4
                }
            }
            fun simp(t: Int) = if (counts[t] < 65536) 2 else 4
            fun cod(bits: Int, vararg ts: Int): Int = if ((ts.maxOfOrNull { counts[it] } ?: 0) < (1 shl (16 - bits))) 2 else 4
            fun rd(o: Int, w: Int) = if (o + w > bytes.size) 0 else if (w == 2) buf.getShort(o).toInt() and 0xFFFF else buf.getInt(o)

            val szTypeDefOrRef = cod(2, 0x02, 0x01, 0x1B)
            val szResScope = cod(2, 0x00, 0x1A, 0x23, 0x01)
            val szMemRefParent = cod(3, 0x02, 0x01, 0x1A, 0x06, 0x1B)
            val typeRefNames = HashMap<Int, String>()

            val tblSizes = mapOf(
                0x00 to (2 + strW + guidW * 3),
                0x01 to (szResScope + strW * 2),
                0x02 to (4 + strW * 2 + szTypeDefOrRef + simp(0x04) + simp(0x06)),
                0x03 to simp(0x04),
                0x04 to (2 + strW + blobW),
                0x05 to simp(0x06),
                0x06 to (4 + 2 + 2 + strW + blobW + simp(0x08)),
                0x07 to simp(0x08),
                0x08 to (2 + 2 + strW),
                0x09 to (simp(0x02) + szTypeDefOrRef),
                0x0A to (szMemRefParent + strW + blobW)
            )
            val endLimit = minOf(bytes.size, tablesOff + tablesSize)
            for (t in 0..0x0A) {
                val r = counts[t]
                if (r == 0) continue
                val rw = tblSizes[t] ?: break
                val lim = minOf(r, (endLimit - cur) / rw)
                for (i in 0 until lim) {
                    val p = cur + i * rw
                    if (t == 0x01) {
                        val nm = getStr(rd(p + szResScope, strW))
                        if (nm.isNotBlank()) {
                            typeRefNames[i + 1] = nm
                            typeNames[0x01000000 or (i + 1)] = nm
                        }
                    } else if (t == 0x0A) {
                        val parent = rd(p, szMemRefParent)
                        val mName = getStr(rd(p + szMemRefParent, strW))
                        val parentTag = parent and 0x07
                        val parentRow = parent ushr 3
                        val owner = when (parentTag) {
                            0 -> typeNames[0x02000000 or parentRow]
                            1 -> typeRefNames[parentRow]
                            else -> null
                        }
                        if (mName.isNotBlank()) {
                            memberRefNames[0x0A000000 or (i + 1)] = if (!owner.isNullOrBlank()) "$owner.$mName" else mName
                        }
                    }
                }
                cur += r * rw
            }
        }

        return TokenResolver(
            usOffset = usOff, usSize = usSize,
            stringsOffset = strOff, stringsSize = strSize,
            fieldNames = fieldNames, methodNames = methodNames,
            typeNames = typeNames, memberRefNames = memberRefNames
        )
    }

    private data class IrNode(
        val offset: Int,
        val text: String,
        val branchTarget: Int? = null,
        val branchCond: String? = null,
        val isUnconditionalBranch: Boolean = false
    )

    /**
     * Symbolic stack-machine CIL-to-C# decompiler with structured if/else & while CFG recovery.
     */
    private fun decompileCilMethodBody(
        bytes: ByteArray,
        rva: Int,
        isInstance: Boolean,
        paramNames: List<String>,
        returnType: String,
        rvaToOffset: (Int) -> Int,
        tokenResolver: TokenResolver
    ): List<String> {
        val off = rvaToOffset(rva)
        if (off < 0 || off >= bytes.size) return listOf("// Method RVA 0x${Integer.toHexString(rva)} is outside inspected slice.")

        val flagsByte = bytes[off].toInt() and 0xFF
        val format = flagsByte and 0x03
        val codeOff: Int
        val codeSize: Int
        when (format) {
            0x02 -> {
                codeSize = (flagsByte ushr 2) and 0x3F
                codeOff = off + 1
            }
            0x03 -> {
                if (off + 12 > bytes.size) return listOf("// Truncated Fat CIL header.")
                val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
                val hdrSizeDwords = (bytes[off + 1].toInt() ushr 4) and 0x0F
                codeSize = buf.getInt(off + 4).coerceIn(0, 16_384)
                codeOff = off + max(12, hdrSizeDwords * 4)
            }
            else -> return listOf("// Unrecognized CIL method header format ($format).")
        }

        if (codeSize == 0 || codeOff + codeSize > bytes.size) {
            return listOf("// Empty or truncated CIL body (size=$codeSize).")
        }

        val stack = ArrayDeque<String>()
        val ir = ArrayList<IrNode>()
        val declaredLocals = HashSet<Int>()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        fun argExpr(idx: Int): String = when {
            isInstance && idx == 0 -> "this"
            isInstance -> paramNames.getOrElse(idx - 1) { "arg${idx - 1}" }
            else -> paramNames.getOrElse(idx) { "arg$idx" }
        }

        fun pop(): String = if (stack.isEmpty()) "/*stack*/" else stack.removeLast()

        fun assignLocal(relPc: Int, idx: Int, value: String) {
            val varName = "local_$idx"
            if (declaredLocals.add(idx)) {
                ir.add(IrNode(relPc, "var $varName = $value;"))
            } else {
                ir.add(IrNode(relPc, "$varName = $value;"))
            }
        }

        var pc = codeOff
        val end = codeOff + codeSize
        var steps = 0

        while (pc < end && steps < 450) {
            steps++
            val relPc = pc - codeOff
            val op = bytes[pc++].toInt() and 0xFF
            when (op) {
                0x00 -> Unit // nop
                0x02 -> stack.addLast(argExpr(0))
                0x03 -> stack.addLast(argExpr(1))
                0x04 -> stack.addLast(argExpr(2))
                0x05 -> stack.addLast(argExpr(3))
                0x06 -> stack.addLast("local_0")
                0x07 -> stack.addLast("local_1")
                0x08 -> stack.addLast("local_2")
                0x09 -> stack.addLast("local_3")
                0x0A -> assignLocal(relPc, 0, pop())
                0x0B -> assignLocal(relPc, 1, pop())
                0x0C -> assignLocal(relPc, 2, pop())
                0x0D -> assignLocal(relPc, 3, pop())
                0x0E -> { if (pc < end) stack.addLast(argExpr(bytes[pc++].toInt() and 0xFF)) }
                0x11 -> { if (pc < end) stack.addLast("local_${bytes[pc++].toInt() and 0xFF}") }
                0x12 -> { if (pc < end) stack.addLast("ref local_${bytes[pc++].toInt() and 0xFF}") }
                0x13 -> { if (pc < end) assignLocal(relPc, bytes[pc++].toInt() and 0xFF, pop()) }
                0x14 -> stack.addLast("null")
                in 0x15..0x1E -> stack.addLast((op - 0x16).toString())
                0x1F -> { if (pc < end) stack.addLast(bytes[pc++].toInt().toString()) }
                0x20 -> {
                    if (pc + 4 <= end) {
                        stack.addLast(buf.getInt(pc).toString())
                        pc += 4
                    } else pc = end
                }
                0x21 -> {
                    if (pc + 8 <= end) {
                        stack.addLast("${buf.getLong(pc)}L")
                        pc += 8
                    } else pc = end
                }
                0x22 -> {
                    if (pc + 4 <= end) {
                        stack.addLast("${buf.getFloat(pc)}f")
                        pc += 4
                    } else pc = end
                }
                0x23 -> {
                    if (pc + 8 <= end) {
                        stack.addLast(buf.getDouble(pc).toString())
                        pc += 8
                    } else pc = end
                }
                0x25 -> stack.addLast(stack.lastOrNull() ?: "/*dup*/")
                0x26 -> {
                    val v = pop()
                    if (v.contains("(")) ir.add(IrNode(relPc, "$v;"))
                }
                0x28, 0x6F -> { // call / callvirt
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        val resolved = tokenResolver.resolveToken(tok)
                        val expectedTotal = tokenResolver.methodArgCounts[tok] ?: if (stack.isNotEmpty()) 1 else 0
                        val takeCount = expectedTotal.coerceIn(0, minOf(stack.size, 8))
                        val popped = (0 until takeCount).map { pop() }.reversed()
                        val receiver: String?
                        val args: List<String>
                        if (op == 0x6F && popped.isNotEmpty() && resolved.contains(".")) {
                            receiver = popped.first()
                            args = popped.drop(1)
                        } else {
                            receiver = null
                            args = popped
                        }
                        val mShort = resolved.substringAfterLast('.')
                        val callExpr = if (resolved.endsWith(".ctor") || resolved.endsWith("..ctor")) {
                            val tName = resolved.removeSuffix("..ctor").removeSuffix(".ctor")
                            if (receiver == "this" || stack.lastOrNull() == "this") {
                                if (receiver == null && stack.lastOrNull() == "this") pop()
                                "base(${args.joinToString(", ")})"
                            } else {
                                "$tName(${args.joinToString(", ")})"
                            }
                        } else if (receiver != null) {
                            "$receiver.$mShort(${args.joinToString(", ")})"
                        } else {
                            "$resolved(${args.joinToString(", ")})"
                        }

                        if (tok in tokenResolver.methodReturnsVoid) {
                            ir.add(IrNode(relPc, "$callExpr;"))
                        } else {
                            stack.addLast(callExpr)
                        }
                    } else pc = end
                }
                0x73 -> { // newobj
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        val typeName = tokenResolver.resolveToken(tok).removeSuffix("..ctor").removeSuffix(".ctor")
                        val total = (tokenResolver.methodArgCounts[tok] ?: 1) - 1
                        val take = total.coerceIn(0, minOf(stack.size, 8))
                        val args = (0 until take).map { pop() }.reversed()
                        stack.addLast("new $typeName(${args.joinToString(", ")})")
                    } else pc = end
                }
                0x2A -> { // ret
                    if (returnType != "void" && stack.isNotEmpty()) {
                        ir.add(IrNode(relPc, "return ${pop()};"))
                    } else {
                        while (stack.isNotEmpty()) {
                            val rem = stack.removeFirst()
                            if (rem.contains("(")) ir.add(IrNode(relPc, "$rem;"))
                        }
                        ir.add(IrNode(relPc, "return;"))
                    }
                }
                0x2B -> { // br.s
                    if (pc < end) {
                        val delta = bytes[pc++].toInt()
                        val target = (pc - codeOff + delta).coerceAtLeast(0)
                        ir.add(IrNode(relPc, "// goto IL_%04X".format(target), branchTarget = target, isUnconditionalBranch = true))
                    }
                }
                0x2C -> { // brfalse.s
                    if (pc < end) {
                        val delta = bytes[pc++].toInt()
                        val target = (pc - codeOff + delta).coerceAtLeast(0)
                        val cond = pop()
                        ir.add(IrNode(relPc, "if (!($cond)) goto IL_%04X;".format(target), branchTarget = target, branchCond = cond))
                    }
                }
                0x2D -> { // brtrue.s
                    if (pc < end) {
                        val delta = bytes[pc++].toInt()
                        val target = (pc - codeOff + delta).coerceAtLeast(0)
                        val cond = pop()
                        ir.add(IrNode(relPc, "if ($cond) goto IL_%04X;".format(target), branchTarget = target, branchCond = "!($cond)"))
                    }
                }
                in 0x2E..0x32 -> {
                    if (pc < end) {
                        val delta = bytes[pc++].toInt()
                        val target = (pc - codeOff + delta).coerceAtLeast(0)
                        val b = pop(); val a = pop()
                        val (cmp, invCmp) = when (op) {
                            0x2E -> "==" to "!="
                            0x2F -> ">=" to "<"
                            0x30 -> ">" to "<="
                            0x31 -> "<=" to ">"
                            else -> "<" to ">="
                        }
                        ir.add(IrNode(relPc, "if ($a $cmp $b) goto IL_%04X;".format(target), branchTarget = target, branchCond = "$a $invCmp $b"))
                    }
                }
                0x38 -> { // br
                    if (pc + 4 <= end) {
                        val delta = buf.getInt(pc); pc += 4
                        val target = (pc - codeOff + delta).coerceAtLeast(0)
                        ir.add(IrNode(relPc, "// goto IL_%04X".format(target), branchTarget = target, isUnconditionalBranch = true))
                    } else pc = end
                }
                0x39 -> { // brfalse
                    if (pc + 4 <= end) {
                        val delta = buf.getInt(pc); pc += 4
                        val target = (pc - codeOff + delta).coerceAtLeast(0)
                        val cond = pop()
                        ir.add(IrNode(relPc, "if (!($cond)) goto IL_%04X;".format(target), branchTarget = target, branchCond = cond))
                    } else pc = end
                }
                0x3A -> { // brtrue
                    if (pc + 4 <= end) {
                        val delta = buf.getInt(pc); pc += 4
                        val target = (pc - codeOff + delta).coerceAtLeast(0)
                        val cond = pop()
                        ir.add(IrNode(relPc, "if ($cond) goto IL_%04X;".format(target), branchTarget = target, branchCond = "!($cond)"))
                    } else pc = end
                }
                0x58 -> { val b = pop(); val a = pop(); stack.addLast("($a + $b)") }
                0x59 -> { val b = pop(); val a = pop(); stack.addLast("($a - $b)") }
                0x5A -> { val b = pop(); val a = pop(); stack.addLast("($a * $b)") }
                0x5B, 0x5C -> { val b = pop(); val a = pop(); stack.addLast("($a / $b)") }
                0x5D, 0x5E -> { val b = pop(); val a = pop(); stack.addLast("($a % $b)") }
                0x5F -> { val b = pop(); val a = pop(); stack.addLast("($a & $b)") }
                0x60 -> { val b = pop(); val a = pop(); stack.addLast("($a | $b)") }
                0x61 -> { val b = pop(); val a = pop(); stack.addLast("($a ^ $b)") }
                0x72 -> { // ldstr
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        val s = tokenResolver.readUserString(bytes, tok)
                        val escaped = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
                        stack.addLast("\"$escaped\"")
                    } else pc = end
                }
                0x74, 0x75 -> {
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        val tName = tokenResolver.resolveToken(tok)
                        val v = pop()
                        stack.addLast(if (op == 0x74) "($tName)$v" else "($v as $tName)")
                    } else pc = end
                }
                0x7A -> ir.add(IrNode(relPc, "throw ${pop()};"))
                0x7B -> {
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        val target = pop()
                        val fName = tokenResolver.resolveToken(tok).substringAfterLast('.')
                        stack.addLast("$target.$fName")
                    } else pc = end
                }
                0x7D -> {
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        val v = pop(); val target = pop()
                        val fName = tokenResolver.resolveToken(tok).substringAfterLast('.')
                        ir.add(IrNode(relPc, "$target.$fName = $v;"))
                    } else pc = end
                }
                0x7E -> {
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        stack.addLast(tokenResolver.resolveToken(tok))
                    } else pc = end
                }
                0x80 -> {
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        ir.add(IrNode(relPc, "${tokenResolver.resolveToken(tok)} = ${pop()};"))
                    } else pc = end
                }
                0x8D -> {
                    if (pc + 4 <= end) {
                        val tok = buf.getInt(pc); pc += 4
                        stack.addLast("new ${tokenResolver.resolveToken(tok)}[${pop()}]")
                    } else pc = end
                }
                0x8E -> stack.addLast("${pop()}.Length")
                0xFE -> {
                    if (pc < end) {
                        val op2 = bytes[pc++].toInt() and 0xFF
                        when (op2) {
                            0x01 -> { val b = pop(); val a = pop(); stack.addLast("($a == $b)") }
                            0x02, 0x03 -> { val b = pop(); val a = pop(); stack.addLast("($a > $b)") }
                            0x04, 0x05 -> { val b = pop(); val a = pop(); stack.addLast("($a < $b)") }
                            else -> ir.add(IrNode(relPc, "// IL_%04X: ext_0x%02X".format(relPc, op2)))
                        }
                    }
                }
                else -> {
                    if (op in listOf(0x27, 0x6A, 0x70, 0x71, 0x79, 0x7C, 0x7F, 0x81, 0x8C, 0xA5, 0xD0)) {
                        pc += minOf(4, end - pc)
                    }
                }
            }
        }
        if (ir.isEmpty()) return listOf("// Empty CIL body (IL bytes: $codeSize)")

        return structureCilControlFlow(ir)
    }

    private fun structureCilControlFlow(ir: List<IrNode>): List<String> {
        // Recover structured while-loops and if/else blocks from forward & backward IL branches
        data class BlockClose(val endOffset: Int, val elseEndOffset: Int? = null, val isWhile: Boolean = false)
        val out = ArrayList<String>(ir.size)
        val openBlocks = ArrayDeque<BlockClose>()
        var idx = 0

        fun emitClosingAt(curOffset: Int) {
            while (openBlocks.isNotEmpty() && curOffset >= openBlocks.last().endOffset) {
                val top = openBlocks.removeLast()
                val pad = "    ".repeat(openBlocks.size)
                if (top.elseEndOffset != null && top.elseEndOffset > curOffset) {
                    out.add("$pad}")
                    out.add("${pad}else")
                    out.add("$pad{")
                    openBlocks.addLast(BlockClose(endOffset = top.elseEndOffset))
                    break
                } else {
                    out.add("$pad}")
                }
            }
        }

        while (idx < ir.size) {
            val node = ir[idx]
            emitClosingAt(node.offset)
            val pad = "    ".repeat(openBlocks.size)

            if (node.branchCond != null && node.branchTarget != null && node.branchTarget > node.offset) {
                // Look for matching backward unconditional branch just before target -> while loop
                val tailJump = ir.lastOrNull {
                    it.isUnconditionalBranch &&
                        it.offset > node.offset &&
                        it.offset < node.branchTarget &&
                        (it.branchTarget ?: Int.MAX_VALUE) <= node.offset
                }
                if (tailJump != null) {
                    out.add("${pad}while (${node.branchCond})")
                    out.add("$pad{")
                    openBlocks.addLast(BlockClose(endOffset = node.branchTarget, isWhile = true))
                    idx++
                    continue
                }
                // Look for forward unconditional branch just before target -> if / else
                val elseJump = ir.firstOrNull {
                    it.isUnconditionalBranch &&
                        it.offset > node.offset &&
                        it.offset < node.branchTarget &&
                        (it.branchTarget ?: 0) > node.branchTarget
                }
                out.add("${pad}if (${node.branchCond})")
                out.add("$pad{")
                openBlocks.addLast(BlockClose(endOffset = node.branchTarget, elseEndOffset = elseJump?.branchTarget))
                idx++
                continue
            }

            // Skip raw backward/else goto comments that were already lifted into structured control flow
            val handledLoopOrElse = node.isUnconditionalBranch && openBlocks.any { blk ->
                (blk.isWhile && (node.branchTarget ?: Int.MAX_VALUE) <= node.offset) ||
                    (blk.elseEndOffset != null && node.branchTarget == blk.elseEndOffset)
            }
            if (!handledLoopOrElse) {
                out.add("$pad${node.text}")
            }
            idx++
        }
        emitClosingAt(Int.MAX_VALUE)
        return out
    }

    private class BlobSigReader(
        private val bytes: ByteArray,
        private val blobStream: StreamSlice?,
        private val resolveTypeDefOrRef: (Int) -> String
    ) {
        fun readFieldType(blobIdx: Int): String {
            if (blobStream == null || blobIdx <= 0) return "object"
            val start = blobStream.offset + blobIdx
            if (start !in bytes.indices) return "object"
            val (len, lenBytes) = decodeCompressedUInt(bytes, start)
            var p = start + lenBytes
            val end = minOf(bytes.size, p + len)
            if (p < end && bytes[p].toInt() == 0x06) p++ // FIELD calling convention
            return readType(p, end).first
        }

        fun readMethodSig(blobIdx: Int): Pair<String, List<String>> {
            val (ret, params, _) = readMethodSigWithHasThis(blobIdx)
            return ret to params
        }

        fun readMethodSigWithHasThis(blobIdx: Int): Triple<String, List<String>, Boolean> {
            if (blobStream == null || blobIdx <= 0) return Triple("void", emptyList(), false)
            val start = blobStream.offset + blobIdx
            if (start !in bytes.indices) return Triple("void", emptyList(), false)
            val (len, lenBytes) = decodeCompressedUInt(bytes, start)
            var p = start + lenBytes
            val end = minOf(bytes.size, p + len)
            if (p >= end) return Triple("void", emptyList(), false)
            val callConv = bytes[p++].toInt() and 0xFF
            val hasThis = (callConv and 0x20) != 0
            if ((callConv and 0x10) != 0 && p < end) {
                val (_, gcBytes) = decodeCompressedUInt(bytes, p)
                p += gcBytes
            }
            if (p >= end) return Triple("void", emptyList(), hasThis)
            val (paramCount, pcBytes) = decodeCompressedUInt(bytes, p)
            p += pcBytes
            val (retType, nextP) = readType(p, end)
            p = nextP
            val params = ArrayList<String>(paramCount.coerceAtMost(32))
            repeat(paramCount.coerceAtMost(32)) {
                if (p >= end) return@repeat
                val (pt, np) = readType(p, end)
                params.add(pt)
                p = np
            }
            return Triple(retType, params, hasThis)
        }

        fun readMethodSpecArgs(blobIdx: Int): List<String> {
            if (blobStream == null || blobIdx <= 0) return emptyList()
            val start = blobStream.offset + blobIdx
            if (start !in bytes.indices) return emptyList()
            val (len, lenBytes) = decodeCompressedUInt(bytes, start)
            var p = start + lenBytes
            val end = minOf(bytes.size, p + len)
            if (p >= end || (bytes[p].toInt() and 0xFF) != 0x0A) return emptyList()
            p++
            val (argc, acBytes) = decodeCompressedUInt(bytes, p)
            p += acBytes
            val out = ArrayList<String>(argc.coerceAtMost(8))
            repeat(argc.coerceAtMost(8)) {
                if (p >= end) return@repeat
                val (t, np) = readType(p, end)
                out.add(t)
                p = np
            }
            return out
        }

        fun readConstantValue(typeCode: Int, blobIdx: Int): String? {
            if (blobStream == null || blobIdx <= 0) return null
            val start = blobStream.offset + blobIdx
            if (start !in bytes.indices) return null
            val (len, lenBytes) = decodeCompressedUInt(bytes, start)
            val p = start + lenBytes
            if (p + len > bytes.size) return null
            val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            return when (typeCode) {
                0x02 -> if (len >= 1) (if (bytes[p] != 0.toByte()) "true" else "false") else null
                0x03 -> if (len >= 2) "'${(buf.getShort(p).toInt() and 0xFFFF).toChar()}'" else null
                0x04 -> if (len >= 1) bytes[p].toInt().toString() else null
                0x05 -> if (len >= 1) (bytes[p].toInt() and 0xFF).toString() else null
                0x06 -> if (len >= 2) buf.getShort(p).toString() else null
                0x07 -> if (len >= 2) (buf.getShort(p).toInt() and 0xFFFF).toString() else null
                0x08 -> if (len >= 4) buf.getInt(p).toString() else null
                0x09 -> if (len >= 4) (buf.getInt(p).toLong() and 0xFFFFFFFFL).toString() else null
                0x0A -> if (len >= 8) "${buf.getLong(p)}L" else null
                0x0B -> if (len >= 8) "${buf.getLong(p)}UL" else null
                0x0C -> if (len >= 4) "${buf.getFloat(p)}f" else null
                0x0D -> if (len >= 8) buf.getDouble(p).toString() else null
                0x0E -> "\"${String(bytes, p, len, Charsets.UTF_16LE).replace("\"", "\\\"")}\""
                0x12 -> "null"
                else -> null
            }
        }

        private fun readType(pos: Int, end: Int): Pair<String, Int> {
            if (pos >= end) return "object" to pos
            return when (val et = bytes[pos].toInt() and 0xFF) {
                0x01 -> "void" to (pos + 1)
                0x02 -> "bool" to (pos + 1)
                0x03 -> "char" to (pos + 1)
                0x04 -> "sbyte" to (pos + 1)
                0x05 -> "byte" to (pos + 1)
                0x06 -> "short" to (pos + 1)
                0x07 -> "ushort" to (pos + 1)
                0x08 -> "int" to (pos + 1)
                0x09 -> "uint" to (pos + 1)
                0x0A -> "long" to (pos + 1)
                0x0B -> "ulong" to (pos + 1)
                0x0C -> "float" to (pos + 1)
                0x0D -> "double" to (pos + 1)
                0x0E -> "string" to (pos + 1)
                0x0F -> {
                    val (inner, next) = readType(pos + 1, end)
                    "$inner*" to next
                }
                0x10 -> {
                    val (inner, next) = readType(pos + 1, end)
                    "ref $inner" to next
                }
                0x11, 0x12 -> { // VALUETYPE / CLASS
                    val (coded, cBytes) = decodeCompressedUInt(bytes, pos + 1)
                    val resolved = resolveTypeDefOrRef(coded).ifBlank { if (et == 0x11) "struct" else "object" }
                    resolved to (pos + 1 + cBytes)
                }
                0x13 -> { // VAR
                    val (idx, iBytes) = decodeCompressedUInt(bytes, pos + 1)
                    "T$idx" to (pos + 1 + iBytes)
                }
                0x15 -> { // GENERICINST
                    val (base, np) = readType(pos + 1, end)
                    var p = np
                    if (p < end) {
                        val (argc, acBytes) = decodeCompressedUInt(bytes, p)
                        p += acBytes
                        val args = ArrayList<String>(argc.coerceAtMost(8))
                        repeat(argc.coerceAtMost(8)) {
                            val (at, nnp) = readType(p, end)
                            args.add(at)
                            p = nnp
                        }
                        "$base<${args.joinToString(", ")}>" to p
                    } else base to p
                }
                0x18 -> "IntPtr" to (pos + 1)
                0x19 -> "UIntPtr" to (pos + 1)
                0x1C -> "object" to (pos + 1)
                0x1D -> { // SZARRAY
                    val (elem, next) = readType(pos + 1, end)
                    "$elem[]" to next
                }
                0x1E -> { // MVAR
                    val (idx, iBytes) = decodeCompressedUInt(bytes, pos + 1)
                    "TM$idx" to (pos + 1 + iBytes)
                }
                0x1F, 0x20 -> { // CMOD_REQD / CMOD_OPT
                    val (_, cBytes) = decodeCompressedUInt(bytes, pos + 1)
                    readType(pos + 1 + cBytes, end)
                }
                else -> "object" to (pos + 1)
            }
        }
    }

    private fun fieldVisibility(flags: Int): String = when (flags and 0x07) {
        0x06 -> "public "
        0x04 -> "protected "
        0x03 -> "internal "
        0x01 -> "private "
        else -> "private "
    }

    private fun methodVisibility(flags: Int): String = when (flags and 0x07) {
        0x06 -> "public "
        0x04 -> "protected "
        0x03 -> "internal "
        0x01 -> "private "
        else -> "private "
    }

    private fun shortenTypeName(name: String): String {
        val trim = name.substringAfterLast('.')
        return when (name) {
            "System.Void" -> "void"
            "System.String" -> "string"
            "System.Int32" -> "int"
            "System.Int64" -> "long"
            "System.Boolean" -> "bool"
            "System.Single" -> "float"
            "System.Double" -> "double"
            "System.Byte" -> "byte"
            "System.Object" -> "object"
            else -> trim
        }
    }

    private fun matchesBsjb(bytes: ByteArray, offset: Int): Boolean =
        bytes[offset] == BSJB_MAGIC[0] && bytes[offset + 1] == BSJB_MAGIC[1] &&
            bytes[offset + 2] == BSJB_MAGIC[2] && bytes[offset + 3] == BSJB_MAGIC[3]

    private fun readNullAscii(bytes: ByteArray, start: Int, maxLen: Int): String {
        var end = start
        while (end < bytes.size && bytes[end] != 0.toByte() && end - start < maxLen) end++
        return String(bytes, start, end - start, Charsets.US_ASCII)
    }

    private fun extractPrintableStrings(bytes: ByteArray, minLen: Int, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val sb = StringBuilder(64)
        for (i in 0 until minOf(bytes.size, 512 * 1024)) {
            val c = bytes[i].toInt() and 0xFF
            if (c in 32..126) {
                if (sb.length < 110) sb.append(c.toChar())
            } else {
                if (sb.length >= minLen && sb.any(Char::isLetter)) {
                    out.add(sb.toString())
                    if (out.size >= limit) return out.toList()
                }
                sb.clear()
            }
        }
        return out.toList()
    }

    private fun findBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        val limit = haystack.size - needle.size
        if (needle.size == 4) {
            val n0 = needle[0]
            val n1 = needle[1]
            val n2 = needle[2]
            val n3 = needle[3]
            for (i in 0..limit) {
                if (haystack[i] == n0 && haystack[i + 1] == n1 && haystack[i + 2] == n2 && haystack[i + 3] == n3) {
                    return i
                }
            }
            return -1
        }
        val first = needle[0]
        outer@ for (i in 0..limit) {
            if (haystack[i] != first) continue
            for (j in 1 until needle.size) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    companion object {
        // Keep aligned with PeBinaryAnalyzer.MAX_NATIVE_PE_BYTES (48 MB) so assemblies whose
        // BSJB CLR metadata sits past 8 MB (e.g. large .text sections) still index and decompile.
        const val MAX_PE_INSPECT_BYTES = 48 * 1024 * 1024
        private val BSJB_MAGIC = byteArrayOf('B'.code.toByte(), 'S'.code.toByte(), 'J'.code.toByte(), 'B'.code.toByte())

        private fun decodeCompressedUInt(bytes: ByteArray, pos: Int): Pair<Int, Int> {
            if (pos >= bytes.size) return 0 to 0
            val b0 = bytes[pos].toInt() and 0xFF
            return when {
                (b0 and 0x80) == 0 -> b0 to 1
                (b0 and 0xC0) == 0x80 && pos + 1 < bytes.size ->
                    (((b0 and 0x3F) shl 8) or (bytes[pos + 1].toInt() and 0xFF)) to 2
                (b0 and 0xE0) == 0xC0 && pos + 3 < bytes.size ->
                    (((b0 and 0x1F) shl 24) or
                        ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                        ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                        (bytes[pos + 3].toInt() and 0xFF)) to 4
                else -> b0 to 1
            }
        }
    }
}
