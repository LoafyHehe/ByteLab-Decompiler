package com.example.core.engine

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Primary orchestrator for ByteLab's multi-backend, ultra-low-memory source reconstruction pipeline.
 */
class SourceReconstructionEngine(
    private val context: Context? = null,
    val cacheManager: CacheManager,
    val resourceManager: ResourceManager,
    val corpusManager: ReferenceCorpusManager
) {
    val archiveReader = StreamingArchiveReader()
    val dexParser = DexBinaryParser()
    val dotNetParser = DotNetPeParser()
    val iosParser = IosBinaryParser()
    val metadataAnalyzer = SourceMetadataAnalyzer()
    val languageDetector = LanguageDetector()
    val frameworkDetector = FrameworkDetector(corpusManager)
    val confidenceAnalyzer = SourceConfidenceAnalyzer()
    val structureReconstructor = ProjectStructureReconstructor(corpusManager)
    val backendManager = BackendManager(
        archiveReader = archiveReader,
        dexParser = dexParser,
        metadataAnalyzer = metadataAnalyzer,
        resourceManager = resourceManager,
        cacheManager = cacheManager
    )
    val exporter = StreamingProjectExporter(archiveReader)

    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    init {
        resourceManager.onPressureReleaseHandles = {
            backendManager.releaseIdleHandles()
        }
    }

    data class PlatformSymbolHint(
        val name: String,
        val qualifiedName: String,
        val kind: String,
        val virtualPath: String,
        val sourcePath: String,
        val provenance: SourceProvenance,
        val tags: String
    )

    data class AnalysisBundle(
        val projectId: String,
        val displayName: String,
        val packageName: String,
        val versionName: String,
        val workspacePath: String,
        val sha256: String,
        val fileSizeBytes: Long,
        val primaryLanguage: String,
        val primaryFramework: String,
        val detectedFrameworks: List<String>,
        val dexSummaries: List<DexIndexSummary>,
        val dexClasses: List<DexClassSummary>,
        val nodes: List<ReconstructedNode>,
        val confidence: ConfidenceReport,
        val metadataJson: String,
        val entryCount: Int,
        val assetCount: Int,
        val nativeLibCount: Int,
        val manifestSummary: AxmlDecoder.ManifestInfo?,
        val benchmark: BenchmarkResult,
        val memberHints: List<DexBinaryParser.MemberSymbolHint> = emptyList(),
        val platformSymbols: List<PlatformSymbolHint> = emptyList()
    )

    /**
     * Streams a user-selected document URI into app-private workspace storage and runs lazy analysis.
     */
    suspend fun analyzeUri(
        uri: Uri,
        displayName: String,
        workspaceRoot: File,
        onProgress: (AnalysisProgress.Working) -> Unit
    ): AnalysisBundle = withContext(Dispatchers.IO) {
        val ctx = requireNotNull(context) { "Android context required for URI streaming." }
        val projectId = UUID.randomUUID().toString().take(12)
        val projectDir = File(workspaceRoot, projectId).apply { mkdirs() }
        val safeName = displayName.replace(SAFE_FILE_NAME_REGEX, "_").ifBlank { "archive.apk" }
        val targetFile = File(projectDir, safeName)
        val jobContext = currentCoroutineContext()

        try {
            onProgress(AnalysisProgress.Working("Streaming File", "Copying $safeName via 8 KB buffer…", 0.10f))
            val (sizeBytes, sha) = archiveReader.copyUriToWorkspaceStreaming(
                context = ctx,
                uri = uri,
                destinationFile = targetFile,
                isCancelled = { !jobContext.isActive }
            )

            analyzeLocalFile(
                projectId = projectId,
                displayName = displayName,
                localFile = targetFile,
                projectDir = projectDir,
                precomputedSha = sha,
                precomputedSize = sizeBytes,
                deleteDirOnFailure = true,
                onProgress = onProgress
            )
        } catch (t: Throwable) {
            projectDir.deleteRecursively()
            throw t
        }
    }

    /**
     * Analyzes a local file directly (APK, AAB, DEX, ZIP, SO, PCK, .DLL, .EXE, .IPA, Mach-O).
     */
    suspend fun analyzeLocalFile(
        projectId: String = UUID.randomUUID().toString().take(12),
        displayName: String,
        localFile: File,
        projectDir: File,
        precomputedSha: String? = null,
        precomputedSize: Long? = null,
        deleteDirOnFailure: Boolean = false,
        onProgress: (AnalysisProgress.Working) -> Unit = {}
    ): AnalysisBundle = withContext(Dispatchers.IO) {
        val jobContext = currentCoroutineContext()
        try {
            resourceManager.withExpensiveOperationPermit {
                backendManager.releaseIdleHandles()
                val startMs = System.currentTimeMillis()
                val idleHeapKb = ResourceManager.measureUsedHeapKb()
                val tempDexDir = File(projectDir, "dex_cache").apply { mkdirs() }

                jobContext.ensureActive()
                val fileSize = precomputedSize ?: localFile.length()
                onProgress(AnalysisProgress.Working("Hashing File", "Streaming SHA-256…", 0.18f))
                val sha = precomputedSha ?: archiveReader.hashFileStreaming(localFile, isCancelled = { !jobContext.isActive })

                jobContext.ensureActive()
                val isZip = archiveReader.isZipArchive(localFile)
                val entries = if (isZip) {
                    onProgress(AnalysisProgress.Working("Inspecting Archive", "Reading central directory lazily…", 0.28f))
                    archiveReader.listEntriesLazily(localFile)
                } else {
                    listOf(
                        ArchiveEntryMeta(
                            path = localFile.name,
                            compressedSize = fileSize,
                            uncompressedSize = fileSize,
                            crc32 = 0L,
                            method = 0,
                            isDirectory = false
                        )
                    )
                }
                val afterArchiveKb = ResourceManager.measureUsedHeapKb()

                var signals = metadataAnalyzer.summarizeArchive(entries)
                var mutableEntries = entries
                var manifestInfo: AxmlDecoder.ManifestInfo? = null
                val diagnostics = ArrayList<String>()
                if (signals.hasManifest && isZip) {
                    val mfPath = if (entries.any { it.path == "AndroidManifest.xml" }) "AndroidManifest.xml" else "base/manifest/AndroidManifest.xml"
                    runCatching {
                        val mfRead = archiveReader.readEntryBounded(localFile, mfPath, 128 * 1024)
                        val xml = AxmlDecoder.decode(mfRead.bytes)
                        manifestInfo = AxmlDecoder.extractManifestSummary(xml)
                    }.onFailure { err ->
                        diagnostics.add("Manifest decode warning: ${err.message ?: err::class.simpleName}")
                    }
                }

                // Stream and index each DEX file sequentially in a single pass with prioritized app classes
                val dexSummaries = ArrayList<DexIndexSummary>()
                val appClasses = ArrayList<DexClassSummary>(1024)
                val fwClassesSample = ArrayList<DexClassSummary>(300)
                val stringSamples = ArrayList<String>()
                val collectedMemberHints = ArrayList<DexBinaryParser.MemberSymbolHint>(1024)
                val platformSymbols = ArrayList<PlatformSymbolHint>(1024)

                fun acceptClassBatch(batch: List<DexClassSummary>) {
                    for (cls in batch) {
                        if (!cls.isFrameworkCode) {
                            if (appClasses.size < MAX_APP_CLASSES_RETAINED) {
                                appClasses.add(cls)
                            }
                        } else if (fwClassesSample.size < MAX_FW_CLASSES_RETAINED) {
                            fwClassesSample.add(cls)
                        }
                    }
                }

                if (localFile.name.endsWith(".dex", ignoreCase = true) && !isZip) {
                    onProgress(AnalysisProgress.Working("Indexing DEX", "Reading ${localFile.name}…", 0.50f))
                    val summary = dexParser.indexDexFile(
                        dexFile = localFile,
                        dexEntryName = localFile.name,
                        maxClasses = MAX_CLASSES_PER_DEX_BUDGET,
                        maxMemberHints = MAX_MEMBER_HINTS_PER_DEX,
                        onClassBatch = ::acceptClassBatch,
                        onStringSample = { stringSamples.addAll(it.take(150)) },
                        onMemberHints = { hints ->
                            if (collectedMemberHints.size < MAX_TOTAL_MEMBER_HINTS) {
                                collectedMemberHints.addAll(hints.take(MAX_TOTAL_MEMBER_HINTS - collectedMemberHints.size))
                            }
                        }
                    )
                    dexSummaries.add(summary)
                } else if (signals.dexEntries.isNotEmpty()) {
                    val dexList = signals.dexEntries.take(MAX_DEX_FILES_INDEXED)
                    // Run multi-threaded Rust DEX pre-indexer across all classes*.dex shards when JNI core is available
                    com.example.core.nativecore.NativeBridge.indexApkParallelJson(
                        apkPath = localFile.absolutePath,
                        maxDexFiles = MAX_DEX_FILES_INDEXED,
                        maxClassesPerDex = MAX_CLASSES_PER_DEX_BUDGET
                    )?.let { parallelJson ->
                        runCatching {
                            val obj = kotlinx.serialization.json.Json.parseToJsonElement(parallelJson) as? kotlinx.serialization.json.JsonObject
                            val ok = (obj?.get("ok") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toBooleanStrictOrNull() == true
                            if (ok && obj != null) {
                                val threads = (obj["threads_used"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 1
                                val elapsed = (obj["elapsed_ms"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toLongOrNull() ?: 0L
                                val dexCount = (obj["dex_files_indexed"] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull() ?: 0
                                val shards = obj["shards"] as? kotlinx.serialization.json.JsonArray
                                shards?.forEach { shardEl ->
                                    val sObj = shardEl as? kotlinx.serialization.json.JsonObject ?: return@forEach
                                    val strs = sObj["interesting_strings"] as? kotlinx.serialization.json.JsonArray ?: return@forEach
                                    for (strEl in strs) {
                                        if (stringSamples.size >= 400) break
                                        val v = (strEl as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
                                        if (v.isNotBlank() && v !in stringSamples) stringSamples.add(v)
                                    }
                                }
                                diagnostics.add("Rust parallel DEX pre-index: $dexCount DEX shards on $threads threads in ${elapsed}ms.")
                            }
                        }
                    }
                    dexList.forEachIndexed { idx, dexEntry ->
                        jobContext.ensureActive()
                        val frac = 0.35f + (idx.toFloat() / dexList.size.coerceAtLeast(1)) * 0.35f
                        onProgress(
                            AnalysisProgress.Working(
                                "Indexing Multidex",
                                "Scanning ${dexEntry.path} (${idx + 1}/${dexList.size})…",
                                frac
                            )
                        )
                        val outDex = File(tempDexDir, dexEntry.path.replace('/', '_'))
                        try {
                            archiveReader.extractEntryToFileBounded(
                                archiveFile = localFile,
                                entryPath = dexEntry.path,
                                destinationFile = outDex,
                                isCancelled = { !jobContext.isActive }
                            )
                            val remainingHints = (MAX_TOTAL_MEMBER_HINTS - collectedMemberHints.size).coerceAtLeast(0)
                            val summary = dexParser.indexDexFile(
                                dexFile = outDex,
                                dexEntryName = dexEntry.path,
                                maxClasses = MAX_CLASSES_PER_DEX_BUDGET,
                                maxMemberHints = minOf(MAX_MEMBER_HINTS_PER_DEX, remainingHints),
                                onClassBatch = ::acceptClassBatch,
                                onStringSample = {
                                    if (stringSamples.size < 400) stringSamples.addAll(it.take(100))
                                },
                                onMemberHints = { hints ->
                                    if (collectedMemberHints.size < MAX_TOTAL_MEMBER_HINTS) {
                                        collectedMemberHints.addAll(hints.take(MAX_TOTAL_MEMBER_HINTS - collectedMemberHints.size))
                                    }
                                }
                            )
                            dexSummaries.add(summary)
                        } catch (ce: CancellationException) {
                            outDex.delete()
                            throw ce
                        } catch (err: Exception) {
                            outDex.delete()
                            diagnostics.add("DEX index warning (${dexEntry.path}): ${err.message ?: err::class.simpleName}")
                        }
                    }
                } else if (isZip && signals.nestedApkEntries.isNotEmpty()) {
                    // Split-APK bundle (.xapk, .apks, .apkm): unpack base/split APKs and index their DEX files
                    onProgress(AnalysisProgress.Working("Unpacking Split APKs", "Scanning nested APK modules…", 0.38f))
                    val extraction = JvmClassIndexer.extractNestedApksIfNeeded(
                        bundleFile = localFile,
                        entries = entries,
                        cacheDir = tempDexDir,
                        archiveReader = archiveReader,
                        isCancelled = { !jobContext.isActive }
                    )
                    val extraNestedEntries = ArrayList<ArchiveEntryMeta>(256)
                    for ((idx, nestedApk) in extraction.nestedApkFiles.withIndex()) {
                        jobContext.ensureActive()
                        val nestedOuterPath = extraction.nestedArchivePaths.getOrNull(idx) ?: nestedApk.name
                        runCatching {
                            val subEntries = archiveReader.listEntriesLazily(nestedApk)
                            if (manifestInfo == null && subEntries.any { it.path == "AndroidManifest.xml" }) {
                                val mfRead = archiveReader.readEntryBounded(nestedApk, "AndroidManifest.xml", 128 * 1024)
                                manifestInfo = AxmlDecoder.extractManifestSummary(AxmlDecoder.decode(mfRead.bytes))
                            }
                            subEntries.filter { !it.isDirectory && it.path.matches(CLASSES_DEX_REGEX) }
                                .take(24)
                                .forEach { subDex ->
                                    val dexKey = "${nestedApk.name}_${subDex.path}"
                                    val outDex = File(tempDexDir, dexKey)
                                    archiveReader.extractEntryToFileBounded(
                                        archiveFile = nestedApk,
                                        entryPath = subDex.path,
                                        destinationFile = outDex,
                                        isCancelled = { !jobContext.isActive }
                                    )
                                    val remainingHints = (MAX_TOTAL_MEMBER_HINTS - collectedMemberHints.size).coerceAtLeast(0)
                                    val summary = dexParser.indexDexFile(
                                        dexFile = outDex,
                                        dexEntryName = dexKey,
                                        maxClasses = MAX_CLASSES_PER_DEX_BUDGET,
                                        maxMemberHints = minOf(MAX_MEMBER_HINTS_PER_DEX, remainingHints),
                                        onClassBatch = ::acceptClassBatch,
                                        onStringSample = { if (stringSamples.size < 400) stringSamples.addAll(it.take(80)) },
                                        onMemberHints = { hints ->
                                            if (collectedMemberHints.size < MAX_TOTAL_MEMBER_HINTS) {
                                                collectedMemberHints.addAll(hints.take(MAX_TOTAL_MEMBER_HINTS - collectedMemberHints.size))
                                            }
                                        }
                                    )
                                    dexSummaries.add(summary)
                                }
                            // Expose nested APK bundles, manifests, native libs, resources, and scripts
                            for (sub in subEntries) {
                                if (sub.isDirectory) continue
                                if (extraNestedEntries.size >= 4000) break
                                val low = sub.path.lowercase()
                                val shouldSurface = sub.path == "AndroidManifest.xml" ||
                                    sub.path == "resources.arsc" ||
                                    low.startsWith("assets/") ||
                                    low.startsWith("lib/") ||
                                    (low.startsWith("res/") && low.endsWith(".xml")) ||
                                    low.endsWith(".bundle") ||
                                    low.endsWith(".jsbundle") ||
                                    low.endsWith(".hbc") ||
                                    low.endsWith(".wasm") ||
                                    low.endsWith(".py") || low.endsWith(".pyc") ||
                                    low.endsWith(".lua") || low.endsWith(".luac") ||
                                    low.endsWith(".pck")
                                if (shouldSurface) {
                                    extraNestedEntries.add(
                                        sub.copy(path = "$nestedOuterPath!/${sub.path}")
                                    )
                                }
                            }
                        }.onFailure { err ->
                            diagnostics.add("Nested APK warning ($nestedOuterPath): ${err.message}")
                        }
                    }
                    if (extraNestedEntries.isNotEmpty()) {
                        mutableEntries = entries + extraNestedEntries
                        signals = metadataAnalyzer.summarizeArchive(mutableEntries)
                    }
                }

                // Disk-backed Java Source Pre-Load Pipeline
                // Pre-load application Java sources into on-disk storage (.txt & individual files)
                // CPU reads directly from flash storage with bounded streaming buffer (caps RAM < 15MB)
                val sourcesDir = File(projectDir, "sources").apply { mkdirs() }
                val decompiledSourcesTxt = File(projectDir, "decompiled_sources.txt")
                val dexCandidates = tempDexDir.listFiles { f -> f.isFile && f.name.endsWith(".dex") }?.toList().orEmpty()
                    .ifEmpty { if (localFile.name.endsWith(".dex", ignoreCase = true)) listOf(localFile) else emptyList() }
                val dexByName = dexCandidates.associateBy { it.name }

                if (appClasses.isNotEmpty() && dexCandidates.isNotEmpty()) {
                    val totalToStream = appClasses.size
                    onProgress(AnalysisProgress.Working("Pre-loading Sources", "Streaming 0/$totalToStream Java classes…", 0.52f))
                    runCatching {
                        val createdDirs = HashSet<String>(256)
                        val pendingByDesc = HashMap<String, DexClassSummary>(totalToStream * 2)
                        val byDexFile = LinkedHashMap<File, HashSet<String>>()
                        val fallbackDex = dexCandidates.firstOrNull()

                        for (clsSummary in appClasses) {
                            pendingByDesc[clsSummary.descriptor] = clsSummary
                            val primaryKey = clsSummary.dexEntryName.replace('/', '_')
                            val primaryDex = dexByName[primaryKey] ?: dexByName[clsSummary.dexEntryName] ?: fallbackDex
                            if (primaryDex != null) {
                                byDexFile.getOrPut(primaryDex) { HashSet() }.add(clsSummary.descriptor)
                            }
                        }

                        var streamedCount = 0
                        var lastProgressMs = System.currentTimeMillis()
                        val writeBuf = java.io.BufferedWriter(
                            java.io.OutputStreamWriter(
                                java.io.BufferedOutputStream(decompiledSourcesTxt.outputStream(), 64 * 1024),
                                Charsets.UTF_8
                            ),
                            64 * 1024
                        )

                        writeBuf.use { writer ->
                            writer.write("// ByteLab Pre-Loaded Java Sources\n")
                            writer.write("// Project: $displayName ($projectId)\n\n")

                            val pendingChunk = ArrayList<Pair<com.android.tools.smali.dexlib2.iface.ClassDef, DexClassSummary>>(24)

                            fun flushPreloadChunk() {
                                if (pendingChunk.isEmpty()) return
                                val batch = pendingChunk.toList()
                                pendingChunk.clear()
                                val rendered = batch.parallelStream().map { (classDef, clsSummary) ->
                                    clsSummary to com.example.core.engine.backends.FastJavaDecompiler.decompileClass(
                                        classDef,
                                        clsSummary.binaryName
                                    )
                                }.collect(java.util.stream.Collectors.toList())
                                for ((clsSummary, javaSource) in rendered) {
                                    writer.write("// ======================================================================\n")
                                    writer.write("// CLASS: ${clsSummary.binaryName}\n")
                                    writer.write("// ======================================================================\n")
                                    writer.write(javaSource)
                                    writer.write("\n\n")

                                    val cleanPkg = if (clsSummary.packageName == "(default)") "" else clsSummary.packageName.replace('.', '/')
                                    val pkgDir = if (cleanPkg.isEmpty()) {
                                        sourcesDir
                                    } else {
                                        val dir = File(sourcesDir, cleanPkg)
                                        if (createdDirs.add(cleanPkg)) dir.mkdirs()
                                        dir
                                    }
                                    val sourceFile = File(pkgDir, "${clsSummary.simpleName}.java")
                                    java.io.BufferedOutputStream(java.io.FileOutputStream(sourceFile), 16 * 1024).use { bos ->
                                        bos.write(javaSource.toByteArray(Charsets.UTF_8))
                                    }

                                    streamedCount++
                                    if (streamedCount % 250 == 0 || streamedCount == totalToStream) {
                                        val now = System.currentTimeMillis()
                                        if (now - lastProgressMs >= 150L || streamedCount == totalToStream) {
                                            lastProgressMs = now
                                            val pct = 0.52f + 0.08f * (streamedCount.toFloat() / totalToStream.coerceAtLeast(1))
                                            onProgress(AnalysisProgress.Working("Pre-loading Sources", "Streamed $streamedCount/$totalToStream Java classes…", pct.coerceAtMost(0.60f)))
                                        }
                                    }
                                }
                            }

                            // 1. Primary single-pass O(N) sweep per DEX shard
                            for ((dexFile, descSet) in byDexFile) {
                                jobContext.ensureActive()
                                dexParser.forEachMatchingClass(dexFile, descSet) { classDef ->
                                    jobContext.ensureActive()
                                    val clsSummary = pendingByDesc.remove(classDef.type) ?: return@forEachMatchingClass
                                    pendingChunk.add(classDef to clsSummary)
                                    if (pendingChunk.size >= 24) {
                                        flushPreloadChunk()
                                    }
                                }
                            }

                            // 2. Retry any unmatched descriptors once per remaining DEX shard
                            if (pendingByDesc.isNotEmpty()) {
                                for (dexFile in dexCandidates) {
                                    if (pendingByDesc.isEmpty()) break
                                    jobContext.ensureActive()
                                    val remaining = pendingByDesc.keys.toHashSet()
                                    dexParser.forEachMatchingClass(dexFile, remaining) { classDef ->
                                        jobContext.ensureActive()
                                        val clsSummary = pendingByDesc.remove(classDef.type) ?: return@forEachMatchingClass
                                        pendingChunk.add(classDef to clsSummary)
                                        if (pendingChunk.size >= 24) {
                                            flushPreloadChunk()
                                        }
                                    }
                                }
                            }
                            flushPreloadChunk()
                        }
                    }.onFailure { err ->
                        diagnostics.add("Source pre-load warning: ${err.message ?: err::class.simpleName}")
                    }
                }
                dexParser.releaseCachedDex()

                // JVM Bytecode (.class, .jar, .war, .ear, .aar classes.jar)
                val jvmClasses = ArrayList<JvmClassIndexer.JvmClassInfo>()
                val lowerName = localFile.name.lowercase()
                if (!isZip && (lowerName.endsWith(".class") || runCatching {
                        localFile.inputStream().use { inp ->
                            val b = ByteArray(4)
                            inp.read(b) == 4 && JvmClassIndexer.isClassFile(b)
                        }
                    }.getOrDefault(false))
                ) {
                    onProgress(AnalysisProgress.Working("Indexing JVM Class", "Parsing ${localFile.name}…", 0.54f))
                    runCatching {
                        val bytes = localFile.readBytes()
                        JvmClassIndexer.parseClassMetadata(bytes, localFile.name, fileSize)?.let { jvmClasses.add(it) }
                    }
                } else if (isZip && (signals.jvmClassEntries.isNotEmpty() || signals.nestedJarEntries.isNotEmpty()) && signals.dexEntries.isEmpty()) {
                    onProgress(AnalysisProgress.Working("Indexing JVM Bytecode", "Scanning .class / .jar entries…", 0.54f))
                    runCatching {
                        jvmClasses.addAll(JvmClassIndexer.indexJvmArchive(localFile, entries, archiveReader))
                    }.onFailure { err ->
                        diagnostics.add("JVM archive index warning: ${err.message ?: err::class.simpleName}")
                    }
                }
                jvmClasses.take(2000).forEach { jCls ->
                    val root = if (jCls.isFrameworkCode) "Libraries & Framework/JVM" else "App Source (Java)"
                    val pkgPath = jCls.packageName.ifBlank { "default_package" }
                    platformSymbols.add(
                        PlatformSymbolHint(
                            name = jCls.simpleName,
                            qualifiedName = jCls.binaryName,
                            kind = "JVM_CLASS",
                            virtualPath = "$root/$pkgPath/${jCls.simpleName}.java",
                            sourcePath = jCls.rawPath,
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            tags = "java jvm class ${jCls.packageName} ${jCls.javaVersionLabel}"
                        )
                    )
                }

                // Standalone Python / Lua / Flash SWF / Electron ASAR
                var pythonCount = signals.pythonEntries.size
                var pythonVersionLabel: String? = null
                var luaCount = signals.luaEntries.size
                var luaVersionLabel: String? = null
                val swfInputs = ArrayList<ProjectStructureReconstructor.SwfTreeInput>()
                var asarInput: ProjectStructureReconstructor.AsarTreeInput? = null
                var tauriInput: ProjectStructureReconstructor.TauriTreeInput? = null

                if (!isZip) {
                    when {
                        lowerName.endsWith(".pyc") || lowerName.endsWith(".pyo") -> {
                            pythonCount = 1
                            runCatching {
                                val b = localFile.inputStream().use { inp ->
                                    val arr = ByteArray(64)
                                    val n = inp.read(arr).coerceAtLeast(0)
                                    arr.copyOf(n)
                                }
                                pythonVersionLabel = PythonBytecodeParser.parsePyc(b).pythonVersion
                            }
                        }
                        lowerName.endsWith(".py") -> pythonCount = 1
                        lowerName.endsWith(".luac") || lowerName.endsWith(".lub") || lowerName.endsWith(".luau") -> {
                            luaCount = 1
                            runCatching {
                                val b = localFile.inputStream().use { inp ->
                                    val arr = ByteArray(64)
                                    val n = inp.read(arr).coerceAtLeast(0)
                                    arr.copyOf(n)
                                }
                                luaVersionLabel = if (LuauBytecodeParser.isLuauBytecode(b)) {
                                    "Luau v${b[0].toInt() and 0xFF}"
                                } else {
                                    LuaBytecodeParser.parseLuaBytecode(b).versionLabel
                                }
                            }
                        }
                        lowerName.endsWith(".lua") -> luaCount = 1
                        lowerName.endsWith(".swf") -> {
                            onProgress(AnalysisProgress.Working("Parsing Flash SWF", "Extracting ABC tags & media…", 0.56f))
                            runCatching {
                                val swfRes = SwfParser.parseSwf(localFile.readBytes())
                                if (swfRes.isValidSwf) {
                                    swfInputs += ProjectStructureReconstructor.SwfTreeInput(localFile.name, swfRes)
                                }
                            }
                        }
                        lowerName.endsWith(".asar") || AsarArchiveParser.isAsarFile(localFile) -> {
                            onProgress(AnalysisProgress.Working("Unpacking Electron ASAR", "Reading Chromium Pickle header…", 0.56f))
                            val asarRes = AsarArchiveParser.parseAsar(localFile)
                            if (asarRes.isValidAsar) {
                                asarInput = ProjectStructureReconstructor.AsarTreeInput(asarRes)
                                val asarMeta = asarRes.entries.map { ae ->
                                    ArchiveEntryMeta(ae.path, ae.size, ae.size, 0L, 0, isDirectory = false)
                                }
                                pythonCount += asarMeta.count { it.path.endsWith(".py", true) || it.path.endsWith(".pyc", true) }
                                luaCount += asarMeta.count { it.path.endsWith(".lua", true) || it.path.endsWith(".luac", true) }
                            }
                        }
                        lowerName.endsWith(".bundle") ||
                        lowerName.endsWith(".jsbundle") ||
                        lowerName.endsWith(".bundle.js") ||
                        lowerName.endsWith(".hbc") ||
                        lowerName.endsWith(".hermes") -> {
                            val head = runCatching {
                                localFile.inputStream().use { inp ->
                                    val arr = ByteArray(4096)
                                    val n = inp.read(arr).coerceAtLeast(0)
                                    arr.copyOf(n)
                                }
                            }.getOrDefault(ByteArray(0))
                            val isUnityBundle = UnityScriptOrganizer.isUnityAssetBundleMagic(head)
                            val isHbc = !isUnityBundle && com.example.core.engine.backends.HermesBytecodeParser.isHermesBytecode(head)
                            if (isUnityBundle) {
                                signals = signals.copy(hasUnityIl2Cpp = true)
                                diagnostics.add("Detected Unity AssetBundle (${localFile.name}) via magic header.")
                            } else if (isHbc || !signals.hasReactNative) {
                                signals = signals.copy(
                                    hasReactNative = true,
                                    hasHermes = signals.hasHermes || isHbc ||
                                        lowerName.endsWith(".hbc") || lowerName.endsWith(".hermes")
                                )
                            }
                            if (head.isNotEmpty() && !isHbc && !isUnityBundle) {
                                val headText = String(head, Charsets.UTF_8)
                                if (headText.contains("__d(") || headText.contains("react-native", ignoreCase = true)) {
                                    stringSamples.add("react-native metro bundle")
                                }
                            }
                        }
                    }
                } else if (signals.swfEntries.isNotEmpty()) {
                    signals.swfEntries.take(4).forEach { swfEntry ->
                        runCatching {
                            val bytes = archiveReader.readEntryBounded(localFile, swfEntry.path, 8 * 1024 * 1024).bytes
                            val res = SwfParser.parseSwf(bytes)
                            if (res.isValidSwf) {
                                swfInputs += ProjectStructureReconstructor.SwfTreeInput(swfEntry.path, res)
                            }
                        }
                    }
                }

                // Tauri v1/v2 bundle / standalone binary inspection
                if (isZip && signals.dexEntries.isEmpty()) {
                    runCatching {
                        val tauriRes = TauriBundleParser.inspectArchive(localFile, entries, archiveReader)
                        if (tauriRes.isTauriApp) {
                            tauriInput = ProjectStructureReconstructor.TauriTreeInput(tauriRes)
                            tauriRes.detectedPlugins.forEach { stringSamples.add(it) }
                            tauriRes.detectedCrates.take(40).forEach { stringSamples.add(it) }
                            tauriRes.config?.let { cfg ->
                                cfg.productName?.let { stringSamples.add(it) }
                                cfg.identifier?.let { stringSamples.add(it) }
                            }
                            tauriRes.entries.take(250).forEach { ae ->
                                val folderPrefix = when {
                                    ae.isConfig -> "Tauri App/Config"
                                    ae.isFrontendAsset -> "Tauri App/Frontend"
                                    ae.isRustBinary -> "Tauri App/Native"
                                    ae.isWebViewRuntime -> "Tauri App/Runtime"
                                    else -> "Tauri App/Assets"
                                }
                                platformSymbols.add(
                                    PlatformSymbolHint(
                                        name = ae.relativePath.substringAfterLast('/'),
                                        qualifiedName = ae.relativePath,
                                        kind = if (ae.isConfig) "TAURI_CONFIG" else "TAURI_FILE",
                                        virtualPath = "$folderPrefix/${ae.relativePath.trimStart('/')}",
                                        sourcePath = ae.archivePath,
                                        provenance = if (ae.isFrontendAsset || ae.isConfig) SourceProvenance.ORIGINAL_SOURCE else SourceProvenance.RECONSTRUCTED_METADATA,
                                        tags = "tauri web rust ${tauriRes.tauriVersionLabel}"
                                    )
                                )
                            }
                        }
                    }.onFailure { err ->
                        diagnostics.add("Tauri inspection warning: ${err.message ?: err::class.simpleName}")
                    }
                } else if (!isZip && (lowerName.endsWith(".exe") || lowerName.endsWith(".dll") || lowerName.endsWith(".so") || !lowerName.contains('.'))) {
                    runCatching {
                        val tauriRes = TauriBundleParser.inspectStandaloneBinary(localFile)
                        if (tauriRes.isTauriApp) {
                            tauriInput = ProjectStructureReconstructor.TauriTreeInput(tauriRes)
                            tauriRes.detectedPlugins.forEach { stringSamples.add(it) }
                            tauriRes.detectedCrates.take(40).forEach { stringSamples.add(it) }
                        }
                    }
                }

                // Sample embedded .pyc/.luac versions inside archives
                if (isZip && pythonVersionLabel == null) {
                    val pycEntry = signals.pythonEntries.firstOrNull { it.path.endsWith(".pyc", true) || it.path.endsWith(".pyo", true) }
                    if (pycEntry != null) {
                        runCatching {
                            val head = archiveReader.readEntryBounded(localFile, pycEntry.path, 64).bytes
                            pythonVersionLabel = PythonBytecodeParser.parsePyc(head).pythonVersion
                        }
                    }
                }
                if (isZip && luaVersionLabel == null) {
                    val luacEntry = signals.luaEntries.firstOrNull { it.path.endsWith(".luac", true) || it.path.endsWith(".lub", true) }
                    if (luacEntry != null) {
                        runCatching {
                            val head = archiveReader.readEntryBounded(localFile, luacEntry.path, 64).bytes
                            luaVersionLabel = LuaBytecodeParser.parseLuaBytecode(head).versionLabel
                        }
                    }
                }

                val wasmEntries = mutableEntries.filter { !it.isDirectory && it.path.endsWith(".wasm", ignoreCase = true) }
                wasmEntries.take(8).forEach { wEntry ->
                    runCatching {
                        val bytes = if (isZip) {
                            archiveReader.readEntryBounded(localFile, wEntry.path, 2 * 1024 * 1024).bytes
                        } else {
                            localFile.inputStream().use { it.readNBytes(2 * 1024 * 1024) }
                        }
                        if (WasmDecompiler.isWasmBinary(bytes)) {
                            val wasmInfo = WasmDecompiler.parse(bytes)
                            wasmInfo.exports.take(150).forEach { exp ->
                                platformSymbols.add(
                                    PlatformSymbolHint(
                                        name = exp.name,
                                        qualifiedName = "${wEntry.path.substringAfterLast('/')}.${exp.name}",
                                        kind = "WASM_${exp.kind.uppercase()}",
                                        virtualPath = "WebAssembly/${wEntry.path.trimStart('/')}",
                                        sourcePath = wEntry.path,
                                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                                        tags = "wasm webassembly ${exp.kind}"
                                    )
                                )
                            }
                        }
                    }
                }

                // Index native ELF (.so) C++ RTTI classes & lifted functions via ElfCppLifter
                val elfCandidates: List<String> = when {
                    !isZip && (lowerName.endsWith(".so") || lowerName.endsWith(".elf") ||
                        runCatching {
                            localFile.inputStream().use { inp ->
                                val hdr = ByteArray(4)
                                inp.read(hdr) == 4 && hdr[0] == 0x7F.toByte() &&
                                    hdr[1] == 'E'.code.toByte() && hdr[2] == 'L'.code.toByte() && hdr[3] == 'F'.code.toByte()
                            }
                        }.getOrDefault(false)) -> listOf(localFile.name)
                    isZip && signals.nativeLibs.isNotEmpty() ->
                        signals.nativeLibs
                            .filterNot { p ->
                                val low = p.path.lowercase()
                                low.contains("libflutter.so") || low.contains("libunity.so") ||
                                    low.contains("libhermes.so") || low.contains("libjsc.so")
                            }
                            .take(6)
                            .map { it.path }
                    else -> emptyList()
                }
                for (elfPath in elfCandidates) {
                    runCatching {
                        val elfBytes = if (isZip) {
                            archiveReader.readEntryBounded(localFile, elfPath, 2 * 1024 * 1024).bytes
                        } else {
                            localFile.inputStream().use { it.readNBytes(2 * 1024 * 1024) }
                        }
                        val lift = ElfCppLifter.analyzeAndLift(elfBytes, maxFunctionsToLift = 36)
                        if (lift.ok) {
                            val rel = elfPath.removePrefix("lib/")
                            val vPath = if (isZip) "Native Libraries/$rel" else elfPath
                            lift.recoveredClasses.take(60).forEach { cls ->
                                if (platformSymbols.size < 2500) {
                                    platformSymbols.add(
                                        PlatformSymbolHint(
                                            name = cls.className.substringAfterLast("::"),
                                            qualifiedName = cls.className,
                                            kind = "CPP_CLASS",
                                            virtualPath = vPath,
                                            sourcePath = elfPath,
                                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                                            tags = "elf cpp rtti vtable ${lift.arch} $elfPath"
                                        )
                                    )
                                }
                            }
                            lift.recoveredFunctions.take(80).forEach { fn ->
                                if (platformSymbols.size < 2500) {
                                    val shortName = fn.displayName.substringBefore('(').substringAfterLast("::")
                                    platformSymbols.add(
                                        PlatformSymbolHint(
                                            name = shortName,
                                            qualifiedName = fn.displayName,
                                            kind = "CPP_FUNC",
                                            virtualPath = vPath,
                                            sourcePath = elfPath,
                                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                                            tags = "elf cpp native ${lift.arch} $elfPath"
                                        )
                                    )
                                }
                                for (s in fn.resolvedStrings) {
                                    if (stringSamples.size >= 450) break
                                    if (s !in stringSamples) stringSamples.add(s)
                                }
                            }
                        }
                    }
                }

                // Inspect .NET (C#/F#/VB) DLL/EXE & Native Windows PE (Go/Rust/C++) binaries
                val dotNetAssemblies = ArrayList<ProjectStructureReconstructor.DotNetAssemblyTreeInput>()
                val nativePeInputs = ArrayList<ProjectStructureReconstructor.NativePeTreeInput>()
                val peByteBlobs = ArrayList<Triple<String, Long, ByteArray>>()

                if (!isZip && (dotNetParser.isPeFile(localFile) ||
                        lowerName.endsWith(".dll") ||
                        lowerName.endsWith(".exe"))
                ) {
                    onProgress(AnalysisProgress.Working("Parsing PE / CLR", "Inspecting ${localFile.name}…", 0.58f))
                    runCatching {
                        val len = fileSize.coerceAtMost(com.example.core.engine.pe.PeBinaryAnalyzer.MAX_NATIVE_PE_BYTES.toLong()).toInt()
                        val bytes = localFile.inputStream().use { inp ->
                            val b = ByteArray(len)
                            var off = 0
                            while (off < len) {
                                val r = inp.read(b, off, len - off)
                                if (r <= 0) break
                                off += r
                            }
                            if (off == len) b else b.copyOf(off)
                        }
                        peByteBlobs += Triple(localFile.name, fileSize, bytes)
                    }.onFailure { err ->
                        diagnostics.add("PE read warning: ${err.message ?: err::class.simpleName}")
                    }
                } else if (isZip && signals.peAssemblies.isNotEmpty() && (signals.dexEntries.isEmpty() || signals.hasUnityMono)) {
                    val orderedDlls = signals.peAssemblies.sortedBy { e ->
                        val n = e.path.substringAfterLast('/').lowercase()
                        when {
                            n == "assembly-csharp.dll" -> 0
                            n == "assembly-csharp-firstpass.dll" -> 1
                            n.startsWith("unityengine") || n.startsWith("system") || n.startsWith("mscorlib") || n.startsWith("mono.") || n.startsWith("netstandard") -> 3
                            else -> 2
                        }
                    }.take(16)
                    orderedDlls.forEach { peEntry ->
                        runCatching {
                            val bytes = archiveReader.readEntryBounded(
                                localFile,
                                peEntry.path,
                                com.example.core.engine.pe.PeBinaryAnalyzer.MAX_NATIVE_PE_BYTES
                            ).bytes
                            peByteBlobs += Triple(peEntry.path, peEntry.uncompressedSize.coerceAtLeast(bytes.size.toLong()), bytes)
                        }
                    }
                }

                val dotNetDialectLabels = ArrayList<String>()
                for ((pePath, peSize, peBytes) in peByteBlobs) {
                    runCatching {
                        val dotRes = dotNetParser.parseBytes(peBytes)
                        if (dotRes.isValidPe && dotRes.isManagedDotNet) {
                            dotNetAssemblies.add(
                                ProjectStructureReconstructor.DotNetAssemblyTreeInput(
                                    archivePath = pePath,
                                    fileSizeBytes = peSize,
                                    inspection = dotRes
                                )
                            )
                            val dialect = DotNetDialectReconstructor.detectLanguage(dotRes)
                            dotNetDialectLabels += dialect.label
                            stringSamples.addAll(dotRes.printableStrings.take(60))
                        } else if (dotRes.isValidPe) {
                            val peInfo = com.example.core.engine.pe.PeBinaryAnalyzer.analyze(peBytes)
                            if (peInfo != null) {
                                val pdbInfo = loadCompanionPdbForEngine(localFile, isZip, entries, pePath, peInfo)
                                val goAnalysis = com.example.core.engine.pe.GoAndRustPeAnalyzer.analyzeGo(peBytes, peInfo)
                                val rustAnalysis = com.example.core.engine.pe.GoAndRustPeAnalyzer.analyzeRust(peInfo, pdbInfo)
                                val rtti = com.example.core.engine.pe.CppSymbolDemangler.recoverRttiClasses(peBytes, peInfo)
                                val funcs = com.example.core.engine.pe.CppControlFlowLifter.discoverFunctions(peBytes, peInfo, pdbInfo, goAnalysis)
                                nativePeInputs += ProjectStructureReconstructor.NativePeTreeInput(
                                    archivePath = pePath,
                                    fileSizeBytes = peSize,
                                    peInfo = peInfo,
                                    pdbInfo = pdbInfo,
                                    goAnalysis = goAnalysis,
                                    rustAnalysis = rustAnalysis,
                                    rttiClasses = rtti,
                                    discoveredFunctionCount = funcs.size
                                )
                                stringSamples.addAll(peInfo.stringsByRva.values.take(60))

                                // Index recovered native/Go/Rust symbols for Search
                                val binName = pePath.substringAfterLast('/')
                                val targetPath = when {
                                    goAnalysis.isGoBinary -> "${binName}.go"
                                    rustAnalysis.isRustBinary -> "${binName}.rs"
                                    else -> "${binName}.cpp"
                                }
                                val kindStr = when {
                                    goAnalysis.isGoBinary -> "GO_FUNC"
                                    rustAnalysis.isRustBinary -> "RUST_FN"
                                    else -> "CPP_FUNC"
                                }
                                val symProv = if (pdbInfo != null || goAnalysis.functions.isNotEmpty()) {
                                    SourceProvenance.DECOMPILED_REPRESENTATION
                                } else {
                                    SourceProvenance.GENERATED_APPROXIMATION
                                }
                                funcs.take(400).forEach { fn ->
                                    if (platformSymbols.size < 2500) {
                                        platformSymbols.add(
                                            PlatformSymbolHint(
                                                name = fn.name.substringBefore('(').substringAfterLast("::").substringAfterLast('.'),
                                                qualifiedName = fn.name,
                                                kind = kindStr,
                                                virtualPath = targetPath,
                                                sourcePath = pePath,
                                                provenance = symProv,
                                                tags = "pe native ${peInfo.machineLabel} $pePath"
                                            )
                                        )
                                    }
                                }
                                rtti.take(80).forEach { cls ->
                                    platformSymbols.add(
                                        PlatformSymbolHint(
                                            name = cls.className.substringAfterLast("::"),
                                            qualifiedName = cls.className,
                                            kind = "CPP_CLASS",
                                            virtualPath = "C_C++ Recovered/${binName.substringBeforeLast('.')}.hpp",
                                            sourcePath = pePath,
                                            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                                            tags = "cpp rtti class ${cls.rttiScheme}"
                                        )
                                    )
                                }
                            }
                        }
                    }.onFailure { err ->
                        diagnostics.add("PE parse warning ($pePath): ${err.message ?: err::class.simpleName}")
                    }
                }

                // Index .NET (C#/F#/VB) classes & methods into searchable platform symbols
                dotNetAssemblies.forEach { asm ->
                    val dialect = DotNetDialectReconstructor.detectLanguage(asm.inspection)
                    val isUnityManagedDll = signals.hasUnityMono || signals.hasUnityIl2Cpp ||
                        asm.archivePath.contains("Data/Managed/", ignoreCase = true) ||
                        asm.archivePath.endsWith("Assembly-CSharp.dll", ignoreCase = true)
                    val asmName = asm.archivePath.substringAfterLast('/')
                    val rootFolder = when (dialect) {
                        DotNetDialectReconstructor.DotNetLanguage.FSHARP -> "App Source (F#)"
                        DotNetDialectReconstructor.DotNetLanguage.VISUAL_BASIC -> "App Source (VB)"
                        DotNetDialectReconstructor.DotNetLanguage.CSHARP -> "App Source (C#)"
                    }
                    asm.inspection.types.take(500).forEach { t ->
                        val unityClass = if (isUnityManagedDll) {
                            UnityScriptOrganizer.classifyWithDetails(
                                namespace = t.namespace,
                                name = t.name,
                                assemblyName = asmName,
                                methodNames = t.methods.map { it.name },
                                fieldNames = t.fields.map { it.name }
                            )
                        } else null
                        val safeSimple = UnityScriptOrganizer.safeFileName(t.name)
                        val nsSub = UnityScriptOrganizer.safeNamespacePath(t.namespace)
                        val vPath = if (unityClass != null) {
                            if (nsSub.isNotEmpty()) "Unity Scripts/${unityClass.category.folderName}/$nsSub/$safeSimple.${dialect.extension}"
                            else "Unity Scripts/${unityClass.category.folderName}/$safeSimple.${dialect.extension}"
                        } else {
                            val nsPath = if (t.namespace.isBlank()) "Global" else t.namespace
                            "$rootFolder/$nsPath/$safeSimple.${dialect.extension}"
                        }
                        val subTagStr = unityClass?.subTags?.joinToString(" ")?.lowercase().orEmpty()
                        val catStr = unityClass?.category?.folderName?.lowercase().orEmpty()
                        platformSymbols.add(
                            PlatformSymbolHint(
                                name = t.name,
                                qualifiedName = t.fullName,
                                kind = "CLASS",
                                virtualPath = vPath,
                                sourcePath = asm.archivePath,
                                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                                tags = "${dialect.label} dotnet class $catStr $subTagStr ${t.namespace} ${asm.archivePath}".trim()
                            )
                        )
                        t.methods.take(16).forEach { m ->
                            if (platformSymbols.size < 2500) {
                                platformSymbols.add(
                                    PlatformSymbolHint(
                                        name = m.name,
                                        qualifiedName = "${t.fullName}.${m.name}",
                                        kind = "METHOD",
                                        virtualPath = vPath,
                                        sourcePath = asm.archivePath,
                                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                                        tags = "${dialect.label} method $catStr $subTagStr ${t.name} ${m.returnType}".trim()
                                    )
                                )
                            }
                        }
                    }
                }

                // Parse Unity IL2CPP global-metadata.dat (up to 40 MB) to build categorized C# script tree & search symbols
                var unityIl2CppInput: ProjectStructureReconstructor.UnityIl2CppTreeInput? = null
                if (isZip) {
                    val metaEntry = mutableEntries.firstOrNull {
                        !it.isDirectory && it.path.endsWith("global-metadata.dat", ignoreCase = true)
                    }
                    if (metaEntry != null) {
                        onProgress(AnalysisProgress.Working("Restoring Unity IL2CPP", "Organizing scripts & Movement Index…", 0.60f))
                        runCatching {
                            val metaBytes = archiveReader.readEntryBounded(
                                localFile,
                                metaEntry.path,
                                com.example.core.engine.backends.UnityBackend.MAX_IL2CPP_METADATA_BYTES
                            ).bytes
                            val il2cppPath = mutableEntries.firstOrNull {
                                !it.isDirectory && it.path.endsWith("libil2cpp.so", ignoreCase = true)
                            }?.path
                            val elfBytes = il2cppPath?.let {
                                runCatching { archiveReader.readEntryBounded(localFile, it, 4 * 1024 * 1024).bytes }.getOrNull()
                            }
                            val report = Il2CppMetadataRestorer.restoreCached(
                                metadataBytes = metaBytes,
                                metadataPath = metaEntry.path,
                                nativeElfBytes = elfBytes,
                                maxTypesInDump = 600,
                                maxRestoredTypes = 8_000
                            )
                            if (report.ok) {
                                unityIl2CppInput = ProjectStructureReconstructor.UnityIl2CppTreeInput(
                                    metadataArchivePath = metaEntry.path,
                                    metadataSizeBytes = metaEntry.uncompressedSize.coerceAtLeast(metaBytes.size.toLong()),
                                    report = report
                                )
                                val classifiedTypes = report.restoredTypes.map { t ->
                                    t to UnityScriptOrganizer.classifyWithDetails(
                                        t.namespace, t.name, t.assemblyName,
                                        t.methods.map { it.name }, t.fields.map { it.name }
                                    )
                                }.sortedBy { it.second.category.priority }

                                classifiedTypes.take(1500).forEach { (t, clsRes) ->
                                    val cat = clsRes.category
                                    val safeName = UnityScriptOrganizer.safeFileName(t.name)
                                    val nsSub = UnityScriptOrganizer.safeNamespacePath(t.namespace)
                                    val vPath = if (nsSub.isNotEmpty()) {
                                        "Unity Scripts/${cat.folderName}/$nsSub/$safeName.cs"
                                    } else {
                                        "Unity Scripts/${cat.folderName}/$safeName.cs"
                                    }
                                    val subTagStr = clsRes.subTags.joinToString(" ").lowercase()
                                    if (platformSymbols.size < 3500) {
                                        platformSymbols.add(
                                            PlatformSymbolHint(
                                                name = t.name,
                                                qualifiedName = if (t.namespace.isNotBlank()) "${t.namespace}.${t.name}" else t.name,
                                                kind = "CLASS",
                                                virtualPath = vPath,
                                                sourcePath = metaEntry.path,
                                                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                                                tags = "unity il2cpp ${cat.folderName.lowercase()} $subTagStr ${t.assemblyName} ${t.namespace}".trim()
                                            )
                                        )
                                    }
                                    if (cat == UnityScriptOrganizer.ScriptCategory.MOVEMENT ||
                                        cat == UnityScriptOrganizer.ScriptCategory.NETWORKING ||
                                        cat == UnityScriptOrganizer.ScriptCategory.UI_MENUS ||
                                        cat == UnityScriptOrganizer.ScriptCategory.GAMEPLAY
                                    ) {
                                        t.methods.take(12).forEach { m ->
                                            if (platformSymbols.size < 4000) {
                                                platformSymbols.add(
                                                    PlatformSymbolHint(
                                                        name = m.name,
                                                        qualifiedName = "${t.name}.${m.name}",
                                                        kind = "METHOD",
                                                        virtualPath = vPath,
                                                        sourcePath = metaEntry.path,
                                                        provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                                                        tags = "unity il2cpp method ${cat.folderName.lowercase()} $subTagStr ${t.name}".trim()
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                                stringSamples.addAll(report.stringLiterals.take(120))
                                diagnostics.add("Unity IL2CPP v${report.version}: indexed ${report.typeCount} types (${report.restoredTypes.size} organized into Unity Scripts/).")
                            } else {
                                diagnostics.add("Unity IL2CPP metadata warning: ${report.error ?: "Unparseable"}")
                            }
                        }.onFailure { err ->
                            diagnostics.add("Unity IL2CPP parse warning: ${err.message ?: err::class.simpleName}")
                        }
                    }
                }

                // Index Flash ActionScript classes & Electron/Python/Lua files into platformSymbols
                swfInputs.forEach { swf ->
                    swf.parseResult.abcScripts.take(250).forEach { abc ->
                        val safePkg = abc.packageName.replace('.', '/').ifBlank { "default" }
                        val safeCls = abc.className.replace(SAFE_SYMBOL_CHARS_REGEX, "_")
                        platformSymbols.add(
                            PlatformSymbolHint(
                                name = abc.className,
                                qualifiedName = if (abc.packageName.isBlank()) abc.className else "${abc.packageName}.${abc.className}",
                                kind = "ACTIONSCRIPT",
                                virtualPath = "Flash (SWF)/Scripts/$safePkg/$safeCls.as",
                                sourcePath = swf.archivePath,
                                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                                tags = "flash swf actionscript as3"
                            )
                        )
                    }
                }

                // Inspect iOS .ipa bundle or standalone Mach-O binary
                var iosInput: ProjectStructureReconstructor.IosInspectionTreeInput? = null
                if (!isZip && iosParser.isMachOFile(localFile)) {
                    onProgress(AnalysisProgress.Working("Parsing Mach-O", "Reading Mach-O headers & symbols…", 0.62f))
                    runCatching {
                        val machO = iosParser.parseBoundedFile(localFile)
                        if (machO.isValidMachO) {
                            iosInput = ProjectStructureReconstructor.IosInspectionTreeInput(
                                mainBinaryArchivePath = localFile.name,
                                mainBinarySize = fileSize,
                                machO = machO,
                                plistInfo = null
                            )
                            stringSamples.addAll(machO.stringHints.take(50))
                            stringSamples.addAll(machO.linkedDylibs.take(20))
                        }
                    }
                } else if (isZip && signals.isIosIpa) {
                    onProgress(AnalysisProgress.Working("Inspecting IPA", "Decoding Info.plist & Mach-O…", 0.62f))
                    var plistInfo: PlistDecoder.PlistSummary? = null
                    val infoPlistPath = signals.ipaAppDir?.let { "${it}Info.plist" }
                        ?: signals.plistEntries.firstOrNull { it.path.endsWith("/Info.plist") }?.path
                    if (infoPlistPath != null) {
                        runCatching {
                            val pBytes = archiveReader.readEntryBounded(localFile, infoPlistPath, 256 * 1024).bytes
                            plistInfo = PlistDecoder.decode(pBytes)
                        }
                    }

                    val appDir = signals.ipaAppDir
                    val execName = plistInfo?.executableName?.takeIf { it.isNotBlank() }
                    val candidateBinEntry = when {
                        appDir != null && execName != null -> entries.firstOrNull { it.path == "$appDir$execName" }
                        appDir != null -> entries
                            .filter { !it.isDirectory && it.path.startsWith(appDir) && !it.path.removePrefix(appDir).contains('/') }
                            .filter { !it.path.contains('.') }
                            .maxByOrNull { it.uncompressedSize }
                        else -> null
                    }
                    var machORes: IosBinaryParser.MachOInspectionResult? = null
                    if (candidateBinEntry != null) {
                        runCatching {
                            val binBytes = archiveReader.readEntryBounded(localFile, candidateBinEntry.path, IosBinaryParser.MAX_MACHO_BYTES).bytes
                            val parsed = iosParser.parseBytes(binBytes)
                            if (parsed.isValidMachO) {
                                machORes = parsed
                                stringSamples.addAll(parsed.stringHints.take(50))
                                stringSamples.addAll(parsed.linkedDylibs.take(25))
                            }
                        }
                    }
                    iosInput = ProjectStructureReconstructor.IosInspectionTreeInput(
                        mainBinaryArchivePath = candidateBinEntry?.path,
                        mainBinarySize = candidateBinEntry?.uncompressedSize ?: 0L,
                        machO = machORes,
                        plistInfo = plistInfo
                    )
                }

                // Index iOS ObjC & Swift symbols into FTS4 hints
                iosInput?.machO?.let { m ->
                    m.objcClasses.take(250).forEach { cls ->
                        val safeName = cls.replace(IOS_SAFE_CHARS_REGEX, "_")
                        platformSymbols.add(
                            PlatformSymbolHint(
                                name = cls,
                                qualifiedName = cls,
                                kind = "CLASS",
                                virtualPath = "iOS Classes (ObjC)/$safeName.h",
                                sourcePath = iosInput?.mainBinaryArchivePath ?: localFile.name,
                                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                                tags = "ios objc class macho ${m.activeArchitecture}"
                            )
                        )
                    }
                    m.swiftSymbols.take(250).forEach { sym ->
                        val short = sym.substringBefore("  [").substringAfterLast('.').ifBlank { sym }
                        val mod = sym.substringBefore("  [").substringBefore('.').replace(IOS_SAFE_CHARS_REGEX, "_")
                        platformSymbols.add(
                            PlatformSymbolHint(
                                name = short,
                                qualifiedName = sym.substringBefore("  ["),
                                kind = "METHOD",
                                virtualPath = "iOS Modules (Swift)/$mod.swift",
                                sourcePath = iosInput?.mainBinaryArchivePath ?: localFile.name,
                                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                                tags = "ios swift macho ${m.activeArchitecture}"
                            )
                        )
                    }
                }

                val allClasses = ArrayList<DexClassSummary>(appClasses.size + fwClassesSample.size).apply {
                    addAll(appClasses)
                    addAll(fwClassesSample)
                }
                val afterIndexKb = ResourceManager.measureUsedHeapKb()
                val afterNativeStartKb = afterIndexKb
                val totalPssMb = ResourceManager.measureTotalPssMb()
                val afterNativeKb = ResourceManager.measureUsedHeapKb()
                if (diagnostics.isNotEmpty()) {
                    stringSamples.addAll(diagnostics.take(5))
                }

                val managedDotNetCount = dotNetAssemblies.count { it.inspection.isManagedDotNet }
                val nativePeCount = nativePeInputs.size
                val goBinaryCount = nativePeInputs.count { it.goAnalysis.isGoBinary }
                val rustBinaryCount = nativePeInputs.count { it.rustAnalysis.isRustBinary }
                val iosSwiftCount = iosInput?.machO?.swiftSymbols?.size ?: 0
                val iosObjcCount = iosInput?.machO?.objcClasses?.size ?: 0
                val flashScriptCount = swfInputs.sumOf { it.parseResult.abcScripts.size + it.parseResult.as12Scripts.size }
                val fileExt = localFile.extension.lowercase()

                onProgress(AnalysisProgress.Working("Detecting Stack", "Running language & framework fingerprints…", 0.78f))
                val langResult = languageDetector.detect(
                    signals = signals,
                    dexSummaries = dexSummaries,
                    stringSamples = stringSamples,
                    managedDotNetCount = managedDotNetCount,
                    nativePeCount = nativePeCount,
                    iosSwiftCount = iosSwiftCount,
                    iosObjcCount = iosObjcCount,
                    jvmClassCount = jvmClasses.size,
                    pythonCount = pythonCount,
                    pythonVersionLabel = pythonVersionLabel,
                    luaCount = luaCount,
                    luaVersionLabel = luaVersionLabel,
                    dotNetDialectLabels = dotNetDialectLabels,
                    flashScriptCount = flashScriptCount,
                    isAsar = asarInput != null,
                    goBinaryCount = goBinaryCount,
                    rustBinaryCount = rustBinaryCount,
                    isTauri = tauriInput != null,
                    wasmCount = wasmEntries.size
                )
                val fwResult = frameworkDetector.detect(
                    signals = signals,
                    dexSummaries = dexSummaries,
                    stringSamples = stringSamples,
                    managedDotNetCount = managedDotNetCount,
                    nativePeCount = nativePeCount,
                    iosLinkedDylibs = iosInput?.machO?.linkedDylibs.orEmpty(),
                    isIosMachO = iosInput?.machO?.isValidMachO == true,
                    jvmClassCount = jvmClasses.size,
                    pythonCount = pythonCount,
                    luaCount = luaCount,
                    dotNetDialectLabels = dotNetDialectLabels,
                    isSwf = swfInputs.isNotEmpty(),
                    isAsar = asarInput != null,
                    electronVersion = asarInput?.parseResult?.electronVersion,
                    goBinaryCount = goBinaryCount,
                    rustBinaryCount = rustBinaryCount,
                    fileExt = fileExt,
                    isTauri = tauriInput != null,
                    tauriVersionLabel = tauriInput?.parseResult?.tauriVersionLabel,
                    wasmCount = wasmEntries.size
                )

                onProgress(AnalysisProgress.Working("Reconstructing Tree", "Building developer-oriented layout…", 0.88f))
                val nodes = structureReconstructor.reconstruct(
                    projectId = projectId,
                    entries = mutableEntries,
                    dexClasses = allClasses,
                    signals = signals,
                    framework = fwResult,
                    dotNetAssemblies = dotNetAssemblies,
                    iosInput = iosInput,
                    jvmClasses = jvmClasses,
                    nativePeInputs = nativePeInputs,
                    swfInputs = swfInputs,
                    asarInput = asarInput,
                    tauriInput = tauriInput,
                    unityIl2CppInput = unityIl2CppInput
                )

                val confidence = confidenceAnalyzer.evaluate(signals, fwResult, dexSummaries, nodes)
                val pkgName = manifestInfo?.packageName
                    ?: tauriInput?.parseResult?.config?.identifier?.takeIf { it.isNotBlank() }
                    ?: iosInput?.plistInfo?.bundleId?.takeIf { it.isNotBlank() }
                    ?: asarInput?.parseResult?.packageName?.takeIf { it.isNotBlank() }
                    ?: dotNetAssemblies.firstOrNull { it.inspection.isManagedDotNet }?.inspection?.assemblyName?.takeIf { it.isNotBlank() }
                    ?: allClasses.firstOrNull { !it.isFrameworkCode }?.packageName
                    ?: jvmClasses.firstOrNull { !it.isFrameworkCode }?.packageName?.takeIf { it.isNotBlank() }
                    ?: localFile.nameWithoutExtension
                val verName = manifestInfo?.versionName
                    ?: tauriInput?.parseResult?.config?.version?.takeIf { it.isNotBlank() }
                    ?: iosInput?.plistInfo?.shortVersion?.takeIf { it.isNotBlank() }
                    ?: asarInput?.parseResult?.packageVersion?.takeIf { it.isNotBlank() }
                    ?: dotNetAssemblies.firstOrNull { it.inspection.isManagedDotNet }?.inspection?.assemblyVersion?.takeIf { it.isNotBlank() }
                    ?: "—"

                val metaJson = json.encodeToString(
                    ProjectMetaSnapshot(
                        projectId = projectId,
                        name = displayName,
                        packageName = pkgName,
                        versionName = verName,
                        sha256 = sha,
                        fileSizeBytes = fileSize,
                        primaryLanguage = langResult.primaryLanguage,
                        languageScores = langResult.scores,
                        primaryFramework = fwResult.primaryFramework,
                        detectedFrameworks = fwResult.detectedFrameworks,
                        isUnityIl2Cpp = fwResult.isIl2Cpp,
                        dexFiles = dexSummaries,
                        abis = signals.abis,
                        manifestPermissions = manifestInfo?.permissions.orEmpty() + iosInput?.plistInfo?.permissions.orEmpty(),
                        confidence = confidence,
                        corpusVersion = corpusManager.loadCorpusIfNeeded().corpusVersion,
                        evidence = (langResult.evidence + fwResult.evidence).distinct()
                    )
                )

                val endMs = System.currentTimeMillis()
                val afterKb = ResourceManager.measureUsedHeapKb()

                val benchmark = BenchmarkResult(
                    timestampMs = endMs,
                    idleHeapMb = idleHeapKb / 1024.0,
                    archiveInspectionDeltaMb = ((afterArchiveKb - idleHeapKb).coerceAtLeast(0L)) / 1024.0,
                    dexIndexingDeltaMb = ((afterIndexKb - afterArchiveKb).coerceAtLeast(0L)) / 1024.0,
                    classDecompilationDeltaMb = 0.0,
                    exportStreamDeltaMb = 0.0,
                    nativeInspectionDeltaMb = ((afterNativeKb - afterNativeStartKb).coerceAtLeast(0L)) / 1024.0,
                    postOperationRecoveredMb = ((afterIndexKb - afterKb).coerceAtLeast(0L)) / 1024.0,
                    totalPssMb = totalPssMb,
                    durationMs = endMs - startMs,
                    notes = buildString {
                        append("Measured on ${dexSummaries.size} DEX file(s), ${entries.size} entries")
                        if (dotNetAssemblies.isNotEmpty()) append(", ${dotNetAssemblies.size} PE binary")
                        if (iosInput != null) append(", iOS bundle")
                        if (diagnostics.isNotEmpty()) append(". Warnings: ${diagnostics.size}.")
                    }
                )

                onProgress(AnalysisProgress.Working("Persisting Index", "Saving project & SQLite FTS4 symbols…", 0.96f))
                AnalysisBundle(
                    projectId = projectId,
                    displayName = displayName,
                    packageName = pkgName,
                    versionName = verName,
                    workspacePath = localFile.absolutePath,
                    sha256 = sha,
                    fileSizeBytes = fileSize,
                    primaryLanguage = langResult.primaryLanguage,
                    primaryFramework = fwResult.primaryFramework,
                    detectedFrameworks = fwResult.detectedFrameworks,
                    dexSummaries = dexSummaries,
                    dexClasses = allClasses,
                    nodes = nodes,
                    confidence = confidence,
                    metadataJson = metaJson,
                    entryCount = entries.size,
                    assetCount = signals.assets.size,
                    nativeLibCount = signals.nativeLibs.size,
                    manifestSummary = manifestInfo,
                    benchmark = benchmark,
                    memberHints = collectedMemberHints,
                    platformSymbols = platformSymbols
                )
            }
        } catch (ce: CancellationException) {
            File(projectDir, "dex_cache").deleteRecursively()
            if (deleteDirOnFailure) projectDir.deleteRecursively()
            throw ce
        } catch (t: Throwable) {
            if (deleteDirOnFailure) projectDir.deleteRecursively()
            throw t
        }
    }

    /**
     * Runs a focused benchmark measuring lazy class reconstruction and bounded export memory deltas.
     */
    suspend fun runSelfMemoryBenchmark(
        workspaceFile: File,
        tempDexDir: File,
        sampleNode: ReconstructedNode?,
        sampleClass: DexClassSummary?,
        metadataJson: String
    ): BenchmarkResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val idleKb = ResourceManager.measureUsedHeapKb()

        val archEntries = if (archiveReader.isZipArchive(workspaceFile)) {
            archiveReader.listEntriesLazily(workspaceFile)
        } else emptyList()
        val afterArchKb = ResourceManager.measureUsedHeapKb()

        var decompDeltaKb = 0L
        if (sampleNode != null) {
            val preDecomp = ResourceManager.measureUsedHeapKb()
            backendManager.reconstructNode(
                workspaceArchive = workspaceFile,
                tempDexDir = tempDexDir,
                node = sampleNode,
                classSummary = sampleClass,
                requestedBackend = BackendType.SMALI,
                projectMetaJson = metadataJson
            )
            decompDeltaKb = (ResourceManager.measureUsedHeapKb() - preDecomp).coerceAtLeast(0L)
        }

        val preExport = ResourceManager.measureUsedHeapKb()
        val sink = object : java.io.OutputStream() {
            override fun write(b: Int) {}
            override fun write(b: ByteArray, off: Int, len: Int) {}
        }
        exporter.exportProjectZip(
            sourceFile = workspaceFile,
            projectName = workspaceFile.name,
            nodes = sampleNode?.let { listOf(it) }.orEmpty(),
            metadataJson = metadataJson,
            outputStream = sink,
            renderNodeContent = { n ->
                backendManager.reconstructNode(workspaceFile, tempDexDir, n, sampleClass, BackendType.RAW_INFO, metadataJson)
            },
            onProgress = { _, _, _ -> }
        )
        val exportDeltaKb = (ResourceManager.measureUsedHeapKb() - preExport).coerceAtLeast(0L)
        val endKb = ResourceManager.measureUsedHeapKb()

        BenchmarkResult(
            timestampMs = System.currentTimeMillis(),
            idleHeapMb = idleKb / 1024.0,
            archiveInspectionDeltaMb = ((afterArchKb - idleKb).coerceAtLeast(0L)) / 1024.0,
            dexIndexingDeltaMb = 0.0,
            classDecompilationDeltaMb = decompDeltaKb / 1024.0,
            exportStreamDeltaMb = exportDeltaKb / 1024.0,
            postOperationRecoveredMb = ((preExport - endKb).coerceAtLeast(0L)) / 1024.0,
            durationMs = System.currentTimeMillis() - startMs,
            notes = "Live device measurement (${archEntries.size} ZIP entries; bounded streaming sink)."
        )
    }

    @kotlinx.serialization.Serializable
    private data class ProjectMetaSnapshot(
        val projectId: String,
        val name: String,
        val packageName: String,
        val versionName: String,
        val sha256: String,
        val fileSizeBytes: Long,
        val primaryLanguage: String,
        val languageScores: Map<String, Float>,
        val primaryFramework: String,
        val detectedFrameworks: List<String>,
        val isUnityIl2Cpp: Boolean?,
        val dexFiles: List<DexIndexSummary>,
        val abis: List<String>,
        val manifestPermissions: List<String>,
        val confidence: ConfidenceReport,
        val corpusVersion: String,
        val evidence: List<String>
    )

    private fun loadCompanionPdbForEngine(
        workspaceFile: File,
        isZip: Boolean,
        entries: List<ArchiveEntryMeta>,
        pePath: String,
        peInfo: com.example.core.engine.pe.PeBinaryAnalyzer.PeBinaryInfo
    ): com.example.core.engine.pe.PdbReader.PdbInfo? {
        val candidates = buildList {
            peInfo.debugPdb?.pdbPath?.takeIf { it.isNotBlank() }?.let { add(it.replace('\\', '/').substringAfterLast('/')) }
            add("${pePath.substringBeforeLast('.').substringAfterLast('/')}.pdb")
        }.distinct()

        return if (isZip) {
            val pdbEntry = entries.firstOrNull { entry ->
                !entry.isDirectory && entry.path.endsWith(".pdb", ignoreCase = true) &&
                    candidates.any { cand -> entry.path.endsWith(cand, ignoreCase = true) }
            } ?: entries.firstOrNull { !it.isDirectory && it.path.endsWith(".pdb", ignoreCase = true) }
            if (pdbEntry != null) {
                val read = archiveReader.readEntryBounded(workspaceFile, pdbEntry.path, 12 * 1024 * 1024)
                com.example.core.engine.pe.PdbReader.parse(read.bytes, peInfo)
            } else null
        } else {
            val parent = workspaceFile.parentFile ?: return null
            val pdbFile = candidates.firstNotNullOfOrNull { name ->
                File(parent, name).takeIf { it.exists() && it.isFile && it.length() <= 16L * 1024 * 1024 }
            } ?: return null
            com.example.core.engine.pe.PdbReader.parse(pdbFile.readBytes(), peInfo)
        }
    }

    companion object {
        private const val MAX_DEX_FILES_INDEXED = 24
        private const val MAX_CLASSES_PER_DEX_BUDGET = 12_000
        private const val MAX_APP_CLASSES_RETAINED = 8_000
        private const val MAX_FW_CLASSES_RETAINED = 300
        private const val MAX_MEMBER_HINTS_PER_DEX = 700
        private const val MAX_TOTAL_MEMBER_HINTS = 3_500

        private val SAFE_FILE_NAME_REGEX = Regex("""[^A-Za-z0-9._-]""")
        private val CLASSES_DEX_REGEX = Regex("""^classes\d*\.dex$""")
        private val DOTNET_BAD_CHARS_REGEX = Regex("""[<>`:/*?\\]""")
        private val SAFE_SYMBOL_CHARS_REGEX = Regex("""[^A-Za-z0-9_$-]""")
        private val IOS_SAFE_CHARS_REGEX = Regex("""[^A-Za-z0-9_.$]""")
    }
}
