package com.example.core.engine.backends

import com.android.tools.smali.baksmali.Adaptors.ClassDefinition
import com.android.tools.smali.baksmali.BaksmaliOptions
import com.android.tools.smali.baksmali.formatter.BaksmaliWriter
import com.example.core.engine.BackendType
import com.example.core.engine.DexBinaryParser
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File
import java.io.StringWriter

/**
 * Low-level Smali disassembly backend powered by com.android.tools.smali:smali-baksmali.
 * Supports multidex lookup, annotation/register summary headers, and bounded lazy output.
 */
class SmaliBackend(
    private val archiveReader: StreamingArchiveReader,
    private val dexParser: DexBinaryParser
) : ReconstructionBackend {

    override val type: BackendType = BackendType.SMALI

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.DEX_CLASS

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()

        val primaryDex = classSummary?.dexEntryName ?: node.rawArchivePath ?: "classes.dex"
        val descriptor = classSummary?.descriptor
            ?: DexBinaryParser.binaryNameToDescriptor(
                node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
            )
        val simple = DexBinaryParser.descriptorToBinaryName(descriptor).substringAfterLast('.')

        tempDexDir.mkdirs()
        val candidates = LinkedHashSet<File>()
        val primaryFile = File(tempDexDir, primaryDex.replace('/', '_'))
        if (!primaryFile.exists() && archiveReader.isZipArchive(workspaceArchive)) {
            runCatching { archiveReader.extractEntryToFileBounded(workspaceArchive, primaryDex, primaryFile) }
        }
        if (primaryFile.exists()) candidates.add(primaryFile)
        tempDexDir.listFiles { f -> f.isFile && f.name.endsWith(".dex") }?.sortedBy { it.name }?.forEach { candidates.add(it) }

        var matchedDex = primaryDex
        var classDef = null as com.android.tools.smali.dexlib2.iface.ClassDef?
        for (dexFile in candidates) {
            val found = dexParser.findSingleClass(dexFile, descriptor)
            if (found != null) {
                classDef = found
                matchedDex = dexFile.name
                break
            }
        }

        if (classDef == null) {
            return ReconstructionOutput(
                backend = type,
                title = "$simple.smali",
                virtualPath = node.virtualPath,
                content = "# Unable to locate $descriptor across ${candidates.size} DEX shard(s).",
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                confidence = 0.2f,
                availableBackends = listOf(BackendType.SMALI, BackendType.JAVA),
                durationMs = System.currentTimeMillis() - startMs,
                isFallbackStub = true
            )
        }

        val methodCount = classDef.methods.count()
        val fieldCount = classDef.fields.count()
        val annCount = classDef.annotations.count()
        val maxRegs = classDef.methods.mapNotNull { it.implementation?.registerCount }.maxOrNull() ?: 0

        val smaliText = runCatching {
            val options = BaksmaliOptions().apply {
                localsDirective = true
                parameterRegisters = true
                sequentialLabels = true
                debugInfo = true
                codeOffsets = true
            }
            val stringWriter = StringWriter(8192)
            BaksmaliWriter(stringWriter).use { writer ->
                ClassDefinition(options, classDef).writeTo(writer)
            }
            stringWriter.toString()
        }.getOrElse { ex ->
            "# Baksmali error: ${ex.javaClass.simpleName}: ${ex.message}"
        }

        val maxChars = 180_000
        val truncated = smaliText.length > maxChars
        val header = buildString {
            appendLine("# ByteLab SmaliBackend — Dalvik bytecode disassembly (baksmali 3.0.10)")
            appendLine("# Source DEX : $matchedDex")
            appendLine("# Summary    : $fieldCount fields • $methodCount methods • $annCount annotations • max $maxRegs registers")
            appendLine()
        }

        return ReconstructionOutput(
            backend = type,
            title = "$simple.smali",
            virtualPath = node.virtualPath,
            content = header + if (truncated) smaliText.take(maxChars) + "\n# ... truncated ..." else smaliText,
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            confidence = 0.96f,
            isTruncated = truncated,
            truncationNote = if (truncated) "Smali view capped at 180 KB chars for low-memory safety." else null,
            metadataNotes = listOf(
                "Exact Dalvik instructions, registers, annotations, fields, and methods from $matchedDex."
            ),
            availableBackends = buildList {
                add(BackendType.SMALI)
                add(BackendType.JAVA)
                if (classSummary?.hasKotlinMetadata == true) add(BackendType.KOTLIN)
                add(BackendType.RAW_INFO)
            },
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }
}
