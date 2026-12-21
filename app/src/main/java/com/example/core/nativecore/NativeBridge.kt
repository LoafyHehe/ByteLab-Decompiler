package com.example.core.nativecore

/**
 * Safe JNI bridge into the optional Rust native core (libbytelab_core.so).
 * Automatically falls back to pure-Kotlin implementations if the native shared library
 * has not been compiled for the current ABI or test JVM environment.
 */
object NativeBridge {
    val isAvailable: Boolean = runCatching {
        System.loadLibrary("bytelab_core")
        true
    }.getOrDefault(false)

    @JvmStatic
    external fun nativeDiagnosticsJson(): String

    @JvmStatic
    external fun nativeScanFileForSentinel(path: String, marker: String): Boolean

    @JvmStatic
    external fun nativeSha256File(path: String): String

    @JvmStatic
    external fun nativeInspectArchiveEntries(path: String): String

    @JvmStatic
    external fun nativeInspectDexHeader(path: String): String

    @JvmStatic
    external fun nativeInspectAxmlHeader(bytes: ByteArray): String

    @JvmStatic
    external fun nativeInspectArscHeader(bytes: ByteArray): String

    fun scanFileForSentinel(path: String, marker: String): Boolean =
        if (isAvailable) nativeScanFileForSentinel(path, marker) else false

    fun diagnosticsJson(): String? =
        if (isAvailable) runCatching { nativeDiagnosticsJson() }.getOrNull() else null

    fun sha256File(path: String): String? =
        if (isAvailable) runCatching { nativeSha256File(path) }.getOrNull() else null
}
