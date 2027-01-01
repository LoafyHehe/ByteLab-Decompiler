package com.example

import com.example.core.nativecore.FastCppBridge
import com.example.core.nativecore.NativeBridge
import com.example.core.nativecore.NativeScanBenchResult
import com.example.core.nativecore.ZigBridge
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PolyglotBridgeTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `native scan bench result verifies reference checksum and JSON decoding`() {
        val sampleJson = """{"engine":"zig","abiVersion":1,"iterations":16000000,"checksum":2039994562,"hits":248,"sampleCode":6,"elapsedMs":12.34}"""
        val decoded = Json { ignoreUnknownKeys = true }.decodeFromString<NativeScanBenchResult>(sampleJson)
        assertEquals("zig", decoded.engine)
        assertTrue(decoded.checksumMatchesReference)
    }

    @Test
    fun `bridges degrade cleanly when native libraries are absent`() {
        if (!FastCppBridge.isAvailable) {
            assertNull(FastCppBridge.abiVersion())
            assertNull(FastCppBridge.runScanBenchmark(1024))
        }
        if (!ZigBridge.isAvailable) {
            assertNull(ZigBridge.abiVersion())
            assertNull(ZigBridge.classifyMagic(0x64, 0x65, 0x78, 0x0A))
            assertNull(ZigBridge.decodeArm64Opcode(0xD65F03C0.toInt()))
        }
    }

    @Test
    fun `real C++20 Zig and Rust scan benchmarks agree when host JNI libs are present`() {
        val requireNative = System.getProperty("bytelab.requireNativeJni") == "true"
        if (requireNative) {
            assertTrue("FastCppBridge must load in CI", FastCppBridge.isAvailable)
            assertTrue("ZigBridge must load in CI", ZigBridge.isAvailable)
            assertTrue("NativeBridge must load in CI", NativeBridge.isAvailable)
        } else {
            assumeTrue(
                "Skipping real polyglot JNI assertions outside CI native build.",
                FastCppBridge.isAvailable && ZigBridge.isAvailable && NativeBridge.isAvailable
            )
        }

        val rustRes = NativeBridge.runScanBenchmark(16_000_000L)
        val cppRes = FastCppBridge.runScanBenchmark(16_000_000L)
        val zigRes = ZigBridge.runScanBenchmark(16_000_000L)

        assertNotNull(rustRes)
        assertNotNull(cppRes)
        assertNotNull(zigRes)
        assertTrue(rustRes!!.checksumMatchesReference)
        assertTrue(cppRes!!.checksumMatchesReference)
        assertTrue(zigRes!!.checksumMatchesReference)

        // Zig instruction decoder & magic classifier
        assertEquals(1, ZigBridge.classifyMagic(0x64, 0x65, 0x78, 0x0A))
        assertEquals("RET", ZigBridge.decodeArm64Opcode(0xD65F03C0.toInt())?.mnemonic)

        // C++20 NEON XOR sweep & entropy heatmap
        val secret = "https://api.bytelab.dev/v4/secret_endpoint"
        val key = 0x5A
        val encoded = secret.encodeToByteArray().map { ((it.toInt() and 0xFF) xor key).toByte() }.toByteArray()
        val binFile = temp.newFile("xor_test.bin").apply { writeBytes(encoded) }

        val sweep = FastCppBridge.xorSweepJson(binFile.absolutePath, 10)
        assertNotNull(sweep)
        assertTrue(sweep!!.contains("https://api.bytelab.dev/v4"))

        val heatmap = FastCppBridge.entropyHeatmapJson(binFile.absolutePath, 64)
        assertNotNull(heatmap)
        assertTrue(heatmap!!.contains("\"ok\":true"))
    }
}
