package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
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
 * Unity inspection backend distinguishing IL2CPP from Mono builds.
 * Parses global-metadata.dat headers (magic 0xFAB11BAF), Mono CLI assembly markers, and ELF metadata.
 */
class UnityBackend(
    private val archiveReader: StreamingArchiveReader,
    private val nativeCppBackend: NativeCppBackend
) : ReconstructionBackend {

    override val type: BackendType = BackendType.UNITY

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.UNITY_META ||
            node.rawArchivePath?.contains("il2cpp") == true ||
            node.rawArchivePath?.contains("global-metadata.dat") == true ||
            node.rawArchivePath?.contains("libmono") == true ||
            node.rawArchivePath?.endsWith(".cs") == true ||
            node.rawArchivePath?.endsWith(".dll") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.virtualPath

        // Embedded C# source file (rare, e.g., reference fixtures)
        if (rawPath.endsWith(".cs")) {
            val read = archiveReader.readEntryBounded(workspaceArchive, rawPath)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = String(read.bytes, Charsets.UTF_8),
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 1.0f,
                metadataNotes = listOf("Recovered verbatim C# source script."),
                availableBackends = listOf(BackendType.UNITY, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val content = when {
            rawPath.contains("global-metadata.dat") && archiveReader.isZipArchive(workspaceArchive) -> {
                val read = archiveReader.readEntryBounded(workspaceArchive, rawPath, 512 * 1024)
                inspectIl2CppMetadata(rawPath, read.bytes)
            }
            rawPath.endsWith(".dll") && archiveReader.isZipArchive(workspaceArchive) -> {
                val read = archiveReader.readEntryBounded(workspaceArchive, rawPath, 256 * 1024)
                inspectManagedAssembly(rawPath, read.bytes, node.sizeBytes)
            }
            rawPath.endsWith(".so") && archiveReader.isZipArchive(workspaceArchive) -> {
                val bytes = archiveReader.readEntryBounded(workspaceArchive, rawPath, 1024 * 1024).bytes
                val elf = nativeCppBackend.inspectElf(bytes)
                val backendMode = if (rawPath.contains("il2cpp")) "IL2CPP (AOT native)" else "Mono (managed runtime)"
                buildString {
                    appendLine("// ByteLab UnityBackend — $backendMode")
                    appendLine("// Library: $rawPath")
                    if (elf != null) {
                        appendLine("// Parser : ${if (elf.isStructuredParse) "Structured ELF32/64" else "Bounded Fallback"}")
                        appendLine("// Arch   : ${elf.architecture} / ABI ${elf.abiName} (${elf.elfClass})")
                        appendLine("// Debug  : ${if (elf.hasDebugSymbols) "Present" else "Stripped"}")
                        appendLine("// Needed : ${elf.neededLibraries.joinToString()}")
                        appendLine()
                        elf.exportedSymbols.take(60).forEach { appendLine("// sym: $it") }
                    }
                    if (rawPath.contains("il2cpp")) {
                        appendLine()
                        appendLine("// Note: IL2CPP compiles C# IL into native code; original C# method bodies are unavailable.")
                    }
                }
            }
            else -> "// Unity artifact: $rawPath (${node.sizeBytes} bytes)"
        }

        return ReconstructionOutput(
            backend = type,
            title = "${node.displayName}.unity.txt",
            virtualPath = node.virtualPath,
            content = content,
            provenance = if (rawPath.contains("global-metadata.dat") || rawPath.endsWith(".dll")) {
                SourceProvenance.RECONSTRUCTED_METADATA
            } else {
                SourceProvenance.GENERATED_APPROXIMATION
            },
            confidence = 0.84f,
            metadataNotes = listOf(
                "ByteLab distinguishes Unity IL2CPP from Mono managed assemblies.",
                "Original C# scripts are not reconstructed from stripped IL2CPP machine code."
            ),
            availableBackends = listOf(BackendType.UNITY, BackendType.NATIVE_CPP, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    internal fun inspectIl2CppMetadata(path: String, bytes: ByteArray): String {
        if (bytes.size < 16) return "// Malformed global-metadata.dat ($path): only ${bytes.size} bytes"
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val sanity = buf.getInt(0)
        val version = buf.getInt(4)
        val validMagic = sanity == IL2CPP_METADATA_MAGIC

        val tableLabels = listOf(
            "stringLiteralOffset/Count",
            "stringLiteralDataOffset/Count",
            "stringOffset/Count",
            "eventsOffset/Count",
            "propertiesOffset/Count",
            "methodsOffset/Count",
            "parameterDefaultValuesOffset/Count",
            "fieldDefaultValuesOffset/Count",
            "fieldAndParameterDefaultValueDataOffset/Count",
            "fieldMarshaledSizesOffset/Count",
            "parametersOffset/Count",
            "fieldsOffset/Count",
            "genericParametersOffset/Count",
            "genericParameterConstraintsOffset/Count",
            "genericContainersOffset/Count",
            "nestedTypesOffset/Count",
            "interfacesOffset/Count",
            "vtableMethodsOffset/Count",
            "interfaceOffsetsOffset/Count",
            "typeDefinitionsOffset/Count",
            "imagesOffset/Count",
            "assembliesOffset/Count"
        )

        return buildString {
            appendLine("// ByteLab UnityBackend — IL2CPP global-metadata.dat Header")
            appendLine("// Path        : $path (${bytes.size} bytes inspected)")
            appendLine("// Magic Valid : $validMagic (0x${Integer.toHexString(sanity).uppercase()})")
            appendLine("// Format Ver  : $version")
            appendLine("// Mode        : IL2CPP (Original C# bodies compiled to native machine code)")
            if (!validMagic) {
                appendLine("// Warning     : Expected 0xFAB11BAF magic header; metadata may be encrypted or obfuscated.")
                return@buildString
            }

            appendLine()
            appendLine("// Table Directory:")
            for (i in tableLabels.indices) {
                val base = 8 + i * 8
                if (base + 8 > bytes.size) break
                val offset = buf.getInt(base).toLong() and 0xFFFFFFFFL
                val size = buf.getInt(base + 4).toLong() and 0xFFFFFFFFL
                val boundsOk = offset + size <= bytes.size.toLong()
                appendLine(
                    "//   %-45s off=0x%06X size=%-8d %s".format(
                        tableLabels[i],
                        offset,
                        size,
                        if (boundsOk) "" else "(outside slice)"
                    )
                )
            }

            // Sample null-terminated identifier strings from the string table (header offset 24)
            if (bytes.size >= 32) {
                val stringOff = buf.getInt(24).toLong() and 0xFFFFFFFFL
                val stringSize = buf.getInt(28).toLong() and 0xFFFFFFFFL
                if (stringOff > 0 && stringOff < bytes.size && stringSize > 0) {
                    val start = stringOff.toInt()
                    val end = minOf(bytes.size.toLong(), stringOff + stringSize).toInt()
                    val samples = extractNullTerminatedAscii(bytes, start, end, limit = 30)
                    if (samples.isNotEmpty()) {
                        appendLine()
                        appendLine("// String Table Sample (${samples.size}):")
                        samples.forEach { appendLine("//   $it") }
                    }
                }
            }

            // Sample literal data table (header offset 16)
            if (bytes.size >= 24) {
                val litDataOff = buf.getInt(16).toLong() and 0xFFFFFFFFL
                val litDataSize = buf.getInt(20).toLong() and 0xFFFFFFFFL
                if (litDataOff > 0 && litDataOff < bytes.size && litDataSize > 0) {
                    val start = litDataOff.toInt()
                    val end = minOf(bytes.size.toLong(), litDataOff + litDataSize).toInt()
                    val litSamples = extractPrintableStrings(bytes, start, end, minLen = 4, limit = 20)
                    if (litSamples.isNotEmpty()) {
                        appendLine()
                        appendLine("// String Literal Data Sample (${litSamples.size}):")
                        litSamples.forEach { appendLine("//   \"$it\"") }
                    }
                }
            }
        }
    }

    internal fun inspectManagedAssembly(path: String, bytes: ByteArray, sizeBytes: Long): String {
        val isPe = bytes.size >= 64 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()
        if (!isPe) {
            return buildString {
                appendLine("// ByteLab UnityBackend — Mono Managed Assembly (.NET PE/CLI)")
                appendLine("// Path    : $path ($sizeBytes bytes)")
                appendLine("// PE Magic: Unknown or truncated header (${bytes.size} bytes)")
            }
        }

        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val peOff = buf.getInt(0x3C)
        val hasPeSig = peOff >= 0 && peOff + 24 <= bytes.size &&
            bytes[peOff] == 'P'.code.toByte() &&
            bytes[peOff + 1] == 'E'.code.toByte() &&
            bytes[peOff + 2] == 0.toByte() &&
            bytes[peOff + 3] == 0.toByte()

        val numSections = if (hasPeSig) buf.getShort(peOff + 6).toInt() and 0xFFFF else 0
        val optHdrSize = if (hasPeSig) buf.getShort(peOff + 20).toInt() and 0xFFFF else 0
        val optOff = peOff + 24
        val optMagic = if (hasPeSig && optOff + 2 <= bytes.size) buf.getShort(optOff).toInt() and 0xFFFF else 0
        val isPe32Plus = optMagic == 0x20B
        val isPe32 = optMagic == 0x10B

        // Locate CLI Runtime Header data directory (index 14)
        val ddOffset = optOff + if (isPe32Plus) 112 else 96
        val hasCliDir = hasPeSig && (isPe32 || isPe32Plus) && ddOffset + 15 * 8 <= bytes.size
        val cliRva = if (hasCliDir) buf.getInt(ddOffset + 14 * 8) else 0
        val cliSize = if (hasCliDir) buf.getInt(ddOffset + 14 * 8 + 4) else 0

        // Search for BSJB metadata root marker safely across the slice
        val bsjbOff = findBytes(bytes, byteArrayOf('B'.code.toByte(), 'S'.code.toByte(), 'J'.code.toByte(), 'B'.code.toByte()))
        var clrVersion = "Unknown"
        val streams = ArrayList<String>()
        if (bsjbOff >= 0 && bsjbOff + 16 <= bytes.size) {
            val verLen = buf.getInt(bsjbOff + 12)
            if (verLen in 1..128 && bsjbOff + 16 + verLen <= bytes.size) {
                clrVersion = String(bytes, bsjbOff + 16, verLen, Charsets.UTF_8).trimEnd('\u0000')
                val alignedVerLen = (verLen + 3) and 3.inv()
                var pos = bsjbOff + 16 + alignedVerLen
                if (pos + 4 <= bytes.size) {
                    val streamCount = buf.getShort(pos + 2).toInt() and 0xFFFF
                    pos += 4
                    repeat(minOf(streamCount, 16)) {
                        if (pos + 8 > bytes.size) return@repeat
                        val sOff = buf.getInt(pos)
                        val sSize = buf.getInt(pos + 4)
                        pos += 8
                        val nameStart = pos
                        while (pos < bytes.size && bytes[pos] != 0.toByte() && pos - nameStart < 32) pos++
                        val sName = String(bytes, nameStart, pos - nameStart, Charsets.US_ASCII)
                        pos++ // NUL
                        while ((pos - bsjbOff) % 4 != 0 && pos < bytes.size) pos++
                        streams.add("$sName (relOff=0x${Integer.toHexString(sOff)}, size=$sSize)")
                    }
                }
            }
        }

        val sampleIds = extractPrintableStrings(
            bytes,
            start = if (bsjbOff >= 0) bsjbOff else 0,
            end = bytes.size,
            minLen = 6,
            limit = 25
        ).filter { it.any(Char::isLetter) }

        return buildString {
            appendLine("// ByteLab UnityBackend — Mono Managed Assembly (.NET PE/CLI)")
            appendLine("// Path        : $path ($sizeBytes bytes)")
            appendLine("// PE Header   : ${if (hasPeSig) "Valid PE\\0\\0 (${if (isPe32Plus) "PE32+" else "PE32"}, $numSections sections)" else "Invalid/Truncated PE header"}")
            appendLine("// OptionalHdr : $optHdrSize bytes")
            appendLine("// CLR Dir RVA : 0x${Integer.toHexString(cliRva)} (size=$cliSize)")
            appendLine("// BSJB Meta   : ${if (bsjbOff >= 0) "FOUND at 0x${Integer.toHexString(bsjbOff)}" else "Not found in inspected slice"}")
            appendLine("// CLR Version : $clrVersion")
            if (streams.isNotEmpty()) {
                appendLine()
                appendLine("// Metadata Streams:")
                streams.forEach { appendLine("//   $it") }
            }
            if (sampleIds.isNotEmpty()) {
                appendLine()
                appendLine("// Printable Metadata / Identifier Sample:")
                sampleIds.forEach { appendLine("//   $it") }
            }
            appendLine()
            appendLine("// Mode: Mono (contains CIL metadata and recoverable assembly identifiers).")
        }
    }

    private fun extractNullTerminatedAscii(bytes: ByteArray, start: Int, end: Int, limit: Int): List<String> {
        val result = ArrayList<String>()
        var i = start
        while (i < end && result.size < limit) {
            if (bytes[i] == 0.toByte()) {
                i++
                continue
            }
            val sStart = i
            var printable = true
            while (i < end && bytes[i] != 0.toByte() && i - sStart < 96) {
                val c = bytes[i].toInt() and 0xFF
                if (c !in 32..126) printable = false
                i++
            }
            if (printable && i - sStart >= 3) {
                result.add(String(bytes, sStart, i - sStart, Charsets.US_ASCII))
            }
            i++
        }
        return result
    }

    private fun extractPrintableStrings(bytes: ByteArray, start: Int, end: Int, minLen: Int, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val sb = StringBuilder(64)
        for (i in start until end) {
            val c = bytes[i].toInt() and 0xFF
            if (c in 32..126) {
                if (sb.length < 96) sb.append(c.toChar())
            } else {
                if (sb.length >= minLen) {
                    out.add(sb.toString())
                    if (out.size >= limit) return out.toList()
                }
                sb.clear()
            }
        }
        if (sb.length >= minLen && out.size < limit) out.add(sb.toString())
        return out.toList()
    }

    private fun findBytes(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    companion object {
        const val IL2CPP_METADATA_MAGIC = -89056337 // 0xFAB11BAF signed LE
    }
}
