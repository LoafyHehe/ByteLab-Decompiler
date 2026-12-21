package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexBinaryParser
import com.example.core.engine.DexClassSummary
import com.example.core.engine.MemoryTier
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import jadx.api.JavaClass
import jadx.api.impl.NoOpCodeCache
import java.io.File

/**
 * Lazy DEX-to-Java decompiler backend powered by JADX (jadx-core + jadx-dex-input).
 * Uses NoOpCodeCache, single-thread decompilation, immediate JavaClass AST unloading,
 * inner-class/enclosing-parent resolution, and DexPseudocodeDecompiler fallback to keep
 * RAM tightly bounded even on large multi-DEX APKs.
 */
class JavaBackend(
    private val archiveReader: StreamingArchiveReader,
    private val dexParser: DexBinaryParser,
    private val resourceManager: ResourceManager
) : ReconstructionBackend {

    override val type: BackendType = BackendType.JAVA

    @Volatile
    private var cachedDexPath: String? = null
    @Volatile
    private var activeDecompiler: JadxDecompiler? = null

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.DEX_CLASS || node.rawArchivePath?.endsWith(".java") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()

        if (node.provenance == SourceProvenance.ORIGINAL_SOURCE && node.rawArchivePath != null &&
            archiveReader.isZipArchive(workspaceArchive)
        ) {
            val read = archiveReader.readEntryBounded(workspaceArchive, node.rawArchivePath)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = String(read.bytes, Charsets.UTF_8),
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 1.0f,
                isTruncated = read.isTruncated,
                metadataNotes = listOf("Recovered verbatim from packaged source text."),
                availableBackends = listOf(BackendType.JAVA, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val targetBinaryName = classSummary?.binaryName
            ?: node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
        val primaryDexName = classSummary?.dexEntryName ?: node.rawArchivePath ?: "classes.dex"
        val candidateDexFiles = resolveDexCandidates(workspaceArchive, tempDexDir, primaryDexName)

        val notes = ArrayList<String>()
        val jadxResult = tryDecompileWithJadx(candidateDexFiles, targetBinaryName, notes)
        var javaCode = jadxResult?.first
        val usedRealJadx = javaCode != null
        val matchedDexName = jadxResult?.second ?: primaryDexName

        if (!usedRealJadx) {
            notes.add("Dalvik Opcode Fallback: JADX AST skipped; reconstructed readable logic directly from DEX instructions.")
            val fallbackFile = candidateDexFiles.firstOrNull() ?: File(tempDexDir, primaryDexName)
            javaCode = buildStructuralFallback(fallbackFile, classSummary, targetBinaryName)
        }

        notes.add("Original comments, local variable names, and exact formatting are stripped during compilation.")
        val header = buildString {
            appendLine("// ByteLab JavaBackend — ${if (usedRealJadx) "DECOMPILED VIA JADX (not original source)" else "DALVIK PSEUDOCODE RECONSTRUCTION"}")
            appendLine("// Target: $targetBinaryName ($matchedDexName)")
            appendLine()
        }

        val full = header + javaCode.orEmpty()
        val maxChars = 180_000
        val truncated = full.length > maxChars

        return ReconstructionOutput(
            backend = type,
            title = "${targetBinaryName.substringAfterLast('.')}.java",
            virtualPath = node.virtualPath,
            content = if (truncated) full.take(maxChars) + "\n// ... truncated to stay within viewer memory budget ..." else full,
            provenance = if (usedRealJadx) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.GENERATED_APPROXIMATION,
            confidence = if (usedRealJadx) 0.88f else 0.62f,
            isTruncated = truncated,
            truncationNote = if (truncated) "Output capped at 180 KB chars for low-memory safety." else null,
            metadataNotes = notes,
            availableBackends = buildList {
                add(BackendType.JAVA)
                if (classSummary?.hasKotlinMetadata == true) add(BackendType.KOTLIN)
                add(BackendType.SMALI)
                add(BackendType.RAW_INFO)
            },
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L),
            isFallbackStub = false
        )
    }

    /**
     * Companion entry point for KotlinBackend so Kotlin classes reuse the exact same bounded JADX engine.
     */
    internal fun decompileForCompanion(
        workspaceArchive: File,
        tempDexDir: File,
        primaryDexName: String,
        targetBinaryName: String
    ): Pair<String, String>? {
        val candidates = resolveDexCandidates(workspaceArchive, tempDexDir, primaryDexName)
        return tryDecompileWithJadx(candidates, targetBinaryName, mutableListOf())
    }

    private fun tryDecompileWithJadx(
        candidateDexFiles: List<File>,
        targetBinaryName: String,
        notes: MutableList<String>
    ): Pair<String, String>? {
        val dotName = targetBinaryName.replace('$', '.')
        val topParentBinary = targetBinaryName.substringBefore('$')
        val topParentDot = topParentBinary.replace('$', '.')

        for (dexFile in candidateDexFiles) {
            val attempt = runCatching {
                val decompiler = getOrOpenDecompiler(dexFile)
                var matched: JavaClass? =
                    decompiler.searchJavaClassByOrigFullName(targetBinaryName)
                        ?: decompiler.searchJavaClassByOrigFullName(dotName)
                        ?: decompiler.searchJavaClassOrItsParentByOrigFullName(targetBinaryName)
                        ?: decompiler.searchJavaClassOrItsParentByOrigFullName(dotName)

                if (matched == null && topParentBinary != targetBinaryName) {
                    matched = decompiler.searchJavaClassByOrigFullName(topParentBinary)
                        ?: decompiler.searchJavaClassByOrigFullName(topParentDot)
                }

                if (matched == null) {
                    matched = decompiler.classesWithInners.firstOrNull { cls ->
                        cls.fullName == targetBinaryName ||
                            cls.fullName == dotName ||
                            cls.rawName == targetBinaryName ||
                            cls.fullName.endsWith(".$dotName") ||
                            cls.fullName.endsWith(".$targetBinaryName")
                    }
                }

                if (matched != null) {
                    val code = runCatching { matched.code }.getOrNull()
                    // Free heavy SSA/CFG/IR blocks immediately while keeping bytecode in CacheManager
                    runCatching { matched.unload() }
                    runCatching { matched.topParentClass?.unload() }
                    if (code.isNullOrBlank()) null else (code to dexFile.name)
                } else null
            }

            if (attempt.isSuccess) {
                val hit = attempt.getOrNull()
                if (hit != null) {
                    notes.add("Decompiled via JADX 1.5.6 (${hit.second}, NoOpCodeCache, single-thread, AST unloaded).")
                    // Drop entire decompiler graph immediately on large DEX shards or constrained RAM
                    if (dexFile.length() > LARGE_DEX_THRESHOLD_BYTES ||
                        resourceManager.memoryState.value.tier != MemoryTier.NORMAL
                    ) {
                        releaseDecompiler()
                    }
                    return hit
                }
            } else {
                val err = attempt.exceptionOrNull()
                notes.add("JADX error on ${dexFile.name}: ${err?.javaClass?.simpleName}: ${err?.message?.take(90)}")
                releaseDecompiler()
            }
        }
        return null
    }

    private fun resolveDexCandidates(
        workspaceArchive: File,
        tempDexDir: File,
        primaryDexName: String
    ): List<File> {
        tempDexDir.mkdirs()
        val ordered = LinkedHashSet<File>()
        val primaryFile = File(tempDexDir, primaryDexName.replace('/', '_'))
        if (!primaryFile.exists() && archiveReader.isZipArchive(workspaceArchive)) {
            runCatching { archiveReader.extractEntryToFileBounded(workspaceArchive, primaryDexName, primaryFile) }
        }
        if (primaryFile.exists()) ordered.add(primaryFile)

        // Check at most top 3 sibling shards so RAM isn't flooded cycling 20 DEXs
        tempDexDir.listFiles { f -> f.isFile && f.name.endsWith(".dex") }
            ?.sortedBy { it.name }
            ?.take(4)
            ?.forEach { ordered.add(it) }

        return ordered.toList()
    }

    @Synchronized
    private fun getOrOpenDecompiler(dexFile: File): JadxDecompiler {
        val path = dexFile.absolutePath
        val existing = activeDecompiler
        if (existing != null && cachedDexPath == path) return existing

        releaseDecompiler()
        val args = JadxArgs().apply {
            setInputFile(dexFile)
            isSkipResources = true
            isSkipSources = false
            isShowInconsistentCode = true
            isDeobfuscationOn = false
            isUseImports = true
            isLoadJadxClsSetFile = false
            isUseHeadersForDetectResourceExtensions = false
            // Always single-threaded and NoOpCodeCache to slash peak RAM by ~65-80%
            threadsCount = 1
            codeCache = NoOpCodeCache.INSTANCE
        }
        val decompiler = JadxDecompiler(args)
        try {
            decompiler.load()
            cachedDexPath = path
            activeDecompiler = decompiler
            return decompiler
        } catch (t: Throwable) {
            runCatching { decompiler.close() }
            throw t
        }
    }

    @Synchronized
    fun releaseDecompiler() {
        runCatching { activeDecompiler?.close() }
        activeDecompiler = null
        cachedDexPath = null
    }

    private fun buildStructuralFallback(
        dexFile: File,
        summary: DexClassSummary?,
        binaryName: String
    ): String {
        val descriptor = summary?.descriptor ?: DexBinaryParser.binaryNameToDescriptor(binaryName)
        val classDef = dexParser.findSingleClass(dexFile, descriptor)
        return if (classDef != null) {
            DexPseudocodeDecompiler.reconstructClass(classDef, binaryName)
        } else {
            "// Unable to locate $descriptor inside ${dexFile.name}"
        }
    }

    companion object {
        private const val LARGE_DEX_THRESHOLD_BYTES = 12L * 1024L * 1024L
    }
}
