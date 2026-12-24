package com.example

import com.example.core.engine.WebInspectorAnalyzer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WebInspectorAnalyzerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `inspects HTML DOM outline, CSS custom vars, JS symbols, and storage keys from archive`() {
        val zipFile = tempFolder.newFile("webapp.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("index.html"))
            zos.write(
                """
                <!doctype html>
                <html>
                <head>
                  <meta http-equiv="Content-Security-Policy" content="default-src 'self'">
                </head>
                <body>
                  <main id="app" class="shell primary">
                    <button id="runBtn" class="cta">Run</button>
                  </main>
                </body>
                </html>
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("app.js"))
            zos.write(
                """
                import { invoke } from '@tauri-apps/api/core';
                const initApp = async () => {
                    localStorage.setItem('session_token', 'abc');
                };
                function handleSubmit() {}
                window.addEventListener('DOMContentLoaded', initApp);
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("app.js.map"))
            zos.write("{}".toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("styles.css"))
            zos.write(":root { --accent-color: #d91418; --bg-panel: #111; } .btn { color: var(--accent-color); }".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        val report = WebInspectorAnalyzer.inspectArchive(zipFile)

        assertEquals("webapp.zip", report.sourceName)
        assertEquals("default-src 'self'", report.cspHeaderHint)
        assertTrue(report.domNodes.any { it.tag == "main" && it.id == "app" && "shell" in it.classes })
        assertTrue(report.domNodes.any { it.tag == "button" && it.id == "runBtn" })

        val js = report.scripts.single()
        assertTrue(js.hasSourceMap)
        assertTrue("@tauri-apps/api/core" in js.imports)
        assertTrue("initApp" in js.functions)
        assertTrue("handleSubmit" in js.functions)
        assertTrue("DOMContentLoaded" in js.eventListeners)

        val css = report.styles.single()
        assertEquals(2, css.selectorCount)
        assertTrue("--accent-color" in css.customProperties)

        assertTrue(report.storageHints.any { it.api == "localStorage" && it.keyHint == "session_token" })
        assertTrue(report.limitations.isNotEmpty())
    }
}
