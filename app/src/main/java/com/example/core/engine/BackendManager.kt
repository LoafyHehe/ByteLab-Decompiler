package com.example.core.engine

import com.example.core.engine.backends.DotNetBackend
import com.example.core.engine.backends.ElectronBackend
import com.example.core.engine.backends.FlashBackend
import com.example.core.engine.backends.FlutterBackend
import com.example.core.engine.backends.GodotBackend
import com.example.core.engine.backends.IosBackend
import com.example.core.engine.backends.JavaBackend
import com.example.core.engine.backends.JvmBytecodeBackend
import com.example.core.engine.backends.KotlinBackend
import com.example.core.engine.backends.LuaBackend
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.engine.backends.NativePeDecompilerBackend
import com.example.core.engine.backends.PythonBackend
import com.example.core.engine.backends.ReactNativeBackend
import com.example.core.engine.backends.ReconstructionBackend
import com.example.core.engine.backends.SmaliBackend
import com.example.core.engine.backends.TauriBackend
import com.example.core.engine.backends.UnityBackend
import com.example.core.engine.backends.WasmBackend
import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Coordinates all specialized reconstruction backends plus the raw/AXML/hex fallback inspector.
 * Respects CacheManager and ResourceManager permits so only bounded heavy work runs at once.
 */
class BackendManager(
    private val archiveReader: StreamingArchiveReader,
    private val dexParser: DexBinaryParser,
    private val metadataAnalyzer: SourceMetadataAnalyzer,
    private val resourceManager: ResourceManager,
    private val cacheManager: CacheManager
) {
    private val nativeCppBackend = NativeCppBackend(archiveReader)
    private val javaBackend = JavaBackend(archiveReader, dexParser, resourceManager)
    private val kotlinBackend = KotlinBackend(archiveReader, dexParser, metadataAnalyzer, javaBackend)
    private val smaliBackend = SmaliBackend(archiveReader, dexParser)
    private val flutterBackend = FlutterBackend(archiveReader, nativeCppBackend)
    private val unityBackend = UnityBackend(archiveReader, nativeCppBackend)
    private val reactNativeBackend = ReactNativeBackend(archiveReader)
    private val godotBackend = GodotBackend(archiveReader)
    private val dotNetBackend = DotNetBackend(archiveReader, type = BackendType.DOTNET)
    private val fsharpBackend = DotNetBackend(archiveReader, type = BackendType.FSHARP)
    private val vbBackend = DotNetBackend(archiveReader, type = BackendType.VISUAL_BASIC)
    private val iosBackend = IosBackend(archiveReader)
    private val jvmBytecodeBackend = JvmBytecodeBackend(archiveReader)
    private val pythonBackend = PythonBackend(archiveReader)
    private val luaBackend = LuaBackend(archiveReader)
    private val flashBackend = FlashBackend(archiveReader)
    private val electronBackend = ElectronBackend()
    private val tauriBackend = TauriBackend(archiveReader)
    private val wasmBackend = WasmBackend(archiveReader)
    private val cppPeBackend = NativePeDecompilerBackend(archiveReader, BackendType.CPP_DECOMPILER)
    private val cppRawPeBackend = NativePeDecompilerBackend(archiveReader, BackendType.CPP_RAW)
    private val goPeBackend = NativePeDecompilerBackend(archiveReader, BackendType.GO_BINARY)
    private val rustPeBackend = NativePeDecompilerBackend(archiveReader, BackendType.RUST_BINARY)

    private val backends: Map<BackendType, ReconstructionBackend> = mapOf(
        BackendType.JAVA to javaBackend,
        BackendType.KOTLIN to kotlinBackend,
        BackendType.SMALI to smaliBackend,
        BackendType.NATIVE_CPP to nativeCppBackend,
        BackendType.FLUTTER to flutterBackend,
        BackendType.UNITY to unityBackend,
        BackendType.REACT_NATIVE to reactNativeBackend,
        BackendType.GODOT to godotBackend,
        BackendType.DOTNET to dotNetBackend,
        BackendType.FSHARP to fsharpBackend,
        BackendType.VISUAL_BASIC to vbBackend,
        BackendType.IOS_MACH_O to iosBackend,
        BackendType.JVM_BYTECODE to jvmBytecodeBackend,
        BackendType.PYTHON to pythonBackend,
        BackendType.LUA to luaBackend,
        BackendType.FLASH to flashBackend,
        BackendType.ELECTRON to electronBackend,
        BackendType.TAURI to tauriBackend,
        BackendType.WASM to wasmBackend,
        BackendType.CPP_DECOMPILER to cppPeBackend,
        BackendType.CPP_RAW to cppRawPeBackend,
        BackendType.GO_BINARY to goPeBackend,
        BackendType.RUST_BINARY to rustPeBackend
    )

    private val fallbackStubKeys = java.util.Collections.synchronizedSet(HashSet<String>())
    private val cachedProvenanceMap = java.util.Collections.synchronizedMap(HashMap<String, SourceProvenance>())

    suspend fun reconstructNode(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?,
        requestedBackend: BackendType? = null,
        projectMetaJson: String? = null,
        bypassCache: Boolean = false
    ): ReconstructionOutput {
        val targetType = requestedBackend ?: node.recommendedBackend
        val cacheKey = "${node.projectId}|${node.virtualPath}|${targetType.id}"

        if (!bypassCache) {
            cacheManager.getCode(cacheKey)?.let { cached ->
                val wasFallback = fallbackStubKeys.contains(cacheKey)
                val resolvedProvenance = cachedProvenanceMap[cacheKey]
                    ?: if (wasFallback) SourceProvenance.GENERATED_APPROXIMATION else provenanceFor(node, targetType)
                return ReconstructionOutput(
                    backend = targetType,
                    title = node.displayName,
                    virtualPath = node.virtualPath,
                    content = cached,
                    provenance = resolvedProvenance,
                    confidence = if (wasFallback) 0.45f else node.confidence,
                    metadataNotes = buildList {
                        add("Served from bounded LRU / disk-spill cache.")
                        if (wasFallback) add("Fallback structural stub (full decompilation was unavailable).")
                    },
                    availableBackends = availableBackendsFor(node, classSummary),
                    isFallbackStub = wasFallback
                )
            }
        }

        val output = if (targetType == BackendType.RAW_INFO || node.kind == NodeKind.GRADLE_META) {
            renderRawOrMetadata(workspaceArchive, node, projectMetaJson, classSummary)
        } else {
            val backend = backends[targetType]
            if (backend != null) {
                resourceManager.withExpensiveOperationPermit {
                    backend.reconstruct(workspaceArchive, tempDexDir, node, classSummary)
                }
            } else {
                renderRawOrMetadata(workspaceArchive, node, projectMetaJson, classSummary)
            }
        }

        if (!bypassCache && !output.isTruncated && output.content.length <= 512_000) {
            if (output.isFallbackStub) {
                fallbackStubKeys.add(cacheKey)
            } else {
                fallbackStubKeys.remove(cacheKey)
            }
            cachedProvenanceMap[cacheKey] = output.provenance
            cacheManager.putCode(cacheKey, output.content)
        }
        return output
    }

    fun releaseIdleHandles() {
        javaBackend.releaseDecompiler()
        dexParser.releaseCachedDex()
        DotNetBackend.clearAssemblyCache()
        Il2CppMetadataRestorer.clearCache()
    }

    private fun renderRawOrMetadata(
        workspaceArchive: File,
        node: ReconstructedNode,
        projectMetaJson: String?,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        if (node.virtualPath == "decompiled_sources.txt" || node.rawArchivePath == "decompiled_sources.txt") {
            val txtFile = File(workspaceArchive.parentFile ?: File("."), "decompiled_sources.txt")
            val content = if (txtFile.exists()) {
                val len = txtFile.length().coerceAtMost(250_000L).toInt()
                val bytes = ByteArray(len)
                val readBytes = txtFile.inputStream().use { it.read(bytes, 0, len) }.coerceAtLeast(0)
                String(bytes, 0, readBytes, Charsets.UTF_8)
            } else {
                "// Pre-loaded sources file not found on disk."
            }
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = "decompiled_sources.txt",
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                confidence = 0.95f,
                metadataNotes = listOf("Pre-loaded consolidated Java sources streamed directly to storage during decompilation."),
                availableBackends = listOf(BackendType.RAW_INFO, BackendType.JAVA),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        if (node.kind == NodeKind.GRADLE_META && !projectMetaJson.isNullOrBlank()) {
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = projectMetaJson,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.92f,
                metadataNotes = listOf("Generated deterministic reconstruction metadata report."),
                availableBackends = listOf(BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val rawPath = node.rawArchivePath
        val isZip = archiveReader.isZipArchive(workspaceArchive)
        if (!isZip && workspaceArchive.exists() && workspaceArchive.isFile &&
            (node.kind == NodeKind.DOTNET_ASSEMBLY ||
                node.kind == NodeKind.PE_NATIVE ||
                node.kind == NodeKind.IOS_BINARY ||
                node.kind == NodeKind.CPP_UNIT ||
                node.kind == NodeKind.GO_PACKAGE ||
                node.kind == NodeKind.RUST_CRATE ||
                node.kind == NodeKind.FLASH_SWF)
        ) {
            val previewLen = workspaceArchive.length().coerceAtMost(2048L).toInt()
            val bytes = ByteArray(previewLen)
            workspaceArchive.inputStream().use { input ->
                var off = 0
                while (off < previewLen) {
                    val r = input.read(bytes, off, previewLen - off)
                    if (r <= 0) break
                    off += r
                }
            }
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = formatHexPreview(bytes, maxBytes = 2048),
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.75f,
                isTruncated = workspaceArchive.length() > 2048L,
                truncationNote = if (workspaceArchive.length() > 2048L) "Showing bounded 2 KB hex preview of binary." else null,
                metadataNotes = listOf("Binary hex dump preview (2 KB cap)."),
                availableBackends = availableBackendsFor(node, classSummary),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        if (node.kind == NodeKind.DEX_CLASS) {
            val content = buildString {
                appendLine("ByteLab DEX Class Inspector")
                appendLine("Virtual Path : ${node.virtualPath}")
                appendLine("Source DEX   : ${rawPath ?: workspaceArchive.name}")
                classSummary?.let {
                    appendLine("Descriptor   : ${it.descriptor}")
                    appendLine("Package      : ${it.packageName}")
                    appendLine("Superclass   : ${it.superDescriptor ?: "none"}")
                    appendLine("Methods      : ${it.methodCount}")
                    appendLine("Fields       : ${it.fieldCount}")
                    appendLine("Interfaces   : ${it.interfaceCount}")
                    appendLine("Kotlin Meta  : ${it.hasKotlinMetadata}")
                    appendLine("Compose Flag : ${it.isComposeGenerated}")
                    appendLine("Framework Lib: ${it.isFrameworkCode}")
                }
            }
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.94f,
                availableBackends = availableBackendsFor(node, classSummary),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val canReadPayload = workspaceArchive.exists() && workspaceArchive.isFile && (isZip && rawPath != null || !isZip)
        if (!canReadPayload) {
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = buildString {
                    appendLine("ByteLab Node Inspector")
                    appendLine("Path       : ${node.virtualPath}")
                    appendLine("Kind       : ${node.kind.label}")
                    appendLine("Provenance : ${node.provenance.shortLabel}")
                    appendLine("Confidence : ${(node.confidence * 100).toInt()}%")
                    appendLine("Summary    : ${node.summary}")
                },
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = node.confidence,
                availableBackends = availableBackendsFor(node, classSummary),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val effectiveRawPath = rawPath ?: workspaceArchive.name
        val read = archiveReader.readEntryOrStandaloneBounded(workspaceArchive, effectiveRawPath, 512 * 1024)
        val bytes = read.bytes

        if (AxmlDecoder.isBinaryXml(bytes)) {
            val decoded = AxmlDecoder.decode(bytes)
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = decoded,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                confidence = 0.92f,
                isTruncated = read.isTruncated,
                metadataNotes = listOf("Decoded from Android binary XML (AXML) stream."),
                availableBackends = listOf(BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        if (PlistDecoder.isBinaryPlist(bytes)) {
            val decoded = PlistDecoder.decode(bytes)
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = decoded.formattedContent,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.94f,
                isTruncated = read.isTruncated,
                metadataNotes = listOf("Decoded from Apple Binary Plist (bplist00)."),
                availableBackends = listOf(BackendType.IOS_MACH_O, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        if (node.kind == NodeKind.RESOURCE_TABLE || effectiveRawPath.endsWith(".arsc")) {
            val arscReport = inspectArscTable(effectiveRawPath, bytes, node.sizeBytes)
            return ReconstructionOutput(
                backend = BackendType.RAW_INFO,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = arscReport,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.90f,
                metadataNotes = listOf(
                    if (NativeBridge.executedNativeOperations().contains("arsc_header")) {
                        "ARSC header inspected via Rust native core."
                    } else {
                        "ARSC header inspected via Kotlin fallback parser."
                    }
                ),
                availableBackends = listOf(BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val looksText = bytes.isNotEmpty() && isLikelyUtf8Text(bytes)
        val body = if (looksText) {
            String(bytes, Charsets.UTF_8)
        } else {
            formatHexPreview(bytes, maxBytes = 2048)
        }

        return ReconstructionOutput(
            backend = BackendType.RAW_INFO,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = body,
            provenance = if (looksText) node.provenance else SourceProvenance.GENERATED_APPROXIMATION,
            confidence = if (looksText) 0.94f else 0.70f,
            isTruncated = read.isTruncated || (!looksText && bytes.size > 2048),
            truncationNote = if (!looksText && bytes.size > 2048) "Showing bounded 2 KB hex preview of binary asset." else null,
            metadataNotes = listOf(if (looksText) "UTF-8 text asset preview." else "Binary hex dump preview (2 KB cap)."),
            availableBackends = availableBackendsFor(node, classSummary),
            durationMs = System.currentTimeMillis() - startMs
        )
    }

    private fun availableBackendsFor(node: ReconstructedNode, classSummary: DexClassSummary?): List<BackendType> {
        return when (node.kind) {
            NodeKind.DEX_CLASS -> buildList {
                add(BackendType.JAVA)
                if (classSummary?.hasKotlinMetadata == true) add(BackendType.KOTLIN)
                add(BackendType.SMALI)
                add(BackendType.RAW_INFO)
            }
            NodeKind.JVM_CLASS -> listOf(BackendType.JVM_BYTECODE, BackendType.RAW_INFO)
            NodeKind.PYTHON_MODULE -> listOf(BackendType.PYTHON, BackendType.RAW_INFO)
            NodeKind.LUA_SCRIPT -> listOf(BackendType.LUA, BackendType.RAW_INFO)
            NodeKind.DOTNET_CLASS, NodeKind.DOTNET_PROJECT, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB, NodeKind.DOTNET_ASSEMBLY ->
                listOf(BackendType.DOTNET, BackendType.FSHARP, BackendType.VISUAL_BASIC, BackendType.RAW_INFO)
            NodeKind.PE_NATIVE, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE ->
                listOf(BackendType.CPP_DECOMPILER, BackendType.CPP_RAW, BackendType.GO_BINARY, BackendType.RUST_BINARY, BackendType.RAW_INFO)
            NodeKind.FLASH_SWF, NodeKind.ACTIONSCRIPT ->
                listOf(BackendType.FLASH, BackendType.RAW_INFO)
            NodeKind.ELECTRON_FILE ->
                listOf(BackendType.ELECTRON, BackendType.RAW_INFO)
            NodeKind.TAURI_FILE, NodeKind.TAURI_CONFIG ->
                listOf(BackendType.TAURI, BackendType.RUST_BINARY, BackendType.RAW_INFO)
            NodeKind.WASM_MODULE -> listOf(BackendType.WASM, BackendType.RAW_INFO)
            NodeKind.NATIVE_LIB -> listOf(BackendType.NATIVE_CPP, BackendType.RAW_INFO)
            NodeKind.FLUTTER_AOT -> listOf(BackendType.FLUTTER, BackendType.NATIVE_CPP, BackendType.RAW_INFO)
            NodeKind.UNITY_META -> listOf(BackendType.UNITY, BackendType.DOTNET, BackendType.NATIVE_CPP, BackendType.RAW_INFO)
            NodeKind.JS_BUNDLE -> listOf(BackendType.REACT_NATIVE, BackendType.RAW_INFO)
            NodeKind.GODOT_PCK -> listOf(BackendType.GODOT, BackendType.RAW_INFO)
            NodeKind.IOS_BINARY, NodeKind.IOS_SYMBOL, NodeKind.PLIST ->
                listOf(BackendType.IOS_MACH_O, BackendType.RAW_INFO)
            else -> listOf(node.recommendedBackend, BackendType.RAW_INFO).distinct()
        }
    }

    private fun provenanceFor(node: ReconstructedNode, backend: BackendType): SourceProvenance = when {
        node.provenance == SourceProvenance.ORIGINAL_SOURCE -> SourceProvenance.ORIGINAL_SOURCE
        backend == BackendType.JAVA || backend == BackendType.SMALI || backend == BackendType.JVM_BYTECODE ->
            SourceProvenance.DECOMPILED_REPRESENTATION
        backend == BackendType.KOTLIN -> SourceProvenance.RECONSTRUCTED_METADATA
        backend == BackendType.PYTHON -> if (node.rawArchivePath?.endsWith(".py", ignoreCase = true) == true) {
            SourceProvenance.ORIGINAL_SOURCE
        } else {
            SourceProvenance.DECOMPILED_REPRESENTATION
        }
        backend == BackendType.LUA -> if (node.rawArchivePath?.endsWith(".lua", ignoreCase = true) == true) {
            SourceProvenance.ORIGINAL_SOURCE
        } else {
            SourceProvenance.DECOMPILED_REPRESENTATION
        }
        backend == BackendType.FLASH -> if (node.kind == NodeKind.ACTIONSCRIPT) {
            SourceProvenance.DECOMPILED_REPRESENTATION
        } else {
            SourceProvenance.RECONSTRUCTED_METADATA
        }
        backend == BackendType.ELECTRON || backend == BackendType.TAURI -> node.provenance
        backend == BackendType.NATIVE_CPP || backend == BackendType.FLUTTER -> SourceProvenance.GENERATED_APPROXIMATION
        backend == BackendType.CPP_DECOMPILER || backend == BackendType.CPP_RAW || backend == BackendType.GO_BINARY || backend == BackendType.RUST_BINARY ->
            node.provenance
        backend == BackendType.DOTNET || backend == BackendType.FSHARP || backend == BackendType.VISUAL_BASIC ->
            if (node.kind == NodeKind.DOTNET_CLASS || node.kind == NodeKind.DOTNET_FSHARP || node.kind == NodeKind.DOTNET_VB) {
                SourceProvenance.DECOMPILED_REPRESENTATION
            } else if (node.kind == NodeKind.PE_NATIVE) {
                SourceProvenance.GENERATED_APPROXIMATION
            } else {
                SourceProvenance.RECONSTRUCTED_METADATA
            }
        backend == BackendType.IOS_MACH_O -> if (node.kind == NodeKind.PLIST) {
            SourceProvenance.RECONSTRUCTED_METADATA
        } else if (node.kind == NodeKind.IOS_SYMBOL) {
            SourceProvenance.GENERATED_APPROXIMATION
        } else {
            SourceProvenance.RECONSTRUCTED_METADATA
        }
        backend == BackendType.UNITY -> when {
            node.rawArchivePath?.endsWith(".cs", ignoreCase = true) == true && !node.virtualPath.startsWith("Unity Scripts/") ->
                SourceProvenance.ORIGINAL_SOURCE
            node.rawArchivePath?.contains("global-metadata.dat") == true ||
                node.rawArchivePath?.endsWith(".dll", ignoreCase = true) == true ||
                node.virtualPath.startsWith("Unity Scripts/") ||
                node.virtualPath.startsWith("Unity Assets/AssetBundles/") ||
                UnityScriptOrganizer.isUnityBundleOrAssetPath(node.rawArchivePath.orEmpty(), isUnityArchive = true) ->
                SourceProvenance.RECONSTRUCTED_METADATA
            else -> SourceProvenance.GENERATED_APPROXIMATION
        }
        backend == BackendType.REACT_NATIVE -> if (node.rawArchivePath?.endsWith(".ts") == true || node.rawArchivePath?.endsWith(".tsx") == true) {
            SourceProvenance.ORIGINAL_SOURCE
        } else {
            SourceProvenance.DECOMPILED_REPRESENTATION
        }
        backend == BackendType.GODOT -> if (node.rawArchivePath?.endsWith(".pck") == true) {
            SourceProvenance.RECONSTRUCTED_METADATA
        } else {
            SourceProvenance.ORIGINAL_SOURCE
        }
        else -> node.provenance
    }

    private fun isLikelyUtf8Text(bytes: ByteArray): Boolean {
        val sampleLen = minOf(bytes.size, 1024)
        var nonPrintable = 0
        for (i in 0 until sampleLen) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return false
            if (b < 0x09 || (b in 0x0E..0x1F)) nonPrintable++
        }
        return nonPrintable < sampleLen / 10
    }

    private fun formatHexPreview(bytes: ByteArray, maxBytes: Int): String {
        val count = minOf(bytes.size, maxBytes)
        val sb = StringBuilder(count * 5)
        sb.appendLine("// Binary Hex Preview (first $count of ${bytes.size} bytes read)")
        var i = 0
        while (i < count) {
            sb.append("%06X  ".format(i))
            val lineEnd = minOf(i + 16, count)
            for (j in i until lineEnd) {
                sb.append("%02X ".format(bytes[j].toInt() and 0xFF))
            }
            repeat(16 - (lineEnd - i)) { sb.append("   ") }
            sb.append(" ")
            for (j in i until lineEnd) {
                val c = bytes[j].toInt() and 0xFF
                sb.append(if (c in 32..126) c.toChar() else '.')
            }
            sb.appendLine()
            i += 16
        }
        return sb.toString()
    }

    internal fun inspectArscTable(path: String, bytes: ByteArray, sizeBytes: Long): String {
        if (NativeBridge.isAvailable) {
            val raw = NativeBridge.inspectArscHeaderJson(bytes)
            if (raw != null) {
                val report = runCatching {
                    val obj = Json.parseToJsonElement(raw).jsonObject
                    val error = (obj["error"]?.takeIf { it !is JsonNull } as? JsonPrimitive)
                        ?.contentOrNull
                        ?.takeIf { it.isNotBlank() }
                    if (error != null) {
                        return@runCatching "// Malformed or truncated ARSC resource table ($path: ${bytes.size} bytes) — $error (Rust Native Core)"
                    }
                    val isArsc = obj["is_arsc"]?.jsonPrimitive?.booleanOrNull == true
                    val hdrSize = obj["header_size"]?.jsonPrimitive?.intOrNull ?: 0
                    val declSize = obj["declared_size"]?.jsonPrimitive?.longOrNull ?: 0L
                    val pkgCount = obj["package_count"]?.jsonPrimitive?.longOrNull ?: 0L
                    buildString {
                        appendLine("// ByteLab Resource Table Inspector (Rust Native Core)")
                        appendLine("// Path          : $path ($sizeBytes bytes)")
                        appendLine("// Valid ARSC    : $isArsc")
                        appendLine("// Header Size   : $hdrSize bytes")
                        appendLine("// Declared Size : $declSize bytes")
                        appendLine("// Package Count : $pkgCount")
                    }
                }.getOrNull()
                if (report != null) return report
            }
        }
        if (bytes.size < 12) return "// Malformed or truncated ARSC resource table ($path: ${bytes.size} bytes)"
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val chunkType = buf.getShort(0).toInt() and 0xFFFF
        val headerSize = buf.getShort(2).toInt() and 0xFFFF
        val declaredSize = buf.getInt(4).toLong() and 0xFFFFFFFFL
        val pkgCount = buf.getInt(8).toLong() and 0xFFFFFFFFL
        return buildString {
            appendLine("// ByteLab Resource Table Inspector (Kotlin Fallback)")
            appendLine("// Path          : $path ($sizeBytes bytes)")
            appendLine("// Valid ARSC    : ${chunkType == 0x0002} (type=0x${chunkType.toString(16)})")
            appendLine("// Header Size   : $headerSize bytes")
            appendLine("// Declared Size : $declaredSize bytes")
            appendLine("// Package Count : $pkgCount")
        }
    }
}
