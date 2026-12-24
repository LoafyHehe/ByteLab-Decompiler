package com.example.data

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.SourceProvenance
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.security.MalwareScanReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class ByteLabRepository(
    private val dao: ByteLabDao
) {
    private val scanJson = Json { ignoreUnknownKeys = true }
    val projects: Flow<List<ProjectEntity>> = dao.observeProjects()
    val malwareScans: Flow<List<MalwareScanReport>> = dao.observeMalwareScans().map { list ->
        list.mapNotNull { entity ->
            runCatching { scanJson.decodeFromString<MalwareScanReport>(entity.reportJson) }.getOrNull()
        }
    }

    suspend fun getProject(projectId: String): ProjectEntity? = withContext(Dispatchers.IO) {
        dao.getProject(projectId)
    }

    suspend fun persistAnalysis(
        bundle: SourceReconstructionEngine.AnalysisBundle,
        extraSymbols: List<SymbolEntity> = emptyList()
    ) = withContext(Dispatchers.IO) {
        val fileNodes = bundle.nodes.filter { it.kind != NodeKind.FOLDER }
        val origCount = fileNodes.count { it.provenance == SourceProvenance.ORIGINAL_SOURCE }
        val decompCount = fileNodes.count { it.provenance == SourceProvenance.DECOMPILED_REPRESENTATION }
        val metaCount = fileNodes.count { it.provenance == SourceProvenance.RECONSTRUCTED_METADATA }
        val genCount = fileNodes.count { it.provenance == SourceProvenance.GENERATED_APPROXIMATION }

        val project = ProjectEntity(
            projectId = bundle.projectId,
            displayName = bundle.displayName,
            packageName = bundle.packageName,
            versionName = bundle.versionName,
            workspacePath = bundle.workspacePath,
            sha256 = bundle.sha256,
            fileSizeBytes = bundle.fileSizeBytes,
            primaryLanguage = bundle.primaryLanguage,
            primaryFramework = bundle.primaryFramework,
            detectedFrameworksCsv = bundle.detectedFrameworks.joinToString(", "),
            dexCount = bundle.dexSummaries.size,
            classCount = bundle.dexSummaries.sumOf { it.classCount },
            kotlinClassCount = bundle.dexSummaries.sumOf { it.kotlinAnnotatedCount },
            composeClassCount = bundle.dexSummaries.sumOf { it.composeClassCount },
            entryCount = bundle.entryCount,
            assetCount = bundle.assetCount,
            nativeLibCount = bundle.nativeLibCount,
            originalCount = origCount,
            decompiledCount = decompCount,
            metadataCount = metaCount,
            generatedCount = genCount,
            overallConfidence = bundle.confidence.overallScore,
            metadataJson = bundle.metadataJson,
            analyzedAtMs = System.currentTimeMillis()
        )
        dao.upsertProject(project)

        // Chunk inserts to avoid large SQLite transaction memory spikes
        dao.deleteNodesForProject(bundle.projectId)
        bundle.nodes.chunked(250).forEach { chunk ->
            dao.insertNodes(chunk.map { it.toEntity() })
        }

        dao.deleteDexClassesForProject(bundle.projectId)
        bundle.dexClasses.chunked(250).forEach { chunk ->
            dao.insertDexClasses(chunk.map { it.toEntity(bundle.projectId) })
        }

        dao.deleteSymbolsForProject(bundle.projectId)
        val symbols = ArrayList<SymbolEntity>(minOf(bundle.dexClasses.size + fileNodes.size + extraSymbols.size, 8000))

        // Build O(1) lookup indexes to avoid O(N^2) scans on multi-DEX projects
        val nodesBySimple = HashMap<String, MutableList<ReconstructedNode>>(fileNodes.size)
        val folderPathByPackage = HashMap<String, String>()
        for (node in fileNodes) {
            if (node.kind == NodeKind.DEX_CLASS) {
                val simpleKey = node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
                nodesBySimple.getOrPut(simpleKey) { ArrayList(1) }.add(node)
            }
        }
        for (folder in bundle.nodes) {
            if (folder.kind == NodeKind.FOLDER) {
                // Support both compacted dotted segments (App Source/com.foo.bar) and slash segments (com/foo/bar)
                val seg = folder.displayName
                if (seg.contains('.')) {
                    folderPathByPackage[seg] = folder.virtualPath
                }
                val slashAsDot = folder.virtualPath
                    .removePrefix("App Source/")
                    .removePrefix("Libraries & Framework/")
                    .removePrefix("app/src/main/kotlin_reconstructed/")
                    .removePrefix("app/src/main/java_decompiled/")
                    .removePrefix("decompiled/framework/")
                    .replace('/', '.')
                folderPathByPackage.putIfAbsent(slashAsDot, folder.virtualPath)
            }
        }

        val pkgsAdded = HashSet<String>()
        for (cls in bundle.dexClasses) {
            val candidates = nodesBySimple[cls.simpleName]
            val pkgSlash = cls.packageName.replace('.', '/')
            val matchingNode = candidates?.firstOrNull { candidate ->
                candidate.parentPath.endsWith(cls.packageName) ||
                    candidate.virtualPath.contains(pkgSlash) ||
                    candidate.virtualPath.contains(cls.packageName)
            }
            if (pkgsAdded.add(cls.packageName)) {
                val pkgFolderPath = matchingNode?.parentPath
                    ?: folderPathByPackage[cls.packageName].orEmpty()
                symbols.add(
                    SymbolEntity(
                        projectId = bundle.projectId,
                        name = cls.packageName.substringAfterLast('.'),
                        qualifiedName = cls.packageName,
                        symbolKind = "PACKAGE",
                        virtualPath = pkgFolderPath,
                        dexEntryName = cls.dexEntryName,
                        provenance = SourceProvenance.RECONSTRUCTED_METADATA.name,
                        tags = "package ${cls.packageName}"
                    )
                )
            }
            symbols.add(
                SymbolEntity(
                    projectId = bundle.projectId,
                    name = cls.simpleName,
                    qualifiedName = cls.binaryName,
                    symbolKind = "CLASS",
                    virtualPath = matchingNode?.virtualPath.orEmpty(),
                    dexEntryName = cls.dexEntryName,
                    provenance = if (cls.hasKotlinMetadata) SourceProvenance.RECONSTRUCTED_METADATA.name else SourceProvenance.DECOMPILED_REPRESENTATION.name,
                    tags = buildString {
                        append("class ")
                        if (cls.hasKotlinMetadata) append("kotlin metadata ")
                        if (cls.isComposeGenerated) append("compose composable ")
                        if (cls.isFrameworkCode) append("framework ") else append("app ")
                    }
                )
            )
        }
        for (node in fileNodes) {
            if (node.kind == NodeKind.DEX_CLASS) continue
            val sKind = when (node.kind) {
                NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB, NodeKind.JVM_CLASS -> "CLASS"
                NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE -> "SOURCE"
                NodeKind.PYTHON_MODULE, NodeKind.LUA_SCRIPT, NodeKind.ACTIONSCRIPT -> "SCRIPT"
                NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY -> "NATIVE_LIB"
                NodeKind.IOS_SYMBOL -> "CLASS"
                NodeKind.ELECTRON_FILE, NodeKind.ASSET, NodeKind.FLUTTER_AOT, NodeKind.FLASH_SWF -> "ASSET"
                NodeKind.MANIFEST, NodeKind.RESOURCE_XML, NodeKind.RESOURCE_TABLE, NodeKind.PLIST -> "RESOURCE"
                else -> "FILE"
            }
            symbols.add(
                SymbolEntity(
                    projectId = bundle.projectId,
                    name = node.displayName,
                    qualifiedName = node.virtualPath,
                    symbolKind = sKind,
                    virtualPath = node.virtualPath,
                    dexEntryName = node.rawArchivePath.orEmpty(),
                    provenance = node.provenance.name,
                    tags = "${sKind.lowercase()} ${node.kind.label.lowercase()} ${node.summary}"
                )
            )
        }
        if (extraSymbols.isNotEmpty()) {
            symbols.addAll(extraSymbols.take(3500))
        }
        symbols.chunked(250).forEach { chunk ->
            dao.insertSymbols(chunk)
        }
    }

    suspend fun countSymbols(projectId: String): Int = withContext(Dispatchers.IO) {
        dao.countSymbolsForProject(projectId)
    }

    suspend fun getChildren(projectId: String, parentPath: String): List<ReconstructedNode> =
        withContext(Dispatchers.IO) {
            dao.getChildren(projectId, parentPath).map { it.toModel() }
        }

    suspend fun getNodesByProvenance(projectId: String, provenance: SourceProvenance): List<ReconstructedNode> =
        withContext(Dispatchers.IO) {
            dao.getNodesByProvenance(projectId, provenance.name).map { it.toModel() }
        }

    suspend fun getNodesByKinds(projectId: String, kinds: List<NodeKind>): List<ReconstructedNode> =
        withContext(Dispatchers.IO) {
            dao.getNodesByKinds(projectId, kinds.map { it.name }).map { it.toModel() }
        }

    suspend fun getNode(projectId: String, virtualPath: String): ReconstructedNode? =
        withContext(Dispatchers.IO) {
            dao.getNode(projectId, virtualPath)?.toModel()
        }

    suspend fun getAllNodesBounded(projectId: String, limit: Int = 1200): List<ReconstructedNode> =
        withContext(Dispatchers.IO) {
            dao.getAllNodesBounded(projectId, limit).map { it.toModel() }
        }

    suspend fun getNodesForExport(projectId: String, limit: Int = 12000): List<ReconstructedNode> =
        withContext(Dispatchers.IO) {
            dao.getNodesForExport(projectId, limit).map { it.toModel() }
        }

    suspend fun findDexClassForNode(projectId: String, node: ReconstructedNode): DexClassSummary? =
        withContext(Dispatchers.IO) {
            if (node.kind != NodeKind.DEX_CLASS) return@withContext null
            val stripped = node.virtualPath
                .removePrefix("App Source (Flutter)/")
                .removePrefix("App Source (JS)/")
                .removePrefix("App Source/")
                .removePrefix("Libraries & Framework/")
                .removePrefix("Unity Assets/")
                .removePrefix("Godot Project/")
                .removePrefix("app/src/main/kotlin_reconstructed/")
                .removePrefix("app/src/main/java_decompiled/")
                .removePrefix("decompiled/framework/")
                .removePrefix("lib_reconstructed/")
                .removePrefix("src_js_bundle/")
                .removePrefix("Assets_reconstructed/")
                .removePrefix("godot_project/")
                .removeSuffix(".kt.meta")
                .removeSuffix(".java")
                .replace('/', '.')
            dao.findDexClassByBinaryName(projectId, stripped)?.toModel()
                ?: dao.findDexClassBySimpleName(
                    projectId,
                    node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
                )?.toModel()
        }

    suspend fun getDexClassesBounded(projectId: String, limit: Int = 1000): List<DexClassSummary> =
        withContext(Dispatchers.IO) {
            dao.getDexClassesBounded(projectId, limit).map { it.toModel() }
        }

    suspend fun searchSymbols(
        projectId: String,
        rawQuery: String,
        kindFilter: String?,
        packagePrefix: String? = null
    ): Pair<List<SymbolEntity>, Long> = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val sanitized = sanitizeFtsQuery(rawQuery)
        val rows = if (sanitized.isBlank()) {
            if (kindFilter.isNullOrBlank()) dao.getRecentSymbols(projectId, 60)
            else dao.getSymbolsByKind(projectId, kindFilter, 80)
        } else {
            runCatching {
                when {
                    !packagePrefix.isNullOrBlank() ->
                        dao.searchSymbolsFtsInPackage(projectId, packagePrefix, sanitized, 120)
                    kindFilter.isNullOrBlank() ->
                        dao.searchSymbolsFts(projectId, sanitized, 120)
                    else ->
                        dao.searchSymbolsFtsByKind(projectId, kindFilter, sanitized, 120)
                }
            }.getOrDefault(emptyList())
        }
        rows to (System.currentTimeMillis() - t0)
    }

    suspend fun saveMalwareScan(report: MalwareScanReport) = withContext(Dispatchers.IO) {
        dao.upsertMalwareScan(
            MalwareScanEntity(
                scanId = report.scanId,
                projectId = report.projectId,
                targetName = report.targetName,
                targetSha256 = report.targetSha256,
                scannedAtMs = report.scannedAtMs,
                overallRiskLevel = report.overallRiskLevel.name,
                overallScore = report.overallScore,
                confirmedCount = report.confirmedMaliciousCount,
                suspiciousCount = report.suspiciousCount,
                benignCount = report.benignContextCount,
                reportJson = scanJson.encodeToString(report)
            )
        )
    }

    suspend fun getLatestScanForProject(projectId: String): MalwareScanReport? = withContext(Dispatchers.IO) {
        val entity = dao.getLatestScanForProject(projectId) ?: return@withContext null
        runCatching { scanJson.decodeFromString<MalwareScanReport>(entity.reportJson) }.getOrNull()
    }

    suspend fun deleteMalwareScan(scanId: String) = withContext(Dispatchers.IO) {
        dao.deleteMalwareScan(scanId)
    }

    suspend fun clearMalwareScans() = withContext(Dispatchers.IO) {
        dao.clearMalwareScans()
    }

    suspend fun deleteProjectAndFiles(projectId: String, workspaceRoot: File) = withContext(Dispatchers.IO) {
        dao.deleteSymbolsForProject(projectId)
        dao.deleteDexClassesForProject(projectId)
        dao.deleteNodesForProject(projectId)
        dao.deleteProject(projectId)
        val dir = File(workspaceRoot, projectId)
        if (dir.exists()) runCatching { dir.deleteRecursively() }
    }

    private fun sanitizeFtsQuery(raw: String): String {
        val tokens = raw.trim()
            .replace(Regex("""[^A-Za-z0-9_.$]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 2 }
            .take(6)
        return tokens.joinToString(" ") { "$it*" }
    }

    private fun ReconstructedNode.toEntity() = ProjectNodeEntity(
        projectId = projectId,
        virtualPath = virtualPath,
        rawArchivePath = rawArchivePath,
        displayName = displayName,
        parentPath = parentPath,
        kind = kind.name,
        provenance = provenance.name,
        recommendedBackend = recommendedBackend.name,
        sizeBytes = sizeBytes,
        confidence = confidence,
        isFrameworkGenerated = isFrameworkGenerated,
        summary = summary
    )

    private fun ProjectNodeEntity.toModel() = ReconstructedNode(
        projectId = projectId,
        virtualPath = virtualPath,
        rawArchivePath = rawArchivePath,
        displayName = displayName,
        parentPath = parentPath,
        kind = runCatching { NodeKind.valueOf(kind) }.getOrDefault(NodeKind.UNKNOWN),
        provenance = runCatching { SourceProvenance.valueOf(provenance) }.getOrDefault(SourceProvenance.RECONSTRUCTED_METADATA),
        recommendedBackend = runCatching { BackendType.valueOf(recommendedBackend) }.getOrDefault(BackendType.RAW_INFO),
        sizeBytes = sizeBytes,
        confidence = confidence,
        isFrameworkGenerated = isFrameworkGenerated,
        summary = summary
    )

    private fun DexClassSummary.toEntity(projectId: String) = DexClassEntity(
        projectId = projectId,
        descriptor = descriptor,
        binaryName = binaryName,
        packageName = packageName,
        simpleName = simpleName,
        dexEntryName = dexEntryName,
        accessFlags = accessFlags,
        superDescriptor = superDescriptor,
        interfaceCount = interfaceCount,
        fieldCount = fieldCount,
        methodCount = methodCount,
        hasKotlinMetadata = hasKotlinMetadata,
        isComposeGenerated = isComposeGenerated,
        isFrameworkCode = isFrameworkCode
    )

    private fun DexClassEntity.toModel() = DexClassSummary(
        descriptor = descriptor,
        binaryName = binaryName,
        packageName = packageName,
        simpleName = simpleName,
        dexEntryName = dexEntryName,
        accessFlags = accessFlags,
        superDescriptor = superDescriptor,
        interfaceCount = interfaceCount,
        fieldCount = fieldCount,
        methodCount = methodCount,
        hasKotlinMetadata = hasKotlinMetadata,
        isComposeGenerated = isComposeGenerated,
        isFrameworkCode = isFrameworkCode
    )
}
