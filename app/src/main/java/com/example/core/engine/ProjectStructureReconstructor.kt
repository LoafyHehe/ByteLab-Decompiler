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
                summary = "Detected ${framework.primaryFramework} • ${dexClasses.size} indexed classes"
            )
        )

        // 2. AndroidManifest.xml, resources, native libs, and assets in clean top-level buckets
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

                entry.path.endsWith(".bundle") || entry.path.endsWith("index.android.bundle") -> {
                    val rel = entry.path.removePrefix("assets/")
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
                            recommendedBackend = BackendType.UNITY,
                            sizeBytes = entry.uncompressedSize.coerceAtLeast(0L),
                            confidence = 0.80f,
                            isFrameworkGenerated = false,
                            summary = "Unity assembly / metadata artifact"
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
                    val rel = entry.path.removePrefix("assets/")
                    val vPath = if (isFlutterAsset) "App Source (Flutter)/$rel" else "Assets/$rel"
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
    }
}
