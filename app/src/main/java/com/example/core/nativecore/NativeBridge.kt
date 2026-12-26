package com.example.core.nativecore

import java.util.Collections

/**
 * Safe JNI bridge into the optional Rust native core (libbytelab_core.so).
 * Tracks which specific operations actually ran natively rather than claiming
 * native acceleration solely because System.loadLibrary succeeded.
 */
object NativeBridge {
    private val nativeOpsExecuted: MutableSet<String> = Collections.synchronizedSet(LinkedHashSet())

    @Volatile
    var lastNativeError: String? = null
        private set

    val isAvailable: Boolean = try {
        System.loadLibrary("bytelab_core")
        true
    } catch (t: Throwable) {
        lastNativeError = "load: ${t.javaClass.simpleName}: ${t.message}"
        false
    }

    @JvmStatic
    external fun nativeDiagnosticsJson(): String?

    @JvmStatic
    external fun nativeScanFileForSentinel(path: String, marker: String): Boolean

    @JvmStatic
    external fun nativeSha256File(path: String): String?

    @JvmStatic
    external fun nativeInspectArchiveEntries(path: String): String?

    @JvmStatic
    external fun nativeInspectDexHeader(path: String): String?

    @JvmStatic
    external fun nativeInspectAxmlHeader(bytes: ByteArray): String?

    @JvmStatic
    external fun nativeInspectArscHeader(bytes: ByteArray): String?

    @JvmStatic
    external fun nativeEntropyFile(path: String): String?

    @JvmStatic
    external fun nativeTriageBinaryFile(path: String): String?

    @JvmStatic
    external fun nativeScanPatternsFile(path: String, patternsNewline: String): String?

    @JvmStatic
    external fun nativeInspectGodotPck(path: String, maxEntries: Int): String?

    @JvmStatic
    external fun nativeExtractGodotPckEntry(pckPath: String, entryPath: String, destPath: String): Boolean

    @JvmStatic
    external fun nativeExtractGodotPckBatch(pckPath: String, destDir: String, prefixFilter: String, maxFiles: Int): String?

    @JvmStatic
    external fun nativeInspectGodotGdc(path: String): String?

    @JvmStatic
    external fun nativeInspectGodotRes(path: String): String?

    @JvmStatic
    external fun nativeDetectMediaSignature(path: String): String?

    @JvmStatic
    external fun nativeExtractStringsAndEndpoints(path: String, maxResults: Int): String?

    @JvmStatic
    external fun nativeDecodeGodotProjectBinary(path: String): String?

    fun scanFileForSentinel(path: String, marker: String): Boolean? = invokeNative("sentinel") {
        nativeScanFileForSentinel(path, marker)
    }

    fun diagnosticsJson(): String? = invokeNative("diagnostics") {
        nativeDiagnosticsJson()?.takeIf { it.isNotBlank() }
    }

    fun sha256File(path: String): String? = invokeNative("sha256") {
        nativeSha256File(path)?.takeIf { it.length == 64 && !it.startsWith("error") }
    }

    fun inspectArchiveEntriesJson(path: String): String? = invokeNative("archive") {
        nativeInspectArchiveEntries(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectDexHeaderJson(path: String): String? = invokeNative("dex_header") {
        nativeInspectDexHeader(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectAxmlHeaderJson(bytes: ByteArray): String? = invokeNative("axml_header") {
        val slice = if (bytes.size > 4096) bytes.copyOf(4096) else bytes
        nativeInspectAxmlHeader(slice)?.takeIf { it.isNotBlank() }
    }

    fun inspectArscHeaderJson(bytes: ByteArray): String? = invokeNative("arsc_header") {
        val slice = if (bytes.size > 1024) bytes.copyOf(1024) else bytes
        nativeInspectArscHeader(slice)?.takeIf { it.isNotBlank() }
    }

    fun analyzeEntropyJson(path: String): String? = invokeNative("entropy") {
        nativeEntropyFile(path)?.takeIf { it.isNotBlank() }
    }

    fun triageBinaryJson(path: String): String? = invokeNative("triage") {
        nativeTriageBinaryFile(path)?.takeIf { it.isNotBlank() }
    }

    fun scanPatternsJson(path: String, patterns: Collection<String>): String? = invokeNative("pattern_scan") {
        val joined = patterns.asSequence().map { it.trim() }.filter { it.length >= 2 }.joinToString("\n")
        if (joined.isEmpty()) return@invokeNative null
        nativeScanPatternsFile(path, joined)?.takeIf { it.isNotBlank() }
    }

    fun inspectGodotPckJson(path: String, maxEntries: Int = 2000): String? = invokeNative("godot_pck") {
        nativeInspectGodotPck(path, maxEntries)?.takeIf { it.isNotBlank() }
    }

    fun extractGodotPckEntry(pckPath: String, entryPath: String, destPath: String): Boolean? = invokeNative("godot_extract") {
        nativeExtractGodotPckEntry(pckPath, entryPath, destPath)
    }

    fun extractGodotPckBatchJson(pckPath: String, destDir: String, prefixFilter: String = "", maxFiles: Int = 2000): String? =
        invokeNative("godot_extract_batch") {
            nativeExtractGodotPckBatch(pckPath, destDir, prefixFilter, maxFiles)?.takeIf { it.isNotBlank() }
        }

    fun inspectGodotGdcJson(path: String): String? = invokeNative("godot_gdc") {
        nativeInspectGodotGdc(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectGodotResJson(path: String): String? = invokeNative("godot_res") {
        nativeInspectGodotRes(path)?.takeIf { it.isNotBlank() }
    }

    fun detectMediaSignatureJson(path: String): String? = invokeNative("media_sig") {
        nativeDetectMediaSignature(path)?.takeIf { it.isNotBlank() }
    }

    fun extractStringsAndEndpointsJson(path: String, maxResults: Int = 200): String? = invokeNative("strings") {
        nativeExtractStringsAndEndpoints(path, maxResults)?.takeIf { it.isNotBlank() }
    }

    fun decodeGodotProjectBinaryJson(path: String): String? = invokeNative("godot_project_binary") {
        nativeDecodeGodotProjectBinary(path)?.takeIf { it.isNotBlank() }
    }

    /**
     * Returns names of operations that genuinely executed through JNI in this session.
     */
    fun executedNativeOperations(): Set<String> = synchronized(nativeOpsExecuted) {
        LinkedHashSet(nativeOpsExecuted)
    }

    fun clearTelemetry() {
        nativeOpsExecuted.clear()
        lastNativeError = null
    }

    private inline fun <T> invokeNative(opName: String, block: () -> T): T? {
        if (!isAvailable) return null
        return try {
            val res = block()
            nativeOpsExecuted.add(opName)
            res
        } catch (t: Throwable) {
            lastNativeError = "$opName: ${t.javaClass.simpleName}: ${t.message}"
            null
        }
    }
}
