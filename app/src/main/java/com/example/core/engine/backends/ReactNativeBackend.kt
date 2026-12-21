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

    internal fun isHermesBytecode(bytes: ByteArray): Boolean {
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

    internal fun parseHermesHeader(path: String, bytes: ByteArray, sizeBytes: Long): String {
        if (bytes.size < 12) return "// Truncated Hermes HBC payload ($path): ${bytes.size} bytes"
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val version = buf.getInt(8)
        val sourceHash = if (bytes.size >= 32) {
            bytes.copyOfRange(12, 32).joinToString("") { "%02x".format(it) }
        } else "truncated"
        val fileLen = if (bytes.size >= 36) buf.getInt(32).toLong() and 0xFFFFFFFFL else 0L
        val globalCodeIndex = if (bytes.size >= 40) buf.getInt(36).toLong() and 0xFFFFFFFFL else 0L
        val funcCount = if (bytes.size >= 44) buf.getInt(40).toLong() and 0xFFFFFFFFL else 0L
        val stringKindCount = if (bytes.size >= 48) buf.getInt(44).toLong() and 0xFFFFFFFFL else 0L
        val identifierCount = if (bytes.size >= 52) buf.getInt(48).toLong() and 0xFFFFFFFFL else 0L
        val stringCount = if (bytes.size >= 56) buf.getInt(52).toLong() and 0xFFFFFFFFL else 0L
        val overflowStringCount = if (bytes.size >= 60) buf.getInt(56).toLong() and 0xFFFFFFFFL else 0L
        val stringStorageSize = if (bytes.size >= 64) buf.getInt(60).toLong() and 0xFFFFFFFFL else 0L
        val regExpCount = if (bytes.size >= 76) buf.getInt(72).toLong() and 0xFFFFFFFFL else 0L

        val stringSamples = extractReadableStrings(bytes, minLen = 5, limit = 30)

        return buildString {
            appendLine("// ByteLab ReactNativeBackend — HERMES BYTECODE (HBC)")
            appendLine("// Path                  : $path ($sizeBytes bytes)")
            appendLine("// HBC Version           : $version")
            appendLine("// Source SHA-1 Hash     : $sourceHash")
            appendLine("// Declared File Length  : $fileLen bytes")
            appendLine("// Global Code Index     : $globalCodeIndex")
            appendLine("// Function Count        : $funcCount")
            appendLine("// String Kind Count     : $stringKindCount")
            appendLine("// Identifier Count      : $identifierCount")
            appendLine("// String Count          : $stringCount")
            appendLine("// Overflow String Count : $overflowStringCount")
            appendLine("// String Storage Size   : $stringStorageSize bytes")
            appendLine("// RegExp Count          : $regExpCount")
            appendLine("// Provenance            : Compiled bytecode — original JSX/TS source unavailable.")
            if (stringSamples.isNotEmpty()) {
                appendLine()
                appendLine("// Readable String Sample (${stringSamples.size}):")
                stringSamples.forEach { appendLine("//   $it") }
            }
        }
    }

    private fun extractReadableStrings(bytes: ByteArray, minLen: Int, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val sb = StringBuilder(64)
        for (i in minOf(80, bytes.size) until bytes.size) {
            val c = bytes[i].toInt() and 0xFF
            if (c in 32..126) {
                if (sb.length < 100) sb.append(c.toChar())
            } else {
                if (sb.length >= minLen) {
                    val s = sb.toString()
                    if (s.any(Char::isLetter)) {
                        out.add(s)
                        if (out.size >= limit) return out.toList()
                    }
                }
                sb.clear()
            }
        }
        return out.toList()
    }

    internal fun detectMinified(text: String): Boolean {
        val sample = text.take(16_000)
        val lines = sample.lines()
        if (lines.isEmpty()) return false
        val avgLen = sample.length.toDouble() / lines.size.toDouble()
        return avgLen > 180.0 ||
            sample.contains("__d(") ||
            sample.contains("__r(") ||
            sample.contains("sourceMappingURL=") ||
            sample.contains("__metroStart")
    }
}
