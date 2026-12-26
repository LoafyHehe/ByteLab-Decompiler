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
        return node.kind == NodeKind.GODOT_PCK ||
            raw.endsWith(".pck") ||
            raw.endsWith(".sparsepck") ||
            raw.endsWith(".godot") ||
            raw.endsWith("project.binary") ||
            raw.endsWith(".gd") ||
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

        // Plain-text Godot files recovered directly
        if (lower.endsWith(".godot") || lower.endsWith(".gd") || lower.endsWith(".tscn") ||
            lower.endsWith(".tres") || lower.endsWith(".import")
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

        // Godot .remap stub (MainTheme.tres.remap, scene_select.tscn.remap, etc.)
        if (lower.endsWith(".remap")) {
            val read = if (archiveReader.isZipArchive(workspaceArchive)) {
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 64 * 1024)
            } else {
                StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
            }
            val text = String(read.bytes, Charsets.UTF_8)
            val remap = com.example.core.engine.GodotAndUnityParser.parseGodotRemap(text)
            val report = buildString {
                appendLine("# ByteLab Godot .remap Stub Inspector")
                appendLine("# Stub File : $rawPath")
                appendLine("# Target    : ${remap.path ?: "(unspecified)"}")
                remap.type?.let { appendLine("# Type      : $it") }
                remap.importer?.let { appendLine("# Importer  : $it") }
                remap.uid?.let { appendLine("# UID       : $it") }
                appendLine()
                appendLine("# Note: Godot APK exports replace original .tres/.tscn/.gd files with .remap stubs.")
                appendLine("#       The real binary payload resides at the target path above (or inside assets.sparsepck / .pck).")
                appendLine()
                appendLine(text.trimEnd())
            }
            return ReconstructionOutput(
                backend = type,
                title = "${node.displayName}.txt",
                virtualPath = node.virtualPath,
                content = report,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.92f,
                metadataNotes = listOf("Resolved Godot .remap stub target path."),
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
                confidence = 0.74f,
                metadataNotes = listOf("Compiled GDScript bytecode analyzed via $engineLabel (autoloads, resource paths, API symbols)."),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Binary Godot resource (.scn / .res / project.binary)
        if (lower.endsWith(".scn") || lower.endsWith(".res") || lower.endsWith("project.binary")) {
            val read = if (archiveReader.isZipArchive(workspaceArchive)) {
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 256 * 1024)
            } else {
                StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
            }
            val info = com.example.core.engine.GodotAndUnityParser.parseGodotBinaryResHeader(read.bytes)
            val content = buildString {
                appendLine("# ByteLab Godot Binary Resource Inspector — ${node.displayName}")
                appendLine(info)
                if (lower.endsWith("project.binary")) {
                    appendLine("\n# Note: project.binary is the compiled equivalent of project.godot inside exported APKs.")
                }
            }
            return ReconstructionOutput(
                backend = type,
                title = "${node.displayName}.txt",
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.85f,
                metadataNotes = listOf("Parsed Godot binary resource header."),
                availableBackends = listOf(BackendType.GODOT, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Binary GDPC .pck / .sparsepck inspection — Rust fast path with JVM fallback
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
            if (extractedPack != workspaceArchive) runCatching { extractedPack.delete() }
            buildString {
                appendLine("# ByteLab GodotBackend — ${if (catalog.isSparse) "Sparse PCK (.sparsepck)" else "GDPC Resource Pack"}")
                appendLine("# Path          : $rawPath (${node.sizeBytes} bytes)")
                appendLine("# Pack Format   : v${catalog.packVersion} | Flags: 0x${Integer.toHexString(catalog.packFlags)} | RelFileBase: ${catalog.relFilebase}")
                appendLine("# Godot Version : ${catalog.engineVersion}")
                appendLine("# Project Config: project.godot=${catalog.hasProjectGodot} | project.binary=${catalog.hasProjectBinary}")
                appendLine("# Total Files   : ${catalog.totalFiles} (gd=${catalog.gdCount}, gdc=${catalog.gdcCount}, tscn/scn=${catalog.tscnCount}, tres/res=${catalog.tresCount}, remap=${catalog.remapCount}, import=${catalog.importCount}, media=${catalog.mediaCount})")
                if (catalog.isSparse) {
                    appendLine("# Note          : Sparse PCK stores file index metadata here while payloads may live as loose files under assets/ or inside companion packs.")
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
            confidence = 0.88f,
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

    companion object {
        private const val MAX_PCK_DIRECTORY_ENTRIES = 50_000
        private const val MAX_PATH_LEN = 1024
    }
}
