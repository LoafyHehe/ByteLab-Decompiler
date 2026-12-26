package com.example

import com.example.core.engine.BatchAssetExtractor
import com.example.core.engine.GodotAndUnityParser
import com.example.core.engine.HolidayThemePolicy
import com.example.core.engine.LiveScanProfiler
import com.example.core.engine.MediaSignatureDetector
import com.example.core.engine.ReportExporter
import com.example.core.engine.ScanCheckpoint
import com.example.core.engine.ScanCheckpointStore
import com.example.core.engine.SpriteSheetSlicer
import com.example.core.engine.StringDecoderAndNetworkExtractor
import com.example.core.security.ConfidenceLevel
import com.example.core.security.MalwareScanReport
import com.example.core.security.ScanSensitivity
import com.example.core.security.ThreatCategory
import com.example.core.security.ThreatDisposition
import com.example.core.security.ThreatFinding
import com.example.core.security.ThreatSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class V003FeaturesTest {

    private fun pngHeaderBytes(): ByteArray = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
    )

    private fun jpegHeaderBytes(): ByteArray = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01
    )

    private fun webpHeaderBytes(): ByteArray =
        "RIFF".toByteArray(StandardCharsets.US_ASCII) +
            byteArrayOf(0x20, 0x00, 0x00, 0x00) +
            "WEBP".toByteArray(StandardCharsets.US_ASCII) +
            "VP8 ".toByteArray(StandardCharsets.US_ASCII)

    private fun oggWithMarker(marker: ByteArray): ByteArray {
        val header = ByteArray(28)
        System.arraycopy("OggS".toByteArray(StandardCharsets.US_ASCII), 0, header, 0, 4)
        header[26] = 1
        header[27] = marker.size.toByte()
        return header + marker
    }

    @Test
    fun `stripImportSuffix and effectiveExtension handle single and nested import files`() {
        assertEquals("hero.webp", MediaSignatureDetector.stripImportSuffix("hero.webp.import"))
        assertEquals("clip.ogv", MediaSignatureDetector.stripImportSuffix("clip.ogv.import"))
        assertEquals("sfx.ogg", MediaSignatureDetector.stripImportSuffix("sfx.ogg.import.import"))
        assertEquals("webp", MediaSignatureDetector.effectiveExtension("hero.webp.import"))
        assertEquals("ogv", MediaSignatureDetector.effectiveExtension("cutscene.ogv.import"))
        assertTrue(MediaSignatureDetector.isImportFile("hero.webp.import"))
        assertTrue(MediaSignatureDetector.isRenderableMediaName("hero.webp.import"))
        assertTrue(MediaSignatureDetector.isRenderableMediaName("intro.ogv"))
        assertTrue(MediaSignatureDetector.isRenderableMediaName("bgm.ogg.import"))
    }

    @Test
    fun `detectBytes verifies real hex magic bytes and flags extension mismatches`() {
        val png = MediaSignatureDetector.detectBytes(pngHeaderBytes(), "sprite.png.import")
        assertEquals("png", png.formatId)
        assertEquals(MediaSignatureDetector.MediaCategory.IMAGE, png.category)
        assertTrue(png.isHeaderConfirmed)
        assertTrue(png.isImportWrapped)
        assertFalse(png.extensionMismatch)

        val spoofed = MediaSignatureDetector.detectBytes(jpegHeaderBytes(), "actually_jpeg.png")
        assertEquals("jpeg", spoofed.formatId)
        assertEquals("jpg", spoofed.suggestedExtension)
        assertTrue(spoofed.extensionMismatch)
        assertNotNull(spoofed.mismatchNote)

        val webp = MediaSignatureDetector.detectBytes(webpHeaderBytes(), "icon.webp.import")
        assertEquals("webp", webp.formatId)
        assertEquals(MediaSignatureDetector.MediaCategory.IMAGE, webp.category)

        val theora = oggWithMarker(
            byteArrayOf(0x80.toByte()) + "theora".toByteArray(StandardCharsets.US_ASCII) + ByteArray(40)
        )
        val ogvSig = MediaSignatureDetector.detectBytes(theora, "trailer.ogv")
        assertEquals("ogv", ogvSig.formatId)
        assertEquals(MediaSignatureDetector.MediaCategory.VIDEO, ogvSig.category)

        val opus = oggWithMarker("OpusHead".toByteArray(StandardCharsets.US_ASCII) + ByteArray(16))
        val opusSig = MediaSignatureDetector.detectBytes(opus, "voice.ogg.import")
        assertEquals("opus", opusSig.formatId)
        assertEquals(MediaSignatureDetector.MediaCategory.AUDIO, opusSig.category)
    }

    @Test
    fun `detectBytes unwraps Godot GST2 embedded PNG payload`() {
        val wrapperPrefix = "GST2".toByteArray(StandardCharsets.US_ASCII) + ByteArray(28)
        val combined = wrapperPrefix + pngHeaderBytes()
        val sig = MediaSignatureDetector.detectBytes(combined, "sprite.ctex")
        assertEquals("godot_ctex", sig.formatId)
        assertEquals("image/png", sig.mimeType)
        assertEquals(wrapperPrefix.size, sig.embeddedPayloadOffset)

        val (unwrapped, innerSig) = MediaSignatureDetector.extractRenderableImageBytes(combined)
        assertEquals(pngHeaderBytes().size, unwrapped.size)
        assertEquals("png", innerSig.formatId)
    }

    @Test
    fun `parseGodotImportFile extracts importer path and dest files`() {
        val sample = """
            [remap]
            importer="texture"
            type="CompressedTexture2D"
            uid="uid://abc123"
            path="res://.godot/imported/hero.webp-deadbeef.ctex"

            [deps]
            source_file="res://assets/hero.webp"
            dest_files=["res://.godot/imported/hero.webp-deadbeef.ctex"]
        """.trimIndent()

        val parsed = MediaSignatureDetector.parseGodotImportFile(sample)
        assertNotNull(parsed)
        assertEquals("texture", parsed?.importer)
        assertEquals("res://assets/hero.webp", parsed?.sourceFile)
        assertEquals("res://.godot/imported/hero.webp-deadbeef.ctex", parsed?.importedPath)
        assertEquals(1, parsed?.destFiles?.size)
    }

    @Test
    fun `formatHexDump produces readable offset hex and ascii columns`() {
        val dump = MediaSignatureDetector.formatHexDump(pngHeaderBytes(), maxBytes = 16)
        assertTrue(dump.contains("0000  "))
        assertTrue(dump.contains("89 50 4E 47"))
        assertTrue(dump.contains("PNG"))
    }

    @Test
    fun `GodotAndUnityParser parses tscn scene tree, RSRC binary header, and UnityFS header`() {
        val tscn = """
            [gd_scene format=3 uid="uid://scene1"]
            [ext_resource type="Texture2D" path="res://hero.webp" id="1"]
            [node name="Root" type="Node2D"]
            [node name="Player" type="CharacterBody2D" parent="."]
            speed = 250
        """.trimIndent()
        val summary = GodotAndUnityParser.parseGodotTextResource(tscn)
        assertEquals("Godot Scene (.tscn)", summary.headerKind)
        assertEquals(3, summary.formatVersion)
        assertEquals(1, summary.extResources.size)
        assertEquals(2, summary.nodes.size)
        assertEquals("Player", summary.nodes[1].name)
        val preview = GodotAndUnityParser.formatGodotResourcePreview(tscn)
        assertTrue(preview.contains("Root (Node2D)"))

        val rsrc = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
            .put("RSRC".toByteArray(StandardCharsets.US_ASCII))
            .putInt(0) // little endian
            .putInt(0) // float32
            .putInt(4) // major
            .putInt(3) // minor
            .putInt(5) // format
            .array()
        val rsrcInfo = GodotAndUnityParser.parseGodotBinaryResHeader(rsrc)
        assertTrue(rsrcInfo.contains("4.3"))
        assertTrue(rsrcInfo.contains("Format v5"))

        val unityHeader = "UnityFS\u0000\u0000\u0000\u0000\u00085.x.x\u00002022.3.10f1\u0000player_prefab".toByteArray(StandardCharsets.US_ASCII)
        val unity = GodotAndUnityParser.parseUnityHeader(unityHeader)
        assertTrue(unity.formatLabel.contains("UnityFS"))
        assertTrue(unity.previewStrings.any { it.contains("player_prefab") })
    }

    @Test
    fun `StringDecoderAndNetworkExtractor decodes encodings XOR and extracts endpoints`() {
        val secretB64 = Base64.getEncoder().encodeToString("https://hidden-api.example.com/v1".toByteArray())
        val hexAscii = "7365637265745f746f6b656e" // "secret_token"
        val sample = "b64=$secretB64 hex=$hexAscii url=%48%65%6C%6C%6F uni=\\u0041\\u0042\\u0043"
        val decoded = StringDecoderAndNetworkExtractor.detectAndDecodeStrings(sample)
        assertTrue(decoded.any { it.kind == StringDecoderAndNetworkExtractor.EncodingKind.BASE64 && it.decoded.contains("hidden-api.example.com") })
        assertTrue(decoded.any { it.kind == StringDecoderAndNetworkExtractor.EncodingKind.HEX && it.decoded == "secret_token" })
        assertTrue(decoded.any { it.kind == StringDecoderAndNetworkExtractor.EncodingKind.URL_ENCODED && it.decoded.contains("Hello") })
        assertTrue(decoded.any { it.kind == StringDecoderAndNetworkExtractor.EncodingKind.UNICODE_ESCAPE && it.decoded == "ABC" })

        val xorKey = 0x5A
        val xorHex = "https://example.org/payload".toByteArray().joinToString("") { "%02x".format(it.toInt() xor xorKey) }
        val xorCandidates = StringDecoderAndNetworkExtractor.bruteForceSingleByteXor(xorHex)
        assertTrue(xorCandidates.any { it.decoded == "https://example.org/payload" && it.keyHint == "0x5A" })

        val netSample = """
            https://discord.com/api/webhooks/123456/abcdef
            https://docs.example.com/help
            wss://stream.example.com/ws
            192.168.1.10
            45.33.32.156
        """.trimIndent()
        val endpoints = StringDecoderAndNetworkExtractor.extractEndpoints(netSample, "Config.kt")
        assertTrue(endpoints.any { it.kind == StringDecoderAndNetworkExtractor.EndpointKind.WEBHOOK })
        assertTrue(endpoints.any { it.kind == StringDecoderAndNetworkExtractor.EndpointKind.URL })
        assertTrue(endpoints.any { it.kind == StringDecoderAndNetworkExtractor.EndpointKind.WEBSOCKET })
        assertTrue(endpoints.any { it.kind == StringDecoderAndNetworkExtractor.EndpointKind.PRIVATE_IP && it.value == "192.168.1.10" })
        assertTrue(endpoints.any { it.kind == StringDecoderAndNetworkExtractor.EndpointKind.PUBLIC_IP && it.value == "45.33.32.156" })
    }

    @Test
    fun `BatchAssetExtractor extracts hex-verified media and fixes mismatched extensions`() {
        val tempDir = Files.createTempDirectory("bytelab_batch_test").toFile()
        try {
            val zipFile = File(tempDir, "bundle.zip")
            ZipOutputStream(zipFile.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("assets/disguised.png"))
                zos.write(jpegHeaderBytes())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/hero.webp.import"))
                zos.write(webpHeaderBytes())
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("assets/readme.txt"))
                zos.write("plain text".toByteArray())
                zos.closeEntry()
            }
            val outDir = File(tempDir, "out")
            val result = BatchAssetExtractor.extractFromArchive(zipFile, outDir, BatchAssetExtractor.ExtractFilter.IMAGES)
            assertEquals(2, result.extractedCount)
            assertEquals(1, result.skippedCount)
            assertEquals(1, result.mismatchedFixedCount)
            val extractedNames = outDir.walkTopDown().filter { it.isFile }.map { it.name }.toSet()
            assertTrue(extractedNames.any { it.endsWith(".jpg") })
            assertTrue(extractedNames.any { it == "hero.webp" })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `SpriteSheetSlicer computes exact grid frames with margin and spacing`() {
        val frames = SpriteSheetSlicer.computeFrames(
            imageWidth = 100,
            imageHeight = 50,
            rows = 2,
            cols = 4,
            marginPx = 2,
            spacingPx = 2
        )
        assertEquals(8, frames.size)
        assertEquals(0, frames[0].row)
        assertEquals(0, frames[0].col)
        assertEquals(2, frames[0].x)
        assertEquals(2, frames[0].y)
        assertEquals(1, frames[7].row)
        assertEquals(3, frames[7].col)
    }

    @Test
    fun `ScanProfiler and ScanCheckpointStore record telemetry and persist resume state`() {
        val profiler = LiveScanProfiler()
        profiler.start("Indexing")
        profiler.recordBytes(2L * 1024L * 1024L, files = 12)
        profiler.recordCacheHit()
        profiler.recordCacheHit()
        profiler.recordCacheMiss()
        val snap = profiler.snapshot()
        assertTrue(snap.isActive)
        assertEquals("Indexing", snap.phaseLabel)
        assertEquals(12, snap.filesProcessed)
        assertEquals(66, snap.cacheHitRatePct)
        profiler.finish()
        assertFalse(profiler.snapshot().isActive)

        val tempDir = Files.createTempDirectory("bytelab_cp_test").toFile()
        try {
            val target = File(tempDir, "large_game.apk").apply { writeText("stub") }
            val store = ScanCheckpointStore(File(tempDir, "checkpoint.json"))
            assertNull(store.loadPending())
            store.save(
                ScanCheckpoint(
                    checkpointId = "cp1",
                    displayName = "large_game.apk",
                    filePath = target.absolutePath,
                    totalSizeBytes = target.length(),
                    completedEntries = 10,
                    totalEntries = 100,
                    progressFraction = 0.1f,
                    lastPhase = "Decompiling"
                )
            )
            val loaded = store.loadPending()
            assertNotNull(loaded)
            assertEquals("cp1", loaded?.checkpointId)
            assertEquals("Decompiling", loaded?.lastPhase)
            store.clear()
            assertNull(store.loadPending())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `HolidayThemePolicy New Year 2027 window is strictly Jan 1 through Jan 14`() {
        fun epochFor(year: Int, month: Int, day: Int): Long =
            LocalDate.of(year, month, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        assertFalse(HolidayThemePolicy.isNewYearSeasonAvailable(epochFor(2026, 12, 31), ZoneOffset.UTC))
        assertTrue(HolidayThemePolicy.isNewYearSeasonAvailable(epochFor(2027, 1, 1), ZoneOffset.UTC))
        assertTrue(HolidayThemePolicy.isNewYearSeasonAvailable(epochFor(2027, 1, 14), ZoneOffset.UTC))
        assertFalse(HolidayThemePolicy.isNewYearSeasonAvailable(epochFor(2027, 1, 15), ZoneOffset.UTC))
    }

    @Test
    fun `ReportExporter generates markdown including threats and extracted endpoints`() {
        val report = MalwareScanReport(
            scanId = "s1",
            projectId = "p1",
            targetName = "sample.apk",
            targetSha256 = "abc123",
            scannedAtMs = 1_700_000_000_000L,
            scanDurationMs = 1200L,
            filesScanned = 42,
            bytesScanned = 4096L,
            sensitivity = ScanSensitivity.BALANCED,
            overallRiskLevel = ThreatSeverity.HIGH,
            overallScore = 72,
            confirmedMaliciousCount = 1,
            suspiciousCount = 0,
            inconclusiveCount = 0,
            benignContextCount = 0,
            findings = listOf(
                ThreatFinding(
                    id = "f1",
                    classification = ThreatCategory.DATA_EXFILTRATION,
                    disposition = ThreatDisposition.CONFIRMED_MALICIOUS,
                    severity = ThreatSeverity.HIGH,
                    confidencePct = 95,
                    confidenceLevel = ConfidenceLevel.VERY_HIGH,
                    title = "Webhook Exfiltration",
                    affectedFile = "NetClient.kt",
                    lineNumber = 18,
                    codeExcerpt = "discord.com/api/webhooks",
                    explanation = "Sends data to external webhook.",
                    whySuspicious = "Posts device data to a hardcoded webhook endpoint.",
                    supportingIndicators = listOf("discord.com/api/webhooks"),
                    legitimateExplanations = emptyList(),
                    recommendedAction = "Remove webhook call.",
                    matchedRuleIds = listOf("RULE_1")
                )
            )
        )
        val md = ReportExporter.buildMarkdownReport(
            title = "ByteLab Scan Report",
            malwareReport = report,
            endpoints = listOf(
                StringDecoderAndNetworkExtractor.ExtractedEndpoint(
                    value = "https://discord.com/api/webhooks/1/2",
                    kind = StringDecoderAndNetworkExtractor.EndpointKind.WEBHOOK,
                    sourceFile = "NetClient.kt"
                )
            )
        )
        assertTrue(md.contains("sample.apk"))
        assertTrue(md.contains("Webhook Exfiltration"))
        assertTrue(md.contains("https://discord.com/api/webhooks/1/2"))
    }

    @Test
    fun `detectBytes unwraps Godot RSRC oggvorbisstr and sample WAV payloads and streams offset copy`() {
        val tempDir = Files.createTempDirectory("bytelab_godot_payload_test").toFile()
        try {
            val oggBytes = oggWithMarker(
                byteArrayOf(0x01) + "vorbis".toByteArray(StandardCharsets.US_ASCII) + ByteArray(24)
            )
            val rsrcPrefix = "RSRC".toByteArray(StandardCharsets.US_ASCII) + ByteArray(92)
            val oggContainer = rsrcPrefix + oggBytes
            val oggFile = File(tempDir, "bgm.oggvorbisstr").apply { writeBytes(oggContainer) }

            val oggSig = MediaSignatureDetector.detectFile(oggFile)
            assertEquals("godot_ogg", oggSig.formatId)
            assertEquals(MediaSignatureDetector.MediaCategory.AUDIO, oggSig.category)
            assertEquals("ogg", oggSig.suggestedExtension)
            assertEquals(rsrcPrefix.size, oggSig.embeddedPayloadOffset)

            val unwrappedOgg = File(tempDir, "unwrapped.ogg")
            assertTrue(MediaSignatureDetector.copyPayloadFromOffset(oggFile, oggSig.embeddedPayloadOffset.toLong(), unwrappedOgg))
            assertTrue(unwrappedOgg.readBytes().contentEquals(oggBytes))

            val wavBytes = "RIFF".toByteArray(StandardCharsets.US_ASCII) +
                byteArrayOf(0x24, 0x00, 0x00, 0x00) +
                "WAVE".toByteArray(StandardCharsets.US_ASCII) +
                "fmt ".toByteArray(StandardCharsets.US_ASCII) +
                ByteArray(24)
            val samplePrefix = "RSRC".toByteArray(StandardCharsets.US_ASCII) + ByteArray(64)
            val sampleFile = File(tempDir, "hit.sample").apply { writeBytes(samplePrefix + wavBytes) }

            val wavSig = MediaSignatureDetector.detectFile(sampleFile)
            assertEquals("godot_wav", wavSig.formatId)
            assertEquals(MediaSignatureDetector.MediaCategory.AUDIO, wavSig.category)
            assertEquals("wav", wavSig.suggestedExtension)
            assertEquals(samplePrefix.size, wavSig.embeddedPayloadOffset)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `resolveGodotImportCompanionInZip resolves sibling imported path and fuzzy stem`() {
        val tempDir = Files.createTempDirectory("bytelab_zip_import_test").toFile()
        try {
            val zipFile = File(tempDir, "game.apk")
            ZipOutputStream(zipFile.outputStream()).use { zos ->
                // 1. Direct sibling
                zos.putNextEntry(ZipEntry("assets/ui/icon.png"))
                zos.write(pngHeaderBytes())
                zos.closeEntry()

                // 2. Godot .godot/imported/ path referenced by `path=`
                zos.putNextEntry(ZipEntry("assets/.godot/imported/theme.ogg-abcdef12.oggvorbisstr"))
                zos.write("RSRC".toByteArray(StandardCharsets.US_ASCII) + ByteArray(16))
                zos.closeEntry()

                // 3. Fuzzy stem match inside .import/
                zos.putNextEntry(ZipEntry("assets/.import/hero_banner.webp-99887766.stex"))
                zos.write("GST2".toByteArray(StandardCharsets.US_ASCII) + ByteArray(16))
                zos.closeEntry()
            }

            val siblingMatch = MediaSignatureDetector.resolveGodotImportCompanionInZip(
                zipFile = zipFile,
                archiveInternalPath = "assets/ui/icon.png.import",
                importText = "[remap]\nimporter=\"texture\"\n"
            )
            assertEquals("assets/ui/icon.png", siblingMatch)

            val pathMatch = MediaSignatureDetector.resolveGodotImportCompanionInZip(
                zipFile = zipFile,
                archiveInternalPath = "assets/audio/theme.ogg.import",
                importText = """
                    [remap]
                    importer="oggvorbisstr"
                    path="res://.godot/imported/theme.ogg-abcdef12.oggvorbisstr"
                """.trimIndent()
            )
            assertEquals("assets/.godot/imported/theme.ogg-abcdef12.oggvorbisstr", pathMatch)

            val fuzzyMatch = MediaSignatureDetector.resolveGodotImportCompanionInZip(
                zipFile = zipFile,
                archiveInternalPath = "assets/sprites/hero_banner.webp.import",
                importText = "[remap]\nimporter=\"texture\"\n"
            )
            assertEquals("assets/.import/hero_banner.webp-99887766.stex", fuzzyMatch)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `resolveCompanionFile finds fuzzy stem match inside godot imported directory`() {
        val tempDir = Files.createTempDirectory("bytelab_local_import_test").toFile()
        try {
            val spritesDir = File(tempDir, "sprites").apply { mkdirs() }
            val importedDir = File(tempDir, ".godot/imported").apply { mkdirs() }
            val importFile = File(spritesDir, "boss_idle.webp.import").apply {
                writeText("[remap]\nimporter=\"texture\"\ntype=\"CompressedTexture2D\"\n")
            }
            val expectedCtex = File(importedDir, "boss_idle.webp-1234abcd.ctex").apply {
                writeBytes("GST2".toByteArray(StandardCharsets.US_ASCII) + ByteArray(16) + webpHeaderBytes())
            }

            val found = MediaSignatureDetector.resolveCompanionFile(importFile)
            assertNotNull(found)
            assertEquals(expectedCtex.canonicalPath, found?.canonicalPath)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun buildSyntheticGodotPckV2(entries: List<Pair<String, ByteArray>>, sparse: Boolean): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun writeU32(v: Int) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }
        fun writeU64(v: Long) {
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(v).array())
        }
        out.write("GDPC".toByteArray(StandardCharsets.US_ASCII))
        writeU32(2) // pack format v2
        writeU32(4) // Godot major
        writeU32(3) // Godot minor
        writeU32(0) // Godot patch
        writeU32(0) // pack flags
        val fileBasePos = out.size()
        writeU64(0L) // placeholder for file_base
        out.write(ByteArray(64)) // reserved 16 * u32
        writeU32(entries.size)

        var relOffset = 0L
        for ((entryPath, payload) in entries) {
            val pb = entryPath.toByteArray(StandardCharsets.UTF_8)
            val paddedLen = (pb.size + 3) and 3.inv()
            writeU32(paddedLen)
            out.write(pb)
            if (paddedLen > pb.size) out.write(ByteArray(paddedLen - pb.size))
            writeU64(if (sparse) 999_999L else relOffset)
            writeU64(payload.size.toLong())
            out.write(ByteArray(16) { 0xAB.toByte() }) // md5
            writeU32(0) // entry flags
            relOffset += payload.size.toLong()
        }

        val fileBase = out.size().toLong()
        if (!sparse) {
            for ((_, payload) in entries) {
                out.write(payload)
            }
        }
        val bytes = out.toByteArray()
        ByteBuffer.wrap(bytes, fileBasePos, 8).order(ByteOrder.LITTLE_ENDIAN).putLong(fileBase)
        return bytes
    }

    @Test
    fun `GodotAndUnityParser parses v2 pck, sparsepck, remap, gdc, and batch extracts entries`() {
        val tempDir = Files.createTempDirectory("bytelab_godot_pck_test").toFile()
        try {
            val pckFile = File(tempDir, "game.pck")
            val gdcSample = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .put("GDSC".toByteArray(StandardCharsets.US_ASCII))
                .putInt(101) // Godot 4.x
                .putInt(2048) // decompressed hint
                .array() + "\u0000save_manager\u0000unlock_chapter\u0000set_currency\u0000res://scenes/main.tscn\u0000"
                .toByteArray(StandardCharsets.US_ASCII)

            pckFile.writeBytes(
                buildSyntheticGodotPckV2(
                    entries = listOf(
                        "res://project.binary" to "ECFG".toByteArray(StandardCharsets.US_ASCII),
                        "res://scripts/autoload/save_manager.gdc" to gdcSample,
                        "res://assets/ui/MainTheme.tres.remap" to "[remap]\npath=\"res://.godot/exported/MainTheme.res\"\n".toByteArray(StandardCharsets.UTF_8)
                    ),
                    sparse = false
                )
            )

            val catalog = GodotAndUnityParser.parseGodotPck(pckFile, maxEntries = 50)
            assertNull(catalog.error)
            assertEquals(2, catalog.packVersion)
            assertEquals("4.3.0", catalog.engineVersion)
            assertFalse(catalog.isSparse)
            assertFalse(catalog.hasProjectGodot)
            assertTrue(catalog.hasProjectBinary)
            assertEquals(1, catalog.gdcCount)
            assertEquals(1, catalog.remapCount)

            val extractDir = File(tempDir, "extracted")
            val extractedCount = GodotAndUnityParser.extractGodotPckBatch(
                pckFile = pckFile,
                destDir = extractDir,
                prefixFilter = "scripts/",
                maxFiles = 20
            )
            assertEquals(1, extractedCount)
            assertTrue(File(extractDir, "scripts/autoload/save_manager.gdc").exists())

            val sparseFile = File(tempDir, "assets.sparsepck")
            sparseFile.writeBytes(
                buildSyntheticGodotPckV2(
                    entries = listOf("res://assets/hero.webp" to webpHeaderBytes()),
                    sparse = true
                )
            )
            val sparseCatalog = GodotAndUnityParser.parseGodotPck(sparseFile, maxEntries = 50)
            assertNull(sparseCatalog.error)
            assertTrue(sparseCatalog.isSparse)
            assertTrue(sparseCatalog.entries.first().isSparseExternal)

            val remap = GodotAndUnityParser.parseGodotRemap(
                "[remap]\npath=\"res://.godot/exported/scene_select.scn\"\nuid=\"uid://xyz\"\n"
            )
            assertEquals("res://.godot/exported/scene_select.scn", remap.path)
            assertEquals("uid://xyz", remap.uid)

            val gdcReport = GodotAndUnityParser.inspectGdcBytes(gdcSample, "save_manager.gdc")
            assertEquals("GDSC", gdcReport.magic)
            assertTrue(gdcReport.isGodot4)
            assertTrue(gdcReport.isCompressed)
            assertTrue(gdcReport.autoloadRefs.any { it.contains("save_manager") })
            assertTrue(gdcReport.likelyApiSymbols.contains("unlock_chapter"))
            assertTrue(gdcReport.likelyApiSymbols.contains("set_currency"))
            assertTrue(gdcReport.resourcePaths.any { it.contains("main.tscn") })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun buildSyntheticProjectBinary(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun u32(v: Int) = out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        fun writeProp(key: String, variantBytes: ByteArray) {
            val kb = key.toByteArray(StandardCharsets.UTF_8)
            u32(kb.size)
            out.write(kb)
            u32(variantBytes.size)
            out.write(variantBytes)
        }
        fun strVariant(s: String): ByteArray {
            val b = s.toByteArray(StandardCharsets.UTF_8)
            val pad = (b.size + 3) and 3.inv()
            val v = java.io.ByteArrayOutputStream()
            v.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(4).array()) // STRING
            v.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(b.size).array())
            v.write(b)
            if (pad > b.size) v.write(ByteArray(pad - b.size))
            return v.toByteArray()
        }
        fun packedStrArrayVariant(items: List<String>): ByteArray {
            val v = java.io.ByteArrayOutputStream()
            v.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(34).array()) // PACKED_STRING_ARRAY
            v.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(items.size).array())
            for (s in items) {
                val b = s.toByteArray(StandardCharsets.UTF_8)
                val pad = (b.size + 3) and 3.inv()
                v.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(b.size).array())
                v.write(b)
                if (pad > b.size) v.write(ByteArray(pad - b.size))
            }
            return v.toByteArray()
        }

        out.write("ECFG".toByteArray(StandardCharsets.US_ASCII))
        u32(5)
        writeProp("application/config/name", strVariant("MsssDemo"))
        writeProp("application/run/main_scene", strVariant("res://scenes/scene_select.tscn"))
        writeProp("application/config/features", packedStrArrayVariant(listOf("4.3", "Mobile")))
        writeProp("autoload/SaveManager", strVariant("*res://scripts/autoload/save_manager.gd"))
        writeProp("autoload/UnlockManager", strVariant("*res://scripts/autoload/unlock_manager.gd"))
        return out.toByteArray()
    }

    @Test
    fun `Godot APK reconstruction decodes project_binary, resolves remaps, and isolates Android wrapper classes`() {
        val tempDir = Files.createTempDirectory("bytelab_godot_apk_fix").toFile()
        try {
            val ecfg = buildSyntheticProjectBinary()
            val cfg = GodotAndUnityParser.decodeProjectBinaryBytes(ecfg)
            assertTrue(cfg.ok)
            assertEquals(5, cfg.configVersion)
            assertEquals("MsssDemo", cfg.projectName)
            assertEquals("res://scenes/scene_select.tscn", cfg.mainScene)
            assertEquals(2, cfg.autoloads.size)
            assertTrue(cfg.projectGodotIni.contains("config_version=5"))
            assertTrue(cfg.projectGodotIni.contains("[application]"))
            assertTrue(cfg.projectGodotIni.contains("[autoload]"))
            assertTrue(cfg.projectGodotIni.contains("SaveManager=\"*res://scripts/autoload/save_manager.gd\""))
            assertTrue(cfg.projectGodotIni.contains("PackedStringArray(\"4.3\", \"Mobile\")"))

            // Verify wrapper packages are classified as framework code
            assertTrue(com.example.core.engine.DexBinaryParser.isFrameworkPackage("com.godot.game"))
            assertTrue(com.example.core.engine.DexBinaryParser.isFrameworkPackage("androidx"))
            assertTrue(com.example.core.engine.DexBinaryParser.isFrameworkPackage("kotlin"))
            assertTrue(com.example.core.engine.DexBinaryParser.isFrameworkPackage("org.godotengine.godot"))

            // Verify Godot APK structure separates Android wrapper from Godot Project
            val corpus = com.example.core.engine.ReferenceCorpusManager(null)
            assertEquals("Android Wrapper (Java)", corpus.suggestSourceRoot("Godot Engine", isKotlin = false, isFrameworkCode = false))

            val reconstructor = com.example.core.engine.ProjectStructureReconstructor(corpus)
            val entries = listOf(
                com.example.core.engine.ArchiveEntryMeta("assets/project.binary", 64, ecfg.size.toLong(), 0, 0, false),
                com.example.core.engine.ArchiveEntryMeta("assets/assets.sparsepck", 1024, 2048, 0, 0, false),
                com.example.core.engine.ArchiveEntryMeta("assets/scripts/autoload/save_manager.gd.remap", 32, 64, 0, 0, false),
                com.example.core.engine.ArchiveEntryMeta("assets/scripts/autoload/save_manager.gdc", 64, 128, 0, 0, false),
                com.example.core.engine.ArchiveEntryMeta("assets/assets/ui/MainTheme.tres.remap", 32, 64, 0, 0, false),
                com.example.core.engine.ArchiveEntryMeta("assets/shaders/glow.gdshader", 32, 96, 0, 0, false)
            )
            val dexClasses = listOf(
                com.example.core.engine.DexClassSummary(
                    descriptor = "Lcom/godot/game/GodotApp;",
                    binaryName = "com.godot.game.GodotApp",
                    packageName = "com.godot.game",
                    simpleName = "GodotApp",
                    dexEntryName = "classes.dex",
                    accessFlags = 1,
                    superDescriptor = "Landroid/app/Activity;",
                    interfaceCount = 0,
                    fieldCount = 1,
                    methodCount = 2,
                    hasKotlinMetadata = false,
                    isComposeGenerated = false,
                    isFrameworkCode = com.example.core.engine.DexBinaryParser.isFrameworkPackage("com.godot.game")
                )
            )
            val fw = com.example.core.engine.FrameworkDetectionResult(
                primaryFramework = "Godot Engine",
                detectedFrameworks = listOf("Godot Engine"),
                confidenceByFramework = mapOf("Godot Engine" to 0.96f),
                evidence = emptyList()
            )
            val signals = com.example.core.engine.SourceMetadataAnalyzer.ArchiveSignals(
                dexEntries = emptyList(),
                nativeLibs = emptyList(),
                xmlResources = emptyList(),
                assets = entries,
                originalTextSources = emptyList(),
                hasManifest = true,
                hasArsc = false,
                hasFlutterAot = false,
                hasUnityIl2Cpp = false,
                hasUnityMono = false,
                hasReactNative = false,
                hasGodot = true,
                hasHermes = false,
                jsBundles = emptyList(),
                pckFiles = listOf(entries[1]),
                abis = listOf("arm64-v8a")
            )
            val nodes = reconstructor.reconstruct("p_godot", entries, dexClasses, signals, fw)
            val paths = nodes.map { it.virtualPath }.toSet()
            assertTrue("Expected synthesized Godot Project/project.godot", paths.contains("Godot Project/project.godot"))
            assertTrue("Expected BYTELAB_GODOT_RECOVERY_REPORT.md", paths.contains("Godot Project/BYTELAB_GODOT_RECOVERY_REPORT.md"))
            assertTrue("Expected glow.gdshader inside Godot Project", paths.contains("Godot Project/shaders/glow.gdshader"))
            assertFalse("GodotApp must NOT pollute Godot Project/", paths.any { it.startsWith("Godot Project/") && it.contains("GodotApp") })

            val prioritized = com.example.core.engine.StreamingProjectExporter.prioritizeExportNodes(nodes, "{}")
            val topPaths = prioritized.take(5).map { it.virtualPath }
            assertTrue(topPaths.contains("Godot Project/project.godot"))
            assertTrue(topPaths.contains("Godot Project/BYTELAB_GODOT_RECOVERY_REPORT.md"))

            // Verify .remap target resolution inside APK ZIP
            val apkZip = File(tempDir, "godot_game.apk")
            val gdcSample = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
                .put("GDSC".toByteArray(StandardCharsets.US_ASCII))
                .putInt(101).putInt(1024).array() +
                "\u0000save_manager\u0000unlock_chapter\u0000".toByteArray(StandardCharsets.US_ASCII)
            ZipOutputStream(apkZip.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("assets/project.binary"))
                zos.write(ecfg)
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/scripts/autoload/save_manager.gd.remap"))
                zos.write("[remap]\npath=\"res://scripts/autoload/save_manager.gdc\"\n".toByteArray(StandardCharsets.UTF_8))
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/scripts/autoload/save_manager.gdc"))
                zos.write(gdcSample)
                zos.closeEntry()
            }
            val resolved = GodotAndUnityParser.resolveRemapTargetInZip(
                apkZip,
                "assets/scripts/autoload/save_manager.gd.remap",
                "[remap]\npath=\"res://scripts/autoload/save_manager.gdc\"\n"
            )
            assertEquals("assets/scripts/autoload/save_manager.gdc", resolved)

            // Verify GodotBackend decodes synthesized project.godot and resolves .remap -> .gdc
            val backend = com.example.core.engine.backends.GodotBackend(com.example.core.engine.StreamingArchiveReader())
            val projNode = nodes.first { it.virtualPath == "Godot Project/project.godot" }
            val projOut = kotlinx.coroutines.runBlocking { backend.reconstruct(apkZip, tempDir, projNode, null) }
            assertTrue(projOut.content.contains("MsssDemo"))
            assertTrue(projOut.content.contains("[autoload]"))

            val remapNode = nodes.first { it.virtualPath == "Godot Project/scripts/autoload/save_manager.gd.remap" }
            val remapOut = kotlinx.coroutines.runBlocking { backend.reconstruct(apkZip, tempDir, remapNode, null) }
            assertTrue(remapOut.content.contains("assets/scripts/autoload/save_manager.gdc"))
            assertTrue(remapOut.content.contains("unlock_chapter"))
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
