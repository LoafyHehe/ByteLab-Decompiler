package com.example.core.nativecore

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class NativeScanBenchResult(
    val engine: String = "",
    val simd: String = "",
    val abiVersion: Int = 1,
    val iterations: Long = 0L,
    val checksum: Long = 0L,
    val hits: Long = 0L,
    val sampleCode: Int = 0,
    val elapsedMs: Double = 0.0
) {
    val checksumMatchesReference: Boolean
        get() = iterations == 16_000_000L && checksum == 2_039_994_562L && hits == 248L
}

/**
 * Thin JNI bridge into the C++20 / ARM64 NEON fast byte-crunch module (`libbytelab_fast.so`).
 * Kept Android-free so both the Android app and Windows/Linux Desktop JVM builds share it cleanly.
 */
object FastCppBridge {
    const val DEFAULT_ITERATIONS = 16_000_000L
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    var lastError: String? = null
        private set

    val isAvailable: Boolean = try {
        System.loadLibrary("bytelab_fast")
        true
    } catch (t: Throwable) {
        lastError = "${t.javaClass.simpleName}: ${t.message}"
        false
    }

    @JvmStatic
    external fun nativeAbiVersion(): Int

    @JvmStatic
    external fun nativeRunScanBenchmark(iterations: Long): String?

    @JvmStatic
    external fun nativeEntropyHeatmapFile(path: String, blockSize: Int): String?

    @JvmStatic
    external fun nativeXorSweepFile(path: String, minPrintableLen: Int): String?

    fun abiVersion(): Int? = invokeSafely { nativeAbiVersion() }

    fun runScanBenchmark(iterations: Long = DEFAULT_ITERATIONS): NativeScanBenchResult? {
        val raw = invokeSafely { nativeRunScanBenchmark(iterations) } ?: return null
        return try {
            json.decodeFromString<NativeScanBenchResult>(raw)
        } catch (t: Throwable) {
            lastError = "parse: ${t.javaClass.simpleName}: ${t.message}"
            null
        }
    }

    fun entropyHeatmapJson(path: String, blockSize: Int = 4096): String? = invokeSafely {
        nativeEntropyHeatmapFile(path, blockSize)?.takeIf { it.isNotBlank() }
    }

    fun xorSweepJson(path: String, minPrintableLen: Int = 8): String? = invokeSafely {
        nativeXorSweepFile(path, minPrintableLen)?.takeIf { it.isNotBlank() }
    }

    private inline fun <T> invokeSafely(block: () -> T): T? {
        if (!isAvailable) return null
        return try {
            block()
        } catch (t: Throwable) {
            lastError = "${t.javaClass.simpleName}: ${t.message}"
            null
        }
    }
}
