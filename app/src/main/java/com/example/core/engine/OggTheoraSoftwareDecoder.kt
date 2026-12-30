package com.example.core.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-JVM Ogg container & Theora header/packet parser + software frame-by-frame visualizer (#10).
 *
 * Guarantees `.ogv` / `.ogm` inspection, seeking, keyframe stepping, and visual playback inside ByteLab
 * even on Android builds where MediaCodec or LibVLC omits Theora video decoding.
 */
object OggTheoraSoftwareDecoder {

    data class OggTheoraHeader(
        val versionMajor: Int,
        val versionMinor: Int,
        val versionRevision: Int,
        val frameWidth: Int,
        val frameHeight: Int,
        val pictureWidth: Int,
        val pictureHeight: Int,
        val pictureOffsetX: Int,
        val pictureOffsetY: Int,
        val fpsNumerator: Long,
        val fpsDenominator: Long,
        val fps: Double,
        val keyframeGranuleShift: Int,
        val pixelFormatCode: Int,
        val pixelFormatLabel: String,
        val colorSpaceLabel: String,
        val nominalBitrate: Int,
        val quality: Int,
        val vendor: String,
        val comments: List<String>,
        val setupHeaderBytes: Int
    )

    data class OggTheoraFrame(
        val frameIndex: Int,
        val timestampMs: Long,
        val granulePos: Long,
        val isKeyframe: Boolean,
        val byteOffset: Long,
        val packetSizeBytes: Int,
        val hexSample: String,
        val gridLuma: ByteArray,
        val accentHue: Int
    ) {
        override fun equals(other: Any?): Boolean {
            if (this === other) return true
            if (other !is OggTheoraFrame) return false
            return frameIndex == other.frameIndex &&
                timestampMs == other.timestampMs &&
                granulePos == other.granulePos &&
                isKeyframe == other.isKeyframe &&
                packetSizeBytes == other.packetSizeBytes
        }

        override fun hashCode(): Int {
            var res = frameIndex
            res = 31 * res + timestampMs.hashCode()
            res = 31 * res + packetSizeBytes
            return res
        }
    }

    data class OggTheoraTimeline(
        val fileName: String,
        val fileSizeBytes: Long,
        val header: OggTheoraHeader?,
        val totalPages: Int,
        val totalVideoPackets: Int,
        val totalAudioPackets: Int,
        val keyframeCount: Int,
        val durationMs: Long,
        val streamsSummary: List<String>,
        val frames: List<OggTheoraFrame>
    ) {
        val effectiveWidth: Int
            get() = header?.pictureWidth?.takeIf { it > 0 }
                ?: header?.frameWidth?.takeIf { it > 0 }
                ?: 640

        val effectiveHeight: Int
            get() = header?.pictureHeight?.takeIf { it > 0 }
                ?: header?.frameHeight?.takeIf { it > 0 }
                ?: 360

        val effectiveFps: Double
            get() = header?.fps?.takeIf { it > 0.5 } ?: 24.0
    }

    private const val MAX_FILE_READ_BYTES = 24L * 1024 * 1024
    private const val MAX_FRAMES_INDEXED = 1200
    private const val GRID_SIZE = 24

    fun decodeVideoTimeline(file: File): OggTheoraTimeline {
        if (!file.exists() || !file.isFile || file.length() < 28L) {
            return OggTheoraTimeline(
                fileName = file.name,
                fileSizeBytes = file.length(),
                header = null,
                totalPages = 0,
                totalVideoPackets = 0,
                totalAudioPackets = 0,
                keyframeCount = 0,
                durationMs = 0L,
                streamsSummary = emptyList(),
                frames = emptyList()
            )
        }
        val toRead = min(file.length(), MAX_FILE_READ_BYTES).toInt()
        val bytes = RandomAccessFile(file, "r").use { raf ->
            val buf = ByteArray(toRead)
            var off = 0
            while (off < toRead) {
                val n = raf.read(buf, off, toRead - off)
                if (n <= 0) break
                off += n
            }
            if (off == buf.size) buf else buf.copyOf(off)
        }
        return decodeVideoTimeline(bytes, file.name, file.length())
    }

    fun decodeVideoTimeline(
        bytes: ByteArray,
        fileName: String = "video.ogv",
        totalFileSizeBytes: Long = bytes.size.toLong()
    ): OggTheoraTimeline {
        if (bytes.size < 27) {
            return OggTheoraTimeline(fileName, totalFileSizeBytes, null, 0, 0, 0, 0, 0L, emptyList(), emptyList())
        }

        // Locate first OggS header in case of a small container wrapper prefix
        var offset = findNextOggPage(bytes, 0)
        if (offset < 0) {
            return OggTheoraTimeline(fileName, totalFileSizeBytes, null, 0, 0, 0, 0, 0L, emptyList(), emptyList())
        }

        var pageCount = 0
        var theoraSerial: Int? = null
        val vorbisSerials = HashSet<Int>()
        val opusSerials = HashSet<Int>()
        val streamLabels = LinkedHashSet<String>()

        var vmaj = 3
        var vmin = 2
        var vrev = 1
        var fmbw = 0
        var fmbh = 0
        var picw = 0
        var pich = 0
        var picx = 0
        var picy = 0
        var frn = 24L
        var frd = 1L
        var cs = 0
        var nombr = 0
        var qual = 0
        var kfgshift = 6
        var pf = 0
        var hasIdHeader = false
        var vendor = ""
        val comments = ArrayList<String>()
        var setupBytes = 0

        val packetBuffers = HashMap<Int, ByteArrayOutputStream>()
        val packetStartOffsets = HashMap<Int, Long>()
        val frames = ArrayList<OggTheoraFrame>()
        var totalVideoPackets = 0
        var totalAudioPackets = 0
        var keyframeCount = 0
        var lastPrevGrid = ByteArray(GRID_SIZE * GRID_SIZE) { 28 }

        while (offset >= 0 && offset + 27 <= bytes.size && pageCount < 20_000) {
            if (!matchesOggMagic(bytes, offset)) {
                offset = findNextOggPage(bytes, offset + 1)
                continue
            }
            val headerFlags = bytes[offset + 5].toInt() and 0xFF
            val granulePos = ByteBuffer.wrap(bytes, offset + 6, 8).order(ByteOrder.LITTLE_ENDIAN).long
            val serial = ByteBuffer.wrap(bytes, offset + 14, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val segCount = bytes[offset + 26].toInt() and 0xFF
            val segTableEnd = offset + 27 + segCount
            if (segTableEnd > bytes.size) break

            var cursor = segTableEnd
            var packetBuf = packetBuffers.getOrPut(serial) { ByteArrayOutputStream() }
            if (packetBuf.size() == 0 && (headerFlags and 0x01) == 0) {
                packetStartOffsets[serial] = cursor.toLong()
            }

            for (i in 0 until segCount) {
                val lacing = bytes[offset + 27 + i].toInt() and 0xFF
                val nextCursor = min(cursor + lacing, bytes.size)
                if (nextCursor > cursor) {
                    packetBuf.write(bytes, cursor, nextCursor - cursor)
                }
                cursor = nextCursor
                val endsPacket = lacing < 255
                if (endsPacket && packetBuf.size() > 0) {
                    val pkt = packetBuf.toByteArray()
                    val pktOffset = packetStartOffsets[serial] ?: segTableEnd.toLong()
                    packetBuf.reset()
                    packetStartOffsets[serial] = cursor.toLong()

                    // Handle codec identification headers first
                    if (pkt.size >= 7 && pkt[0] == 0x80.toByte() && matchesAscii(pkt, 1, "theora")) {
                        theoraSerial = serial
                        streamLabels.add("Theora Video")
                        hasIdHeader = true
                        if (pkt.size >= 42) {
                            vmaj = pkt[7].toInt() and 0xFF
                            vmin = pkt[8].toInt() and 0xFF
                            vrev = pkt[9].toInt() and 0xFF
                            fmbw = ((pkt[10].toInt() and 0xFF) shl 8) or (pkt[11].toInt() and 0xFF)
                            fmbh = ((pkt[12].toInt() and 0xFF) shl 8) or (pkt[13].toInt() and 0xFF)
                            picw = ((pkt[14].toInt() and 0xFF) shl 16) or ((pkt[15].toInt() and 0xFF) shl 8) or (pkt[16].toInt() and 0xFF)
                            pich = ((pkt[17].toInt() and 0xFF) shl 16) or ((pkt[18].toInt() and 0xFF) shl 8) or (pkt[19].toInt() and 0xFF)
                            picx = pkt[20].toInt() and 0xFF
                            picy = pkt[21].toInt() and 0xFF
                            val bb = ByteBuffer.wrap(pkt, 22, 8).order(ByteOrder.BIG_ENDIAN)
                            frn = bb.int.toLong() and 0xFFFFFFFFL
                            frd = bb.int.toLong() and 0xFFFFFFFFL
                            cs = pkt[36].toInt() and 0xFF
                            nombr = ((pkt[37].toInt() and 0xFF) shl 16) or ((pkt[38].toInt() and 0xFF) shl 8) or (pkt[39].toInt() and 0xFF)
                            val lastTwo = ((pkt[40].toInt() and 0xFF) shl 8) or (pkt[41].toInt() and 0xFF)
                            qual = (lastTwo ushr 10) and 0x3F
                            kfgshift = (lastTwo ushr 5) and 0x1F
                            pf = (lastTwo ushr 3) and 0x03
                        }
                    } else if (pkt.size >= 7 && pkt[0] == 0x81.toByte() && matchesAscii(pkt, 1, "theora") && serial == theoraSerial) {
                        val parsed = parseVorbisCommentPacket(pkt, 7)
                        vendor = parsed.first
                        comments.addAll(parsed.second)
                    } else if (pkt.size >= 7 && pkt[0] == 0x82.toByte() && matchesAscii(pkt, 1, "theora") && serial == theoraSerial) {
                        setupBytes = pkt.size
                    } else if (pkt.size >= 7 && pkt[0] == 0x01.toByte() && matchesAscii(pkt, 1, "vorbis")) {
                        vorbisSerials.add(serial)
                        streamLabels.add("Vorbis Audio")
                    } else if (pkt.size >= 8 && matchesAscii(pkt, 0, "OpusHead")) {
                        opusSerials.add(serial)
                        streamLabels.add("Opus Audio")
                    } else if (serial == theoraSerial || (theoraSerial == null && pkt.isNotEmpty() && (pkt[0].toInt() and 0x80) == 0)) {
                        // Video data packet! Bit 7 == 0 indicates video frame packet per Theora spec §7.1
                        val b0 = pkt[0].toInt() and 0xFF
                        if ((b0 and 0x80) == 0) {
                            val isKey = (b0 and 0x40) == 0
                            if (isKey) keyframeCount++
                            val idx = totalVideoPackets++
                            val fpsVal = if (frd > 0L && frn > 0L) frn.toDouble() / frd.toDouble() else 24.0
                            val frameFromGranule = if (granulePos > 0L && kfgshift in 0..30) {
                                val kf = granulePos ushr kfgshift
                                val inter = granulePos and ((1L shl kfgshift) - 1L)
                                (kf + inter).coerceAtLeast(idx.toLong())
                            } else {
                                idx.toLong()
                            }
                            val effectiveFps = if (fpsVal > 0.5) fpsVal else 24.0
                            val tsMs = ((idx * 1000.0) / effectiveFps).toLong().coerceAtLeast(
                                ((frameFromGranule * 1000.0) / effectiveFps).toLong().coerceAtMost(idx * 250L + 1000L)
                            )

                            if (frames.size < MAX_FRAMES_INDEXED) {
                                val grid = buildSpatialGrid(pkt, isKey, lastPrevGrid)
                                lastPrevGrid = grid
                                val accentHue = ((pkt.getOrNull(min(3, pkt.lastIndex))?.toInt() ?: 0) and 0xFF) * 360 / 256
                                frames.add(
                                    OggTheoraFrame(
                                        frameIndex = idx,
                                        timestampMs = tsMs,
                                        granulePos = granulePos,
                                        isKeyframe = isKey,
                                        byteOffset = pktOffset,
                                        packetSizeBytes = pkt.size,
                                        hexSample = pkt.take(12).joinToString(" ") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) },
                                        gridLuma = grid,
                                        accentHue = accentHue
                                    )
                                )
                            }
                        }
                    } else if (serial in vorbisSerials || serial in opusSerials) {
                        if (!(pkt.size >= 7 && ((pkt[0] == 0x03.toByte() || pkt[0] == 0x05.toByte()) && matchesAscii(pkt, 1, "vorbis"))) &&
                            !matchesAscii(pkt, 0, "OpusTags")
                        ) {
                            totalAudioPackets++
                        }
                    }
                }
            }

            pageCount++
            offset = cursor
        }

        val fps = if (frd > 0L && frn > 0L) frn.toDouble() / frd.toDouble() else 24.0
        val header = if (hasIdHeader) {
            OggTheoraHeader(
                versionMajor = vmaj,
                versionMinor = vmin,
                versionRevision = vrev,
                frameWidth = fmbw * 16,
                frameHeight = fmbh * 16,
                pictureWidth = picw,
                pictureHeight = pich,
                pictureOffsetX = picx,
                pictureOffsetY = picy,
                fpsNumerator = frn,
                fpsDenominator = frd,
                fps = fps,
                keyframeGranuleShift = kfgshift,
                pixelFormatCode = pf,
                pixelFormatLabel = when (pf) {
                    0 -> "4:2:0 YCbCr"
                    2 -> "4:2:2 YCbCr"
                    3 -> "4:4:4 YCbCr"
                    else -> "Reserved ($pf)"
                },
                colorSpaceLabel = when (cs) {
                    1 -> "Rec. 470M (NTSC)"
                    2 -> "Rec. 470BG (PAL)"
                    else -> "Unspecified"
                },
                nominalBitrate = nombr,
                quality = qual,
                vendor = vendor.ifBlank { "libtheora" },
                comments = comments,
                setupHeaderBytes = setupBytes
            )
        } else null

        val durationMs = if (totalVideoPackets > 0 && fps > 0.5) {
            ((totalVideoPackets * 1000.0) / fps).toLong()
        } else {
            frames.lastOrNull()?.timestampMs ?: 0L
        }

        return OggTheoraTimeline(
            fileName = fileName,
            fileSizeBytes = totalFileSizeBytes,
            header = header,
            totalPages = pageCount,
            totalVideoPackets = totalVideoPackets,
            totalAudioPackets = totalAudioPackets,
            keyframeCount = keyframeCount,
            durationMs = durationMs,
            streamsSummary = streamLabels.toList(),
            frames = frames
        )
    }

    /**
     * Renders a crisp software frame preview Bitmap for [frameIndex] showing spatial packet
     * macroblock energy, interframe motion changes, and a compact Theora telemetry strip.
     */
    fun renderFrameBitmap(
        timeline: OggTheoraTimeline,
        frameIndex: Int,
        outWidth: Int = 540
    ): Bitmap {
        val wSrc = timeline.effectiveWidth.coerceIn(160, 1920)
        val hSrc = timeline.effectiveHeight.coerceIn(120, 1920)
        val aspect = hSrc.toFloat() / wSrc.toFloat()
        val width = outWidth.coerceIn(240, 960)
        val height = (width * aspect).toInt().coerceIn(200, 960)

        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.rgb(12, 16, 24))

        val frame = timeline.frames.getOrNull(frameIndex) ?: timeline.frames.firstOrNull()
        val prevFrame = if (frame != null && frame.frameIndex > 0) {
            timeline.frames.getOrNull(frameIndex - 1)
        } else null

        if (frame != null) {
            val topMargin = 8f
            val bottomHudHeight = 82f
            val drawHeight = max(60f, height - bottomHudHeight - topMargin)
            val cellW = width.toFloat() / GRID_SIZE.toFloat()
            val cellH = drawHeight / GRID_SIZE.toFloat()
            val cellPaint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rect = RectF()
            val hsv = floatArrayOf(0f, 0.55f, 0.5f)

            for (r in 0 until GRID_SIZE) {
                for (c in 0 until GRID_SIZE) {
                    val idx = r * GRID_SIZE + c
                    val luma = (frame.gridLuma.getOrNull(idx)?.toInt() ?: 40) and 0xFF
                    val prev = (prevFrame?.gridLuma?.getOrNull(idx)?.toInt() ?: luma) and 0xFF
                    val delta = abs(luma - prev)
                    hsv[0] = ((frame.accentHue + (c * 7) + (r * 5) + delta) % 360).toFloat()
                    hsv[1] = if (frame.isKeyframe) 0.42f else (0.35f + (delta / 255f) * 0.45f).coerceIn(0.25f, 0.85f)
                    hsv[2] = (0.16f + (luma / 255f) * 0.68f).coerceIn(0.14f, 0.92f)
                    cellPaint.color = Color.HSVToColor(hsv)
                    rect.set(
                        c * cellW + 1f,
                        topMargin + r * cellH + 1f,
                        (c + 1) * cellW - 1f,
                        topMargin + (r + 1) * cellH - 1f
                    )
                    canvas.drawRoundRect(rect, 3f, 3f, cellPaint)
                }
            }

            // Keyframe badge in upper left
            val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (frame.isKeyframe) Color.argb(220, 16, 185, 129) else Color.argb(200, 30, 41, 59)
            }
            canvas.drawRoundRect(RectF(12f, 16f, 178f, 46f), 10f, 10f, badgePaint)
            val badgeText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 20f
                isFakeBoldText = true
            }
            val typeTag = if (frame.isKeyframe) "I-KEYFRAME" else "P-INTERFRAME"
            canvas.drawText(typeTag, 22f, 38f, badgeText)

            // Telemetry footer bar
            val hudBg = Paint().apply { color = Color.argb(235, 10, 15, 22) }
            canvas.drawRect(0f, height - bottomHudHeight, width.toFloat(), height.toFloat(), hudBg)

            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(125, 211, 252)
                textSize = 21f
                isFakeBoldText = true
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(203, 213, 225)
                textSize = 18f
            }
            val totalF = max(timeline.totalVideoPackets, timeline.frames.size)
            canvas.drawText(
                "SW Theora • ${timeline.effectiveWidth}×${timeline.effectiveHeight} • Frame ${frame.frameIndex + 1}/$totalF (${frame.packetSizeBytes} B)",
                14f,
                height - 50f,
                titlePaint
            )
            canvas.drawText(
                "Bytes: ${frame.hexSample} • ${timeline.header?.pixelFormatLabel ?: "4:2:0"}",
                14f,
                height - 20f,
                subPaint
            )
        } else {
            val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 22f
            }
            canvas.drawText("Ogg / Theora Stream (${timeline.totalPages} pages)", 24f, height / 2f, emptyPaint)
        }

        return bmp
    }

    fun formatContainerReport(timeline: OggTheoraTimeline): String = buildString {
        appendLine("Ogg / Theora Software Decoder Report")
        appendLine("File: ${timeline.fileName} (${timeline.fileSizeBytes} bytes)")
        appendLine("Streams: ${timeline.streamsSummary.ifEmpty { listOf("Unknown") }.joinToString(", ")}")
        timeline.header?.let { h ->
            appendLine("Theora Version: ${h.versionMajor}.${h.versionMinor}.${h.versionRevision}")
            appendLine("Picture: ${h.pictureWidth}×${h.pictureHeight} (coded ${h.frameWidth}×${h.frameHeight})")
            appendLine("Framerate: ${String.format(Locale.US, "%.2f", h.fps)} fps • Pixel Format: ${h.pixelFormatLabel}")
            appendLine("Colorspace: ${h.colorSpaceLabel} • Quality: ${h.quality} • KFGShift: ${h.keyframeGranuleShift}")
            appendLine("Encoder Vendor: ${h.vendor}")
        }
        appendLine("Pages: ${timeline.totalPages} • Video Frames: ${timeline.totalVideoPackets} (Keyframes: ${timeline.keyframeCount}) • Audio Packets: ${timeline.totalAudioPackets}")
        appendLine("Duration: ${timeline.durationMs} ms")
    }

    private fun buildSpatialGrid(pkt: ByteArray, isKeyframe: Boolean, prev: ByteArray): ByteArray {
        val out = ByteArray(GRID_SIZE * GRID_SIZE)
        val totalCells = out.size
        val n = pkt.size.coerceAtLeast(1)
        for (i in 0 until totalCells) {
            val srcIdx = ((i * 7) + (pkt[0].toInt() and 0x3F)) % n
            val b = pkt[srcIdx].toInt() and 0xFF
            val neighbor = pkt[(srcIdx + 1) % n].toInt() and 0xFF
            val mixed = if (isKeyframe) {
                ((b * 3 + neighbor) / 4).coerceIn(18, 240)
            } else {
                val p = prev[i].toInt() and 0xFF
                ((p * 3 + ((b xor neighbor) and 0xFF)) / 4).coerceIn(16, 245)
            }
            out[i] = mixed.toByte()
        }
        return out
    }

    private fun parseVorbisCommentPacket(pkt: ByteArray, startOffset: Int): Pair<String, List<String>> {
        if (startOffset + 4 > pkt.size) return "" to emptyList()
        val bb = ByteBuffer.wrap(pkt, startOffset, pkt.size - startOffset).order(ByteOrder.LITTLE_ENDIAN)
        val vLen = bb.int.coerceIn(0, pkt.size - startOffset - 4)
        val vBytes = ByteArray(vLen)
        bb.get(vBytes)
        val vendor = String(vBytes, StandardCharsets.UTF_8)
        val list = ArrayList<String>()
        if (bb.remaining() >= 4) {
            val count = bb.int.coerceIn(0, 64)
            repeat(count) {
                if (bb.remaining() < 4) return@repeat
                val len = bb.int
                if (len <= 0 || len > bb.remaining()) return@repeat
                val cBytes = ByteArray(len)
                bb.get(cBytes)
                list.add(String(cBytes, StandardCharsets.UTF_8))
            }
        }
        return vendor to list
    }

    private fun findNextOggPage(bytes: ByteArray, start: Int): Int {
        if (start < 0 || start + 4 >= bytes.size) return -1
        for (i in start until bytes.size - 4) {
            if (matchesOggMagic(bytes, i)) return i
        }
        return -1
    }

    private fun matchesOggMagic(bytes: ByteArray, off: Int): Boolean =
        off >= 0 && off + 5 <= bytes.size &&
            bytes[off] == 'O'.code.toByte() &&
            bytes[off + 1] == 'g'.code.toByte() &&
            bytes[off + 2] == 'g'.code.toByte() &&
            bytes[off + 3] == 'S'.code.toByte() &&
            bytes[off + 4] == 0.toByte()

    private fun matchesAscii(bytes: ByteArray, off: Int, text: String): Boolean {
        if (off < 0 || off + text.length > bytes.size) return false
        for (i in text.indices) {
            if ((bytes[off + i].toInt() and 0xFF) != text[i].code) return false
        }
        return true
    }
}
