package com.example

import com.example.core.engine.ApkRepackSigner
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.CrossRefAndCallGraphAnalyzer
import com.example.core.engine.CustomThemePreset
import com.example.core.engine.GameAssetInspector
import com.example.core.engine.HolidayThemePolicy
import com.example.core.engine.PackageDiffEngine
import com.example.core.engine.ProjectToolsEngine
import com.example.core.engine.ThemePresetCodec
import com.example.core.engine.WasmDecompiler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class V002FeaturesTest {

    @Test
    fun `christmas holiday theme stays active through Dec 31 2026 and expires Jan 1 2027`() {
        val dec25 = LocalDate.of(2026, 12, 25).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val dec31 = LocalDate.of(2026, 12, 31).atTime(23, 59).toInstant(ZoneOffset.UTC).toEpochMilli()
        val jan01 = LocalDate.of(2027, 1, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        assertTrue(HolidayThemePolicy.isChristmasSeasonAvailable(dec25, ZoneOffset.UTC))
        assertTrue(HolidayThemePolicy.isChristmasSeasonAvailable(dec31, ZoneOffset.UTC))
        assertFalse(HolidayThemePolicy.isChristmasSeasonAvailable(jan01, ZoneOffset.UTC))
        assertEquals(0L, HolidayThemePolicy.remainingDaysUntilExpiry(jan01, ZoneOffset.UTC))
        assertTrue(HolidayThemePolicy.remainingDaysUntilExpiry(dec25, ZoneOffset.UTC) > 0L)
    }

    @Test
    fun `theme preset json round trip normalizes hex colors and code font choices`() {
        val original = CustomThemePreset(
            id = "festive_pine",
            name = "Festive Pine",
            isDark = true,
            primaryHex = "#d91418",
            heroStartHex = "#42080d",
            heroEndHex = "#0d6e48",
            codeFont = CodeFontChoice.FIRA_CODE,
            fontSizeSp = 14,
            tabSize = 2,
            christmasEffectsEnabled = true
        )
        val json = ThemePresetCodec.exportPresetJson(original)
        val decoded = ThemePresetCodec.importPresetJson(json).getOrThrow()

        assertEquals("Festive Pine", decoded.name)
        assertEquals("#D91418", decoded.primaryHex)
        assertEquals("#42080D", decoded.heroStartHex)
        assertEquals("#0D6E48", decoded.heroEndHex)
        assertEquals(CodeFontChoice.FIRA_CODE, decoded.codeFont)
        assertEquals(14, decoded.fontSizeSp)
        assertEquals(2, decoded.tabSize)
        assertTrue(decoded.christmasEffectsEnabled)
    }

    @Test
    fun `wasm binary parser decodes module magic, export, and add pseudocode`() {
        // Minimal valid WASM binary exporting `add(i32, i32) -> i32`:
        // local.get 0; local.get 1; i32.add; end
        val wasmBytes = byteArrayOf(
            0x00, 0x61, 0x73, 0x6D, // \0asm
            0x01, 0x00, 0x00, 0x00, // version 1
            0x01, 0x07,             // Type section, 7 bytes
            0x01, 0x60, 0x02, 0x7F, 0x7F, 0x01, 0x7F, // 1 func type (i32, i32) -> i32
            0x03, 0x02, 0x01, 0x00, // Function section: 1 func of type 0
            0x07, 0x07, 0x01, 0x03, 'a'.code.toByte(), 'd'.code.toByte(), 'd'.code.toByte(), 0x00, 0x00, // Export "add" func 0
            0x0A, 0x09,             // Code section, 9 bytes
            0x01, 0x07, 0x00,       // 1 body, 7 bytes, 0 locals
            0x20, 0x00,             // local.get 0
            0x20, 0x01,             // local.get 1
            0x6A,                   // i32.add
            0x0B                    // end
        )

        assertTrue(WasmDecompiler.isWasmBinary(wasmBytes))
        val summary = WasmDecompiler.parse(wasmBytes)
        assertEquals(1, summary.version)
        assertEquals(1, summary.types.size)
        assertEquals(1, summary.exports.size)
        assertEquals("add", summary.exports.first().name)
        assertEquals(1, summary.functions.size)

        val watOutput = WasmDecompiler.renderDecompiledOutput("add.wasm", wasmBytes, renderModeWat = true)
        assertTrue(watOutput.contains("local.get 0"))
        assertTrue(watOutput.contains("i32.add"))

        val pseudoOutput = WasmDecompiler.renderDecompiledOutput("add.wasm", wasmBytes, renderModeWat = false)
        assertTrue(pseudoOutput.contains("fn add"))
        assertTrue(pseudoOutput.contains("+"))
    }

    @Test
    fun `split screen diff and archive package diffing report added removed and modified items`() {
        val diff = PackageDiffEngine.computeSideBySideDiff(
            leftText = "line1\noldValue = 1\nkeepMe",
            rightText = "line1\nnewValue = 2\nkeepMe\naddedLine"
        )
        assertTrue(diff.addedLines >= 1)
        assertTrue(diff.equalLines >= 2)

        val dir = Files.createTempDirectory("bl-diff-test").toFile()
        try {
            val leftZip = File(dir, "app-v1.zip")
            val rightZip = File(dir, "app-v2.zip")
            createZip(
                leftZip,
                mapOf(
                    "same.txt" to "hello".toByteArray(),
                    "config.json" to "{\"v\":1}".toByteArray(),
                    "legacy.txt" to "bye".toByteArray()
                )
            )
            createZip(
                rightZip,
                mapOf(
                    "same.txt" to "hello".toByteArray(),
                    "config.json" to "{\"v\":2,\"extra\":true}".toByteArray(),
                    "new_feature.kt" to "fun hi() = Unit".toByteArray()
                )
            )

            val report = PackageDiffEngine.diffArchives(leftZip, rightZip)
            assertEquals(listOf("new_feature.kt"), report.addedEntries.map { it.path })
            assertEquals(listOf("legacy.txt"), report.removedEntries.map { it.path })
            assertEquals(listOf("config.json"), report.modifiedEntries.map { it.path })
            assertEquals(1, report.unchangedCount)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `project tools find regex, extract dependency tree, and flag secrets and endpoints`() {
        val dir = Files.createTempDirectory("bl-tools-test").toFile()
        try {
            val archive = File(dir, "sample.zip")
            createZip(
                archive,
                mapOf(
                    "package.json" to """{"dependencies":{"express":"^4.19.2","zod":"^3.23.0"}}""".toByteArray(),
                    "META-INF/androidx.core_core-ktx.version" to "1.15.0\n".toByteArray(),
                    "src/config.ts" to """
                        const api = "https://api.example.com/v2/auth";
                        const hook = "https://discord.com/api/webhooks/123456789/abcdef_token";
                        const key = "AKIA1234567890ABCDEF";
                    """.trimIndent().toByteArray()
                )
            )

            val regexReport = ProjectToolsEngine.searchProjectRegex(
                archiveFile = archive,
                pattern = """api\.example\.com""",
                replacement = "staging.example.com"
            )
            assertTrue(regexReport.totalMatches >= 1)
            assertTrue(regexReport.matches.first().previewReplacedLine.contains("staging.example.com"))

            val deps = ProjectToolsEngine.extractDependencyTree(archive, elfLibs = listOf("lib/arm64-v8a/libnative.so"))
            val allDepNames = deps.flatMap { it.items }.map { it.name }
            assertTrue(allDepNames.contains("express"))
            assertTrue(allDepNames.any { it.contains("androidx.core") })
            assertTrue(allDepNames.contains("libnative.so"))

            val findings = ProjectToolsEngine.extractEndpointsAndSecrets(archive)
            assertTrue(findings.any { it.kind == ProjectToolsEngine.FindingKind.ENDPOINT_URL && it.value.contains("api.example.com") })
            assertTrue(findings.any { it.kind == ProjectToolsEngine.FindingKind.WEBHOOK })
            assertTrue(findings.any { it.kind == ProjectToolsEngine.FindingKind.SECRET_KEY && it.value.startsWith("AKIA") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `game asset inspector detects UnityFS, IL2CPP metadata, textures, and Godot PCK`() {
        val dir = Files.createTempDirectory("bl-game-test").toFile()
        try {
            val gameZip = File(dir, "game.apk")
            val unityFsHeader = "UnityFS\u0000\u0000\u0000\u0000\u00065.x.x\u00002022.3.18f1\u0000".toByteArray(StandardCharsets.US_ASCII)
            val il2cppHeader = byteArrayOf(0xAF.toByte(), 0x1B, 0xB1.toByte(), 0xFA.toByte(), 29, 0, 0, 0)
            val godotPckHeader = "GDPC\u0002\u0000\u0000\u0000".toByteArray(StandardCharsets.US_ASCII)
            createZip(
                gameZip,
                mapOf(
                    "assets/bin/Data/Managed/Metadata/global-metadata.dat" to il2cppHeader,
                    "assets/aa/Android/level0.bundle" to unityFsHeader,
                    "assets/textures/hero.png" to byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47),
                    "assets/game.pck" to godotPckHeader
                )
            )

            val catalog = GameAssetInspector.inspectArchive(gameZip)
            assertTrue(catalog.engineLabel.contains("Unity"))
            assertEquals(1, catalog.textureCount)
            assertTrue(catalog.bundleCount >= 2)
            assertTrue(catalog.entries.any { it.kind == GameAssetInspector.AssetKind.UNITY_METADATA && it.previewDetail.contains("v29") })
            assertTrue(catalog.entries.any { it.kind == GameAssetInspector.AssetKind.GODOT_PACK })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `call graph and native cross referencer extract edges and ELF string xrefs`() {
        val dir = Files.createTempDirectory("bl-cg-test").toFile()
        try {
            val srcZip = File(dir, "src.zip")
            createZip(
                srcZip,
                mapOf(
                    "Main.kt" to """
                        fun entryPoint() {
                            verifySignature()
                            loadNativeConfig()
                        }
                        fun verifySignature() {
                            computeSha256()
                        }
                    """.trimIndent().toByteArray()
                )
            )
            val cg = CrossRefAndCallGraphAnalyzer.buildCallGraphFromArchive(srcZip)
            assertTrue(cg.nodes.any { it.id == "Main.kt.entryPoint" })
            assertTrue(cg.edges.any { it.callerId == "Main.kt.entryPoint" && it.calleeId == "verifySignature" })

            val elfSample = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 0, 0) +
                "\u0000Java_com_example_auth_check\u0000https://auth.internal.local\u0000".toByteArray(StandardCharsets.US_ASCII)
            val xrefs = CrossRefAndCallGraphAnalyzer.analyzeNativeCrossReferences(elfSample, "libauth.so")
            assertEquals("ELF", xrefs.binaryFormat)
            assertTrue(xrefs.importedSymbols.any { it.startsWith("Java_com_example") })
            assertTrue(xrefs.stringXrefs.any { it.value.contains("https://auth.internal.local") })
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `apk repack and debug signer writes valid v1 signature entries and entry overrides`() {
        val dir = Files.createTempDirectory("bl-repack-test").toFile()
        try {
            val inputApk = File(dir, "input.apk")
            val outputApk = File(dir, "output-signed.apk")
            createZip(
                inputApk,
                mapOf(
                    "AndroidManifest.xml" to "<manifest package=\"com.test\"/>".toByteArray(),
                    "assets/config.json" to "{\"debug\":false}".toByteArray(),
                    "META-INF/MANIFEST.MF" to "Manifest-Version: 1.0\r\n".toByteArray(),
                    "META-INF/OLD.SF" to "stale".toByteArray()
                )
            )

            val result = ApkRepackSigner.repackAndDebugSign(
                sourceArchive = inputApk,
                outputApk = outputApk,
                overrides = mapOf("assets/config.json" to "{\"debug\":true}".toByteArray())
            )

            assertTrue(outputApk.exists())
            assertEquals(32, result.certSha256.split(':').size)
            assertTrue(result.patchedEntries.contains("assets/config.json"))

            ZipFile(outputApk).use { zf ->
                assertNotNull(zf.getEntry("META-INF/MANIFEST.MF"))
                assertNotNull(zf.getEntry("META-INF/BYTELAB.SF"))
                assertNotNull(zf.getEntry("META-INF/BYTELAB.RSA"))
                assertEquals(null, zf.getEntry("META-INF/OLD.SF"))
                val patchedContent = zf.getInputStream(zf.getEntry("assets/config.json")).use {
                    String(it.readBytes(), StandardCharsets.UTF_8)
                }
                assertEquals("{\"debug\":true}", patchedContent)
            }
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun createZip(target: File, entries: Map<String, ByteArray>) {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (path, bytes) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        target.writeBytes(baos.toByteArray())
    }
}
