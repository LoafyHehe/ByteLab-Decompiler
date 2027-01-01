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

    @JvmStatic
    external fun nativeInspectArchiveEntriesLimit(path: String, maxEntries: Int): String?

    @JvmStatic
    external fun nativeBatchExtractMedia(zipPath: String, destDir: String, filter: String, maxFiles: Int): String?

    @JvmStatic
    external fun nativeExportZipRawCopy(sourceZip: String, outZip: String, manifestJson: String): String?

    @JvmStatic
    external fun nativeCatalogGameAssets(zipPath: String, maxEntries: Int): String?

    @JvmStatic
    external fun nativeInspectPythonPyc(path: String): String?

    @JvmStatic
    external fun nativeDiffArchives(leftZip: String, rightZip: String): String?

    @JvmStatic
    external fun nativeDisassembleElf(path: String, maxInsns: Int): String?

    @JvmStatic
    external fun nativeIndexApkParallel(apkPath: String, maxDexFiles: Int, maxClassesPerDex: Int): String?

    @JvmStatic
    external fun nativeInspectPeDotNet(path: String): String?

    @JvmStatic
    external fun nativeInspectWasm(path: String): String?

    @JvmStatic
    external fun nativeInspectMachO(path: String): String?

    @JvmStatic
    external fun nativeDecompileLuau(path: String): String?

    @JvmStatic
    external fun nativeInspectIl2Cpp(path: String): String?

    @JvmStatic
    external fun nativeInspectSwf(path: String): String?

    @JvmStatic
    external fun nativeInspectHermes(path: String): String?

    @JvmStatic
    external fun nativeDemuxMedia(path: String): String?

    @JvmStatic
    external fun nativeAnalyzeDeobfEntropy(path: String, blockSize: Int): String?

    @JvmStatic
    external fun nativeScanYaraLite(path: String, hexPattern: String): String?

    @JvmStatic
    external fun nativeBenchmarkScan(iterations: Long): String?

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

    fun inspectArchiveEntriesLimitJson(path: String, maxEntries: Int = 20_000): String? =
        invokeNative("archive_limit") {
            nativeInspectArchiveEntriesLimit(path, maxEntries)?.takeIf { it.isNotBlank() }
        }

    fun batchExtractMediaJson(
        zipPath: String,
        destDir: String,
        filter: String = "ALL_MEDIA",
        maxFiles: Int = 20_000
    ): String? = invokeNative("batch_extract") {
        nativeBatchExtractMedia(zipPath, destDir, filter, maxFiles)?.takeIf { it.isNotBlank() }
    }

    fun exportZipRawCopyJson(sourceZip: String, outZip: String, manifestJson: String): String? =
        invokeNative("export_raw_copy") {
            nativeExportZipRawCopy(sourceZip, outZip, manifestJson)?.takeIf { it.isNotBlank() }
        }

    fun catalogGameAssetsJson(zipPath: String, maxEntries: Int = 20_000): String? =
        invokeNative("game_assets") {
            nativeCatalogGameAssets(zipPath, maxEntries)?.takeIf { it.isNotBlank() }
        }

    fun inspectPythonPycJson(path: String): String? = invokeNative("python_pyc") {
        nativeInspectPythonPyc(path)?.takeIf { it.isNotBlank() }
    }

    fun diffArchivesJson(leftZip: String, rightZip: String): String? = invokeNative("archive_diff") {
        nativeDiffArchives(leftZip, rightZip)?.takeIf { it.isNotBlank() }
    }

    fun disassembleElfJson(path: String, maxInsns: Int = 320): String? = invokeNative("elf_disasm") {
        nativeDisassembleElf(path, maxInsns)?.takeIf { it.isNotBlank() }
    }

    fun indexApkParallelJson(
        apkPath: String,
        maxDexFiles: Int = 24,
        maxClassesPerDex: Int = 1500
    ): String? = invokeNative("dex_parallel") {
        nativeIndexApkParallel(apkPath, maxDexFiles, maxClassesPerDex)?.takeIf { it.isNotBlank() }
    }

    fun inspectPeDotNetJson(path: String): String? = invokeNative("pe_dotnet") {
        nativeInspectPeDotNet(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectWasmJson(path: String): String? = invokeNative("wasm") {
        nativeInspectWasm(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectMachOJson(path: String): String? = invokeNative("macho") {
        nativeInspectMachO(path)?.takeIf { it.isNotBlank() }
    }

    fun decompileLuauJson(path: String): String? = invokeNative("luau_decomp") {
        nativeDecompileLuau(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectIl2CppJson(path: String): String? = invokeNative("il2cpp") {
        nativeInspectIl2Cpp(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectSwfJson(path: String): String? = invokeNative("swf") {
        nativeInspectSwf(path)?.takeIf { it.isNotBlank() }
    }

    fun inspectHermesJson(path: String): String? = invokeNative("hermes") {
        nativeInspectHermes(path)?.takeIf { it.isNotBlank() }
    }

    fun demuxMediaJson(path: String): String? = invokeNative("media_demux") {
        nativeDemuxMedia(path)?.takeIf { it.isNotBlank() }
    }

    fun analyzeDeobfEntropyJson(path: String, blockSize: Int = 1024): String? =
        invokeNative("deobf_entropy") {
            nativeAnalyzeDeobfEntropy(path, blockSize)?.takeIf { it.isNotBlank() }
        }

    fun scanYaraLiteJson(path: String, hexPattern: String): String? =
        invokeNative("yara_lite") {
            nativeScanYaraLite(path, hexPattern)?.takeIf { it.isNotBlank() }
        }

    fun runScanBenchmark(iterations: Long = 16_000_000L): NativeScanBenchResult? {
        val raw = invokeNative("bench_scan") {
            nativeBenchmarkScan(iterations)?.takeIf { it.isNotBlank() }
        } ?: return null
        return runCatching {
            kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                .decodeFromString<NativeScanBenchResult>(raw)
        }.getOrNull()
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
