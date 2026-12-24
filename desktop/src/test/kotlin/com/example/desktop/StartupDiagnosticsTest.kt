package com.example.desktop

import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.internal.MainDispatcherFactory
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import java.util.ServiceLoader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class StartupDiagnosticsTest {

    private var tempDir: File? = null

    @After
    fun tearDown() {
        StartupDiagnostics.resetForTesting()
        tempDir?.deleteRecursively()
        tempDir = null
    }

    @Test
    fun writesStartupBannerStructuredLogsAndStackTraces() {
        val dir = Files.createTempDirectory("bytelab-diag-test").toFile()
        tempDir = dir
        val logFile = File(dir, "logs/startup.log")
        StartupDiagnostics.logFileOverride = logFile

        StartupDiagnostics.install(arrayOf("--verbose", "C:\\Users\\secret\\sample.apk", "--token=supersecret"))
        StartupDiagnostics.logNativeBridgeStatus(available = false, lastError = "UnsatisfiedLinkError: missing dll")
        StartupDiagnostics.logError("test_stage", "Boom during probe", IllegalStateException("probe failure"))
        StartupDiagnostics.logWindowVisible()
        StartupDiagnostics.markCleanShutdown()

        assertTrue("Expected log file to be created", logFile.exists())
        val content = logFile.readText(Charsets.UTF_8)
        assertTrue(content.contains("ByteLab Startup Session"))
        assertTrue(content.contains("SkikoAPI"))
        assertTrue(content.contains("[native_core]"))
        assertTrue(content.contains("UnsatisfiedLinkError: missing dll"))
        assertTrue(content.contains("[ERROR] [test_stage] Boom during probe"))
        assertTrue(content.contains("java.lang.IllegalStateException: probe failure"))
        assertTrue(content.contains("Main ByteLab window created and visible."))
        assertTrue(content.contains("Clean shutdown requested."))
        // Ensure sensitive values and private file paths are sanitized
        assertFalse("Private filename must not be logged", content.contains("secret\\sample.apk"))
        assertFalse("Flag value must be redacted", content.contains("supersecret"))
        assertTrue(content.contains("<file:.apk>"))
        assertTrue(content.contains("--token=<redacted>"))
    }

    @Test
    fun sanitizeArgsPreservesKnownFlagsAndRedactsPathsAndValues() {
        val sanitized = StartupDiagnostics.sanitizeArgs(
            arrayOf("--gpu", "--smoke-test", "--verbose", "/home/alice/my_private.dex", "--custom=1234")
        )
        assertEquals(
            listOf("--gpu", "--smoke-test", "--verbose", "<file:.dex>", "--custom=<redacted>"),
            sanitized
        )
    }

    @Test
    fun neverThrowsWhenLogPathIsUnwritable() {
        val dir = Files.createTempDirectory("bytelab-diag-unwritable").toFile()
        tempDir = dir
        // Point logFileOverride to a path where parent is a regular file (mkdirs/appendText must fail silently)
        val blockerFile = File(dir, "blocker")
        blockerFile.writeText("not a directory")
        StartupDiagnostics.logFileOverride = File(blockerFile, "startup.log")

        StartupDiagnostics.install(emptyArray())
        StartupDiagnostics.logInfo("init", "still safe")
        StartupDiagnostics.logError("init", "still safe", RuntimeException("boom"))
        StartupDiagnostics.markCleanShutdown()
    }

    @Test
    fun rotatesOversizedLogFile() {
        val dir = Files.createTempDirectory("bytelab-diag-rotate").toFile()
        tempDir = dir
        val logFile = File(dir, "startup.log")
        logFile.writeBytes(ByteArray(2 * 1024 * 1024 + 128) { 'x'.code.toByte() })
        StartupDiagnostics.logFileOverride = logFile

        StartupDiagnostics.logInfo("rotate", "after rotation")

        val backup = File(dir, "startup.log.1")
        assertTrue("Expected rotated backup file", backup.exists())
        assertTrue("Expected new log file to be much smaller than 2MB", logFile.length() < 10_000L)
        assertTrue(logFile.readText(Charsets.UTF_8).contains("after rotation"))
    }

    @OptIn(InternalCoroutinesApi::class)
    @Test
    fun swingMainDispatcherFactoryIsRegisteredAndRunsOnEdt() {
        val desc = StartupDiagnostics.logMainDispatcherStatus()
        assertFalse(
            "Dispatchers.Main must not be missing: $desc",
            desc.contains("missing", ignoreCase = true) || desc.startsWith("UNAVAILABLE")
        )

        // Note: kotlinx-coroutines-test registers TestMainDispatcherFactory on the test classpath,
        // so explicitly assert that SwingDispatcherFactory is registered via ServiceLoader too.
        val factories = ServiceLoader.load(MainDispatcherFactory::class.java).toList()
        val swingFactory = factories.firstOrNull { it.javaClass.name.contains("SwingDispatcherFactory") }
        assertTrue(
            "Expected SwingDispatcherFactory in ServiceLoader, found: ${factories.map { it.javaClass.name }}",
            swingFactory != null
        )

        val swingDispatcher = swingFactory!!.createDispatcher(emptyList())
        var executedOnEdt = false
        runBlocking {
            withContext(swingDispatcher) {
                executedOnEdt = javax.swing.SwingUtilities.isEventDispatchThread()
            }
        }
        assertTrue("Expected Swing Main dispatcher to execute on Swing EDT", executedOnEdt)
    }
}
