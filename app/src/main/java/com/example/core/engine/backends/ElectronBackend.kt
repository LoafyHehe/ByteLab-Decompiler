package com.example.core.engine.backends

import com.example.core.engine.AsarArchiveParser
import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import java.io.File

/**
 * Electron `.asar` virtual directory & file extraction backend.
 */
class ElectronBackend : ReconstructionBackend {

    override val type: BackendType = BackendType.ELECTRON

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.ELECTRON_FILE

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.displayName
        val bytes = AsarArchiveParser.readEntryBounded(workspaceArchive, rawPath, 384 * 1024)

        val looksText = bytes.isNotEmpty() && isTextPayload(bytes)
        val content = when {
            bytes.isEmpty() -> "// Empty or unpacked entry ($rawPath)"
            looksText -> String(bytes, Charsets.UTF_8)
            else -> buildString {
                appendLine("// Electron ASAR Binary Entry: $rawPath (${bytes.size} bytes)")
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
            confidence = if (looksText) 0.99f else 0.72f,
            metadataNotes = listOf(
                if (looksText) "Extracted verbatim from Electron app.asar archive." else "Binary asset inside Electron app.asar."
            ),
            availableBackends = listOf(BackendType.ELECTRON, BackendType.RAW_INFO),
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
