package com.example.core.engine

/**
 * Transforms raw APK/archive entries and indexed DEX class definitions into a
 * developer-oriented project directory hierarchy using deterministic corpus rules.
 * Clearly separates app code from framework code and preserves provenance labels.
 */
class ProjectStructureReconstructor(
    private val corpusManager: ReferenceCorpusManager
) {
    fun reconstruct(
        projectId: String,
        entries: List<ArchiveEntryMeta>,
        dexClasses: List<DexClassSummary>,
        signals: SourceMetadataAnalyzer.ArchiveSignals,
        framework: FrameworkDetectionResult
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
                        confidence = 0.85f,
                        isFrameworkGenerated = current.contains("framework"),
                        summary = "Reconstructed directory"
                    )
                }
            }
        }

        fun addFile(node: ReconstructedNode) {
            ensureFolders(node.virtualPath)
            nodes[node.virtualPath] = node
        }

        // 1. Reconstructed project metadata root descriptor
        val metaPath = "app/BYTELAB_PROJECT_META.json"
        addFile(
            ReconstructedNode(
                projectId = projectId,
                virtualPath = metaPath,
                rawArchivePath = null,
                displayName = "BYTELAB_PROJECT_META.json",
                parentPath = "app",
                kind = NodeKind.GRADLE_META,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                recommendedBackend = BackendType.RAW_INFO,
                sizeBytes = 0L,
                confidence = 0.90f,
                isFrameworkGenerated = false,
                summary = "Detected ${framework.primaryFramework} • ${dexClasses.size} indexed classes"
            )
        )

        // 2. AndroidManifest.xml & resources
        for (entry in entries) {
            if (entry.isDirectory) continue
            when {
                entry.path == "AndroidManifest.xml" -> {
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = "app/src/main/AndroidManifest.xml",
                            rawArchivePath = entry.path,
                            displayName = "AndroidManifest.xml",
                            parentPath = "app/src/main",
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
                            virtualPath = "app/src/main/resources.arsc",
                            rawArchivePath = entry.path,
                            displayName = "resources.arsc",
                            parentPath = "app/src/main",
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

                entry.path.startsWith("res/") && entry.path.endsWith(".xml") -> {
                    val vPath = "app/src/main/${entry.path}"
                    val parent = vPath.substringBeforeLast('/')
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = parent,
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
                    val vPath = "app/src/main/jniLibs/${entry.path.removePrefix("lib/")}"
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

                entry.path.endsWith(".bundle") || entry.path.endsWith("index.android.bundle") -> {
                    val vPath = "app/src/main/${entry.path}"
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
                    val vPath = "godot_project/${entry.path.substringAfterLast('/')}"
                    val isPlain = entry.path.endsWith("project.godot")
                    addFile(
                        ReconstructedNode(
                            projectId = projectId,
                            virtualPath = vPath,
                            rawArchivePath = entry.path,
                            displayName = entry.path.substringAfterLast('/'),
                            parentPath = "godot_project",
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
                    val vPath = "Assets_reconstructed/UnityMeta/${entry.path.substringAfterLast('/')}"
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
                            confidence = 0.80f,
                            isFrameworkGenerated = false,
                            summary = "Unity assembly / metadata artifact"
                        )
                    )
                }

                SourceMetadataAnalyzer.isLikelyOriginalSource(entry.path) -> {
                    val vPath = "embedded_source/${entry.path}"
                    val backend = when {
                        entry.path.endsWith(".kt") -> BackendType.KOTLIN
                        entry.path.endsWith(".java") -> BackendType.JAVA
                        entry.path.endsWith(".gd") -> BackendType.GODOT
                        entry.path.endsWith(".js") || entry.path.endsWith(".ts") || entry.path.endsWith(".tsx") -> BackendType.REACT_NATIVE
                        entry.path.endsWith(".cs") -> BackendType.UNITY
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

                entry.path.startsWith("assets/") -> {
                    val isFlutterAsset = entry.path.contains("flutter_assets/")
                    val vPath = if (isFlutterAsset) {
                        "flutter_reconstructed/${entry.path.removePrefix("assets/")}"
                    } else {
                        "app/src/main/${entry.path}"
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

        // 3. Reconstruct DEX class tree (prioritizing app code over framework code to keep tree lean)
        val appClasses = dexClasses.filter { !it.isFrameworkCode }
        val fwClasses = dexClasses.filter { it.isFrameworkCode }.take(180)
        val classesToExpose = (appClasses + fwClasses).take(MAX_TREE_CLASSES)

        for (cls in classesToExpose) {
            val rootDir = corpusManager.suggestSourceRoot(
                framework = framework.primaryFramework,
                isKotlin = cls.hasKotlinMetadata,
                isFrameworkCode = cls.isFrameworkCode
            )
            val pkgPath = cls.packageName.replace('.', '/')
            val ext = if (cls.hasKotlinMetadata) "kt.meta" else "java"
            val vPath = "$rootDir/$pkgPath/${cls.simpleName}.$ext"
            val backend = if (cls.hasKotlinMetadata) BackendType.KOTLIN else BackendType.JAVA

            addFile(
                ReconstructedNode(
                    projectId = projectId,
                    virtualPath = vPath,
                    rawArchivePath = cls.dexEntryName,
                    displayName = "${cls.simpleName}.$ext",
                    parentPath = "$rootDir/$pkgPath",
                    kind = NodeKind.DEX_CLASS,
                    provenance = if (cls.hasKotlinMetadata) {
                        SourceProvenance.RECONSTRUCTED_METADATA
                    } else {
                        SourceProvenance.DECOMPILED_REPRESENTATION
                    },
                    recommendedBackend = backend,
                    sizeBytes = (cls.methodCount * 64L + cls.fieldCount * 24L).coerceAtLeast(64L),
                    confidence = when {
                        cls.isComposeGenerated -> 0.80f
                        cls.hasKotlinMetadata -> 0.84f
                        else -> 0.78f
                    },
                    isFrameworkGenerated = cls.isFrameworkCode,
                    summary = buildString {
                        append(cls.dexEntryName)
                        append(" • ${cls.methodCount}m ${cls.fieldCount}f")
                        if (cls.hasKotlinMetadata) append(" • @Metadata")
                        if (cls.isComposeGenerated) append(" • Compose")
                    }
                )
            )
        }

        return nodes.values.toList()
    }

    companion object {
        private const val MAX_TREE_CLASSES = 1200
    }
}
