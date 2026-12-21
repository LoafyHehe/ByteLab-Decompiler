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
            val bytes = archiveReader.readEntryBounded(workspaceArchive, rawPath, 2 * 1024 * 1024).bytes
            val elf = nativeCppBackend.inspectElf(bytes)
            val snapshotSyms = elf?.exportedSymbols.orEmpty().filter {
                it.contains("kDartVmSnapshot") || it.contains("kDartIsolateSnapshot") || it.contains("Flutter")
            }
            val hasDartMagic = containsInt32Le(bytes, DART_SNAPSHOT_MAGIC_LE)
            val hasDartVmSnapshot = snapshotSyms.any { it.contains("kDartVmSnapshot") || it.contains("kDartIsolateSnapshot") } ||
                bytes.containsAscii("_kDartVmSnapshot") || bytes.containsAscii("_kDartIsolateSnapshot")
            val dartStrings = extractDartStringHints(bytes, limit = 25)
            val flutterAssetsInfo = if (rawPath.contains("libapp.so")) {
                inspectFlutterManifests(workspaceArchive)
            } else emptyList()

            buildString {
                appendLine("// ByteLab FlutterBackend — DART AOT ARTIFACT REPORT")
                appendLine("// Original Dart source code is NOT recoverable from AOT machine code.")
                appendLine("// Artifact: $rawPath (${node.sizeBytes} bytes)")
                appendLine("// Engine  : ${if (rawPath.contains("libapp.so")) "Compiled Dart Application Snapshot" else "Flutter Engine Runtime"}")
                appendLine("// Dart Snapshot Magic (0xF5F5DCDC LE): ${if (hasDartMagic) "DETECTED" else "Not found in inspected slice"}")
                appendLine("// Dart Snapshot Symbols: ${if (hasDartVmSnapshot) "DETECTED" else "Not found in inspected 2 MB slice"}")
                if (elf != null) {
                    appendLine("// ELF Parser : ${if (elf.isStructuredParse) "Structured ELF32/64" else "Bounded Fallback"}")
                    appendLine("// ELF Arch   : ${elf.architecture} / ABI ${elf.abiName} (${elf.elfClass}, ${elf.endianness})")
                    appendLine("// Sections   : ${elf.sectionHeaderCount} | Phdrs: ${elf.programHeaderCount}")
                    appendLine("// Debug      : ${if (elf.hasDebugSymbols) "Present" else "Stripped"}")
                    if (snapshotSyms.isNotEmpty()) {
                        appendLine()
                        appendLine("// Dart / Flutter Snapshot Symbols:")
                        snapshotSyms.take(40).forEach { appendLine("//   $it") }
                    }
                    if (elf.exportedSymbols.isNotEmpty()) {
                        appendLine()
                        appendLine("// Exported Symbols Sample (${elf.exportedSymbols.size}):")
                        elf.exportedSymbols.take(40).forEach { appendLine("//   $it") }
                    }
                    if (elf.neededLibraries.isNotEmpty()) {
                        appendLine()
                        appendLine("// DT_NEEDED Dependencies:")
                        elf.neededLibraries.forEach { appendLine("//   $it") }
                    }
                }
                if (flutterAssetsInfo.isNotEmpty()) {
                    appendLine()
                    appendLine("// Linked Flutter Asset Manifests:")
                    flutterAssetsInfo.forEach { appendLine("//   $it") }
                }
                if (dartStrings.isNotEmpty()) {
                    appendLine()
                    appendLine("// Dart Package / Symbol String Hints:")
                    dartStrings.forEach { appendLine("//   $it") }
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
            confidence = 0.80f,
            metadataNotes = listOf(
                "Flutter AOT snapshots compile Dart directly to native instructions.",
                "ByteLab exposes structured ELF snapshot symbols, magic markers, and asset manifests honestly."
            ),
            availableBackends = listOf(BackendType.FLUTTER, BackendType.NATIVE_CPP, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun inspectFlutterManifests(workspaceArchive: File): List<String> {
        val out = ArrayList<String>()
        listOf(
            "assets/flutter_assets/AssetManifest.json",
            "assets/flutter_assets/FontManifest.json"
        ).forEach { path ->
            runCatching {
                val res = archiveReader.readEntryBounded(workspaceArchive, path, 64 * 1024)
                if (res.bytes.isNotEmpty()) {
                    val snippet = String(res.bytes, Charsets.UTF_8).replace('\n', ' ').take(160)
                    out.add("$path (${res.actualBytesRead} B): $snippet")
                }
            }
        }
        return out
    }

    private fun containsInt32Le(bytes: ByteArray, value: Int): Boolean {
        if (bytes.size < 4) return false
        val b0 = (value and 0xFF).toByte()
        val b1 = ((value ushr 8) and 0xFF).toByte()
        val b2 = ((value ushr 16) and 0xFF).toByte()
        val b3 = ((value ushr 24) and 0xFF).toByte()
        for (i in 0..bytes.size - 4) {
            if (bytes[i] == b0 && bytes[i + 1] == b1 && bytes[i + 2] == b2 && bytes[i + 3] == b3) {
                return true
            }
        }
        return false
    }

    private fun extractDartStringHints(bytes: ByteArray, limit: Int): List<String> {
        val found = LinkedHashSet<String>()
        val sb = StringBuilder(64)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            if (c in 32..126) {
                if (sb.length < 120) sb.append(c.toChar())
            } else {
                if (sb.length >= 10) {
                    val s = sb.toString()
                    if (s.startsWith("package:") || s.startsWith("dart:") || s.contains(".dart")) {
                        found.add(s)
                        if (found.size >= limit) return found.toList()
                    }
                }
                sb.clear()
            }
        }
        return found.toList()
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

    companion object {
        private const val DART_SNAPSHOT_MAGIC_LE = 0xF5F5DCDC.toInt()
    }
}
