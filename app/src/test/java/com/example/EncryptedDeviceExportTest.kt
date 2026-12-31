package com.example

import com.example.core.engine.EncryptedDeviceExport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.GeneralSecurityException

class EncryptedDeviceExportTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun deviceKeyHasExpectedGroupedFormat() {
        val key = EncryptedDeviceExport.generateDeviceKey()
        assertTrue(Regex("^[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}$").matches(key))
    }

    @Test
    fun encryptAndDecryptDirectoryRoundTripsFiles() {
        val src = tempFolder.newFolder("decompiled")
        File(src, "src/main.lua").apply {
            parentFile?.mkdirs()
            writeText("print('cross device ok')\n")
        }
        File(src, "dump.cs").writeText("public class Player { }\n")

        val bundle = File(tempFolder.root, "project.blenc")
        val key = EncryptedDeviceExport.generateDeviceKey()
        val exportRes = EncryptedDeviceExport.exportFilesToEncryptedBundle(src, bundle, key, iterations = 15_000)

        assertEquals(2, exportRes.fileCount)
        assertTrue(exportRes.encryptedBytes > 40L)
        assertEquals(64, exportRes.sha256Hex.length)
        assertTrue(EncryptedDeviceExport.isEncryptedBundle(bundle.inputStream().use { it.readNBytes(6) }))

        val outDir = tempFolder.newFolder("restored")
        val importRes = EncryptedDeviceExport.importEncryptedBundleToDir(bundle, outDir, key)
        assertEquals(2, importRes.extractedFiles.size)
        assertEquals("print('cross device ok')\n", File(outDir, "src/main.lua").readText())
        assertEquals("public class Player { }\n", File(outDir, "dump.cs").readText())
    }

    @Test(expected = GeneralSecurityException::class)
    fun wrongPasswordThrowsAuthenticationFailure() {
        val plain = "secret decompiled payload".toByteArray(Charsets.UTF_8)
        val encOut = ByteArrayOutputStream()
        EncryptedDeviceExport.encryptStream(ByteArrayInputStream(plain), encOut, "RIGHT-KEY-1234", iterations = 12_000)

        val decOut = ByteArrayOutputStream()
        EncryptedDeviceExport.decryptStream(ByteArrayInputStream(encOut.toByteArray()), decOut, "WRONG-KEY-9999")
    }

    @Test(expected = GeneralSecurityException::class)
    fun tamperedCiphertextFailsGcmTag() {
        val plain = "integrity checked bytes".toByteArray(Charsets.UTF_8)
        val encOut = ByteArrayOutputStream()
        EncryptedDeviceExport.encryptStream(ByteArrayInputStream(plain), encOut, "VALID-KEY-5678", iterations = 12_000)
        val tampered = encOut.toByteArray().also { it[it.lastIndex] = (it[it.lastIndex].toInt() xor 0xFF).toByte() }

        val decOut = ByteArrayOutputStream()
        EncryptedDeviceExport.decryptStream(ByteArrayInputStream(tampered), decOut, "VALID-KEY-5678")
    }

    @Test
    fun rejectsNonEncryptedHeader() {
        assertFalse(EncryptedDeviceExport.isEncryptedBundle("PK\u0003\u0004\u0014\u0000".toByteArray()))
    }
}
