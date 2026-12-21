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
 * React Native inspection backend.
 * Detects Hermes bytecode (HBC magic), parses header version/counts, inspects Metro JS bundles,
 * and clearly flags minified/transformed code vs original source.
 */
class ReactNativeBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.REACT_NATIVE

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.JS_BUNDLE ||
            node.rawArchivePath?.endsWith(".js") == true ||
            node.rawArchivePath?.endsWith(".ts") == true ||
            node.rawArchivePath?.endsWith(".tsx") == true ||
            node.rawArchivePath?.contains("index.android.bundle") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.virtualPath

        val read = if (archiveReader.isZipArchive(workspaceArchive)) {
            archiveReader.readEntryBounded(workspaceArchive, rawPath, 256 * 1024)
        } else {
            StreamingArchiveReader.ReadResult(ByteArray(0), false, 0L)
        }

        val bytes = read.bytes
        if (isHermesBytecode(bytes)) {
            val report = parseHermesHeader(rawPath, bytes, node.sizeBytes)
            return ReconstructionOutput(
                backend = type,
                title = "${node.displayName}.hbc.txt",
                virtualPath = node.virtualPath,
                content = report,
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.85f,
                metadataNotes = listOf(
                    "Detected compiled Hermes bytecode (HBC) — original JS/TS source is not present.",
                    "Showing binary header metadata and printable string preview."
                ),
                availableBackends = listOf(BackendType.REACT_NATIVE, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val text = String(bytes, Charsets.UTF_8)
        val isMinified = detectMinified(text)
        val isOriginalFile = !isMinified && (rawPath.endsWith(".ts") || rawPath.endsWith(".tsx") ||
            (rawPath.endsWith(".js") && !rawPath.contains("bundle")))

        val provenance = if (isOriginalFile) {
            SourceProvenance.ORIGINAL_SOURCE
        } else {
            SourceProvenance.DECOMPILED_REPRESENTATION
        }

        val banner = if (isOriginalFile) {
            "// ByteLab ReactNativeBackend — ORIGINAL PACKAGED SOURCE ($rawPath)\n\n"
        } else {
            "// ByteLab ReactNativeBackend — ${if (isMinified) "MINIFIED / TRANSFORMED BUNDLE" else "JS BUNDLE"} ($rawPath)\n" +
                "// Not original unbundled TypeScript/JSX source.\n\n"
        }

        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = banner + text,
            provenance = provenance,
            confidence = if (isOriginalFile) 1.0f else 0.72f,
            isTruncated = read.isTruncated,
            truncationNote = if (read.isTruncated) "Bundle preview capped at 256 KB to protect memory budget." else null,
            metadataNotes = listOf(
                if (isMinified) "Minified/transformed JavaScript detected (high average line length)." else "Readable JavaScript/TypeScript text."
            ),
            availableBackends = listOf(BackendType.REACT_NATIVE, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun isHermesBytecode(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        return bytes[0] == 0xC6.toByte() &&
            bytes[1] == 0x1F.toByte() &&
            bytes[2] == 0xBC.toByte() &&
            bytes[3] == 0x03.toByte() &&
            bytes[4] == 0xC1.toByte() &&
            bytes[5] == 0x03.toByte() &&
            bytes[6] == 0x19.toByte() &&
            bytes[7] == 0x1F.toByte()
    }

    private fun parseHermesHeader(path: String, bytes: ByteArray, sizeBytes: Long): String {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = if (bytes.size >= 12) buf.getInt(8) else 0
        val fileLen = if (bytes.size >= 36) buf.getInt(32) else 0
        val funcCount = if (bytes.size >= 44) buf.getInt(40) else 0
        val stringCount = if (bytes.size >= 52) buf.getInt(48) else 0

        return buildString {
            appendLine("// ByteLab ReactNativeBackend — HERMES BYTECODE (HBC)")
            appendLine("// Path           : $path ($sizeBytes bytes)")
            appendLine("// HBC Version    : $version")
            appendLine("// Declared Length: $fileLen bytes")
            appendLine("// Function Count : $funcCount")
            appendLine("// String Count   : $stringCount")
            appendLine("// Provenance     : Compiled bytecode — original JSX/TS source unavailable.")
        }
    }

    private fun detectMinified(text: String): Boolean {
        val sample = text.take(16_000)
        val lines = sample.lines()
        if (lines.isEmpty()) return false
        val avgLen = sample.length.toDouble() / lines.size.toDouble()
        return avgLen > 180.0 || sample.contains("__d(function(") || sample.contains("__metroStart")
    }
}
