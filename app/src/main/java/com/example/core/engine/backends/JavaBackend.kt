package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexBinaryParser
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import jadx.api.JadxArgs
import jadx.api.JadxDecompiler
import java.io.File
import java.lang.reflect.Modifier

/**
 * Lazy DEX-to-Java decompiler backend powered by JADX (jadx-core + jadx-dex-input).
 * Enforces single active decompiler instance, multidex lookup, safe close, and explicit
 * labeling whenever falling back to a structural dexlib2 stub.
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
        var javaCode: String? = null
        var usedRealJadx = false
        var matchedDexName = primaryDexName

        for (dexFile in candidateDexFiles) {
            val attempt = runCatching {
                val decompiler = getOrOpenDecompiler(dexFile)
                val matched = decompiler.classesWithInners.firstOrNull { cls ->
                    cls.fullName == targetBinaryName ||
                        cls.rawName == targetBinaryName ||
                        cls.fullName.endsWith(".$targetBinaryName")
                }
                if (matched != null) {
                    matchedDexName = dexFile.name
                    matched.code
                } else null
            }
            if (attempt.isSuccess) {
                val code = attempt.getOrNull()
                if (!code.isNullOrBlank()) {
                    javaCode = code
                    usedRealJadx = true
                    notes.add("Decompiled via JADX 1.5.6 ($matchedDexName, single-instance, skipResources=true).")
                    break
                }
            } else {
                val err = attempt.exceptionOrNull()
                notes.add("JADX error on ${dexFile.name}: ${err?.javaClass?.simpleName}: ${err?.message?.take(90)}")
                releaseDecompiler()
            }
        }

        if (!usedRealJadx) {
            notes.add("STUB FALLBACK: JADX did not return body bytecode; displaying structural dexlib2 outline instead.")
            val fallbackFile = candidateDexFiles.firstOrNull() ?: File(tempDexDir, primaryDexName)
            javaCode = buildStructuralFallback(fallbackFile, classSummary, targetBinaryName)
        }

        notes.add("Original comments, local variable names, and exact formatting are stripped during compilation.")
        val header = buildString {
            appendLine("// ByteLab JavaBackend — ${if (usedRealJadx) "DECOMPILED VIA JADX (not original source)" else "STRUCTURAL FALLBACK STUB (JADX unavailable)"}")
            appendLine("// Target: $targetBinaryName ($matchedDexName)")
            appendLine()
        }

        val full = header + javaCode.orEmpty()
        val maxChars = 180_000
        val truncated = full.length > maxChars

        return ReconstructionOutput(
            backend = type,
            title = "$targetBinaryName.java",
            virtualPath = node.virtualPath,
            content = if (truncated) full.take(maxChars) + "\n// ... truncated to stay within viewer memory budget ..." else full,
            provenance = if (usedRealJadx) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.GENERATED_APPROXIMATION,
            confidence = if (usedRealJadx) 0.85f else 0.48f,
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
            isFallbackStub = !usedRealJadx
        )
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

        // Include other already-extracted multidex shards for resilient lookup
        tempDexDir.listFiles { f -> f.isFile && f.name.endsWith(".dex") }
            ?.sortedBy { it.name }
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
            threadsCount = resourceManager.memoryState.value.maxConcurrency.coerceIn(1, 2)
            isUseImports = true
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
        val pkg = binaryName.substringBeforeLast('.', "")
        val simple = binaryName.substringAfterLast('.')

        return buildString {
            if (pkg.isNotEmpty()) appendLine("package $pkg;\n")
            if (classDef != null) {
                val mods = formatAccess(classDef.accessFlags)
                val kind = when {
                    (classDef.accessFlags and 0x200) != 0 -> "interface"
                    (classDef.accessFlags and 0x4000) != 0 -> "enum"
                    else -> "class"
                }
                val superCls = classDef.superclass
                    ?.takeIf { it != "Ljava/lang/Object;" && kind == "class" }
                    ?.let { " extends ${DexBinaryParser.descriptorToBinaryName(it)}" }
                    .orEmpty()
                val ifaces = if (classDef.interfaces.isNotEmpty()) {
                    " implements " + classDef.interfaces.joinToString(", ") {
                        DexBinaryParser.descriptorToBinaryName(it)
                    }
                } else ""
                appendLine("$mods$kind $simple$superCls$ifaces {")
                if (classDef.fields.any()) {
                    appendLine()
                    classDef.fields.take(120).forEach { f ->
                        appendLine("    ${formatAccess(f.accessFlags)}${prettyType(f.type)} ${f.name};")
                    }
                }
                if (classDef.methods.any()) {
                    appendLine()
                    classDef.methods.take(180).forEach { m ->
                        val params = m.parameters.mapIndexed { idx, p ->
                            "${prettyType(p.type)} ${p.name ?: "p$idx"}"
                        }.joinToString(", ")
                        appendLine("    ${formatAccess(m.accessFlags)}${prettyType(m.returnType)} ${m.name}($params) {")
                        val instrCount = m.implementation?.instructions?.count() ?: 0
                        appendLine("        // Structural stub only ($instrCount Dalvik ops — inspect Smali tab)")
                        appendLine("    }")
                    }
                }
                appendLine("}")
            } else {
                appendLine("// Unable to locate $descriptor inside ${dexFile.name}")
            }
        }
    }

    private fun formatAccess(flags: Int): String {
        val parts = ArrayList<String>(4)
        if (Modifier.isPublic(flags)) parts.add("public")
        else if (Modifier.isPrivate(flags)) parts.add("private")
        else if (Modifier.isProtected(flags)) parts.add("protected")
        if (Modifier.isAbstract(flags) && (flags and 0x200) == 0) parts.add("abstract")
        if (Modifier.isStatic(flags)) parts.add("static")
        if (Modifier.isFinal(flags)) parts.add("final")
        return if (parts.isEmpty()) "" else parts.joinToString(" ") + " "
    }

    private fun prettyType(desc: String): String = when (desc) {
        "V" -> "void"
        "Z" -> "boolean"
        "B" -> "byte"
        "S" -> "short"
        "C" -> "char"
        "I" -> "int"
        "J" -> "long"
        "F" -> "float"
        "D" -> "double"
        else -> when {
            desc.startsWith("[") -> prettyType(desc.substring(1)) + "[]"
            desc.startsWith("L") -> DexBinaryParser.descriptorToBinaryName(desc).substringAfterLast('.')
            else -> desc
        }
    }
}
