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

/**
 * Flutter / Dart AOT inspection backend.
 * Exposes engine artifacts, flutter_assets manifests, and Dart AOT snapshot metadata
 * without claiming original Dart source recovery from compiled AOT machine code.
 */
class FlutterBackend(
    private val archiveReader: StreamingArchiveReader,
    private val nativeCppBackend: NativeCppBackend
) : ReconstructionBackend {

    override val type: BackendType = BackendType.FLUTTER

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.FLUTTER_AOT ||
            node.rawArchivePath?.contains("flutter_assets/") == true ||
            node.rawArchivePath?.contains("libflutter.so") == true ||
            node.rawArchivePath?.contains("libapp.so") == true ||
            node.rawArchivePath?.endsWith(".dart") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.virtualPath

        // Plain-text Dart source or Flutter manifest assets
        if (rawPath.endsWith(".dart") || rawPath.endsWith(".json") || rawPath.endsWith(".yaml")) {
            val read = archiveReader.readEntryBounded(workspaceArchive, rawPath)
            val isSource = rawPath.endsWith(".dart") || rawPath.endsWith(".yaml")
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = String(read.bytes, Charsets.UTF_8),
                provenance = if (isSource) SourceProvenance.ORIGINAL_SOURCE else SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.96f,
                isTruncated = read.isTruncated,
                metadataNotes = listOf("Recovered directly from Flutter asset bundle ($rawPath)."),
                availableBackends = listOf(BackendType.FLUTTER, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Binary AOT snapshot (libapp.so / libflutter.so)
        val isAot = rawPath.endsWith(".so")
        val content = if (isAot && archiveReader.isZipArchive(workspaceArchive)) {
            val bytes = archiveReader.readEntryBounded(workspaceArchive, rawPath, 1024 * 1024).bytes
            val elf = nativeCppBackend.inspectElf(bytes)
            val hasDartVmSnapshot = bytes.containsAscii("_kDartVmSnapshot") || bytes.containsAscii("_kDartIsolateSnapshot")
            buildString {
                appendLine("// ByteLab FlutterBackend — DART AOT ARTIFACT REPORT")
                appendLine("// Original Dart source code is NOT recoverable from AOT machine code.")
                appendLine("// Artifact: $rawPath (${node.sizeBytes} bytes)")
                appendLine("// Engine  : ${if (rawPath.contains("libapp.so")) "Compiled Dart Application Snapshot" else "Flutter Engine Runtime"}")
                appendLine("// Dart Snapshot Symbols: ${if (hasDartVmSnapshot) "DETECTED" else "Not found in inspected 1 MB slice"}")
                if (elf != null) {
                    appendLine("// ELF Arch: ${elf.architecture} (${elf.elfClass}, ${elf.endianness})")
                    appendLine("// Debug   : ${if (elf.hasDebugSymbols) "Present" else "Stripped"}")
                    appendLine()
                    appendLine("// Exported Symbols Sample:")
                    elf.exportedSymbols.take(60).forEach { appendLine("//   $it") }
                    appendLine()
                    appendLine("// Dependencies:")
                    elf.neededLibraries.forEach { appendLine("//   $it") }
                }
            }
        } else {
            "// Flutter asset entry: $rawPath\n// Size: ${node.sizeBytes} bytes\n// Switch to Raw Info for hex preview."
        }

        return ReconstructionOutput(
            backend = type,
            title = "${node.displayName}.flutter.txt",
            virtualPath = node.virtualPath,
            content = content,
            provenance = SourceProvenance.GENERATED_APPROXIMATION,
            confidence = 0.78f,
            metadataNotes = listOf(
                "Flutter AOT snapshots compile Dart directly to native instructions.",
                "ByteLab exposes snapshot metadata, assets, and ELF symbols honestly."
            ),
            availableBackends = listOf(BackendType.FLUTTER, BackendType.NATIVE_CPP, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun ByteArray.containsAscii(needle: String): Boolean {
        val target = needle.toByteArray(Charsets.US_ASCII)
        if (target.isEmpty() || this.size < target.size) return false
        outer@ for (i in 0..this.size - target.size) {
            for (j in target.indices) {
                if (this[i + j] != target[j]) continue@outer
            }
            return true
        }
        return false
    }
}
