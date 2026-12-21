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

    private fun parsePckHeader(path: String, bytes: ByteArray, sizeBytes: Long): String {
        if (bytes.size < 20) return "# Malformed or empty Godot PCK: $path"
        val magic = String(bytes, 0, 4, Charsets.US_ASCII)
        if (magic != "GDPC") {
            return "# Expected GDPC magic header, found '$magic' in $path"
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val packFormat = buf.getInt(4)
        val verMajor = buf.getInt(8)
        val verMinor = buf.getInt(12)
        val verPatch = buf.getInt(16)

        val resPaths = Regex("""res://[A-Za-z0-9_./-]+""")
            .findAll(String(bytes, Charsets.ISO_8859_1))
            .map { it.value }
            .distinct()
            .take(80)
            .toList()

        return buildString {
            appendLine("# ByteLab GodotBackend — GDPC Resource Pack Metadata")
            appendLine("# Path          : $path ($sizeBytes bytes)")
            appendLine("# Pack Format   : v$packFormat")
            appendLine("# Godot Version : $verMajor.$verMinor.$verPatch")
            appendLine()
            appendLine("# Embedded Resource Paths Sample (${resPaths.size}):")
            if (resPaths.isEmpty()) {
                appendLine("# (No res:// paths visible inside first 512 KB slice)")
            } else {
                resPaths.forEach { appendLine("  $it") }
            }
        }
    }
}
