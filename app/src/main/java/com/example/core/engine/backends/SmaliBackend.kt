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
 * Emits authentic class headers, fields, methods, registers, annotations, and instructions.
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

        val dexName = classSummary?.dexEntryName ?: node.rawArchivePath ?: "classes.dex"
        val dexFile = File(tempDexDir, dexName.replace('/', '_'))
        if (!dexFile.exists() && archiveReader.isZipArchive(workspaceArchive)) {
            runCatching { archiveReader.extractEntryToFileBounded(workspaceArchive, dexName, dexFile) }
        }

        val descriptor = classSummary?.descriptor
            ?: DexBinaryParser.binaryNameToDescriptor(
                node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
            )
        val classDef = dexParser.findSingleClass(dexFile, descriptor)
        val simple = DexBinaryParser.descriptorToBinaryName(descriptor).substringAfterLast('.')

        if (classDef == null) {
            return ReconstructionOutput(
                backend = type,
                title = "$simple.smali",
                virtualPath = node.virtualPath,
                content = "# Unable to locate $descriptor in $dexName",
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                confidence = 0.2f,
                availableBackends = listOf(BackendType.SMALI, BackendType.JAVA),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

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
        val header = "# ByteLab SmaliBackend — Dalvik bytecode disassembly (baksmali 3.0.10)\n# Source DEX: $dexName\n\n"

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
                "Exact Dalvik bytecode instructions, registers, fields, and annotations from $dexName.",
                "Use Smali when higher-level Java/Kotlin reconstruction is incomplete."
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
