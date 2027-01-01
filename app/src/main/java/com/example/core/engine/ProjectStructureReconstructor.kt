package com.example.core.engine

/**
 * Transforms raw APK/archive entries and indexed DEX class definitions into an
 * intuitive, shallow developer-oriented project directory hierarchy.
 *
 * Key clarity improvements:
 * - Manifest, project summary, and resources.arsc live right at the project root (1 tap).
 * - Non-framework Kotlin & Java app classes are unified under `App Source/` instead of
 *   deep `app/src/main/kotlin_reconstructed/...` splits.
 * - Single-child intermediate package directories (e.g., `com/company/product/app`) are
 *   compacted into clean dotted segments (`com.company.product.app`).
 * - Folder nodes carry direct child counts in `summary`.
 */
class ProjectStructureReconstructor(
    private val corpusManager: ReferenceCorpusManager
) {
    private class PackageTrieNode(val segment: String) {
        val children = LinkedHashMap<String, PackageTrieNode>()
        val classes = ArrayList<DexClassSummary>()
    }

    data class DotNetAssemblyTreeInput(
        val archivePath: String,
        val fileSizeBytes: Long,
        val inspection: DotNetPeParser.PeInspectionResult
    )

    data class IosInspectionTreeInput(
        val mainBinaryArchivePath: String?,
        val mainBinarySize: Long,
        val machO: IosBinaryParser.MachOInspectionResult?,
        val plistInfo: PlistDecoder.PlistSummary?
    )

    data class NativePeTreeInput(
        val archivePath: String,
        val fileSizeBytes: Long,
        val peInfo: com.example.core.engine.pe.PeBinaryAnalyzer.PeBinaryInfo,
        val pdbInfo: com.example.core.engine.pe.PdbReader.PdbInfo?,
        val goAnalysis: com.example.core.engine.pe.GoAndRustPeAnalyzer.GoAnalysis,
        val rustAnalysis: com.example.core.engine.pe.GoAndRustPeAnalyzer.RustAnalysis,
        val rttiClasses: List<com.example.core.engine.pe.CppSymbolDemangler.RttiClassInfo>,
        val discoveredFunctionCount: Int
    )

    data class SwfTreeInput(
        val archivePath: String,
        val parseResult: SwfParser.SwfParseResult
    )

    data class AsarTreeInput(
        val parseResult: AsarArchiveParser.AsarParseResult
    )

    data class TauriTreeInput(
        val parseResult: TauriBundleParser.TauriInspectionResult
    )

    data class UnityIl2CppTreeInput(
        val metadataArchivePath: String,
        val metadataSizeBytes: Long,
        val report: Il2CppMetadataRestorer.Il2CppRestoreReport
    )

    fun reconstruct(
        projectId: String,
        entries: List<ArchiveEntryMeta>,
        dexClasses: List<DexClassSummary>,
        signals: SourceMetadataAnalyzer.ArchiveSignals,
        framework: FrameworkDetectionResult,
        dotNetAssemblies: List<DotNetAssemblyTreeInput> = emptyList(),
        iosInput: IosInspectionTreeInput? = null,
        jvmClasses: List<JvmClassIndexer.JvmClassInfo> = emptyList(),
        nativePeInputs: List<NativePeTreeInput> = emptyList(),
        swfInputs: List<SwfTreeInput> = emptyList(),
        asarInput: AsarTreeInput? = null,
        tauriInput: TauriTreeInput? = null,
        unityIl2CppInput: UnityIl2CppTreeInput? = null
    ): List<ReconstructedNode> {
        val nodes = LinkedHashMap<String, ReconstructedNode>()

        fun ensureFolders(virtualPath: String) {
            val parts = virtualPath.split('/').filter { it.isNotEmpty() }
            var current = ""
            for (i in 0 until parts.size - 1) {
                val parent = current
                current = if (current.isEmpty()) parts[i] else "$current/${parts[i]}"
                if (!nodes.containsKey(current)) {
                    nodes[current] = ReconstructedNode(
                        projectId = projectId,
                        virtualPath = current,
                        rawArchivePath = null,
                        displayName = parts[i],
                        parentPath = parent,
                        kind = NodeKind.FOLDER,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.RAW_INFO,
                        sizeBytes = 0L,
                        confidence = 0.88f,
                        isFrameworkGenerated = current.startsWith("Libraries & Framework"),
                        summary = "Directory"
                    )
                }
            }
        }

        fun addFile(node: ReconstructedNode) {
            ensureFolders(node.virtualPath)
            nodes[node.virtualPath] = node
        }

        // 1. Root-level quick-access project summary
        val totalDotNetTypes = dotNetAssemblies.count { it.inspection.isManagedDotNet }.let {
            if (it > 0) dotNetAssemblies.sumOf { a -> a.inspection.types.size } else 0
        }
        addFile(
            ReconstructedNode(
                projectId = projectId,
                virtualPath = "BYTELAB_PROJECT_META.json",
                rawArchivePath = null,
                displayName = "BYTELAB_PROJECT_META.json",
                parentPath = "",
                kind = NodeKind.GRADLE_META,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                recommendedBackend = BackendType.RAW_INFO,
                sizeBytes = 0L,
                confidence = 0.92f,
                isFrameworkGenerated = false,
                summary = buildString {
                    append("Detected ${framework.primaryFramework}")
                    if (dexClasses.isNotEmpty()) append(" • ${dexClasses.size} DEX classes")
                    if (jvmClasses.isNotEmpty()) append(" • ${jvmClasses.size} JVM classes")
                    if (totalDotNetTypes > 0) append(" • $totalDotNetTypes .NET types")
                    if (nativePeInputs.isNotEmpty()) append(" • ${nativePeInputs.sumOf { it.discoveredFunctionCount }} PE functions")
                    if (swfInputs.isNotEmpty()) append(" • ${swfInputs.sumOf { it.parseResult.abcScripts.size + it.parseResult.as12Scripts.size }} Flash scripts")
                    if (asarInput != null) append(" • ${asarInput.parseResult.entries.size} ASAR entries")
                    if (tauriInput != null) append(" • ${tauriInput.parseResult.tauriVersionLabel} (${tauriInput.parseResult.entries.size} assets)")
                    if (unityIl2CppInput != null && unityIl2CppInput.report.ok) append(" • ${unityIl2CppInput.report.typeCount} Unity IL2CPP types")
                    iosInput?.machO?.let { append(" • ${it.objcClasses.size + it.swiftSymbols.size} iOS symbols") }
                }
            )
        )

        if (dexClasses.any { !it.isFrameworkCode }) {
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "decompiled_sources.txt",
                    rawArchivePath = "decompiled_sources.txt",
                    displayName = "decompiled_sources.txt",
                    parentPath = "",
                    kind = NodeKind.SCRIPT_SOURCE,
                    provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                    recommendedBackend = BackendType.RAW_INFO,
                    sizeBytes = 0L,
                    confidence = 0.90f,
                    isFrameworkGenerated = false,
                    summary = "Pre-loaded on-disk Java sources (low-RAM storage stream)"
                )
            )
        }

        // 2. Archive entries (APK, AAB, IPA, ZIP, or standalone binary)
        val appPrefix = signals.ipaAppDir
        val isUnityArchive = framework.primaryFramework.contains("Unity", ignoreCase = true) ||
            signals.hasUnityIl2Cpp ||
            signals.hasUnityMono ||
            unityIl2CppInput != null ||
            entries.any {
                val p = it.path.lowercase()
                p.contains("global-metadata.dat") || p.contains("assets/bin/data/") ||
                    p.contains("libil2cpp.so") || p.contains("assets/aa/")
            }
        val isGodotArchive = framework.primaryFramework.contains("Godot", ignoreCase = true) ||
            entries.any {
                val p = it.path.lowercase()
                p.endsWith(".pck") || p.endsWith(".sparsepck") || p.endsWith("project.godot") ||
                    p.endsWith("project.binary") || p.endsWith(".gdc") || p.endsWith(".gdshader") || p.endsWith(".remap")
            }
        val hasPlainProjectGodot = entries.any { it.path.endsWith("project.godot", ignoreCase = true) }
        val projectBinaryEntry = entries.firstOrNull { it.path.endsWith("project.binary", ignoreCase = true) }
        for (entry in entries) {
            if (entry.isDirectory) continue
            when {
                entry.path == "AndroidManifest.xml" || entry.path == "base/manifest/AndroidManifest.xml" || entry.path.endsWith("!/AndroidManifest.xml") -> {
                    val vName = when {
                        entry.path == "AndroidManifest.xml" -> "AndroidManifest.xml"
                        entry.path.contains("!/") -> "${entry.path.substringBefore("!/").substringAfterLast('/')}/AndroidManifest.xml"
                        else -> "base/AndroidManifest.xml"
                    }
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vName,
                            rawArchivePath = entry.path,
                            displayName = "AndroidManifest.xml",
                            parentPath = vName.substringBeforeLast('/', ""),
                            kind = NodeKind.MANIFEST,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = BackendType.RAW_INFO,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.94f,
                            isFrameworkGenerated = false,
                            summary = "Decoded AndroidManifest XML"
                        )
                    )
                }

                entry.path.endsWith(".apk", ignoreCase = true) -> {
                    val name = entry.path.substringAfterLast('/')
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "Split APKs/$name",
                            rawArchivePath = entry.path,
                            displayName = name,
                            parentPath = "Split APKs",
                            kind = NodeKind.ASSET,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = BackendType.RAW_INFO,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.92f,
                            isFrameworkGenerated = false,
                            summary = "Nested split/base APK inside bundle"
                        )
                    )
                }

                entry.path == "resources.arsc" -> {
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "resources.arsc",
                            rawArchivePath = entry.path,
                            displayName = "resources.arsc",
                            parentPath = "",
                            kind = NodeKind.RESOURCE_TABLE,
                            provenance = SourceProvenance.GENERATED_APPROXIMATION,
                            recommendedBackend = BackendType.RAW_INFO,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.72f,
                            isFrameworkGenerated = false,
                            summary = "Compiled resource table header"
                        )
                    )
                }

                appPrefix != null && entry.path == "${appPrefix}Info.plist" -> {
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "Info.plist",
                            rawArchivePath = entry.path,
                            displayName = "Info.plist",
                            parentPath = "",
                            kind = NodeKind.PLIST,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = BackendType.IOS_MACH_O,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.95f,
                            isFrameworkGenerated = false,
                            summary = iosInput?.plistInfo?.let {
                                "${it.bundleId.ifBlank { "iOS Bundle" }} (${it.shortVersion.ifBlank { it.version }})"
                            } ?: "iOS App Info.plist"
                        )
                    )
                }

                entry.path.endsWith(".plist", ignoreCase = true) || entry.path.endsWith(".mobileprovision", ignoreCase = true) -> {
                    val rel = if (appPrefix != null) entry.path.removePrefix(appPrefix) else entry.path
                    val vPath = "iOS Config/$rel"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.PLIST,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = BackendType.IOS_MACH_O,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.92f,
                            isFrameworkGenerated = false,
                            summary = if (entry.path.endsWith(".mobileprovision")) "Provisioning profile & entitlements" else "Apple property list"
                        )
                    )
                }

                entry.path == iosInput?.mainBinaryArchivePath -> {
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = entry.path.substringAfterLast('/'),
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = "",
                            kind = NodeKind.IOS_BINARY,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = BackendType.IOS_MACH_O,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.86f,
                            isFrameworkGenerated = false,
                            summary = iosInput.machO?.let { "${it.activeArchitecture} • ${it.fileTypeLabel}" } ?: "iOS Mach-O executable"
                        )
                    )
                }

                appPrefix != null && (entry.path.contains(".framework/") || entry.path.endsWith(".dylib", ignoreCase = true)) -> {
                    val rel = entry.path.removePrefix(appPrefix)
                    val isCode = !entry.path.contains(".") || entry.path.endsWith(".dylib", ignoreCase = true) ||
                        entry.path.substringAfterLast('/') == entry.path.substringBefore(".framework/").substringAfterLast('/')
                    val vPath = "iOS Frameworks/$rel"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = if (isCode) NodeKind.IOS_BINARY else NodeKind.ASSET,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = if (isCode) BackendType.IOS_MACH_O else BackendType.RAW_INFO,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.82f,
                            isFrameworkGenerated = true,
                            summary = "iOS framework artifact"
                        )
                    )
                }

                (entry.path.startsWith("res/") || entry.path.contains("/res/") || entry.path.contains("!/res/")) && entry.path.endsWith(".xml") -> {
                    val rel = entry.path.substringAfter("!/res/").substringAfter("/res/").removePrefix("res/")
                    val vPath = "Resources/$rel"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.RESOURCE_XML,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = BackendType.RAW_INFO,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.88f,
                            isFrameworkGenerated = false,
                            summary = "Binary XML resource"
                        )
                    )
                }

                entry.path.endsWith(".py", ignoreCase = true) ||
                    entry.path.endsWith(".pyc", ignoreCase = true) ||
                    entry.path.endsWith(".pyo", ignoreCase = true) -> {
                    val isBytecode = !entry.path.endsWith(".py", ignoreCase = true)
                    val rel = entry.path.trimStart('/')
                    val vPath = "Python Scripts/$rel"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.PYTHON_MODULE,
                            provenance = if (isBytecode) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.ORIGINAL_SOURCE,
                            recommendedBackend = BackendType.PYTHON,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = if (isBytecode) 0.86f else 1.0f,
                            isFrameworkGenerated = false,
                            summary = if (isBytecode) "Compiled Python bytecode (.pyc/.pyo)" else "Original Python source"
                        )
                    )
                }

                entry.path.endsWith(".lua", ignoreCase = true) ||
                    entry.path.endsWith(".luau", ignoreCase = true) ||
                    entry.path.endsWith(".luac", ignoreCase = true) ||
                    entry.path.endsWith(".lub", ignoreCase = true) -> {
                    val isBytecode = entry.path.endsWith(".luac", ignoreCase = true) || entry.path.endsWith(".lub", ignoreCase = true)
                    val rel = entry.path.trimStart('/')
                    val vPath = "Lua Scripts/$rel"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.LUA_SCRIPT,
                            provenance = if (isBytecode) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.ORIGINAL_SOURCE,
                            recommendedBackend = BackendType.LUA,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = if (isBytecode) 0.85f else 1.0f,
                            isFrameworkGenerated = false,
                            summary = when {
                                isBytecode -> "Compiled Lua/Luau bytecode"
                                entry.path.endsWith(".luau", ignoreCase = true) -> "Luau script (.luau)"
                                else -> "Original Lua source"
                            }
                        )
                    )
                }

                entry.path.endsWith(".wasm", ignoreCase = true) -> {
                    val rel = entry.path.trimStart('/')
                    val vPath = "WebAssembly/$rel"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.WASM_MODULE,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = BackendType.WASM,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.86f,
                            isFrameworkGenerated = false,
                            summary = "WebAssembly binary module (WAT & pseudocode)"
                        )
                    )
                }

                entry.path.endsWith(".fs", ignoreCase = true) ||
                    entry.path.endsWith(".fsi", ignoreCase = true) ||
                    entry.path.endsWith(".fsx", ignoreCase = true) -> {
                    val vPath = "App Source (F#)/${entry.path.trimStart('/')}"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.DOTNET_FSHARP,
                            provenance = SourceProvenance.ORIGINAL_SOURCE,
                            recommendedBackend = BackendType.FSHARP,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 1.0f,
                            isFrameworkGenerated = false,
                            summary = "Original F# source"
                        )
                    )
                }

                entry.path.endsWith(".vb", ignoreCase = true) -> {
                    val vPath = "App Source (VB)/${entry.path.trimStart('/')}"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.DOTNET_VB,
                            provenance = SourceProvenance.ORIGINAL_SOURCE,
                            recommendedBackend = BackendType.VISUAL_BASIC,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 1.0f,
                            isFrameworkGenerated = false,
                            summary = "Original Visual Basic source"
                        )
                    )
                }

                entry.path.endsWith(".so") -> {
                    val rel = entry.path
                        .substringAfter("!/lib/")
                        .substringAfter("/lib/")
                        .removePrefix("lib/")
                    val vPath = "Native Libraries/$rel"
                    val backend = when {
                        entry.path.contains("libflutter.so") || entry.path.contains("libapp.so") -> BackendType.FLUTTER
                        entry.path.contains("libil2cpp.so") || entry.path.contains("libmono") -> BackendType.UNITY
                        entry.path.contains("libgodot") -> BackendType.GODOT
                        else -> BackendType.NATIVE_CPP
                    }
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.NATIVE_LIB,
                            provenance = SourceProvenance.GENERATED_APPROXIMATION,
                            recommendedBackend = backend,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.82f,
                            isFrameworkGenerated = entry.path.contains("libflutter") ||
                                entry.path.contains("libunity") || entry.path.contains("libgodot") ||
                                entry.path.contains("libhermes") || entry.path.contains("libreactnative"),
                            summary = "ELF shared library (symbols & JNI only)"
                        )
                    )
                }

                UnityScriptOrganizer.isUnityBundleOrAssetPath(entry.path, isUnityArchive) -> {
                    val rel = entry.path
                        .substringAfter("!/assets/")
                        .substringAfter("/assets/")
                        .removePrefix("assets/")
                        .trimStart('/')
                    val vPath = "Unity Assets/AssetBundles/$rel"
                    val isBundle = entry.path.endsWith(".bundle", ignoreCase = true) ||
                        entry.path.endsWith(".unity3d", ignoreCase = true)
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.UNITY_META,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = BackendType.UNITY,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.89f,
                            isFrameworkGenerated = false,
                            summary = if (isBundle) "UnityFS AssetBundle (LZ4/CAB decoded)" else "Unity serialized asset / scene"
                        )
                    )
                }

                entry.path.endsWith(".bundle", ignoreCase = true) ||
                    entry.path.endsWith(".jsbundle", ignoreCase = true) ||
                    entry.path.endsWith(".bundle.js", ignoreCase = true) ||
                    entry.path.endsWith(".hbc", ignoreCase = true) ||
                    entry.path.endsWith(".hermes", ignoreCase = true) ||
                    entry.path.endsWith("index.android.bundle", ignoreCase = true) ||
                    entry.path.endsWith("main.jsbundle", ignoreCase = true) ||
                    entry.path.endsWith(".min.js", ignoreCase = true) -> {
                    val rel = entry.path
                        .substringAfter("!/assets/")
                        .substringAfter("/assets/")
                        .removePrefix("assets/")
                        .let { if (appPrefix != null) it.removePrefix(appPrefix) else it }
                        .trimStart('/')
                    val vPath = "App Source (JS)/$rel"
                    val isHermesExt = entry.path.endsWith(".hbc", ignoreCase = true) || entry.path.endsWith(".hermes", ignoreCase = true)
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.JS_BUNDLE,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = BackendType.REACT_NATIVE,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.86f,
                            isFrameworkGenerated = false,
                            summary = if (isHermesExt) "Hermes compiled JS bytecode (.hbc)" else "JS / Metro / Hermes bundle (decompiled)"
                        )
                    )
                }

                entry.path.endsWith(".pck", ignoreCase = true) ||
                    entry.path.endsWith(".sparsepck", ignoreCase = true) ||
                    entry.path.endsWith("project.godot", ignoreCase = true) ||
                    entry.path.endsWith("project.binary", ignoreCase = true) ||
                    entry.path.endsWith(".gd", ignoreCase = true) ||
                    entry.path.endsWith(".gdshader", ignoreCase = true) ||
                    entry.path.endsWith(".gdc", ignoreCase = true) ||
                    entry.path.endsWith(".remap", ignoreCase = true) ||
                    (isGodotArchive && entry.path.endsWith(".import", ignoreCase = true)) ||
                    entry.path.endsWith(".tscn", ignoreCase = true) ||
                    entry.path.endsWith(".scn", ignoreCase = true) ||
                    entry.path.endsWith(".tres", ignoreCase = true) -> {
                    val low = entry.path.lowercase()
                    val relName = entry.path.removePrefix("assets/").trimStart('/')
                    val vPath = "Godot Project/$relName"
                    val isPack = low.endsWith(".pck") || low.endsWith(".sparsepck")
                    val isPlain = low.endsWith("project.godot") || low.endsWith(".tscn") ||
                        low.endsWith(".tres") || low.endsWith(".gd") ||
                        low.endsWith(".gdshader") || low.endsWith(".import")
                    val isGdc = low.endsWith(".gdc")
                    val isRemap = low.endsWith(".remap")
                    val isProjBin = low.endsWith("project.binary")
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = when {
                                isPack -> NodeKind.GODOT_PCK
                                isPlain || isGdc -> NodeKind.SCRIPT_SOURCE
                                else -> NodeKind.ASSET
                            },
                            provenance = when {
                                isPlain -> SourceProvenance.ORIGINAL_SOURCE
                                isGdc || isProjBin -> SourceProvenance.DECOMPILED_REPRESENTATION
                                isRemap -> SourceProvenance.RECONSTRUCTED_METADATA
                                else -> SourceProvenance.GENERATED_APPROXIMATION
                            },
                            recommendedBackend = BackendType.GODOT,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = when {
                                isPlain -> 0.99f
                                isRemap -> 0.90f
                                isProjBin -> 0.94f
                                isGdc -> 0.72f
                                else -> 0.80f
                            },
                            isFrameworkGenerated = false,
                            summary = when {
                                low.endsWith(".sparsepck") -> "Godot sparse PCK pack (assets.sparsepck)"
                                low.endsWith(".pck") -> "Godot PCK resource pack"
                                low.endsWith(".gdshader") -> "Godot shader source (.gdshader)"
                                low.endsWith(".import") -> "Godot asset import descriptor"
                                isGdc -> "Compiled GDScript bytecode (.gdc)"
                                isRemap -> "Godot .remap stub → auto-resolved target"
                                isProjBin -> "Godot binary config (decodes to project.godot)"
                                low.endsWith("project.godot") -> "Embedded Godot project config"
                                low.endsWith(".scn") -> "Godot binary scene (.scn)"
                                else -> "Godot resource"
                            }
                        )
                    )
                }

                entry.path.contains("global-metadata.dat") || entry.path.contains("Data/Managed/") -> {
                    val fileName = entry.path.substringAfterLast('/')
                    val vPath = "Unity Assets/Managed Assemblies/$fileName"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = fileName,
                            parentPath = "Unity Assets/Managed Assemblies",
                            kind = NodeKind.UNITY_META,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = if (entry.path.endsWith(".dll", ignoreCase = true)) BackendType.DOTNET else BackendType.UNITY,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.88f,
                            isFrameworkGenerated = false,
                            summary = if (entry.path.endsWith(".dll", ignoreCase = true)) "Managed .NET Unity DLL" else "Unity IL2CPP metadata (full dump.cs)"
                        )
                    )
                }

                SourceMetadataAnalyzer.isLikelyOriginalSource(entry.path) -> {
                    val vPath = "Embedded Source/${entry.path}"
                    val backend = when {
                        entry.path.endsWith(".kt") -> BackendType.KOTLIN
                        entry.path.endsWith(".java") -> BackendType.JAVA
                        entry.path.endsWith(".gd") -> BackendType.GODOT
                        entry.path.endsWith(".js") || entry.path.endsWith(".ts") || entry.path.endsWith(".tsx") -> BackendType.REACT_NATIVE
                        entry.path.endsWith(".cs") -> BackendType.DOTNET
                        entry.path.endsWith(".rs") -> BackendType.RUST_BINARY
                        entry.path.endsWith(".go") -> BackendType.GO_BINARY
                        entry.path.endsWith(".cpp") || entry.path.endsWith(".cc") || entry.path.endsWith(".c") ||
                            entry.path.endsWith(".h") || entry.path.endsWith(".hpp") -> BackendType.CPP_DECOMPILER
                        entry.path.endsWith(".swift") || entry.path.endsWith(".m") || entry.path.endsWith(".mm") -> BackendType.IOS_MACH_O
                        entry.path.endsWith(".dart") -> BackendType.FLUTTER
                        else -> BackendType.RAW_INFO
                    }
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = NodeKind.SCRIPT_SOURCE,
                            provenance = SourceProvenance.ORIGINAL_SOURCE,
                            recommendedBackend = backend,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 1.0f,
                            isFrameworkGenerated = false,
                            summary = "Original packaged source text"
                        )
                    )
                }

                entry.path.startsWith("assets/") ||
                    entry.path.contains("/assets/") ||
                    entry.path.contains("!/assets/") ||
                    (appPrefix != null && entry.path.startsWith(appPrefix)) -> {
                    val isFlutterAsset = entry.path.contains("flutter_assets/")
                    val rel = if (appPrefix != null) {
                        entry.path.removePrefix(appPrefix)
                    } else {
                        entry.path
                            .substringAfter("!/assets/")
                            .substringAfter("/assets/")
                            .removePrefix("assets/")
                    }
                    val vPath = when {
                        isFlutterAsset -> "App Source (Flutter)/$rel"
                        appPrefix != null -> "iOS Bundle Assets/$rel"
                        else -> "Assets/$rel"
                    }
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = vPath.substringBeforeLast('/'),
                            kind = if (isFlutterAsset) NodeKind.FLUTTER_AOT else NodeKind.ASSET,
                            provenance = SourceProvenance.ORIGINAL_SOURCE,
                            recommendedBackend = if (isFlutterAsset) BackendType.FLUTTER else BackendType.RAW_INFO,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.96f,
                            isFrameworkGenerated = false,
                            summary = if (isFlutterAsset) "Flutter asset bundle item" else "Packaged application asset"
                        )
                    )
                }
            }
        }

        // 2-godot. Synthesize reconstructed project.godot (from project.binary) and honest recovery report
        if (isGodotArchive) {
            if (!hasPlainProjectGodot && projectBinaryEntry != null) {
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = "Godot Project/project.godot",
                        rawArchivePath = projectBinaryEntry.path,
                        displayName = "project.godot",
                        parentPath = "Godot Project",
                        kind = NodeKind.GRADLE_META,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.GODOT,
                        sizeBytes = projectBinaryEntry.uncompressedSize.coerceAtLeast(0L),
                        confidence = 0.94f,
                        isFrameworkGenerated = false,
                        summary = "Reconstructed from compiled project.binary (ECFG)"
                    )
                )
            }
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "Godot Project/BYTELAB_GODOT_RECOVERY_REPORT.md",
                    rawArchivePath = null,
                    displayName = "BYTELAB_GODOT_RECOVERY_REPORT.md",
                    parentPath = "Godot Project",
                    kind = NodeKind.GRADLE_META,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.GODOT,
                    sizeBytes = 0L,
                    confidence = 0.96f,
                    isFrameworkGenerated = false,
                    summary = "Godot APK structure, .remap targets & .gdc bytecode limits"
                )
            )
        }

        // 2a. Reconstruct JVM bytecode classes (.jar, .war, .ear, .aar, .class)
        for (jCls in jvmClasses.take(MAX_TREE_CLASSES)) {
            val root = if (jCls.isFrameworkCode) "Libraries & Framework/JVM" else "App Source (Java)"
            val pkgPath = jCls.packageName.ifBlank { "default_package" }
            val vPath = "$root/$pkgPath/${jCls.simpleName}.java"
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = vPath,
                    rawArchivePath = jCls.rawPath,
                    displayName = "${jCls.simpleName}.java",
                    parentPath = "$root/$pkgPath",
                    kind = NodeKind.JVM_CLASS,
                    provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                    recommendedBackend = BackendType.JVM_BYTECODE,
                    sizeBytes = jCls.estimatedSize.coerceAtLeast(64L),
                    confidence = 0.92f,
                    isFrameworkGenerated = jCls.isFrameworkCode,
                    summary = "${jCls.javaVersionLabel} • ${jCls.methodCount}m ${jCls.fieldCount}f"
                )
            )
        }

        // 2b. Reconstruct .NET CLR (C#, F#, VB) assemblies & types
        for (asm in dotNetAssemblies) {
            val ins = asm.inspection
            if (!ins.isManagedDotNet) continue
            val dialect = DotNetDialectReconstructor.detectLanguage(ins)
            val asmName = asm.archivePath.substringAfterLast('/')
            val preferredBackend = when (dialect) {
                DotNetDialectReconstructor.DotNetLanguage.FSHARP -> BackendType.FSHARP
                DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC -> BackendType.VISUAL_BASIC
                DotNetDialectReconstructor.DotNetLanguage.CSHARP -> BackendType.DOTNET
            }
            val typeKind = when (dialect) {
                DotNetDialectReconstructor.DotNetLanguage.FSHARP -> NodeKind.DOTNET_FSHARP
                DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC -> NodeKind.DOTNET_VB
                DotNetDialectReconstructor.DotNetLanguage.CSHARP -> NodeKind.DOTNET_CLASS
            }
            val rootFolder = when (dialect) {
                DotNetDialectReconstructor.DotNetLanguage.FSHARP -> "App Source (F#)"
                DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC -> "App Source (VB)"
                DotNetDialectReconstructor.DotNetLanguage.CSHARP -> "App Source (C#)"
            }
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = asmName,
                    rawArchivePath = asm.archivePath,
                    displayName = asmName,
                    parentPath = "",
                    kind = NodeKind.DOTNET_ASSEMBLY,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = preferredBackend,
                    sizeBytes = asm.fileSizeBytes,
                    confidence = 0.92f,
                    isFrameworkGenerated = false,
                    summary = "${dialect.label} • ${ins.clrVersion} • ${ins.types.size} types"
                )
            )
            val genProj = DotNetProjectGenerator.generate(ins, dialect)
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = genProj.solutionFileName,
                    rawArchivePath = asm.archivePath,
                    displayName = genProj.solutionFileName,
                    parentPath = "",
                    kind = NodeKind.DOTNET_PROJECT,
                    provenance = SourceProvenance.GENERATED_APPROXIMATION,
                    recommendedBackend = preferredBackend,
                    sizeBytes = genProj.solutionContent.length.toLong(),
                    confidence = 0.96f,
                    isFrameworkGenerated = false,
                    summary = "Visual Studio 2022 Solution • ${genProj.projectFileName}"
                )
            )
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = genProj.projectRelativePath,
                    rawArchivePath = asm.archivePath,
                    displayName = genProj.projectFileName,
                    parentPath = genProj.projectRelativePath.substringBeforeLast('/'),
                    kind = NodeKind.DOTNET_PROJECT,
                    provenance = SourceProvenance.GENERATED_APPROXIMATION,
                    recommendedBackend = preferredBackend,
                    sizeBytes = genProj.projectContent.length.toLong(),
                    confidence = 0.95f,
                    isFrameworkGenerated = false,
                    summary = "SDK-style MSBuild project (${if (ins.isDll) "Library" else "Exe"}) • ${genProj.assemblyName}"
                )
            )
            val isUnityManagedDll = isUnityArchive || asm.archivePath.contains("Data/Managed/", ignoreCase = true)
            for (t in ins.types.take(MAX_DOTNET_TYPES)) {
                val safeSimple = UnityScriptOrganizer.safeFileName(t.name)
                val unityClass = if (isUnityManagedDll) {
                    UnityScriptOrganizer.classifyWithDetails(
                        namespace = t.namespace,
                        name = t.name,
                        assemblyName = asmName,
                        methodNames = t.methods.map { it.name },
                        fieldNames = t.fields.map { it.name }
                    )
                } else null
                val cat = unityClass?.category
                val nsSub = UnityScriptOrganizer.safeNamespacePath(t.namespace)
                val vPath = if (cat != null) {
                    if (nsSub.isNotEmpty()) "Unity Scripts/${cat.folderName}/$nsSub/$safeSimple.${dialect.extension}"
                    else "Unity Scripts/${cat.folderName}/$safeSimple.${dialect.extension}"
                } else {
                    val nsPath = if (t.namespace.isBlank()) "Global" else t.namespace
                    "$rootFolder/$nsPath/$safeSimple.${dialect.extension}"
                }
                val tagSuffix = unityClass?.subTags?.takeIf { it.isNotEmpty() }
                    ?.joinToString(" ") { "[$it]" }
                    ?.let { " • $it" } ?: ""
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = asm.archivePath,
                        displayName = "$safeSimple.${dialect.extension}",
                        parentPath = vPath.substringBeforeLast('/'),
                        kind = typeKind,
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        recommendedBackend = preferredBackend,
                        sizeBytes = (t.methods.size * 128L + t.fields.size * 32L).coerceAtLeast(128L),
                        confidence = 0.90f,
                        isFrameworkGenerated = cat == UnityScriptOrganizer.ScriptCategory.ENGINE_THIRD_PARTY,
                        summary = "${t.fullName} • ${t.methods.size}m ${t.fields.size}f$tagSuffix"
                    )
                )
            }
        }

        // 2b-unity-mono. Synthesized indexes for Mono Unity APKs (when IL2CPP metadata is absent)
        if (unityIl2CppInput == null || !unityIl2CppInput.report.ok) {
            val primaryUnityDll = dotNetAssemblies.firstOrNull { asm ->
                asm.inspection.isManagedDotNet &&
                    (asm.archivePath.endsWith("Assembly-CSharp.dll", ignoreCase = true) ||
                        (isUnityArchive && asm.inspection.types.isNotEmpty()) ||
                        asm.archivePath.contains("Data/Managed/", ignoreCase = true))
            }
            if (primaryUnityDll != null) {
                val dllPath = primaryUnityDll.archivePath
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = "Unity Scripts/MOVEMENT_INDEX.md",
                        rawArchivePath = dllPath,
                        displayName = "MOVEMENT_INDEX.md",
                        parentPath = "Unity Scripts",
                        kind = NodeKind.UNITY_META,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.DOTNET,
                        sizeBytes = 0L,
                        confidence = 0.95f,
                        isFrameworkGenerated = false,
                        summary = "VR/XR & WASD movement, locomotion, player rig & physics index"
                    )
                )
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = "Unity Scripts/NETWORK_P2P_INDEX.md",
                        rawArchivePath = dllPath,
                        displayName = "NETWORK_P2P_INDEX.md",
                        parentPath = "Unity Scripts",
                        kind = NodeKind.UNITY_META,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.DOTNET,
                        sizeBytes = 0L,
                        confidence = 0.95f,
                        isFrameworkGenerated = false,
                        summary = "Peer-to-Peer (P2P), WebRTC, UDP/NAT, LAN & multiplayer UI index"
                    )
                )
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = "Unity Scripts/UI_INDEX.md",
                        rawArchivePath = dllPath,
                        displayName = "UI_INDEX.md",
                        parentPath = "Unity Scripts",
                        kind = NodeKind.UNITY_META,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.DOTNET,
                        sizeBytes = 0L,
                        confidence = 0.95f,
                        isFrameworkGenerated = false,
                        summary = "uGUI, UI Toolkit, IMGUI, XR world-space & multiplayer UI index"
                    )
                )
            }
        }

        // 2b-unity. Organized Unity IL2CPP C# scripts + indexes + prioritized dump.cs
        if (unityIl2CppInput != null && unityIl2CppInput.report.ok) {
            val report = unityIl2CppInput.report
            val metaPath = unityIl2CppInput.metadataArchivePath
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "Unity Scripts/MOVEMENT_INDEX.md",
                    rawArchivePath = metaPath,
                    displayName = "MOVEMENT_INDEX.md",
                    parentPath = "Unity Scripts",
                    kind = NodeKind.UNITY_META,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.UNITY,
                    sizeBytes = 0L,
                    confidence = 0.95f,
                    isFrameworkGenerated = false,
                    summary = "VR/XR & WASD movement, locomotion, player rig & physics index"
                )
            )
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "Unity Scripts/NETWORK_P2P_INDEX.md",
                    rawArchivePath = metaPath,
                    displayName = "NETWORK_P2P_INDEX.md",
                    parentPath = "Unity Scripts",
                    kind = NodeKind.UNITY_META,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.UNITY,
                    sizeBytes = 0L,
                    confidence = 0.95f,
                    isFrameworkGenerated = false,
                    summary = "Peer-to-Peer (P2P), WebRTC, UDP/NAT, LAN & multiplayer UI index"
                )
            )
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "Unity Scripts/UI_INDEX.md",
                    rawArchivePath = metaPath,
                    displayName = "UI_INDEX.md",
                    parentPath = "Unity Scripts",
                    kind = NodeKind.UNITY_META,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.UNITY,
                    sizeBytes = 0L,
                    confidence = 0.95f,
                    isFrameworkGenerated = false,
                    summary = "uGUI, UI Toolkit, IMGUI, XR world-space & multiplayer UI index"
                )
            )
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "Unity Scripts/dump.cs",
                    rawArchivePath = metaPath,
                    displayName = "dump.cs",
                    parentPath = "Unity Scripts",
                    kind = NodeKind.UNITY_META,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.UNITY,
                    sizeBytes = unityIl2CppInput.metadataSizeBytes,
                    confidence = 0.92f,
                    isFrameworkGenerated = false,
                    summary = "Full IL2CPP v${report.version} dump • ${report.typeCount} types • ${report.methodCount} methods"
                )
            )
            val classifiedTypes = report.restoredTypes.map { t ->
                t to UnityScriptOrganizer.classifyWithDetails(
                    t.namespace, t.name, t.assemblyName,
                    t.methods.map { it.name }, t.fields.map { it.name }
                )
            }.sortedBy { it.second.category.priority }

            var gameScriptCount = 0
            var engineScriptCount = 0
            for ((t, clsRes) in classifiedTypes) {
                val cat = clsRes.category
                val isEngine = cat == UnityScriptOrganizer.ScriptCategory.ENGINE_THIRD_PARTY
                if (isEngine) {
                    if (engineScriptCount >= MAX_UNITY_ENGINE_TYPES) continue
                    engineScriptCount++
                } else {
                    if (gameScriptCount >= MAX_UNITY_GAME_TYPES) continue
                    gameScriptCount++
                }
                val safeName = UnityScriptOrganizer.safeFileName(t.name)
                val nsSub = UnityScriptOrganizer.safeNamespacePath(t.namespace)
                val baseFolder = "Unity Scripts/${cat.folderName}"
                val candidatePath = if (nsSub.isNotEmpty()) "$baseFolder/$nsSub/$safeName.cs" else "$baseFolder/$safeName.cs"
                val finalPath = if (nodes.containsKey(candidatePath)) {
                    candidatePath.removeSuffix(".cs") + "_${t.typeIndex}.cs"
                } else candidatePath
                val tagSuffix = clsRes.subTags.takeIf { it.isNotEmpty() }
                    ?.joinToString(" ") { "[$it]" }
                    ?.let { " • $it" } ?: ""
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = finalPath,
                        rawArchivePath = metaPath,
                        displayName = finalPath.substringAfterLast('/'),
                        parentPath = finalPath.substringBeforeLast('/'),
                        kind = NodeKind.UNITY_META,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.UNITY,
                        sizeBytes = (t.methods.size * 120L + t.fields.size * 48L).coerceAtLeast(160L),
                        confidence = clsRes.confidence,
                        isFrameworkGenerated = isEngine,
                        summary = "${if (t.assemblyName.isNotBlank()) "${t.assemblyName} • " else ""}${t.methods.size}m ${t.fields.size}f • TypeDef#${t.typeIndex}$tagSuffix"
                    )
                )
            }
        }

        // 2b-native. Unmanaged Windows PE (C/C++, Go, Rust) reconstructed source & headers
        for (peIn in nativePeInputs) {
            val binName = peIn.archivePath.substringAfterLast('/')
            val hasSymbols = peIn.pdbInfo != null || peIn.goAnalysis.functions.isNotEmpty()
            val prov = if (hasSymbols) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.GENERATED_APPROXIMATION

            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = peIn.archivePath,
                    rawArchivePath = peIn.archivePath,
                    displayName = binName,
                    parentPath = peIn.archivePath.substringBeforeLast('/', ""),
                    kind = NodeKind.PE_NATIVE,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.RAW_INFO,
                    sizeBytes = peIn.fileSizeBytes,
                    confidence = 0.95f,
                    isFrameworkGenerated = false,
                    summary = "Windows PE Native Binary (${peIn.peInfo.machineLabel})"
                )
            )

            when {
                peIn.goAnalysis.isGoBinary -> {
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "${binName}.go",
                            rawArchivePath = peIn.archivePath,
                            displayName = "${binName}.go",
                            parentPath = "",
                            kind = NodeKind.GO_PACKAGE,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = BackendType.GO_BINARY,
                            sizeBytes = peIn.fileSizeBytes,
                            confidence = 0.86f,
                            isFrameworkGenerated = false,
                            summary = "Go ${peIn.goAnalysis.goVersion ?: "PE"} • ${peIn.goAnalysis.functions.size} pclntab functions"
                        )
                    )
                    peIn.goAnalysis.functions
                        .map { it.packageName }
                        .distinct()
                        .take(80)
                        .forEach { pkg ->
                            val cleanPkg = pkg.replace(SAFE_PATH_SEGMENT_REGEX, "_")
                            val vPath = "Go Packages/$cleanPkg/package.go"
                            addFile(
                                ReconstructedNode(
                                    projectId = projectId,
                                    virtualPath = vPath,
                                    rawArchivePath = peIn.archivePath,
                                    displayName = "package.go",
                                    parentPath = "Go Packages/$cleanPkg",
                                    kind = NodeKind.GO_PACKAGE,
                                    provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                                    recommendedBackend = BackendType.GO_BINARY,
                                    sizeBytes = 512L,
                                    confidence = 0.84f,
                                    isFrameworkGenerated = pkg.startsWith("runtime") || pkg.startsWith("internal/") || pkg.startsWith("sync"),
                                    summary = "Go package $pkg"
                                )
                            )
                        }
                }
                peIn.rustAnalysis.isRustBinary -> {
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "${binName}.rs",
                            rawArchivePath = peIn.archivePath,
                            displayName = "${binName}.rs",
                            parentPath = "",
                            kind = NodeKind.RUST_CRATE,
                            provenance = prov,
                            recommendedBackend = BackendType.RUST_BINARY,
                            sizeBytes = peIn.fileSizeBytes,
                            confidence = if (hasSymbols) 0.84f else 0.74f,
                            isFrameworkGenerated = false,
                            summary = "Rust PE • ${peIn.rustAnalysis.crates.size} crates • ${peIn.discoveredFunctionCount} functions"
                        )
                    )
                    peIn.rustAnalysis.crates.take(80).forEach { crateName ->
                        val safe = crateName.replace(SAFE_DOT_IDENT_REGEX, "_")
                        val vPath = "Rust Crates/$safe/lib.rs"
                        addFile(
                            ReconstructedNode(
                                projectId = projectId,
                                virtualPath = vPath,
                                rawArchivePath = peIn.archivePath,
                                displayName = "lib.rs",
                                parentPath = "Rust Crates/$safe",
                                kind = NodeKind.RUST_CRATE,
                                provenance = prov,
                                recommendedBackend = BackendType.RUST_BINARY,
                                sizeBytes = 512L,
                                confidence = 0.76f,
                                isFrameworkGenerated = crateName in listOf("core", "alloc", "std", "compiler_builtins"),
                                summary = "Recovered Rust crate ($crateName)"
                            )
                        )
                    }
                }
                else -> {
                    val base = binName.substringBeforeLast('.')
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "${binName}.cpp",
                            rawArchivePath = peIn.archivePath,
                            displayName = "${binName}.cpp",
                            parentPath = "",
                            kind = NodeKind.CPP_UNIT,
                            provenance = prov,
                            recommendedBackend = BackendType.CPP_DECOMPILER,
                            sizeBytes = peIn.fileSizeBytes,
                            confidence = if (peIn.pdbInfo != null) 0.86f else 0.62f,
                            isFrameworkGenerated = false,
                            summary = "Native ${peIn.peInfo.machineLabel} PE • ${peIn.discoveredFunctionCount} functions • ${peIn.rttiClasses.size} RTTI classes"
                        )
                    )
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "C_C++ Recovered/${base}.hpp",
                            rawArchivePath = peIn.archivePath,
                            displayName = "${base}.hpp",
                            parentPath = "C_C++ Recovered",
                            kind = NodeKind.CPP_HEADER,
                            provenance = if (peIn.pdbInfo != null) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = BackendType.CPP_DECOMPILER,
                            sizeBytes = 512L,
                            confidence = if (peIn.pdbInfo != null) 0.88f else 0.72f,
                            isFrameworkGenerated = false,
                            summary = "Recovered C/C++ types & function prototypes"
                        )
                    )
                    peIn.rttiClasses.take(60).forEach { rtti ->
                        val safe = rtti.className.replace("::", "/").replace(SAFE_PATH_SEGMENT_REGEX, "_")
                        val vPath = "C_C++ Recovered/Classes/$safe.hpp"
                        addFile(
                            ReconstructedNode(
                                projectId = projectId,
                                virtualPath = vPath,
                                rawArchivePath = peIn.archivePath,
                                displayName = "${safe.substringAfterLast('/')}.hpp",
                                parentPath = vPath.substringBeforeLast('/'),
                                kind = NodeKind.CPP_HEADER,
                                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                                recommendedBackend = BackendType.CPP_DECOMPILER,
                                sizeBytes = 256L,
                                confidence = 0.78f,
                                isFrameworkGenerated = false,
                                summary = "${rtti.rttiScheme} class (${rtti.className})"
                            )
                        )
                    }
                }
            }
        }

        // 2b-swf. Adobe Flash `.swf` ActionScript scripts & embedded assets
        for (swf in swfInputs) {
            val res = swf.parseResult
            val isZipNested = entries.size > 1
            val prefix = if (isZipNested) "${swf.archivePath}::" else ""
            val swfName = swf.archivePath.substringAfterLast('/')
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "Flash (SWF)/$swfName",
                    rawArchivePath = swf.archivePath,
                    displayName = swfName,
                    parentPath = "Flash (SWF)",
                    kind = NodeKind.FLASH_SWF,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.FLASH,
                    sizeBytes = res.uncompressedLength.toLong().coerceAtLeast(128L),
                    confidence = 0.92f,
                    isFrameworkGenerated = false,
                    summary = "SWF v${res.version} • ${res.abcScripts.size} AS3 / ${res.as12Scripts.size} AS1-2 • ${res.embeddedAssets.size} assets"
                )
            )
            res.abcScripts.forEach { abc ->
                val fq = if (abc.packageName.isBlank()) abc.className else "${abc.packageName}.${abc.className}"
                val safePkg = abc.packageName.replace('.', '/').ifBlank { "default" }
                val safeCls = abc.className.replace(SAFE_SYMBOL_CHARS_REGEX, "_")
                val vPath = "Flash (SWF)/Scripts/$safePkg/$safeCls.as"
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = "${prefix}swf_script:$fq",
                        displayName = "$safeCls.as",
                        parentPath = "Flash (SWF)/Scripts/$safePkg",
                        kind = NodeKind.ACTIONSCRIPT,
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        recommendedBackend = BackendType.FLASH,
                        sizeBytes = abc.sourceCode.length.toLong().coerceAtLeast(64L),
                        confidence = 0.88f,
                        isFrameworkGenerated = false,
                        summary = "AS3 ABC Class (${abc.methods.size} methods)"
                    )
                )
            }
            res.as12Scripts.forEach { (name, code) ->
                val safeName = name.replace(SAFE_DOT_IDENT_REGEX, "_")
                val vPath = "Flash (SWF)/Scripts/$safeName.as"
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = "${prefix}swf_script:$name",
                        displayName = "$safeName.as",
                        parentPath = "Flash (SWF)/Scripts",
                        kind = NodeKind.ACTIONSCRIPT,
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        recommendedBackend = BackendType.FLASH,
                        sizeBytes = code.length.toLong().coerceAtLeast(64L),
                        confidence = 0.84f,
                        isFrameworkGenerated = false,
                        summary = "ActionScript 1/2 DoAction script"
                    )
                )
            }
            res.embeddedAssets.forEach { asset ->
                val vPath = "Flash (SWF)/Assets/${asset.fileName}"
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = "${prefix}swf_asset:${asset.fileName}",
                        displayName = asset.fileName,
                        parentPath = "Flash (SWF)/Assets",
                        kind = NodeKind.ASSET,
                        provenance = SourceProvenance.ORIGINAL_SOURCE,
                        recommendedBackend = BackendType.FLASH,
                        sizeBytes = asset.data.size.toLong().coerceAtLeast(1L),
                        confidence = 0.95f,
                        isFrameworkGenerated = false,
                        summary = "${asset.tagName} (#${asset.characterId})"
                    )
                )
            }
        }

        // 2b-asar. Electron `.asar` virtual directory tree
        asarInput?.parseResult?.entries?.forEach { entry ->
            val cleanRel = entry.path.trimStart('/')
            val vPath = "Electron App/$cleanRel"
            val isTextLike = SourceMetadataAnalyzer.isLikelyOriginalSource(cleanRel) ||
                cleanRel.endsWith(".min.js", ignoreCase = true) ||
                cleanRel.endsWith(".cjs", ignoreCase = true) ||
                cleanRel.endsWith(".mjs", ignoreCase = true)
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = vPath,
                    rawArchivePath = entry.path,
                    displayName = cleanRel.substringAfterLast('/'),
                    parentPath = vPath.substringBeforeLast('/'),
                    kind = NodeKind.ELECTRON_FILE,
                    provenance = if (isTextLike) SourceProvenance.ORIGINAL_SOURCE else SourceProvenance.GENERATED_APPROXIMATION,
                    recommendedBackend = BackendType.ELECTRON,
                    sizeBytes = entry.size.coerceAtLeast(0L),
                    confidence = if (isTextLike) 0.99f else 0.72f,
                    isFrameworkGenerated = cleanRel.startsWith("node_modules/"),
                    summary = if (entry.unpacked) "Electron unpacked resource" else "Electron ASAR entry"
                )
            )
        }

        // 2b-tauri. Tauri v1/v2 architecture report, config, frontend assets, capabilities & native binary triage
        tauriInput?.parseResult?.takeIf { it.isTauriApp }?.let { tauri ->
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = "Tauri App/TAURI_ARCHITECTURE.md",
                    rawArchivePath = "TAURI_ARCHITECTURE.md",
                    displayName = "TAURI_ARCHITECTURE.md",
                    parentPath = "Tauri App",
                    kind = NodeKind.TAURI_CONFIG,
                    provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                    recommendedBackend = BackendType.TAURI,
                    sizeBytes = 2048L,
                    confidence = tauri.confidence,
                    isFrameworkGenerated = false,
                    summary = "${tauri.tauriVersionLabel} • ${tauri.detectedPlugins.size} plugins • ${tauri.detectedCrates.size} crates"
                )
            )
            if (tauri.hasEmbeddedConfigFragment && tauri.config?.configPath != null) {
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = "Tauri App/embedded_tauri.conf.json",
                        rawArchivePath = tauri.rustBinaryPath,
                        displayName = "embedded_tauri.conf.json",
                        parentPath = "Tauri App",
                        kind = NodeKind.TAURI_CONFIG,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.TAURI,
                        sizeBytes = (tauri.config.rawConfigJson?.length ?: 0).toLong().coerceAtLeast(64L),
                        confidence = 0.85f,
                        isFrameworkGenerated = false,
                        summary = "Embedded Tauri JSON config fragment"
                    )
                )
            }
            tauri.entries.forEach { entry ->
                val cleanRel = entry.relativePath.trimStart('/')
                val folderPrefix = when {
                    entry.isConfig -> "Tauri App/Config"
                    entry.isFrontendAsset -> "Tauri App/Frontend"
                    entry.isRustBinary -> "Tauri App/Native"
                    entry.isWebViewRuntime -> "Tauri App/Runtime"
                    else -> "Tauri App/Assets"
                }
                val vPath = "$folderPrefix/$cleanRel"
                val kind = if (entry.isConfig) NodeKind.TAURI_CONFIG else NodeKind.TAURI_FILE
                val provenance = when {
                    entry.isFrontendAsset || entry.isConfig -> SourceProvenance.ORIGINAL_SOURCE
                    entry.isRustBinary || entry.isWebViewRuntime -> SourceProvenance.GENERATED_APPROXIMATION
                    else -> SourceProvenance.RECONSTRUCTED_METADATA
                }
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = entry.archivePath,
                        displayName = cleanRel.substringAfterLast('/'),
                        parentPath = vPath.substringBeforeLast('/'),
                        kind = kind,
                        provenance = provenance,
                        recommendedBackend = if (entry.isRustBinary) BackendType.RUST_BINARY else BackendType.TAURI,
                        sizeBytes = entry.sizeBytes.coerceAtLeast(0L),
                        confidence = if (entry.isFrontendAsset || entry.isConfig) 0.96f else 0.72f,
                        isFrameworkGenerated = entry.isWebViewRuntime,
                        summary = when {
                            entry.isConfig -> "Tauri configuration / capabilities"
                            entry.isFrontendAsset -> "Tauri frontend asset (original text)"
                            entry.isRustBinary -> "Compiled Rust binary (no auto .rs recovery)"
                            entry.isWebViewRuntime -> "WebView2 runtime library"
                            else -> "Tauri bundle entry"
                        }
                    )
                )
            }
        }

        // 2c. Reconstruct iOS Mach-O classes & Swift symbols into browsable stubs
        val machO = iosInput?.machO
        if (machO != null && machO.isValidMachO) {
            val binPath = iosInput.mainBinaryArchivePath ?: "MachOBinary"
            if (!nodes.containsKey(binPath.substringAfterLast('/'))) {
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = binPath.substringAfterLast('/'),
                        rawArchivePath = binPath,
                        displayName = binPath.substringAfterLast('/'),
                        parentPath = "",
                        kind = NodeKind.IOS_BINARY,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                        recommendedBackend = BackendType.IOS_MACH_O,
                        sizeBytes = iosInput.mainBinarySize,
                        confidence = 0.86f,
                        isFrameworkGenerated = false,
                        summary = "${machO.activeArchitecture} • ${machO.objcClasses.size} ObjC / ${machO.swiftSymbols.size} Swift"
                    )
                )
            }
            for (objcCls in machO.objcClasses.take(250)) {
                val safeName = objcCls.replace(IOS_SAFE_CHARS_REGEX, "_")
                val vPath = "iOS Classes (ObjC)/$safeName.h"
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = binPath,
                        displayName = "$safeName.h",
                        parentPath = "iOS Classes (ObjC)",
                        kind = NodeKind.IOS_SYMBOL,
                        provenance = SourceProvenance.GENERATED_APPROXIMATION,
                        recommendedBackend = BackendType.IOS_MACH_O,
                        sizeBytes = 256L,
                        confidence = 0.72f,
                        isFrameworkGenerated = false,
                        summary = "Objective-C class symbol ($objcCls)"
                    )
                )
            }
            val swiftTypeNames = machO.swiftSymbols
                .mapNotNull { sym -> sym.substringBefore("  [").split('.').firstOrNull()?.takeIf { it.isNotBlank() } }
                .distinct()
                .take(200)
            for (swiftCls in swiftTypeNames) {
                val safeName = swiftCls.replace(IOS_SAFE_CHARS_REGEX, "_")
                val vPath = "iOS Modules (Swift)/$safeName.swift"
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = binPath,
                        displayName = "$safeName.swift",
                        parentPath = "iOS Modules (Swift)",
                        kind = NodeKind.IOS_SYMBOL,
                        provenance = SourceProvenance.GENERATED_APPROXIMATION,
                        recommendedBackend = BackendType.IOS_MACH_O,
                        sizeBytes = 256L,
                        confidence = 0.74f,
                        isFrameworkGenerated = false,
                        summary = "Swift module / type symbol ($swiftCls)"
                    )
                )
            }
        }

        // 3. Reconstruct DEX class tree with compacted single-child package chains
        // Prioritize named packages ahead of R8-flattened short packages (e.g., ax.*, a.*, b0.*)
        // so large obfuscated APKs never evict the app's own Activities/Services from the tree cap.
        val appClasses = dexClasses
            .filter { !it.isFrameworkCode }
            .sortedWith(
                compareBy<DexClassSummary> { looksObfuscatedPackage(it.packageName) }
                    .thenBy { it.packageName }
                    .thenBy { it.simpleName }
            )
        val fwClasses = dexClasses.filter { it.isFrameworkCode }.take(240)
        val classesToExpose = (appClasses + fwClasses).take(MAX_TREE_CLASSES)

        val triesByRoot = LinkedHashMap<String, PackageTrieNode>()
        for (cls in classesToExpose) {
            val rootDir = corpusManager.suggestSourceRoot(
                framework = framework.primaryFramework,
                isKotlin = cls.hasKotlinMetadata,
                isFrameworkCode = cls.isFrameworkCode
            )
            val rootTrie = triesByRoot.getOrPut(rootDir) { PackageTrieNode(rootDir) }
            val segments = if (cls.packageName == "(default)" || cls.packageName.isBlank()) {
                listOf("default_package")
            } else {
                cls.packageName.split('.').filter { it.isNotEmpty() }
            }
            var cur = rootTrie
            for (seg in segments) {
                cur = cur.children.getOrPut(seg) { PackageTrieNode(seg) }
            }
            cur.classes.add(cls)
        }

        fun emitCompactedTrie(node: PackageTrieNode, currentFolderPath: String, isRoot: Boolean) {
            if (!isRoot) {
                // Add all classes belonging directly to this compacted package node
                for (cls in node.classes) {
                    val ext = if (cls.hasKotlinMetadata) "kt.meta" else "java"
                    val vPath = "$currentFolderPath/${cls.simpleName}.$ext"
                    val backend = if (cls.hasKotlinMetadata) BackendType.KOTLIN else BackendType.JAVA
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = cls.dexEntryName,
                            displayName = "${cls.simpleName}.$ext",
                            parentPath = currentFolderPath,
                            kind = NodeKind.DEX_CLASS,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = backend,
                            sizeBytes = (cls.methodCount * 64L + cls.fieldCount * 24L).coerceAtLeast(64L),
                            confidence = when {
                                cls.isComposeGenerated -> 0.84f
                                cls.hasKotlinMetadata -> 0.86f
                                else -> 0.82f
                            },
                            isFrameworkGenerated = cls.isFrameworkCode,
                            summary = buildString {
                                append(cls.dexEntryName)
                                append(" • ${cls.methodCount}m ${cls.fieldCount}f")
                                if (cls.hasKotlinMetadata) append(" • Kotlin")
                                if (cls.isComposeGenerated) append(" • Compose")
                            }
                        )
                    )
                }
            } else if (node.classes.isNotEmpty()) {
                for (cls in node.classes) {
                    val ext = if (cls.hasKotlinMetadata) "kt.meta" else "java"
                    val vPath = "$currentFolderPath/${cls.simpleName}.$ext"
                    val backend = if (cls.hasKotlinMetadata) BackendType.KOTLIN else BackendType.JAVA
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = cls.dexEntryName,
                            displayName = "${cls.simpleName}.$ext",
                            parentPath = currentFolderPath,
                            kind = NodeKind.DEX_CLASS,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = backend,
                            sizeBytes = (cls.methodCount * 64L + cls.fieldCount * 24L).coerceAtLeast(64L),
                            confidence = 0.82f,
                            isFrameworkGenerated = cls.isFrameworkCode,
                            summary = "${cls.dexEntryName} • ${cls.methodCount}m ${cls.fieldCount}f"
                        )
                    )
                }
            }

            for (child in node.children.values) {
                var target = child
                val compacted = StringBuilder(child.segment)
                // Collapse empty single-child package chains (e.g., com -> spotify -> music -> com.spotify.music)
                while (target.classes.isEmpty() && target.children.size == 1) {
                    val onlyChild = target.children.values.first()
                    compacted.append('.').append(onlyChild.segment)
                    target = onlyChild
                }
                emitCompactedTrie(target, "$currentFolderPath/$compacted", isRoot = false)
            }
        }

        for ((rootDir, trie) in triesByRoot) {
            emitCompactedTrie(trie, rootDir, isRoot = true)
        }

        // 4. Populate helpful direct child counts on every FOLDER node
        val folderCounts = HashMap<String, IntArray>() // [0] = subfolders, [1] = files
        for (node in nodes.values) {
            if (node.parentPath.isNotEmpty() || node.kind != NodeKind.FOLDER) {
                val counts = folderCounts.getOrPut(node.parentPath) { IntArray(2) }
                if (node.kind == NodeKind.FOLDER) counts[0]++ else counts[1]++
            }
        }

        return nodes.values.map { node ->
            if (node.kind != NodeKind.FOLDER) {
                node
            } else {
                val counts = folderCounts[node.virtualPath]
                val subFolders = counts?.get(0) ?: 0
                val files = counts?.get(1) ?: 0
                val summaryText = buildString {
                    if (subFolders > 0) append("$subFolders folder").append(if (subFolders == 1) "" else "s")
                    if (subFolders > 0 && files > 0) append(" • ")
                    if (files > 0) append("$files file").append(if (files == 1) "" else "s")
                    if (subFolders == 0 && files == 0) append("Empty folder")
                }
                node.copy(summary = summaryText)
            }
        }
    }

    companion object {
        private const val MAX_TREE_CLASSES = 6_000
        private const val MAX_DOTNET_TYPES = 2_500
        private const val MAX_UNITY_GAME_TYPES = 3_500
        private const val MAX_UNITY_ENGINE_TYPES = 600

        private val DOTNET_BAD_CHARS_REGEX = Regex("""[<>`:/*?\\]""")
        private val SAFE_PATH_SEGMENT_REGEX = Regex("""[^A-Za-z0-9_./-]""")
        private val SAFE_DOT_IDENT_REGEX = Regex("""[^A-Za-z0-9_.-]""")
        private val SAFE_SYMBOL_CHARS_REGEX = Regex("""[^A-Za-z0-9_$-]""")
        private val IOS_SAFE_CHARS_REGEX = Regex("""[^A-Za-z0-9_.$]""")

        /**
         * Returns true when every package segment is 1-2 characters (e.g., `a`, `ax.bd`, `k9`),
         * which strongly indicates R8/ProGuard repackaging or flattening.
         */
        internal fun looksObfuscatedPackage(pkg: String): Boolean {
            if (pkg.isBlank() || pkg == "(default)") return true
            val segments = pkg.split('.').filter { it.isNotEmpty() }
            return segments.isEmpty() || segments.all { it.length <= 2 }
        }
    }
}
