package com.example.core.engine

import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * One-tap batch asset extractor (#10) and pure-JVM sprite sheet slicer geometry (#8).
 */
object BatchAssetExtractor {

    enum class ExtractFilter(val label: String) {
        ALL_MEDIA("All Media"),
        IMAGES("Images"),
        AUDIO("Audio"),
        VIDEOS("Videos"),
        GAME_ASSETS("Game Assets")
    }

    data class BatchExtractResult(
        val extractedCount: Int,
        val skippedCount: Int,
        val totalBytes: Long,
        val outputDir: File,
        val mismatchedFixedCount: Int
    )

    /**
     * Extracts matching media files from a ZIP/APK/JAR archive using real hex magic-byte
     * detection so `.import` or misnamed files are properly identified and preserved.
     */
    fun extractFromArchive(
        archiveFile: File,
        outputDir: File,
        filter: ExtractFilter = ExtractFilter.ALL_MEDIA,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): BatchExtractResult {
        outputDir.mkdirs()
        if (!archiveFile.exists() || !StreamingArchiveReader().isZipArchive(archiveFile)) {
            return BatchExtractResult(0, 0, 0L, outputDir, 0)
        }
        var extracted = 0
        var skipped = 0
        var totalBytes = 0L
        var mismatched = 0

        runCatching {
            ZipFile(archiveFile).use { zf ->
                val entries = zf.entries().asSequence().filter { !it.isDirectory }.toList()
                val total = entries.size.coerceAtLeast(1)
                entries.forEachIndexed { idx, entry ->
                    onProgress?.invoke(idx + 1, total)
                    val header = zf.getInputStream(entry).use { it.readNBytes(512) }
                    val sig = MediaSignatureDetector.detectBytes(header, entry.name, entry.size.coerceAtLeast(0L))
                    val matches = when (filter) {
                        ExtractFilter.ALL_MEDIA -> sig.category in setOf(
                            MediaSignatureDetector.MediaCategory.IMAGE,
                            MediaSignatureDetector.MediaCategory.AUDIO,
                            MediaSignatureDetector.MediaCategory.VIDEO
                        )
                        ExtractFilter.IMAGES -> sig.category == MediaSignatureDetector.MediaCategory.IMAGE
                        ExtractFilter.AUDIO -> sig.category == MediaSignatureDetector.MediaCategory.AUDIO
                        ExtractFilter.VIDEOS -> sig.category == MediaSignatureDetector.MediaCategory.VIDEO
                        ExtractFilter.GAME_ASSETS -> sig.category == MediaSignatureDetector.MediaCategory.GAME_ASSET
                    }
                    if (!matches) {
                        skipped++
                        return@forEachIndexed
                    }

                    val safeBase = MediaSignatureDetector.stripImportSuffix(entry.name)
                        .replace('\\', '/')
                        .substringAfterLast('/')
                        .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                        .ifBlank { "asset_$idx.${sig.suggestedExtension}" }
                    val folder = File(outputDir, sig.category.label.lowercase(Locale.US).replace(' ', '_'))
                    folder.mkdirs()

                    var outName = safeBase
                    if (sig.extensionMismatch && !outName.lowercase(Locale.US).endsWith(".${sig.suggestedExtension}")) {
                        outName = "$outName.${sig.suggestedExtension}"
                        mismatched++
                    }
                    var dest = File(folder, outName)
                    var dedup = 1
                    while (dest.exists()) {
                        val dot = outName.lastIndexOf('.')
                        dest = if (dot > 0) {
                            File(folder, "${outName.substring(0, dot)}_$dedup${outName.substring(dot)}")
                        } else {
                            File(folder, "${outName}_$dedup")
                        }
                        dedup++
                    }

                    val bytes = zf.getInputStream(entry).use { it.readBytes() }
                    val payload = if (sig.embeddedPayloadOffset > 0 && sig.embeddedPayloadOffset < bytes.size) {
                        bytes.copyOfRange(sig.embeddedPayloadOffset, bytes.size)
                    } else {
                        bytes
                    }
                    dest.writeBytes(payload)
                    extracted++
                    totalBytes += payload.size.toLong()
                }
            }
        }
        return BatchExtractResult(extracted, skipped, totalBytes, outputDir, mismatched)
    }
}

/**
 * Pure-JVM Sprite Sheet Slicer grid geometry calculator (#8).
 */
object SpriteSheetSlicer {

    data class SliceFrame(
        val index: Int,
        val row: Int,
        val col: Int,
        val x: Int,
        val y: Int,
        val width: Int,
        val height: Int
    )

    fun computeFrames(
        imageWidth: Int,
        imageHeight: Int,
        rows: Int,
        cols: Int,
        marginPx: Int = 0,
        spacingPx: Int = 0
    ): List<SliceFrame> {
        val r = rows.coerceIn(1, 32)
        val c = cols.coerceIn(1, 32)
        val m = marginPx.coerceAtLeast(0)
        val s = spacingPx.coerceAtLeast(0)
        val usableW = (imageWidth - m * 2 - s * (c - 1)).coerceAtLeast(1)
        val usableH = (imageHeight - m * 2 - s * (r - 1)).coerceAtLeast(1)
        val cellW = (usableW / c).coerceAtLeast(1)
        val cellH = (usableH / r).coerceAtLeast(1)

        val frames = ArrayList<SliceFrame>(r * c)
        var idx = 0
        for (row in 0 until r) {
            for (col in 0 until c) {
                val x = (m + col * (cellW + s)).coerceIn(0, (imageWidth - 1).coerceAtLeast(0))
                val y = (m + row * (cellH + s)).coerceIn(0, (imageHeight - 1).coerceAtLeast(0))
                val w = cellW.coerceAtMost((imageWidth - x).coerceAtLeast(1))
                val h = cellH.coerceAtMost((imageHeight - y).coerceAtLeast(1))
                frames.add(SliceFrame(idx++, row, col, x, y, w, h))
            }
        }
        return frames
    }
}
