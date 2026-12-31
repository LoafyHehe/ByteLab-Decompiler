package com.example.core.nativecore

import org.json.JSONObject

data class BloodBenchmarkResult(
    val abiVersion: Int,
    val iterations: Long,
    val checksum: Long,
    val hits: Long,
    val sampleCode: Int,
    val elapsedMs: Double
) {
    val sampleLabel: String
        get() = formatLabel(sampleCode)

    val checksumMatchesReference: Boolean
        get() = iterations == 16_000_000L && checksum == 2_039_994_562L && hits == 248L

    companion object {
        fun formatLabel(code: Int): String = when (code) {
            1 -> "DEX"
            2 -> "ELF"
            3 -> "PE"
            4 -> "MACH-O64"
            5 -> "ZIP/APK"
            6 -> "GDPC"
            7 -> "GDSC"
            8 -> "RSRC"
            9 -> "GST2"
            10 -> "WASM"
            11 -> "LUA"
            12 -> "SWF-CWS"
            13 -> "PNG"
            14 -> "OGG"
            else -> "UNKNOWN"
        }
    }
}

/**
 * Thin JNI wrapper for the experimental Blood native engine (libbytelab_blood.so + libbytelab_blood_jni.so).
 * Contains no compute logic; safely reports unavailable when built without the arm64 Blood library.
 */
object BloodBridge {
    const val DEFAULT_ITERATIONS = 16_000_000L

    @Volatile
    var lastError: String? = null
        private set

    val isAvailable: Boolean = try {
        // Load Blood cdylib explicitly first so symbol resolution works on older Android linkers too.
        try {
            System.loadLibrary("bytelab_blood")
        } catch (_: UnsatisfiedLinkError) {
            // Static-linked or DT_NEEDED fallback is handled by loading bytelab_blood_jni below.
        }
        System.loadLibrary("bytelab_blood_jni")
        true
    } catch (t: Throwable) {
        lastError = "${t.javaClass.simpleName}: ${t.message}"
        false
    }

    @JvmStatic
    external fun nativeAbiVersion(): Int

    @JvmStatic
    external fun nativeClassifyMagic(b0: Int, b1: Int, b2: Int, b3: Int): Int

    @JvmStatic
    external fun nativeRunScanBenchmark(iterations: Long): String?

    fun abiVersion(): Int? = invokeSafely { nativeAbiVersion() }

    fun classifyMagic(b0: Int, b1: Int, b2: Int, b3: Int): Int? = invokeSafely {
        nativeClassifyMagic(b0, b1, b2, b3)
    }

    fun runScanBenchmark(iterations: Long = DEFAULT_ITERATIONS): BloodBenchmarkResult? {
        val raw = invokeSafely { nativeRunScanBenchmark(iterations) } ?: return null
        return try {
            val json = JSONObject(raw)
            BloodBenchmarkResult(
                abiVersion = json.optInt("abiVersion", 1),
                iterations = json.optLong("iterations", iterations),
                checksum = json.optLong("checksum", 0L),
                hits = json.optLong("hits", 0L),
                sampleCode = json.optInt("sampleCode", 0),
                elapsedMs = json.optDouble("elapsedMs", 0.0)
            )
        } catch (t: Throwable) {
            lastError = "parse: ${t.javaClass.simpleName}: ${t.message}"
            null
        }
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
