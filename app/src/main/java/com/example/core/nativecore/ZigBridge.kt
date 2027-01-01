package com.example.core.nativecore

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ZigArm64InsnInfo(
    val code: Int = 0,
    val mnemonic: String = "DATA"
)

/**
 * Thin JNI bridge into the ultra-compact Zig 0.14.0 zero-allocation kernel (`libbytelab_zig.so`).
 * Kept Android-free so both Android and Desktop JVM targets share it cleanly.
 */
object ZigBridge {
    const val DEFAULT_ITERATIONS = 16_000_000L
    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    var lastError: String? = null
        private set

    val isAvailable: Boolean = try {
        System.loadLibrary("bytelab_zig")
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
    external fun nativeDecodeArm64Opcode(opcode: Int): String?

    @JvmStatic
    external fun nativeRunScanBenchmark(iterations: Long): String?

    fun abiVersion(): Int? = invokeSafely { nativeAbiVersion() }

    fun classifyMagic(b0: Int, b1: Int, b2: Int, b3: Int): Int? = invokeSafely {
        nativeClassifyMagic(b0, b1, b2, b3)
    }

    fun decodeArm64Opcode(opcode: Int): ZigArm64InsnInfo? {
        val raw = invokeSafely { nativeDecodeArm64Opcode(opcode) } ?: return null
        return try {
            json.decodeFromString<ZigArm64InsnInfo>(raw)
        } catch (t: Throwable) {
            lastError = "parse: ${t.javaClass.simpleName}: ${t.message}"
            null
        }
    }

    fun runScanBenchmark(iterations: Long = DEFAULT_ITERATIONS): NativeScanBenchResult? {
        val raw = invokeSafely { nativeRunScanBenchmark(iterations) } ?: return null
        return try {
            json.decodeFromString<NativeScanBenchResult>(raw)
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
