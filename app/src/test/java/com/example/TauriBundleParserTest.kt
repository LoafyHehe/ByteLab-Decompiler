package com.example

import com.example.core.engine.ArchiveEntryMeta
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.TauriBundleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class TauriBundleParserTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `parses Tauri v2 and v1 config json accurately`() {
        val v2Json = """
            {
              "productName": "ByteLabCompanion",
              "version": "1.2.3",
              "identifier": "dev.bytelab.companion",
              "build": {
                "frontendDist": "../dist",
                "devUrl": "http://localhost:1420"
              },
              "app": {
                "security": {
                  "csp": "default-src 'self'",
                  "capabilities": ["default"]
                },
                "windows": [{ "title": "Main Window" }]
              },
              "plugins": {
                "shell": {},
                "fs": {}
              }
            }
        """.trimIndent()
        val parsed = TauriBundleParser.parseTauriConfigJson(v2Json, "src-tauri/tauri.conf.json")
        assertNotNull(parsed)
        assertEquals("Tauri v2", parsed!!.majorVersion)
        assertEquals("ByteLabCompanion", parsed.productName)
        assertEquals("dev.bytelab.companion", parsed.identifier)
        assertEquals("1.2.3", parsed.version)
        assertEquals("default-src 'self'", parsed.csp)
        assertEquals(listOf("Main Window"), parsed.windowTitles)
        assertEquals(listOf("fs", "shell"), parsed.plugins)
        assertTrue(parsed.permissionsOrAllowlist.contains("capability:default"))

        val v1Json = """
            {
              "package": { "productName": "LegacyTauri", "version": "0.9.0" },
              "build": { "distDir": "../build" },
              "tauri": {
                "bundle": { "identifier": "com.legacy.tauri" },
                "allowlist": { "fs": { "readFile": true } }
              }
            }
        """.trimIndent()
        val v1Parsed = TauriBundleParser.parseTauriConfigJson(v1Json, "tauri.conf.json")
        assertNotNull(v1Parsed)
        assertEquals("Tauri v1", v1Parsed!!.majorVersion)
        assertEquals("com.legacy.tauri", v1Parsed.identifier)
        assertTrue(v1Parsed.permissionsOrAllowlist.contains("fs.readFile"))
    }

    @Test
    fun `detects Tauri bundle inside zip archive with frontend assets and plugins`() {
        val zipFile = tempFolder.newFile("demo-tauri-app.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            fun addText(path: String, text: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(text.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            addText("src-tauri/tauri.conf.json", """{"productName":"DemoTauri","identifier":"org.demo.app","version":"0.1.0","app":{"windows":[{"title":"Demo"}]}}""")
            addText("src-tauri/Cargo.toml", "[package]\nname = \"demo\"\n[dependencies]\ntauri = \"2\"\ntauri-plugin-fs = \"2\"")
            addText("src-tauri/capabilities/default.json", """{"identifier":"default","windows":["main"],"permissions":["core:default"]}""")
            addText("dist/index.html", "<html><body><div id=\"root\"></div></body></html>")
            addText("dist/assets/app.js", "console.log('ready');")
            addText("WebView2Loader.dll", "MZ\u0090\u0000")
        }

        val reader = StreamingArchiveReader()
        val entries = reader.listEntriesLazily(zipFile)
        val result = TauriBundleParser.inspectArchive(zipFile, entries, reader)

        assertTrue(result.isTauriApp)
        assertEquals("Tauri v2", result.tauriVersionLabel)
        assertTrue(result.detectedPlugins.contains("tauri-plugin-fs"))
        assertTrue(result.entries.any { it.relativePath == "dist/index.html" && it.isFrontendAsset })
        assertTrue(result.entries.any { it.relativePath == "src-tauri/tauri.conf.json" && it.isConfig })
        assertTrue(result.recoveryLimitations.isNotEmpty())
    }

    @Test
    fun `detects standalone binary markers without claiming reconstructed Rust source`() {
        val binFile = tempFolder.newFile("sample-tauri.exe")
        val payload = ByteArray(8192)
        val markers = "MZ__TAURI_INTERNALS__ wry::webview tao::window tauri-plugin-dialog WebView2Loader.dll"
        markers.toByteArray(Charsets.UTF_8).copyInto(payload, destinationOffset = 256)
        binFile.writeBytes(payload)

        val result = TauriBundleParser.inspectStandaloneBinary(binFile)
        assertTrue(result.isTauriApp)
        assertTrue(result.detectedPlugins.contains("tauri-plugin-dialog"))
        assertFalse(result.recoveryLimitations.isEmpty())
    }
}
