package com.example

import com.example.core.nativecore.NativeBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Exercises all 7 real Rust/JNI operations against compiled libbytelab_core.so.
 *
 * - In CI (with -Pbytelab.requireNativeJni=true and host libbytelab_core.so on java.library.path),
 *   failing to load libbytelab_core.so FAILS this test suite loudly.
 * - In Rust-less environments, Assume skips these tests honestly rather than faking a pass.
 */
class NativeBridgeJniTest {

    private companion object {
        const val TEST_SENTINEL_MARKER = "BYTELAB_SENTINEL_V1::7c9e2b4a8f10d63e5a9b1c4f8e2d7a05b3c6e9f1a4d8b2c7"
    }

    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun requireOrSkipNative() {
        NativeBridge.clearTelemetry()
        val requireNative = System.getProperty("bytelab.requireNativeJni") == "true"
        if (requireNative) {
            assertTrue(
                "libbytelab_core.so MUST load when bytelab.requireNativeJni=true",
                NativeBridge.isAvailable
            )
        } else {
            assumeTrue(
                "Skipping real JNI tests: libbytelab_core.so is not compiled in this environment.",
                NativeBridge.isAvailable
            )
        }
    }

    @Test
    fun `native diagnostics returns bytelab_core metadata`() {
        val json = NativeBridge.diagnosticsJson()
        assertNotNull(json)
        assertTrue(json!!.contains("bytelab_core"))
        assertTrue(NativeBridge.executedNativeOperations().contains("diagnostics"))
    }

    @Test
    fun `native sentinel scan detects marker and passes clean archive`() {
        val hit = temp.newFile("hit.apk")
        ZipOutputStream(hit.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes2.dex"))
            zos.write(("abc" + TEST_SENTINEL_MARKER + "xyz").toByteArray(Charsets.US_ASCII))
            zos.closeEntry()
        }
        assertEquals(true, NativeBridge.scanFileForSentinel(hit.absolutePath, TEST_SENTINEL_MARKER))

        val clean = temp.newFile("clean.apk")
        ZipOutputStream(clean.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("ordinary app".toByteArray(Charsets.US_ASCII))
            zos.closeEntry()
        }
        assertEquals(false, NativeBridge.scanFileForSentinel(clean.absolutePath, TEST_SENTINEL_MARKER))
        assertTrue(NativeBridge.executedNativeOperations().contains("sentinel"))
    }

    @Test
    fun `native sha256 matches NIST vector for abc and handles missing files safely`() {
        val abc = temp.newFile("abc.txt").apply { writeBytes("abc".toByteArray(Charsets.US_ASCII)) }
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            NativeBridge.sha256File(abc.absolutePath)
        )
        assertNull(NativeBridge.sha256File(abc.absolutePath + ".missing"))
        assertTrue(NativeBridge.executedNativeOperations().contains("sha256"))
    }

    @Test
    fun `native archive inspection lists safe entries and rejects malformed input`() {
        val apk = temp.newFile("sample.apk")
        ZipOutputStream(apk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write(ByteArray(16))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("../evil.sh"))
            zos.write(ByteArray(4))
            zos.closeEntry()
        }
        val okJson = NativeBridge.inspectArchiveEntriesJson(apk.absolutePath)
        assertNotNull(okJson)
        assertTrue(okJson!!.contains("\"ok\":true"))
        assertTrue(okJson.contains("classes.dex"))
        assertFalse(okJson.contains("evil.sh"))

        val bad = temp.newFile("bad.apk").apply { writeText("not a zip") }
        val badJson = NativeBridge.inspectArchiveEntriesJson(bad.absolutePath)
        assertNotNull(badJson)
        assertTrue(badJson!!.contains("\"ok\":false"))
        assertTrue(NativeBridge.executedNativeOperations().contains("archive"))
    }

    @Test
    fun `native dex axml and arsc header inspectors validate good and malformed inputs`() {
        val goodDex = temp.newFile("good.dex")
        val dexBuf = ByteBuffer.allocate(112).order(ByteOrder.LITTLE_ENDIAN)
        dexBuf.put("dex\n039\u0000".toByteArray(Charsets.US_ASCII))
        dexBuf.position(32)
        dexBuf.putInt(112)
        dexBuf.putInt(112)
        dexBuf.putInt(0x12345678)
        goodDex.writeBytes(dexBuf.array())
        assertTrue(NativeBridge.inspectDexHeaderJson(goodDex.absolutePath)!!.contains("\"valid\":true"))

        val badDex = temp.newFile("bad.dex").apply { writeBytes("bad".toByteArray()) }
        assertTrue(NativeBridge.inspectDexHeaderJson(badDex.absolutePath)!!.contains("\"valid\":false"))

        val axml = ByteBuffer.allocate(36).order(ByteOrder.LITTLE_ENDIAN)
        axml.putShort(0, 0x0003); axml.putShort(2, 8); axml.putInt(4, 36)
        axml.putShort(8, 0x0001); axml.putShort(10, 28); axml.putInt(12, 28)
        assertTrue(NativeBridge.inspectAxmlHeaderJson(axml.array())!!.contains("\"is_axml\":true"))
        assertTrue(NativeBridge.inspectAxmlHeaderJson(ByteArray(4))!!.contains("\"is_axml\":false"))

        val arsc = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        arsc.putShort(0, 0x0002); arsc.putShort(2, 12); arsc.putInt(4, 12); arsc.putInt(8, 1)
        assertTrue(NativeBridge.inspectArscHeaderJson(arsc.array())!!.contains("\"is_arsc\":true"))
        assertTrue(NativeBridge.inspectArscHeaderJson(ByteArray(4))!!.contains("\"is_arsc\":false"))

        val ops = NativeBridge.executedNativeOperations()
        assertTrue(ops.containsAll(setOf("dex_header", "axml_header", "arsc_header")))
    }

    @Test
    fun `native entropy triage and pattern scan inspect binaries and archives`() {
        val zeros = temp.newFile("zeros.bin").apply { writeBytes(ByteArray(2048)) }
        val entropyJson = NativeBridge.analyzeEntropyJson(zeros.absolutePath)
        assertNotNull(entropyJson)
        assertTrue(entropyJson!!.contains("\"ok\":true"))
        assertTrue(entropyJson.contains("\"shannon_entropy\":0.0"))

        val elf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        elf.put(0, 0x7f); elf.put(1, 'E'.code.toByte()); elf.put(2, 'L'.code.toByte()); elf.put(3, 'F'.code.toByte())
        elf.put(4, 2); elf.put(5, 1)
        elf.putShort(16, 3); elf.putShort(18, 183)
        val elfFile = temp.newFile("libsample.so").apply { writeBytes(elf.array()) }
        val triageJson = NativeBridge.triageBinaryJson(elfFile.absolutePath)
        assertNotNull(triageJson)
        assertTrue(triageJson!!.contains("\"format\":\"elf\""))
        assertTrue(triageJson.contains("\"arch\":\"arm64\""))

        val apk = temp.newFile("scan.apk")
        ZipOutputStream(apk.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("classes.dex"))
            zos.write("payload SetWindowsHookEx test".toByteArray(Charsets.US_ASCII))
            zos.closeEntry()
        }
        val scanJson = NativeBridge.scanPatternsJson(apk.absolutePath, listOf("setwindowshookex", "absent_marker"))
        assertNotNull(scanJson)
        assertTrue(scanJson!!.contains("\"ok\":true"))
        assertTrue(scanJson.contains("\"total_matches\":1"))

        val ops = NativeBridge.executedNativeOperations()
        assertTrue(ops.containsAll(setOf("entropy", "triage", "pattern_scan")))
    }
}
