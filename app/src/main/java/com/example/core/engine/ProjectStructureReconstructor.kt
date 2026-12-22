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

    fun reconstruct(
        projectId: String,
        entries: List<ArchiveEntryMeta>,
        dexClasses: List<DexClassSummary>,
        signals: SourceMetadataAnalyzer.ArchiveSignals,
        framework: FrameworkDetectionResult,
        dotNetAssemblies: List<DotNetAssemblyTreeInput> = emptyList(),
        iosInput: IosInspectionTreeInput? = null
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
        val totalDotNetTypes = dotNetAssemblies.sumOf { it.inspection.types.size }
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
                    if (totalDotNetTypes > 0) append(" • $totalDotNetTypes C# types")
                    iosInput?.machO?.let { append(" • ${it.objcClasses.size + it.swiftSymbols.size} iOS symbols") }
                }
            )
        )

        // 2. Archive entries (APK, AAB, IPA, ZIP, or standalone binary)
        val appPrefix = signals.ipaAppDir
        for (entry in entries) {
            if (entry.isDirectory) continue
            when {
                entry.path == "AndroidManifest.xml" -> {
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "AndroidManifest.xml",
                            rawArchivePath = entry.path,
                            displayName = "AndroidManifest.xml",
                            parentPath = "",
                            kind = NodeKind.MANIFEST,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            recommendedBackend = BackendType.RAW_INFO,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.94f,
                            isFrameworkGenerated = false,
                            summary = "Decoded from binary AXML"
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

                entry.path.startsWith("res/") && entry.path.endsWith(".xml") -> {
                    val rel = entry.path.removePrefix("res/")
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

                entry.path.endsWith(".so") -> {
                    val rel = entry.path.removePrefix("lib/")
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

                entry.path.endsWith(".bundle") || entry.path.endsWith("index.android.bundle") || entry.path.endsWith("main.jsbundle") -> {
                    val rel = entry.path.removePrefix("assets/").let { if (appPrefix != null) it.removePrefix(appPrefix) else it }
                    val vPath = "Assets/$rel"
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
                            confidence = 0.74f,
                            isFrameworkGenerated = false,
                            summary = "React Native JS / Hermes bundle"
                        )
                    )
                }

                entry.path.endsWith(".pck") || entry.path.contains("project.godot") -> {
                    val vPath = "Godot Project/${entry.path.substringAfterLast('/')}"
                    val isPlain = entry.path.endsWith("project.godot")
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = "Godot Project",
                            kind = if (isPlain) NodeKind.SCRIPT_SOURCE else NodeKind.GODOT_PCK,
                            provenance = if (isPlain) SourceProvenance.ORIGINAL_SOURCE else SourceProvenance.GENERATED_APPROXIMATION,
                            recommendedBackend = BackendType.GODOT,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = if (isPlain) 0.99f else 0.76f,
                            isFrameworkGenerated = false,
                            summary = if (isPlain) "Embedded Godot config" else "Godot PCK resource pack"
                        )
                    )
                }

                entry.path.contains("global-metadata.dat") || entry.path.contains("Data/Managed/") -> {
                    val vPath = "Unity Assets/${entry.path.substringAfterLast('/')}"
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = "Unity Assets",
                            kind = NodeKind.UNITY_META,
                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                            recommendedBackend = if (entry.path.endsWith(".dll", ignoreCase = true)) BackendType.DOTNET else BackendType.UNITY,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.84f,
                            isFrameworkGenerated = false,
                            summary = if (entry.path.endsWith(".dll", ignoreCase = true)) "Managed .NET Unity DLL" else "Unity metadata artifact"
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

                entry.path.startsWith("assets/") || (appPrefix != null && entry.path.startsWith(appPrefix)) -> {
                    val isFlutterAsset = entry.path.contains("flutter_assets/")
                    val rel = if (appPrefix != null) entry.path.removePrefix(appPrefix) else entry.path.removePrefix("assets/")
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

        // 2b. Reconstruct .NET / PE assemblies & individual C# classes
        for (asm in dotNetAssemblies) {
            val ins = asm.inspection
            val asmName = asm.archivePath.substringAfterLast('/')
            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = asmName,
                    rawArchivePath = asm.archivePath,
                    displayName = asmName,
                    parentPath = "",
                    kind = if (ins.isManagedDotNet) NodeKind.DOTNET_ASSEMBLY else NodeKind.PE_NATIVE,
                    provenance = if (ins.isManagedDotNet) SourceProvenance.RECONSTRUCTED_METADATA else SourceProvenance.GENERATED_APPROXIMATION,
                    recommendedBackend = BackendType.DOTNET,
                    sizeBytes = asm.fileSizeBytes,
                    confidence = if (ins.isManagedDotNet) 0.92f else 0.74f,
                    isFrameworkGenerated = false,
                    summary = if (ins.isManagedDotNet) {
                        "${ins.clrVersion} • ${ins.types.size} C# types"
                    } else {
                        "Native ${ins.machineLabel} PE (unmanaged C/C++ — symbols & imports only)"
                    }
                )
            )
            for (t in ins.types.take(MAX_DOTNET_TYPES)) {
                val nsPath = if (t.namespace.isBlank()) "Global" else t.namespace
                val safeSimple = t.name.replace(Regex("""[<>`:/*?\\]"""), "_")
                val vPath = "App Source (C#)/$nsPath/$safeSimple.cs"
                addFile(
                    ReconstructedNode(
                        projectId = projectId,
                        virtualPath = vPath,
                        rawArchivePath = asm.archivePath,
                        displayName = "$safeSimple.cs",
                        parentPath = "App Source (C#)/$nsPath",
                        kind = NodeKind.DOTNET_CLASS,
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        recommendedBackend = BackendType.DOTNET,
                        sizeBytes = (t.methods.size * 128L + t.fields.size * 32L).coerceAtLeast(128L),
                        confidence = 0.88f,
                        isFrameworkGenerated = false,
                        summary = "${t.fullName} • ${t.methods.size}m ${t.fields.size}f"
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
                val safeName = objcCls.replace(Regex("""[^A-Za-z0-9_.$]"""), "_")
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
                val safeName = swiftCls.replace(Regex("""[^A-Za-z0-9_.$]"""), "_")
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
        val appClasses = dexClasses.filter { !it.isFrameworkCode }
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
    }
}
