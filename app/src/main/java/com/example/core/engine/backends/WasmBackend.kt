package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.WasmDecompiler
import java.io.File

class WasmBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.WASM

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.WASM_MODULE ||
            node.displayName.endsWith(".wasm", ignoreCase = true) ||
            node.recommendedBackend == BackendType.WASM

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val start = System.currentTimeMillis()
        val rawPath = node.rawArchivePath ?: return ReconstructionOutput(
            backend = BackendType.WASM,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = "// Missing archive path for ${node.displayName}",
            provenance = SourceProvenance.GENERATED_APPROXIMATION,
            confidence = 0.25f,
            isFallbackStub = true
        )

        val bytes = if (archiveReader.isZipArchive(workspaceArchive)) {
            archiveReader.readEntryBounded(workspaceArchive, rawPath, 2 * 1024 * 1024).bytes
        } else {
            workspaceArchive.inputStream().use { it.readNBytes(2 * 1024 * 1024) }
        }

        val rendered = WasmDecompiler.renderDecompiledOutput(
            title = node.displayName,
            bytes = bytes,
            renderModeWat = false
        )
        return ReconstructionOutput(
            backend = BackendType.WASM,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = rendered,
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            confidence = 0.84f,
            metadataNotes = listOf("Decoded WebAssembly binary module via ByteLab WASM section & opcode lifter."),
            availableBackends = listOf(BackendType.WASM, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - start
        )
    }
}
