package com.example.core.engine

import android.content.Context
import android.net.Uri
import com.example.core.security.SentinelGuard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class SentinelDetectedException(
    message: String = SentinelGuard.REFUSAL_MESSAGE,
    val detail: String = ""
) : SecurityException(message)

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
        val memberHints: List<DexBinaryParser.MemberSymbolHint> = emptyList()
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
        val safeName = displayName.replace(Regex("""[^A-Za-z0-9._-]"""), "_").ifBlank { "archive.apk" }
        val targetFile = File(projectDir, safeName)
        val jobContext = currentCoroutineContext()

        try {
            onProgress(AnalysisProgress.Working("Streaming Archive", "Copying $safeName via 8 KB buffer…", 0.10f))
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
     * Analyzes a local file directly (e.g., ByteLab's own APK for self-inspection or unit tests).
     * Never copies the file unnecessarily if it's already readable on disk.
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

                // Enforce independent self-decompilation sentinel check BEFORE any indexing
                onProgress(AnalysisProgress.Working("Sentinel Check", "Verifying target is not ByteLab…", 0.14f))
                val sentinel = SentinelGuard.scanFile(localFile)
                if (sentinel.detected) {
                    tempDexDir.deleteRecursively()
                    if (deleteDirOnFailure) projectDir.deleteRecursively()
                    val scanner = if (sentinel.usedNativeScanner) "native" else "kotlin"
                    throw SentinelDetectedException(
                        message = SentinelGuard.REFUSAL_MESSAGE,
                        detail = "Matched via $scanner (${sentinel.matchedLocation})"
                    )
                }

                jobContext.ensureActive()
                val fileSize = precomputedSize ?: localFile.length()
                onProgress(AnalysisProgress.Working("Hashing Archive", "Streaming SHA-256…", 0.18f))
                val sha = precomputedSha ?: archiveReader.hashFileStreaming(localFile, isCancelled = { !jobContext.isActive })

                jobContext.ensureActive()
                val entries = if (archiveReader.isZipArchive(localFile)) {
                    onProgress(AnalysisProgress.Working("Inspecting ZIP", "Reading central directory lazily…", 0.28f))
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

                val signals = metadataAnalyzer.summarizeArchive(entries)
                var manifestInfo: AxmlDecoder.ManifestInfo? = null
                val diagnostics = ArrayList<String>()
                if (signals.hasManifest && archiveReader.isZipArchive(localFile)) {
                    runCatching {
                        val mfRead = archiveReader.readEntryBounded(localFile, "AndroidManifest.xml", 128 * 1024)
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

                if (localFile.name.endsWith(".dex") && !archiveReader.isZipArchive(localFile)) {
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
                }
                dexParser.releaseCachedDex()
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

            onProgress(AnalysisProgress.Working("Detecting Stack", "Running language & framework fingerprints…", 0.78f))
            val langResult = languageDetector.detect(signals, dexSummaries, stringSamples)
            val fwResult = frameworkDetector.detect(signals, dexSummaries, stringSamples)

            onProgress(AnalysisProgress.Working("Reconstructing Tree", "Building developer-oriented layout…", 0.88f))
            val nodes = structureReconstructor.reconstruct(
                projectId = projectId,
                entries = entries,
                dexClasses = allClasses,
                signals = signals,
                framework = fwResult
            )

            val confidence = confidenceAnalyzer.evaluate(signals, fwResult, dexSummaries, nodes)
            val pkgName = manifestInfo?.packageName
                ?: allClasses.firstOrNull { !it.isFrameworkCode }?.packageName
                ?: "unknown.package"
            val verName = manifestInfo?.versionName ?: "—"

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
                    manifestPermissions = manifestInfo?.permissions.orEmpty(),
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
                    append("Measured on ${dexSummaries.size} DEX file(s), ${entries.size} archive entries.")
                    if (diagnostics.isNotEmpty()) append(" Warnings: ${diagnostics.size}.")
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
                memberHints = collectedMemberHints
            )
            }
        } catch (ce: CancellationException) {
            File(projectDir, "dex_cache").deleteRecursively()
            if (deleteDirOnFailure) projectDir.deleteRecursively()
            throw ce
        } catch (se: SentinelDetectedException) {
            File(projectDir, "dex_cache").deleteRecursively()
            if (deleteDirOnFailure) projectDir.deleteRecursively()
            throw se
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

    companion object {
        private const val MAX_DEX_FILES_INDEXED = 24
        private const val MAX_CLASSES_PER_DEX_BUDGET = 12_000
        private const val MAX_APP_CLASSES_RETAINED = 8_000
        private const val MAX_FW_CLASSES_RETAINED = 300
        private const val MAX_MEMBER_HINTS_PER_DEX = 700
        private const val MAX_TOTAL_MEMBER_HINTS = 3_500
    }
}
