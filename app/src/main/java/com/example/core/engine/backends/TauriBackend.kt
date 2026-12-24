package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.TauriBundleParser
import java.io.File

/**
 * Reconstruction backend for Tauri v1/v2 applications.
 * Extracts accessible frontend/config files verbatim and clearly distinguishes
 * reconstructed architecture metadata and compiled Rust binary triage from original source.
 */
class TauriBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.TAURI

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.TAURI_FILE || node.kind == NodeKind.TAURI_CONFIG

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.displayName
        val isZip = archiveReader.isZipArchive(workspaceArchive)

        if (node.virtualPath.endsWith("TAURI_ARCHITECTURE.md", ignoreCase = true) ||
            rawPath == "TAURI_ARCHITECTURE.md"
        ) {
            val report = if (isZip) {
                val entries = archiveReader.listEntriesLazily(workspaceArchive)
                val parsed = TauriBundleParser.inspectArchive(workspaceArchive, entries, archiveReader)
                TauriBundleParser.formatArchitectureReport(parsed)
            } else {
                val parsed = TauriBundleParser.inspectStandaloneBinary(workspaceArchive)
                TauriBundleParser.formatArchitectureReport(parsed)
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = report,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.92f,
                metadataNotes = listOf(
                    "Deterministic Tauri architecture & capability summary.",
                    "Compiled Rust machine code cannot be automatically restored to original .rs source."
                ),
                availableBackends = listOf(BackendType.TAURI, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        if (!isZip) {
            val parsed = TauriBundleParser.inspectStandaloneBinary(workspaceArchive)
            val content = if (node.kind == NodeKind.TAURI_CONFIG && parsed.config?.rawConfigJson != null) {
                parsed.config.rawConfigJson
            } else {
                TauriBundleParser.formatArchitectureReport(parsed)
            }
            val prov = if (node.kind == NodeKind.TAURI_CONFIG && parsed.hasEmbeddedConfigFragment) {
                SourceProvenance.RECONSTRUCTED_METADATA
            } else {
                SourceProvenance.GENERATED_APPROXIMATION
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = prov,
                confidence = parsed.confidence,
                metadataNotes = parsed.recoveryLimitations,
                availableBackends = listOf(BackendType.TAURI, BackendType.RUST_BINARY, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val read = archiveReader.readEntryBounded(workspaceArchive, rawPath, 384 * 1024)
        val bytes = read.bytes
        val looksText = bytes.isNotEmpty() && isTextPayload(bytes)
        val content = when {
            bytes.isEmpty() -> "// Empty Tauri archive entry: $rawPath"
            looksText -> String(bytes, Charsets.UTF_8)
            else -> buildString {
                appendLine("// Tauri Binary Resource: $rawPath (${bytes.size} bytes)")
                appendLine("// Original source cannot be restored directly from compiled binary assets.")
                val lim = minOf(bytes.size, 1024)
                var off = 0
                while (off < lim) {
                    append("%04X: ".format(off))
                    val end = minOf(off + 16, lim)
                    for (j in off until end) append("%02X ".format(bytes[j].toInt() and 0xFF))
                    appendLine()
                    off += 16
                }
            }
        }

        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = content,
            provenance = if (looksText) SourceProvenance.ORIGINAL_SOURCE else SourceProvenance.GENERATED_APPROXIMATION,
            confidence = if (looksText) 0.98f else 0.70f,
            isTruncated = read.isTruncated,
            truncationNote = if (read.isTruncated) "Truncated at 384 KB preview limit." else null,
            metadataNotes = listOf(
                if (looksText) {
                    "Extracted verbatim from Tauri bundle entry ($rawPath)."
                } else {
                    "Binary entry inside Tauri bundle ($rawPath)."
                }
            ),
            availableBackends = listOf(BackendType.TAURI, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun isTextPayload(bytes: ByteArray): Boolean {
        val n = minOf(bytes.size, 1024)
        var ctrl = 0
        for (i in 0 until n) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return false
            if (b < 0x09 || b in 0x0E..0x1F) ctrl++
        }
        return ctrl < n / 10
    }
}
