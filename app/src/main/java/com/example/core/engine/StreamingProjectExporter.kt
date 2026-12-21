package com.example.core.engine

import java.io.BufferedOutputStream
import java.io.File
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Streams a reconstructed developer project archive directly into an OutputStream
 * using bounded buffers so full project export never accumulates the ZIP in RAM.
 */
class StreamingProjectExporter(
    private val archiveReader: StreamingArchiveReader
) {
    suspend fun exportProjectZip(
        sourceFile: File,
        projectName: String,
        nodes: List<ReconstructedNode>,
        metadataJson: String,
        outputStream: OutputStream,
        renderNodeContent: suspend (ReconstructedNode) -> ReconstructionOutput,
        onProgress: (Int, Int, String) -> Unit
    ): ExportSummary {
        var exportedFiles = 0
        var skippedFiles = 0
        var totalBytesOut = 0L

        ZipOutputStream(BufferedOutputStream(outputStream, STREAM_BUF)).use { zipOut ->
            zipOut.setLevel(Deflater.DEFAULT_COMPRESSION)

            // 1. Write ByteLab provenance manifest & metadata
            val readme = buildProvenanceReadme(projectName, nodes)
            totalBytesOut += writeTextEntry(zipOut, "BYTELAB_RECONSTRUCTION_REPORT.md", readme)
            totalBytesOut += writeTextEntry(zipOut, "bytelab_metadata.json", metadataJson)
            exportedFiles += 2

            val exportable = nodes.filter { it.kind != NodeKind.FOLDER }.take(MAX_EXPORT_ENTRIES)
            val total = exportable.size.coerceAtLeast(1)

            for ((index, node) in exportable.withIndex()) {
                val safePath = archiveReader.sanitizeZipPath(node.virtualPath) ?: continue
                onProgress(index + 1, total, node.displayName)

                runCatching {
                    when {
                        // Raw assets/native libs stream directly without holding bytes in RAM
                        node.rawArchivePath != null &&
                            (node.kind == NodeKind.ASSET || node.kind == NodeKind.NATIVE_LIB ||
                                node.kind == NodeKind.FLUTTER_AOT || node.kind == NodeKind.GODOT_PCK ||
                                node.kind == NodeKind.RESOURCE_TABLE) &&
                            node.sizeBytes <= MAX_STREAM_ASSET_BYTES &&
                            archiveReader.isZipArchive(sourceFile) -> {
                            val entry = ZipEntry(safePath)
                            zipOut.putNextEntry(entry)
                            val copied = archiveReader.copyEntryToStreamBounded(
                                sourceFile,
                                node.rawArchivePath,
                                zipOut,
                                MAX_STREAM_ASSET_BYTES
                            )
                            zipOut.closeEntry()
                            totalBytesOut += copied
                            exportedFiles++
                        }

                        // Reconstructed code/XML/metadata renders lazily one class at a time
                        else -> {
                            val rendered = renderNodeContent(node)
                            totalBytesOut += writeTextEntry(zipOut, safePath, rendered.content)
                            exportedFiles++
                        }
                    }
                }.onFailure {
                    skippedFiles++
                }
            }
        }

        return ExportSummary(
            exportedFiles = exportedFiles,
            skippedFiles = skippedFiles,
            approxBytesWritten = totalBytesOut
        )
    }

    private fun writeTextEntry(zipOut: ZipOutputStream, path: String, content: String): Long {
        val entry = ZipEntry(path)
        zipOut.putNextEntry(entry)
        val bytes = content.toByteArray(Charsets.UTF_8)
        zipOut.write(bytes)
        zipOut.closeEntry()
        return bytes.size.toLong()
    }

    private fun buildProvenanceReadme(projectName: String, nodes: List<ReconstructedNode>): String {
        val counts = nodes.filter { it.kind != NodeKind.FOLDER }.groupingBy { it.provenance }.eachCount()
        return buildString {
            appendLine("# ByteLab Reconstruction Report — $projectName")
            appendLine()
            appendLine("Generated with bounded streaming export. ByteLab strictly distinguishes original recovered source from decompiled or inferred output.")
            appendLine()
            appendLine("## Provenance Breakdown")
            SourceProvenance.entries.forEach { p ->
                appendLine("- **${p.shortLabel}**: ${counts[p] ?: 0} items — ${p.description}")
            }
            appendLine()
            appendLine("Note: Comments, local variable names, and original formatting stripped during compilation cannot be recovered.")
        }
    }

    data class ExportSummary(
        val exportedFiles: Int,
        val skippedFiles: Int,
        val approxBytesWritten: Long
    )

    companion object {
        private const val STREAM_BUF = 16 * 1024
        private const val MAX_EXPORT_ENTRIES = 600
        private const val MAX_STREAM_ASSET_BYTES = 16L * 1024L * 1024L
    }
}
