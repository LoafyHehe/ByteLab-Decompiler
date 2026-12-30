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
 * Godot engine inspection backend.
 * Parses GDPC .pck archive headers (engine version + embedded resource index)
 * and recovers plain-text project.godot / .gd / .tscn files verbatim.
 */
class GodotBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.GODOT

    override fun supports(node: ReconstructedNode): Boolean {
        val raw = node.rawArchivePath?.lowercase().orEmpty()
        val vp = node.virtualPath.lowercase()
        return node.kind == NodeKind.GODOT_PCK ||
            vp.endsWith("bytelab_godot_recovery_report.md") ||
            vp.endsWith("project.godot") ||
            raw.endsWith(".pck") ||
            raw.endsWith(".sparsepck") ||
            raw.endsWith(".godot") ||
            raw.endsWith("project.binary") ||
            raw.endsWith(".gd") ||
            raw.endsWith(".gdshader") ||
            raw.endsWith(".gdc") ||
            raw.endsWith(".tscn") ||
            raw.endsWith(".scn") ||
            raw.endsWith(".tres") ||
            raw.endsWith(".res") ||
            raw.endsWith(".remap") ||
            raw.endsWith(".import")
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
        val lower = rawPath.lowercase()

        // Godot Recovery Report summarizing APK dump limitations & decoded project.binary metadata
        if (node.virtualPath.endsWith("BYTELAB_GODOT_RECOVERY_REPORT.md", ignoreCase = true)) {
            val report = buildGodotRecoveryReport(workspaceArchive, tempDexDir)
            return ReconstructionOutput(
                backend = type,
                title = "BYTELAB_GODOT_RECOVERY_REPORT.md",
                virtualPath = node.virtualPath,
                content = report,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.96f,
                metadataNotes = listOf("Summarized Godot export structure, project.binary decode, .remap pointers, and .gdc bytecode limits."),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Plain-text Godot files recovered directly (including .gdshader visual shaders)
        if (lower.endsWith(".godot") || lower.endsWith(".gd") || lower.endsWith(".gdshader") ||
            lower.endsWith(".tscn") || lower.endsWith(".tres") || lower.endsWith(".import")
        ) {
            val read = if (archiveReader.isZipArchive(workspaceArchive)) {
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 256 * 1024)
            } else {
                StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = String(read.bytes, Charsets.UTF_8),
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 0.99f,
                isTruncated = read.isTruncated,
                metadataNotes = listOf("Recovered verbatim from Godot project resource."),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // project.binary (ECFG) OR synthesized project.godot -> real reconstructed project.godot INI
        if (lower.endsWith("project.binary") || node.virtualPath.endsWith("project.godot", ignoreCase = true)) {
            val isZip = archiveReader.isZipArchive(workspaceArchive)
            val read = if (isZip) {
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 4 * 1024 * 1024)
            } else {
                StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
            }
            val cfg = if (com.example.core.nativecore.NativeBridge.isAvailable && read.bytes.isNotEmpty()) {
                val tmp = File(tempDexDir, "projbin_${rawPath.hashCode()}.binary")
                runCatching {
                    tmp.parentFile?.mkdirs()
                    tmp.writeBytes(read.bytes)
                    com.example.core.engine.GodotAndUnityParser.decodeProjectBinaryFile(tmp)
                }.getOrElse {
                    com.example.core.engine.GodotAndUnityParser.decodeProjectBinaryBytes(read.bytes)
                }.also { runCatching { tmp.delete() } }
            } else {
                com.example.core.engine.GodotAndUnityParser.decodeProjectBinaryBytes(read.bytes)
            }
            val engineLabel = if (com.example.core.nativecore.NativeBridge.isAvailable) "Rust JNI" else "JVM"
            val content = if (cfg.ok) {
                cfg.projectGodotIni
            } else {
                "# ByteLab could not decode project.binary (ECFG): ${cfg.error}\n"
            }
            return ReconstructionOutput(
                backend = type,
                title = if (node.virtualPath.endsWith("project.godot", ignoreCase = true)) "project.godot" else "${node.displayName}.godot",
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (cfg.ok) 0.94f else 0.45f,
                metadataNotes = listOf(
                    if (cfg.ok) "Decoded ${cfg.propertyCount} properties (${cfg.autoloads.size} autoloads) from ECFG project.binary via $engineLabel."
                    else (cfg.error ?: "Failed to decode project.binary.")
                ),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Godot .remap stub (MainTheme.tres.remap, save_manager.gd.remap, scene_select.tscn.remap)
        // Automatically resolves the target path inside the APK ZIP and inspects .gdc / .res / .scn targets!
        if (lower.endsWith(".remap")) {
            val isZip = archiveReader.isZipArchive(workspaceArchive)
            val read = if (isZip) {
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 64 * 1024)
            } else {
                StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
            }
            val text = String(read.bytes, Charsets.UTF_8)
            val remap = com.example.core.engine.GodotAndUnityParser.parseGodotRemap(text)
            val resolvedEntry = if (isZip) {
                com.example.core.engine.GodotAndUnityParser.resolveRemapTargetInZip(workspaceArchive, rawPath, text)
            } else null

            val resolvedInspection = if (resolvedEntry != null && isZip) {
                val targetBytes = archiveReader.readEntryBounded(workspaceArchive, resolvedEntry, 512 * 1024).bytes
                when {
                    resolvedEntry.endsWith(".gdc", ignoreCase = true) -> {
                        val rep = com.example.core.engine.GodotAndUnityParser.inspectGdcBytes(
                            targetBytes,
                            resolvedEntry.substringAfterLast('/'),
                            targetBytes.size.toLong()
                        )
                        "# ── Resolved Compiled GDScript (.gdc) Target: $resolvedEntry ──\n${rep.reconstructedStub}"
                    }
                    resolvedEntry.endsWith(".res", ignoreCase = true) || resolvedEntry.endsWith(".scn", ignoreCase = true) -> {
                        val decoded = com.example.core.engine.GodotAndUnityParser.decodeGodotBinaryResToText(
                            targetBytes,
                            resolvedEntry.substringAfterLast('/')
                        )
                        "# ── Resolved Binary Resource Target: $resolvedEntry (${targetBytes.size} bytes) ──\n${decoded.textOutput}"
                    }
                    else -> "# ── Resolved Target Found: $resolvedEntry (${targetBytes.size} bytes) ──"
                }
            } else {
                "# Target payload is not stored as a loose APK entry — check assets.sparsepck / .pck inside the archive."
            }

            val report = buildString {
                appendLine("# ByteLab Godot .remap Stub Inspector & Target Resolver")
                appendLine("# Stub File      : $rawPath")
                appendLine("# Declared Target: ${remap.path ?: "(unspecified)"}")
                appendLine("# Resolved Entry : ${resolvedEntry ?: "(not found as loose file; likely inside .sparsepck/.pck)"}")
                remap.type?.let { appendLine("# Type           : $it") }
                remap.importer?.let { appendLine("# Importer       : $it") }
                remap.uid?.let { appendLine("# UID            : $it") }
                appendLine()
                appendLine("# Raw .remap stub:")
                appendLine(text.trimEnd())
                appendLine()
                appendLine(resolvedInspection)
            }
            return ReconstructionOutput(
                backend = type,
                title = "${node.displayName}.txt",
                virtualPath = node.virtualPath,
                content = report,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (resolvedEntry != null) 0.90f else 0.78f,
                metadataNotes = listOf(
                    if (resolvedEntry != null) "Resolved .remap stub to $resolvedEntry."
                    else "Parsed .remap stub (target likely packed in .sparsepck/.pck)."
                ),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Compiled GDScript bytecode (.gdc) — Rust fast path with JVM fallback
        if (lower.endsWith(".gdc")) {
            val read = if (archiveReader.isZipArchive(workspaceArchive)) {
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 512 * 1024)
            } else {
                StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
            }
            val gdcReport = if (com.example.core.nativecore.NativeBridge.isAvailable && read.bytes.isNotEmpty()) {
                val tmp = File(tempDexDir, "gdc_${rawPath.hashCode()}.gdc")
                runCatching {
                    tmp.parentFile?.mkdirs()
                    tmp.writeBytes(read.bytes)
                    com.example.core.engine.GodotAndUnityParser.inspectGdcFile(tmp)
                }.getOrElse {
                    com.example.core.engine.GodotAndUnityParser.inspectGdcBytes(read.bytes, node.displayName, node.sizeBytes)
                }.also { runCatching { tmp.delete() } }
            } else {
                com.example.core.engine.GodotAndUnityParser.inspectGdcBytes(read.bytes, node.displayName, node.sizeBytes)
            }
            val engineLabel = if (com.example.core.nativecore.NativeBridge.isAvailable) "Rust JNI" else "JVM"
            return ReconstructionOutput(
                backend = type,
                title = "${node.displayName}.gd.txt",
                virtualPath = node.virtualPath,
                content = gdcReport.reconstructedStub,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.78f,
                metadataNotes = listOf("Disassembled GDScript bytecode via $engineLabel (autoloads, resource paths, API symbols, tokens)."),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Binary Godot resource (.scn / .res) — decoded to readable .tscn / .tres text
        if (lower.endsWith(".scn") || lower.endsWith(".res")) {
            val read = if (archiveReader.isZipArchive(workspaceArchive)) {
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 1024 * 1024)
            } else {
                StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
            }
            val decoded = com.example.core.engine.GodotAndUnityParser.decodeGodotBinaryResToText(read.bytes, node.displayName)
            val titleSuffix = if (lower.endsWith(".scn")) ".tscn" else ".tres"
            return ReconstructionOutput(
                backend = type,
                title = "${node.displayName}$titleSuffix",
                virtualPath = node.virtualPath,
                content = decoded.textOutput,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (decoded.ok) 0.90f else 0.72f,
                metadataNotes = listOf("Decoded Godot binary ${decoded.magic} (${decoded.resourceType}) to readable ${titleSuffix} text."),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Binary GDPC .pck / .sparsepck inspection — Rust fast path with JVM fallback & companion APK resolution
        val isPack = lower.endsWith(".pck") || lower.endsWith(".sparsepck")
        val extractedPack = if (isPack && archiveReader.isZipArchive(workspaceArchive)) {
            val tmp = File(tempDexDir, "pck_${rawPath.hashCode()}_${node.displayName}")
            val extracted = runCatching {
                archiveReader.extractEntryToFileBounded(
                    archiveFile = workspaceArchive,
                    entryPath = rawPath,
                    destinationFile = tmp,
                    maxBytes = StreamingArchiveReader.MAX_ARCHIVE_FILE_BYTES
                )
            }.getOrDefault(0L)
            if (extracted > 0L && tmp.exists()) tmp else null
        } else if (com.example.core.engine.GodotAndUnityParser.isGodotPackPath(workspaceArchive.name)) {
            workspaceArchive
        } else {
            null
        }

        val pckReport = if (extractedPack != null) {
            val catalog = com.example.core.engine.GodotAndUnityParser.parseGodotPck(extractedPack, maxEntries = 500)
            val sparseCheck = if (catalog.isSparse && archiveReader.isZipArchive(workspaceArchive)) {
                com.example.core.engine.GodotAndUnityParser.inspectSparseExternalResolution(extractedPack, workspaceArchive, maxEntries = 2000)
            } else null
            if (extractedPack != workspaceArchive) runCatching { extractedPack.delete() }
            buildString {
                appendLine("# ByteLab GodotBackend — ${if (catalog.isSparse) "Sparse PCK (.sparsepck)" else "GDPC Resource Pack"}")
                appendLine("# Path          : $rawPath (${node.sizeBytes} bytes)")
                appendLine("# Pack Format   : v${catalog.packVersion} | Flags: 0x${Integer.toHexString(catalog.packFlags)} | RelFileBase: ${catalog.relFilebase}")
                appendLine("# Godot Version : ${catalog.engineVersion}")
                appendLine("# Project Config: project.godot=${catalog.hasProjectGodot} | project.binary=${catalog.hasProjectBinary}")
                appendLine("# Total Files   : ${catalog.totalFiles} (gd=${catalog.gdCount}, gdc=${catalog.gdcCount}, tscn/scn=${catalog.tscnCount}, tres/res=${catalog.tresCount}, remap=${catalog.remapCount}, import=${catalog.importCount}, media=${catalog.mediaCount})")
                if (catalog.isSparse) {
                    appendLine("# Note          : Sparse PCK stores directory metadata here while external [EXT] payloads live in APK assets/.")
                }
                if (sparseCheck != null && sparseCheck.totalSparseEntries > 0) {
                    appendLine("# Sparse Linker : ${sparseCheck.matchedInApkCount}/${sparseCheck.totalSparseEntries} [EXT] entries resolved in APK assets/ (unmatched=${sparseCheck.unmatchedCount})")
                    sparseCheck.sampleMatches.take(8).forEach { (resPath, zipPath) ->
                        appendLine("#   link: $resPath -> $zipPath")
                    }
                }
                if (!catalog.hasProjectGodot && catalog.hasProjectBinary) {
                    appendLine("# Note          : Exported APK dump — project.godot was compiled into project.binary.")
                }
                catalog.error?.let { appendLine("# Status        : $it") }
                if (catalog.entries.isNotEmpty()) {
                    appendLine()
                    appendLine("# Directory Preview (${catalog.entries.size} of ${catalog.totalFiles}):")
                    catalog.entries.take(160).forEach { e ->
                        val tag = when {
                            e.isRemoval -> "[DEL]"
                            e.isEncrypted -> "[ENC]"
                            e.isSparseExternal -> "[EXT]"
                            else -> "[BIN]"
                        }
                        appendLine("  $tag ${e.path} (off=${e.offset}, size=${e.sizeBytes}, md5=${e.md5Hex.take(12)}…)")
                    }
                }
            }
        } else {
            val bytes = when {
                isPack && archiveReader.isZipArchive(workspaceArchive) ->
                    archiveReader.readEntryBounded(workspaceArchive, rawPath, 512 * 1024).bytes
                else -> ByteArray(0)
            }
            parsePckHeader(rawPath, bytes, node.sizeBytes)
        }
        val engineLabel = if (com.example.core.nativecore.NativeBridge.isAvailable) "Rust JNI" else "JVM"
        return ReconstructionOutput(
            backend = type,
            title = "${node.displayName}.pck.txt",
            virtualPath = node.virtualPath,
            content = pckReport,
            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
            confidence = 0.90f,
            metadataNotes = listOf("Parsed GDPC .pck/.sparsepck directory table via $engineLabel."),
            availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    internal fun parsePckHeader(path: String, bytes: ByteArray, sizeBytes: Long): String {
        if (bytes.size < 20) return "# Malformed or empty Godot PCK: $path (${bytes.size} bytes)"
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        if (magic != "GDPC") {
            return "# Expected GDPC magic header, found '$magic' in $path"
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val packFormat = buf.getInt(4)
        val verMajor = buf.getInt(8)
        val verMinor = buf.getInt(12)
        val verPatch = buf.getInt(16)

        var pos = 20
        var flags = 0
        var fileBase = 0L
        if (packFormat >= 2 && pos + 12 <= bytes.size) {
            flags = buf.getInt(pos)
            fileBase = buf.getLong(pos + 4)
            pos += 12
        }
        // Reserved 16 * 4 = 64 bytes
        val reservedBytes = 64
        if (pos + reservedBytes + 4 > bytes.size) {
            return buildString {
                appendLine("# ByteLab GodotBackend — GDPC Resource Pack Metadata (Truncated Header)")
                appendLine("# Path          : $path ($sizeBytes bytes)")
                appendLine("# Pack Format   : v$packFormat")
                appendLine("# Godot Version : $verMajor.$verMinor.$verPatch")
                appendLine("# Note          : Slice ended before file directory table.")
            }
        }
        pos += reservedBytes
        val rawFileCount = buf.getInt(pos)
        pos += 4

        val fileCountValid = rawFileCount in 0..MAX_PCK_DIRECTORY_ENTRIES
        val plainResources = ArrayList<String>()
        val compiledResources = ArrayList<String>()
        val otherResources = ArrayList<String>()
        var parsedEntries = 0

        if (fileCountValid) {
            for (i in 0 until rawFileCount) {
                if (pos + 4 > bytes.size) break
                val pathLen = buf.getInt(pos)
                pos += 4
                if (pathLen <= 0 || pathLen > MAX_PATH_LEN || pos + pathLen + 32 > bytes.size) break
                val entryPath = String(bytes, pos, pathLen, Charsets.UTF_8).trimEnd('\u0000')
                pos += pathLen
                val entryOffset = buf.getLong(pos)
                val entrySize = buf.getLong(pos + 8)
                val md5Hex = bytes.copyOfRange(pos + 16, pos + 32).joinToString("") { "%02x".format(it) }.take(12)
                pos += 32
                parsedEntries++

                val line = "$entryPath (off=$entryOffset, size=$entrySize, md5=$md5Hex…)"
                when {
                    entryPath.endsWith(".gdc") || entryPath.endsWith(".scn") -> compiledResources.add(line)
                    entryPath.endsWith(".gd") || entryPath.endsWith(".tscn") ||
                        entryPath.endsWith(".tres") || entryPath.endsWith("project.godot") -> plainResources.add(line)
                    else -> otherResources.add(line)
                }
            }
        }

        // Fallback hint scan only if structured directory had zero entries
        val fallbackHints = if (parsedEntries == 0) {
            Regex("""res://[A-Za-z0-9_./-]+""")
                .findAll(String(bytes, Charsets.ISO_8859_1))
                .map { it.value }
                .distinct()
                .take(40)
                .toList()
        } else emptyList()

        return buildString {
            appendLine("# ByteLab GodotBackend — GDPC Resource Pack Metadata")
            appendLine("# Path          : $path ($sizeBytes bytes)")
            appendLine("# Pack Format   : v$packFormat")
            appendLine("# Godot Version : $verMajor.$verMinor.$verPatch")
            if (packFormat >= 2) {
                appendLine("# Flags         : 0x${Integer.toHexString(flags)} | File Base: $fileBase")
            }
            appendLine("# Declared Files: $rawFileCount ${if (fileCountValid) "(parsed $parsedEntries)" else "(rejected out-of-bounds count)"}")
            if (plainResources.isNotEmpty()) {
                appendLine()
                appendLine("# Readable Source / Scene Assets (${plainResources.size}):")
                plainResources.take(40).forEach { appendLine("  [SRC] $it") }
            }
            if (compiledResources.isNotEmpty()) {
                appendLine()
                appendLine("# Compiled Bytecode / Binary Scenes (${compiledResources.size}):")
                compiledResources.take(40).forEach { appendLine("  [BIN] $it") }
            }
            if (otherResources.isNotEmpty()) {
                appendLine()
                appendLine("# Other Packaged Resources (${otherResources.size}):")
                otherResources.take(40).forEach { appendLine("  [RES] $it") }
            }
            if (fallbackHints.isNotEmpty()) {
                appendLine()
                appendLine("# Embedded Resource Path Hints (${fallbackHints.size}):")
                fallbackHints.forEach { appendLine("  $it") }
            }
        }
    }

    private fun buildGodotRecoveryReport(workspaceArchive: File, tempDexDir: File): String {
        val isZip = archiveReader.isZipArchive(workspaceArchive)
        val entries = if (isZip) archiveReader.listEntriesLazily(workspaceArchive) else emptyList()
        val hasProjGodot = entries.any { it.path.endsWith("project.godot", true) }
        val projBinEntry = entries.firstOrNull { it.path.endsWith("project.binary", true) }
        val gdCount = entries.count { it.path.endsWith(".gd", true) }
        val gdcCount = entries.count { it.path.endsWith(".gdc", true) }
        val gdShaderCount = entries.count { it.path.endsWith(".gdshader", true) }
        val remapEntries = entries.filter { it.path.endsWith(".remap", true) }
        val importCount = entries.count { it.path.endsWith(".import", true) }
        val packs = entries.filter { it.path.endsWith(".pck", true) || it.path.endsWith(".sparsepck", true) }

        val decodedCfg = if (projBinEntry != null && isZip) {
            val bytes = archiveReader.readEntryBounded(workspaceArchive, projBinEntry.path, 4 * 1024 * 1024).bytes
            com.example.core.engine.GodotAndUnityParser.decodeProjectBinaryBytes(bytes)
        } else null

        return buildString {
            appendLine("# ByteLab Godot Export Recovery Report")
            appendLine()
            appendLine("## What Was Found in the Archive")
            appendLine("- **project.godot (original plaintext)**: ${if (hasProjGodot) "Yes" else "No (compiled into `project.binary`)"}")
            appendLine("- **project.binary (ECFG)**: ${projBinEntry?.path ?: "Not found"}")
            if (decodedCfg?.ok == true) {
                appendLine("  - Reconstructed into `Godot Project/project.godot` (**${decodedCfg.propertyCount}** properties, config_version=${decodedCfg.configVersion})")
                decodedCfg.projectName?.let { appendLine("  - Project Name: `$it`") }
                decodedCfg.mainScene?.let { appendLine("  - Main Scene: `$it`") }
                if (decodedCfg.features.isNotEmpty()) appendLine("  - Features: ${decodedCfg.features.joinToString(", ")}")
                if (decodedCfg.autoloads.isNotEmpty()) {
                    appendLine("  - Autoloads (${decodedCfg.autoloads.size}):")
                    decodedCfg.autoloads.forEach { (name, target) -> appendLine("    - `$name` → `$target`") }
                }
            }
            appendLine("- **GDScript source (`.gd`)**: $gdCount")
            appendLine("- **Compiled GDScript bytecode (`.gdc`)**: $gdcCount")
            appendLine("- **Shaders (`.gdshader`)**: $gdShaderCount")
            appendLine("- **Remap stubs (`.remap`)**: ${remapEntries.size}")
            appendLine("- **Import descriptors (`.import`)**: $importCount")
            appendLine("- **Resource packs (`.pck` / `.sparsepck`)**: ${packs.size}")
            packs.forEach { p -> appendLine("  - `${p.path}` (${p.uncompressedSize} bytes)") }

            if (remapEntries.isNotEmpty() && isZip) {
                appendLine()
                appendLine("## Sample `.remap` Resolutions (up to 40)")
                remapEntries.take(40).forEach { entry ->
                    val txt = String(archiveReader.readEntryBounded(workspaceArchive, entry.path, 16 * 1024).bytes, Charsets.UTF_8)
                    val remap = com.example.core.engine.GodotAndUnityParser.parseGodotRemap(txt)
                    val resolved = com.example.core.engine.GodotAndUnityParser.resolveRemapTargetInZip(workspaceArchive, entry.path, txt)
                    appendLine("- `${entry.path}` → `${remap.path ?: "?"}`" + (resolved?.let { " (found: `$it`)" } ?: " (inside pack)"))
                }
            }

            appendLine()
            appendLine("## Important Export Limitation (Honest Provenance)")
            appendLine("Exported Godot APKs do **not** ship original editable `.gd` source files or comments:")
            appendLine("- Godot compiles `.gd` scripts into `.gdc` (`GDSC`) bytecode and replaces original `.tres`/`.tscn`/`.gd` entries with `.remap` pointers.")
            appendLine("- Android wrapper classes (`com.godot.game.GodotApp`, `androidx.*`, `kotlin.*`) are separated under `Android Wrapper (Java)/` and `Libraries & Framework/` so they do not pollute `Godot Project/`.")
            appendLine("- To open/inspect a compiled project, start with the reconstructed `Godot Project/project.godot`, inspect `.remap` / `.gdc` metadata stubs for autoloads and likely API symbols, and check `assets.sparsepck`/`.pck` for packed binaries.")
        }
    }

    companion object {
        private const val MAX_PCK_DIRECTORY_ENTRIES = 50_000
        private const val MAX_PATH_LEN = 1024
    }
}
