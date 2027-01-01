package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.Il2CppMetadataRestorer
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.UnityAssetBundleParser
import com.example.core.engine.UnityScriptOrganizer
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Unity inspection & reconstruction backend distinguishing IL2CPP from Mono builds.
 *
 * Capabilities:
 * - Parses `global-metadata.dat` (up to 40 MB) with cached type/method/field/parameter tables
 *   and cross-references `libil2cpp.so` symbols for RVA hints.
 * - Renders individual organized C# files (`Unity Scripts/<Category>/<Class>.cs`) plus
 *   `MOVEMENT_INDEX.md` and prioritized `dump.cs`.
 * - Decodes UnityFS/UnityWeb/UnityRaw `.bundle` / `.unity3d` AssetBundles (with pure-Kotlin LZ4
 *   directory & first-block decompression) and SerializedFiles (`.assets`, `globalgamemanagers`, `level*`).
 * - Inspects Mono PE/CLI managed assemblies (`.dll`) and `libil2cpp.so` / `libmono*.so`.
 */
class UnityBackend(
    private val archiveReader: StreamingArchiveReader,
    private val nativeCppBackend: NativeCppBackend
) : ReconstructionBackend {

    override val type: BackendType = BackendType.UNITY

    override fun supports(node: ReconstructedNode): Boolean {
        if (node.kind == NodeKind.UNITY_META) return true
        if (node.virtualPath.startsWith("Unity Scripts/") || node.virtualPath.startsWith("Unity Assets/")) return true
        val raw = node.rawArchivePath?.lowercase() ?: return false
        return raw.contains("il2cpp") ||
            raw.contains("global-metadata.dat") ||
            raw.contains("libmono") ||
            raw.endsWith(".cs") ||
            raw.endsWith(".dll") ||
            UnityScriptOrganizer.isUnityBundleOrAssetPath(raw, isUnityArchive = true)
    }

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.virtualPath
        val isZip = archiveReader.isZipArchive(workspaceArchive)

        // 1. Embedded verbatim C# source file (not synthesized IL2CPP node)
        if (rawPath.endsWith(".cs", ignoreCase = true) && !node.virtualPath.startsWith("Unity Scripts/")) {
            val read = archiveReader.readEntryOrStandaloneBounded(workspaceArchive, rawPath, 2 * 1024 * 1024)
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

        // 2. Synthesized MOVEMENT_INDEX.md, NETWORK_P2P_INDEX.md, UI_INDEX.md from global-metadata.dat
        val upperName = node.displayName.uppercase()
        if (node.virtualPath.startsWith("Unity Scripts/") &&
            (upperName == "MOVEMENT_INDEX.MD" || upperName == "NETWORK_P2P_INDEX.MD" || upperName == "UI_INDEX.MD") &&
            rawPath.contains("global-metadata.dat") && isZip
        ) {
            val restored = loadIl2CppMetadataCached(workspaceArchive, rawPath)
            val md = when (upperName) {
                "NETWORK_P2P_INDEX.MD" -> UnityScriptOrganizer.buildNetworkAndP2pIndexMarkdown(restored)
                "UI_INDEX.MD" -> UnityScriptOrganizer.buildUiIndexMarkdown(restored)
                else -> UnityScriptOrganizer.buildMovementIndexMarkdown(restored)
            }
            val note = when (upperName) {
                "NETWORK_P2P_INDEX.MD" -> "Auto-ranked P2P, WebRTC, UDP/NAT, LAN discovery, relay, and multiplayer UI classes."
                "UI_INDEX.MD" -> "Auto-ranked uGUI, UI Toolkit, IMGUI, XR world-space UI, and multiplayer UI classes."
                else -> "Auto-ranked VR/XR vs WASD movement, locomotion, player rig, and physics classes."
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = md,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (restored.ok) 0.94f else 0.4f,
                metadataNotes = listOf(note),
                availableBackends = listOf(BackendType.UNITY, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // 3. Individual IL2CPP reconstructed C# class file under Unity Scripts/<Category>/...
        if (node.virtualPath.startsWith("Unity Scripts/") &&
            node.displayName.endsWith(".cs", ignoreCase = true) &&
            !node.displayName.equals("dump.cs", ignoreCase = true) &&
            rawPath.contains("global-metadata.dat") && isZip
        ) {
            val restored = loadIl2CppMetadataCached(workspaceArchive, rawPath)
            val targetIdx = extractTypeDefIndex(node.summary)
            val targetSimple = node.displayName.removeSuffix(".cs")
            val matched = when {
                targetIdx != null -> restored.restoredTypes.firstOrNull { it.typeIndex == targetIdx }
                else -> null
            } ?: restored.restoredTypes.firstOrNull {
                UnityScriptOrganizer.safeFileName(it.name).equals(targetSimple, ignoreCase = true)
            }

            val content = if (matched != null) {
                val related = restored.stringLiterals.filter { s ->
                    s.contains(matched.name, ignoreCase = true) ||
                        matched.methods.any { m -> m.name.length >= 5 && s.contains(m.name, ignoreCase = true) }
                }.take(24)
                UnityScriptOrganizer.renderIl2CppTypeAsCs(
                    t = matched,
                    version = restored.version,
                    matchedNativeSymbols = restored.matchedNativeSymbols,
                    relatedStrings = related
                )
            } else {
                "// Could not locate TypeDef for ${node.displayName} (${node.summary}) in $rawPath.\n" +
                    "// Open Unity Scripts/dump.cs for the full metadata listing."
            }

            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (matched != null) 0.91f else 0.4f,
                metadataNotes = listOf(
                    "Reconstructed C# declaration & signatures from IL2CPP global-metadata.dat.",
                    "IL2CPP compiles C# method bodies to native machine code in libil2cpp.so."
                ),
                availableBackends = listOf(BackendType.UNITY, BackendType.NATIVE_CPP, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // 4. Full global-metadata.dat / dump.cs
        if (rawPath.contains("global-metadata.dat") && isZip) {
            val restored = loadIl2CppMetadataCached(workspaceArchive, rawPath)
            return ReconstructionOutput(
                backend = type,
                title = "dump.cs",
                virtualPath = node.virtualPath,
                content = restored.dumpCsText,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (restored.ok) 0.92f else 0.45f,
                metadataNotes = listOf(
                    "Restored IL2CPP v${restored.version} types (${restored.typeCount}), methods (${restored.methodCount}), and fields (${restored.fieldCount}).",
                    "Movement & gameplay scripts are prioritized first and also organized in Unity Scripts/."
                ),
                availableBackends = listOf(BackendType.UNITY, BackendType.NATIVE_CPP, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // 5. UnityFS / UnityWeb / UnityRaw AssetBundles & SerializedFiles (.assets, .unity3d, globalgamemanagers, level*)
        val maybeAssetBundle = UnityScriptOrganizer.isUnityBundleOrAssetPath(rawPath, isUnityArchive = true) ||
            node.virtualPath.startsWith("Unity Assets/AssetBundles/")
        if (maybeAssetBundle || (!isZip && rawPath.endsWith(".bundle", ignoreCase = true))) {
            val read = archiveReader.readEntryOrStandaloneBounded(workspaceArchive, rawPath, MAX_ASSET_BUNDLE_READ_BYTES)
            if (UnityAssetBundleParser.isUnityBundleMagic(read.bytes) || maybeAssetBundle) {
                val declaredSize = if (node.sizeBytes > 0L) node.sizeBytes else read.bytes.size.toLong()
                val report = UnityAssetBundleParser.parseAndFormat(rawPath, read.bytes, declaredSize)
                return ReconstructionOutput(
                    backend = type,
                    title = "${node.displayName}.unity.txt",
                    virtualPath = node.virtualPath,
                    content = report.formattedReport,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    confidence = if (report.ok) 0.89f else 0.55f,
                    isTruncated = read.isTruncated,
                    truncationNote = if (read.isTruncated) {
                        "AssetBundle read capped at ${MAX_ASSET_BUNDLE_READ_BYTES / (1024 * 1024)} MB."
                    } else null,
                    metadataNotes = listOf(
                        "${report.formatLabel} • Compression: ${report.compressionMode}",
                        if (report.directoryEntries.isNotEmpty()) {
                            "Decoded ${report.directoryEntries.size} internal CAB/resource entries."
                        } else {
                            "Scanned SerializedFile header & embedded asset/script identifiers."
                        }
                    ),
                    availableBackends = listOf(BackendType.UNITY, BackendType.RAW_INFO),
                    durationMs = System.currentTimeMillis() - startMs,
                    peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
                )
            }
        }

        // 6. Mono managed .dll or libil2cpp.so / libmono*.so
        val content = when {
            rawPath.endsWith(".dll", ignoreCase = true) && isZip -> {
                val read = archiveReader.readEntryBounded(workspaceArchive, rawPath, 256 * 1024)
                inspectManagedAssembly(rawPath, read.bytes, node.sizeBytes)
            }
            rawPath.endsWith(".so", ignoreCase = true) && isZip -> {
                val bytes = archiveReader.readEntryBounded(workspaceArchive, rawPath, 2 * 1024 * 1024).bytes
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
                        elf.exportedSymbols.take(120).forEach { appendLine("// sym: $it") }
                    }
                    if (rawPath.contains("il2cpp")) {
                        appendLine()
                        appendLine("// Tip: Check Unity Scripts/MOVEMENT_INDEX.md and individual .cs files for full type/method names.")
                    }
                }
            }
            else -> {
                // Last-chance magic check for any arbitrary Unity file
                val read = archiveReader.readEntryOrStandaloneBounded(workspaceArchive, rawPath, 512 * 1024)
                if (UnityAssetBundleParser.isUnityBundleMagic(read.bytes)) {
                    UnityAssetBundleParser.parseAndFormat(rawPath, read.bytes, node.sizeBytes.coerceAtLeast(read.bytes.size.toLong())).formattedReport
                } else {
                    "// Unity artifact: $rawPath (${node.sizeBytes} bytes)"
                }
            }
        }

        return ReconstructionOutput(
            backend = type,
            title = if (rawPath.contains("global-metadata.dat")) "dump.cs" else "${node.displayName}.unity.txt",
            virtualPath = node.virtualPath,
            content = content,
            provenance = if (rawPath.contains("global-metadata.dat") || rawPath.endsWith(".dll")) {
                SourceProvenance.RECONSTRUCTED_METADATA
            } else {
                SourceProvenance.GENERATED_APPROXIMATION
            },
            confidence = 0.88f,
            metadataNotes = listOf(
                "ByteLab distinguishes Unity IL2CPP from Mono managed assemblies.",
                if (rawPath.contains("global-metadata.dat")) "Restored IL2CPP types, fields, and methods from global-metadata.dat."
                else "Original C# scripts are not reconstructed from stripped IL2CPP machine code."
            ),
            availableBackends = listOf(BackendType.UNITY, BackendType.NATIVE_CPP, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun loadIl2CppMetadataCached(workspaceArchive: File, rawPath: String): Il2CppMetadataRestorer.Il2CppRestoreReport {
        val read = archiveReader.readEntryBounded(workspaceArchive, rawPath, MAX_IL2CPP_METADATA_BYTES)
        val il2cppPath = runCatching {
            archiveReader.listEntriesLazily(workspaceArchive)
                .firstOrNull { it.path.endsWith("libil2cpp.so", ignoreCase = true) }
                ?.path
        }.getOrNull()
        val nativeBytes = il2cppPath?.let {
            runCatching { archiveReader.readEntryBounded(workspaceArchive, it, 4 * 1024 * 1024).bytes }.getOrNull()
        }
        return Il2CppMetadataRestorer.restoreCached(
            metadataBytes = read.bytes,
            metadataPath = rawPath,
            nativeElfBytes = nativeBytes,
            maxTypesInDump = 600,
            maxRestoredTypes = 8_000
        )
    }

    private fun extractTypeDefIndex(summary: String): Int? =
        TYPE_DEF_IDX_REGEX.find(summary)?.groupValues?.getOrNull(1)?.toIntOrNull()

    internal fun inspectIl2CppMetadata(
        path: String,
        bytes: ByteArray,
        nativeElfBytes: ByteArray? = null
    ): String {
        val restored = Il2CppMetadataRestorer.restore(
            metadataBytes = bytes,
            metadataPath = path,
            nativeElfBytes = nativeElfBytes,
            maxTypesInDump = 600
        )
        return restored.dumpCsText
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

        val ddOffset = optOff + if (isPe32Plus) 112 else 96
        val hasCliDir = hasPeSig && (isPe32 || isPe32Plus) && ddOffset + 15 * 8 <= bytes.size
        val cliRva = if (hasCliDir) buf.getInt(ddOffset + 14 * 8) else 0
        val cliSize = if (hasCliDir) buf.getInt(ddOffset + 14 * 8 + 4) else 0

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
                        pos++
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
            limit = 40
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
            appendLine("// Mode: Mono (contains CIL metadata and recoverable C# class bodies under Unity Scripts/).")
        }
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
        const val MAX_IL2CPP_METADATA_BYTES = 40 * 1024 * 1024
        const val MAX_ASSET_BUNDLE_READ_BYTES = 16 * 1024 * 1024
        private val TYPE_DEF_IDX_REGEX = Regex("""TypeDef#(\d+)""")
    }
}
