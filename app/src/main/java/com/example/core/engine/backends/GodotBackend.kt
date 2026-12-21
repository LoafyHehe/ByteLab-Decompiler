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

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.GODOT_PCK ||
            node.rawArchivePath?.endsWith(".pck") == true ||
            node.rawArchivePath?.endsWith(".godot") == true ||
            node.rawArchivePath?.endsWith(".gd") == true ||
            node.rawArchivePath?.endsWith(".tscn") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.virtualPath

        // Plain-text Godot files recovered directly
        if (rawPath.endsWith(".godot") || rawPath.endsWith(".gd") || rawPath.endsWith(".tscn") || rawPath.endsWith(".tres")) {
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

        // Binary GDPC .pck inspection
        val bytes = when {
            rawPath.endsWith(".pck") && archiveReader.isZipArchive(workspaceArchive) ->
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 512 * 1024).bytes
            workspaceArchive.name.endsWith(".pck") ->
                workspaceArchive.inputStream().use { inp ->
                    val cap = minOf(workspaceArchive.length(), 512L * 1024L).toInt()
                    val buf = ByteArray(cap)
                    val read = inp.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            else -> ByteArray(0)
        }

        val pckReport = parsePckHeader(rawPath, bytes, node.sizeBytes)
        return ReconstructionOutput(
            backend = type,
            title = "${node.displayName}.pck.txt",
            virtualPath = node.virtualPath,
            content = pckReport,
            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
            confidence = 0.84f,
            metadataNotes = listOf("Parsed GDPC header, Godot engine version, and embedded resource hints."),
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
