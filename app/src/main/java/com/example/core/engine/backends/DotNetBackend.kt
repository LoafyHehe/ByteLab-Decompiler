package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.DotNetDialectReconstructor
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.UnityScriptOrganizer
import java.io.File

/**
 * Specialized .NET (C#, F#, Visual Basic) PE (DLL & EXE) and source reconstruction backend.
 * - For managed .NET assemblies: decompiles individual types (TypeDefs + CIL bodies) into
 *   C#, F#, or Visual Basic based on detected runtime references and requested backend.
 * - For original `.fs` / `.fsi` / `.fsx` / `.vb` source files: returns verbatim source.
 */
class DotNetBackend(
    private val archiveReader: StreamingArchiveReader,
    private val peParser: DotNetPeParser = DotNetPeParser(),
    override val type: BackendType = BackendType.DOTNET
) : ReconstructionBackend {

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.DOTNET_CLASS ||
            node.kind == NodeKind.DOTNET_PROJECT ||
            node.kind == NodeKind.DOTNET_FSHARP ||
            node.kind == NodeKind.DOTNET_VB ||
            node.kind == NodeKind.DOTNET_ASSEMBLY ||
            node.kind == NodeKind.PE_NATIVE ||
            node.rawArchivePath?.endsWith(".dll", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".exe", ignoreCase = true) == true ||
            node.rawArchivePath?.let(::isFSharpOrVbSource) == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: workspaceArchive.name

        if (isFSharpOrVbSource(rawPath) && node.kind != NodeKind.DOTNET_CLASS && node.kind != NodeKind.DOTNET_ASSEMBLY) {
            val bytes = readPeBytesBounded(workspaceArchive, rawPath)
            val text = if (bytes.isNotEmpty()) String(bytes, Charsets.UTF_8) else "// Unable to read source $rawPath"
            val langLabel = if (rawPath.lowercase().endsWith(".vb")) "Visual Basic" else "F#"
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = text,
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 0.99f,
                metadataNotes = listOf("Original $langLabel source file embedded in archive/file."),
                availableBackends = listOf(type, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val prepared = getOrPrepareAssembly(workspaceArchive, rawPath)
        val bytes = prepared.bytes
        if (bytes.isEmpty()) {
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = "// Unable to read PE bytes from $rawPath",
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.2f,
                availableBackends = listOf(type, BackendType.RAW_INFO),
                isFallbackStub = true,
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val parsed = prepared.parsed
        val detectedDialect = DotNetDialectReconstructor.detectLanguage(parsed)
        val effectiveBackend = when (type) {
            BackendType.FSHARP -> DotNetDialectReconstructor.DotNetLanguage.FSHARP
            BackendType.VISUAL_BASIC -> DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC
            else -> when (node.kind) {
                NodeKind.DOTNET_FSHARP -> DotNetDialectReconstructor.DotNetLanguage.FSHARP
                NodeKind.DOTNET_VB -> DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC
                else -> if (type == BackendType.DOTNET && parsed.isManagedDotNet) detectedDialect else DotNetDialectReconstructor.DotNetLanguage.CSHARP
            }
        }

        if (node.kind == NodeKind.DOTNET_PROJECT) {
            val generated = com.example.core.engine.DotNetProjectGenerator.generate(parsed, detectedDialect)
            val isSln = node.displayName.endsWith(".sln", ignoreCase = true)
            val content = if (isSln) generated.solutionContent else generated.projectContent
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = if (parsed.isManagedDotNet) 0.96f else 0.4f,
                metadataNotes = listOf(
                    if (isSln) {
                        "Auto-generated Visual Studio 2022 Solution file referencing ${generated.projectRelativePath}."
                    } else {
                        "Auto-generated SDK-style MSBuild project file (.${generated.projectExtension}) with recovered AssemblyRef dependencies."
                    }
                ),
                availableBackends = listOf(BackendType.DOTNET, BackendType.FSHARP, BackendType.VISUAL_BASIC, BackendType.RAW_INFO).distinct(),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val upperName = node.displayName.uppercase()
        if (node.virtualPath.startsWith("Unity Scripts/") &&
            (upperName == "MOVEMENT_INDEX.MD" || upperName == "NETWORK_P2P_INDEX.MD" || upperName == "UI_INDEX.MD")
        ) {
            val pairs = parsed.types.map { rawPath to it }
            val md = when (upperName) {
                "NETWORK_P2P_INDEX.MD" -> UnityScriptOrganizer.buildNetworkAndP2pIndexMarkdown(dotNetTypes = pairs)
                "UI_INDEX.MD" -> UnityScriptOrganizer.buildUiIndexMarkdown(dotNetTypes = pairs)
                else -> UnityScriptOrganizer.buildMovementIndexMarkdown(dotNetTypes = pairs)
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = md,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (parsed.isManagedDotNet) 0.94f else 0.4f,
                metadataNotes = listOf("Auto-ranked Mono Unity assembly index built using local Unity C# training corpus."),
                availableBackends = listOf(BackendType.DOTNET, BackendType.UNITY, BackendType.RAW_INFO).distinct(),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        if (node.kind == NodeKind.DOTNET_CLASS || node.kind == NodeKind.DOTNET_FSHARP || node.kind == NodeKind.DOTNET_VB) {
            val typeFullName = extractTypeFullName(node)
            val bodyContent = when (effectiveBackend) {
                DotNetDialectReconstructor.DotNetLanguage.FSHARP ->
                    DotNetDialectReconstructor.renderTypeAsFSharp(peParser, prepared, typeFullName)
                DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC ->
                    DotNetDialectReconstructor.renderTypeAsVisualBasic(peParser, prepared, typeFullName)
                DotNetDialectReconstructor.DotNetLanguage.CSHARP ->
                    peParser.decompileTypeToCSharp(prepared, typeFullName)
            }
            val banner = if (node.virtualPath.startsWith("Unity Scripts/")) {
                val matchedType = parsed.types.firstOrNull {
                    it.fullName.equals(typeFullName, ignoreCase = true) || it.name.equals(typeFullName.substringAfterLast('.'), ignoreCase = true)
                }
                if (matchedType != null) {
                    val res = UnityScriptOrganizer.classifyWithDetails(
                        namespace = matchedType.namespace,
                        name = matchedType.name,
                        assemblyName = rawPath.substringAfterLast('/'),
                        methodNames = matchedType.methods.map { it.name },
                        fieldNames = matchedType.fields.map { it.name }
                    )
                    buildString {
                        appendLine("// ==========================================================================")
                        appendLine("// ByteLab Unity Mono Decompiler • Assembly: ${rawPath.substringAfterLast('/')}")
                        append(UnityScriptOrganizer.formatSubTagBanner(res))
                        appendLine("// ==========================================================================")
                        appendLine()
                    }
                } else ""
            } else ""
            val content = banner + bodyContent
            val missingClr = !parsed.isManagedDotNet
            val notes = if (missingClr && parsed.diagnostics.isNotEmpty()) {
                parsed.diagnostics
            } else {
                listOf("Reconstructed from .NET #~ TypeDef/MethodDef tables & CIL evaluation stack (${parsed.clrVersion}) as ${effectiveBackend.label}.")
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = if (!missingClr) {
                    SourceProvenance.DECOMPILED_REPRESENTATION
                } else {
                    SourceProvenance.GENERATED_APPROXIMATION
                },
                confidence = if (!missingClr) 0.88f else 0.35f,
                metadataNotes = notes,
                availableBackends = listOf(BackendType.DOTNET, BackendType.FSHARP, BackendType.VISUAL_BASIC, BackendType.RAW_INFO).distinct(),
                isFallbackStub = missingClr,
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val overview = peParser.renderPeOverview(bytes, parsed, label = rawPath)
        val dialectBanner = if (parsed.isManagedDotNet) {
            "// Detected .NET Language Dialect: ${detectedDialect.label}\n\n"
        } else {
            ""
        }
        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = dialectBanner + overview,
            provenance = if (parsed.isManagedDotNet) {
                SourceProvenance.RECONSTRUCTED_METADATA
            } else {
                SourceProvenance.GENERATED_APPROXIMATION
            },
            confidence = if (parsed.isManagedDotNet) 0.86f else 0.72f,
            metadataNotes = if (parsed.isManagedDotNet) {
                listOf("Managed ${detectedDialect.label} CLR assembly (${parsed.types.size} types discovered).")
            } else {
                listOf("Unmanaged native PE binary: headers, sections, imports & exports.")
            },
            availableBackends = if (parsed.isManagedDotNet) {
                listOf(BackendType.DOTNET, BackendType.FSHARP, BackendType.VISUAL_BASIC, BackendType.RAW_INFO).distinct()
            } else {
                listOf(BackendType.CPP_DECOMPILER, BackendType.GO_BINARY, BackendType.RUST_BINARY, BackendType.RAW_INFO)
            },
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun getOrPrepareAssembly(workspaceArchive: File, rawPath: String): DotNetPeParser.PreparedAssembly {
        val key = AssemblyCacheKey(
            archivePath = workspaceArchive.absolutePath,
            lastModified = workspaceArchive.lastModified(),
            fileLength = workspaceArchive.length(),
            rawPath = rawPath
        )
        synchronized(cacheLock) {
            preparedCache[key]?.let { return it }
        }

        val bytes = readPeBytesBounded(workspaceArchive, rawPath)
        val prepared = peParser.prepareAssembly(bytes)
        if (bytes.isNotEmpty()) {
            synchronized(cacheLock) {
                preparedCache[key] = prepared
                trimCacheLocked()
            }
        }
        return prepared
    }

    private fun readPeBytesBounded(workspaceArchive: File, rawPath: String): ByteArray {
        return if (archiveReader.isZipArchive(workspaceArchive)) {
            archiveReader.readEntryBounded(workspaceArchive, rawPath, DotNetPeParser.MAX_PE_INSPECT_BYTES).bytes
        } else if (workspaceArchive.exists() && workspaceArchive.isFile) {
            val len = workspaceArchive.length().coerceAtMost(DotNetPeParser.MAX_PE_INSPECT_BYTES.toLong()).toInt()
            val buf = ByteArray(len)
            workspaceArchive.inputStream().use { input ->
                var off = 0
                while (off < len) {
                    val r = input.read(buf, off, len - off)
                    if (r <= 0) break
                    off += r
                }
                if (off == len) buf else buf.copyOf(off)
            }
        } else {
            ByteArray(0)
        }
    }

    private fun extractTypeFullName(node: ReconstructedNode): String {
        val summaryHint = node.summary.substringBefore(" • ").trim()
        if (summaryHint.isNotEmpty() && !summaryHint.contains(' ')) return summaryHint
        val stripped = if (node.virtualPath.startsWith("Unity Scripts/")) {
            node.virtualPath.removePrefix("Unity Scripts/").substringAfter('/', node.virtualPath)
        } else {
            node.virtualPath
                .removePrefix("App Source (C#)/")
                .removePrefix("App Source (F#)/")
                .removePrefix("App Source (VB)/")
        }
        return stripped
            .replace('/', '.')
            .removeSuffix(".cs")
            .removeSuffix(".fs")
            .removeSuffix(".vb")
    }

    private fun isFSharpOrVbSource(path: String): Boolean {
        val lower = path.lowercase()
        return lower.endsWith(".fs") || lower.endsWith(".fsi") || lower.endsWith(".fsx") || lower.endsWith(".vb")
    }

    private data class AssemblyCacheKey(
        val archivePath: String,
        val lastModified: Long,
        val fileLength: Long,
        val rawPath: String
    )

    companion object {
        private const val MAX_CACHED_ASSEMBLIES = 2
        private const val MAX_CACHED_TOTAL_BYTES = 64L * 1024L * 1024L
        private val cacheLock = Any()
        private val preparedCache = LinkedHashMap<AssemblyCacheKey, DotNetPeParser.PreparedAssembly>(4, 0.75f, true)

        private fun trimCacheLocked() {
            var totalBytes = preparedCache.values.sumOf { it.bytes.size.toLong() }
            val iter = preparedCache.entries.iterator()
            while (iter.hasNext() && (preparedCache.size > MAX_CACHED_ASSEMBLIES || (preparedCache.size > 1 && totalBytes > MAX_CACHED_TOTAL_BYTES))) {
                val eldest = iter.next()
                totalBytes -= eldest.value.bytes.size.toLong()
                iter.remove()
            }
        }

        fun clearAssemblyCache() {
            synchronized(cacheLock) {
                preparedCache.clear()
            }
        }
    }
}
