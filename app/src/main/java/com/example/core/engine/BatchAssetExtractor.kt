package com.example.core.engine

import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipFile

/**
 * One-tap batch asset extractor (#10) and pure-JVM sprite sheet slicer geometry (#8).
 * Prefers the Rust single-pass streaming extractor and uses a single-pass 128 KB JVM fallback
 * (never opens the same ZIP entry twice and never buffers whole media files in RAM).
 */
object BatchAssetExtractor {

    private const val PROBE_BYTES = 64 * 1024
    private const val STREAM_BUF_BYTES = 128 * 1024
    private val UNSAFE_NAME_REGEX = Regex("""[^A-Za-z0-9._-]""")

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

        // Fast path: single-pass Rust streaming extractor with native hex/Ogg/Godot magic detection
        if (NativeBridge.isAvailable) {
            onProgress?.invoke(1, 2)
            val raw = NativeBridge.batchExtractMediaJson(
                zipPath = archiveFile.absolutePath,
                destDir = outputDir.absolutePath,
                filter = filter.name,
                maxFiles = 20_000
            )
            if (raw != null) {
                val parsed = runCatching {
                    val obj = Json.parseToJsonElement(raw).jsonObject
                    if (obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
                        onProgress?.invoke(2, 2)
                        BatchExtractResult(
                            extractedCount = obj["extracted_count"]?.jsonPrimitive?.intOrNull ?: 0,
                            skippedCount = obj["skipped_count"]?.jsonPrimitive?.intOrNull ?: 0,
                            totalBytes = obj["total_bytes"]?.jsonPrimitive?.longOrNull ?: 0L,
                            outputDir = outputDir,
                            mismatchedFixedCount = obj["mismatched_fixed_count"]?.jsonPrimitive?.intOrNull ?: 0
                        )
                    } else null
                }.getOrNull()
                if (parsed != null) return parsed
            }
        }

        // Single-pass streaming JVM fallback (never re-opens entries or calls readBytes())
        var extracted = 0
        var skipped = 0
        var totalBytes = 0L
        var mismatched = 0
        val probeBuf = ByteArray(PROBE_BYTES)
        val streamBuf = ByteArray(STREAM_BUF_BYTES)

        runCatching {
            ZipFile(archiveFile).use { zf ->
                val entries = zf.entries().asSequence().filter { !it.isDirectory }.toList()
                val total = entries.size.coerceAtLeast(1)
                entries.forEachIndexed { idx, entry ->
                    if (idx == 0 || idx + 1 == total || idx % 20 == 0) {
                        onProgress?.invoke(idx + 1, total)
                    }
                    zf.getInputStream(entry).use { input ->
                        var probeLen = 0
                        var hitEof = false
                        while (probeLen < probeBuf.size) {
                            val r = input.read(probeBuf, probeLen, probeBuf.size - probeLen)
                            if (r <= 0) {
                                hitEof = true
                                break
                            }
                            probeLen += r
                        }
                        if (probeLen <= 0) {
                            skipped++
                            return@use
                        }
                        val header = if (probeLen == probeBuf.size) probeBuf else probeBuf.copyOf(probeLen)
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
                            return@use
                        }

                        val safeBase = MediaSignatureDetector.stripImportSuffix(entry.name)
                            .replace('\\', '/')
                            .substringAfterLast('/')
                            .replace(UNSAFE_NAME_REGEX, "_")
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

                        val startOff = if (sig.embeddedPayloadOffset in 1 until probeLen) sig.embeddedPayloadOffset else 0
                        var written = 0L
                        BufferedOutputStream(FileOutputStream(dest), STREAM_BUF_BYTES).use { out ->
                            out.write(probeBuf, startOff, probeLen - startOff)
                            written += (probeLen - startOff).toLong()
                            if (!hitEof) {
                                while (true) {
                                    val r = input.read(streamBuf)
                                    if (r <= 0) break
                                    out.write(streamBuf, 0, r)
                                    written += r.toLong()
                                }
                            }
                        }
                        extracted++
                        totalBytes += written
                    }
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
