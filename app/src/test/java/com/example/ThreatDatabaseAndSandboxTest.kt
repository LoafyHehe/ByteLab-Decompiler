package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.sandbox.IsolatedInspectorService
import com.example.core.sandbox.SandboxConfig
import com.example.core.sandbox.SandboxEventStatus
import com.example.core.sandbox.SandboxLimitations
import com.example.core.sandbox.SandboxManager
import com.example.core.security.DirectoryThreatModuleSource
import com.example.core.security.ThreatDatabaseRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThreatDatabaseAndSandboxTest {

    private fun resolveThreatDbDir(): File {
        val direct = File("app/src/main/assets/threat_database")
        if (direct.exists()) return direct
        return File("src/main/assets/threat_database")
    }

    @Test
    fun `threat database ships all 11 modular files plus manifest and supports lazy streaming LRU access`() {
        val dir = resolveThreatDbDir()
        val expectedModules = listOf(
            "rats.txt",
            "trojans.txt",
            "keyloggers.txt",
            "credential_stealers.txt",
            "spyware.txt",
            "data_exfiltration.txt",
            "persistence.txt",
            "network_indicators.txt",
            "suspicious_apis.txt",
            "obfuscation.txt",
            "malware_behaviors.txt"
        )
        assertTrue(File(dir, "manifest.txt").exists())
        expectedModules.forEach { fileName ->
            assertTrue("Missing module $fileName", File(dir, fileName).exists())
        }

        val repo = ThreatDatabaseRepository(DirectoryThreatModuleSource(dir), maxCachedDetails = 4)
        val summaries = repo.ensureIndexed()
        assertTrue("Expected >= 25 modular rules across 11 modules", summaries.size >= 25)
        assertEquals(expectedModules.size, repo.getModuleStats().size)

        // Verify lazy detail streaming for arbitrary rules
        val first = summaries.first()
        val detail = repo.loadEntryDetail(first)
        assertNotNull(detail)
        assertTrue(detail!!.description.isNotBlank())
        assertTrue(detail.recommendation.isNotBlank())

        // Exercise LRU bound + releaseCache without exceptions
        summaries.take(8).forEach { repo.loadEntryDetail(it) }
        repo.releaseCache()
        assertNotNull(repo.findSummaryById(first.id))
    }

    @Test
    fun `sandbox inspection blocks path traversal entries and flags malformed headers`() {
        // 1. Path traversal inside ZIP
        val traversalBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("../../etc/cron.d/backdoor"))
                zos.write("echo pwned".toByteArray())
                zos.closeEntry()
            }
            baos.toByteArray()
        }
        val traversalResult = IsolatedInspectorService.performBoundedInspection(
            fis = ByteArrayInputStream(traversalBytes),
            fileName = "malicious.zip"
        )
        assertEquals("ZIP / APK / JAR", traversalResult.headerFormat)
        assertTrue("Expected traversal entry recorded", traversalResult.pathTraversalAttempts.isNotEmpty())
        assertTrue("Expected blocked operation recorded", traversalResult.blockedOperations.isNotEmpty())

        // 2. Malformed truncated header
        val truncatedElf = byteArrayOf(0x7F, 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte(), 0x02)
        val elfResult = IsolatedInspectorService.performBoundedInspection(
            fis = ByteArrayInputStream(truncatedElf),
            fileName = "broken.so"
        )
        assertEquals("ELF", elfResult.headerFormat)
        assertTrue("Truncated ELF header must be marked malformed", elfResult.isMalformed)

        // 3. Too-short file (<4 bytes)
        val tinyResult = IsolatedInspectorService.performBoundedInspection(
            fis = ByteArrayInputStream(byteArrayOf(0x01, 0x02)),
            fileName = "tiny.bin"
        )
        assertTrue(tinyResult.isMalformed)
    }

    @Test
    fun `sandbox manager gates disposable dynamic dry trace behind explicit user consent and logs audit trail`(): Unit = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = SandboxManager(context)
        manager.clearAuditLog()
        manager.updateConfig(SandboxConfig(useIsolatedProcess = false, dynamicAnalysisAuthorized = false))

        val sampleFile = File(context.cacheDir, "untrusted_sample.cs").apply {
            writeText("var p = new ProcessBuilder(\"cmd.exe\"); // test sample")
        }

        // Denied by default until user authorizes
        val blockedAttempt = manager.runDisposableTraceIfAuthorized(sampleFile)
        assertTrue(blockedAttempt.isFailure)
        assertTrue(blockedAttempt.exceptionOrNull() is SecurityException)
        assertEquals(SandboxEventStatus.BLOCKED, manager.auditLog.value.first().status)

        // Authorize & execute bounded dry-trace
        manager.updateConfig(manager.config.value.copy(dynamicAnalysisAuthorized = true))
        val authorizedResult = manager.runDisposableTraceIfAuthorized(sampleFile)
        assertTrue(authorizedResult.isSuccess)
        val trace = authorizedResult.getOrThrow()
        assertTrue(trace.authorizedByUser)
        assertTrue(trace.networkBlocked)
        assertTrue(SandboxLimitations.protectedBoundaries.isNotEmpty())
        assertTrue(SandboxLimitations.realisticLimitations.isNotEmpty())
        sampleFile.delete()
        Unit
    }
}
