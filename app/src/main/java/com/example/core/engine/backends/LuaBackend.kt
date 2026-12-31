package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.LuaBytecodeParser
import com.example.core.engine.LuauBytecodeParser
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File

/**
 * Lua & Luau source + `.luac`/`.lub`/`.luau` (Lua 5.1–5.4, LuaJIT & static Luau v3–v6) decompilation backend.
 */
class LuaBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.LUA

    override fun supports(node: ReconstructedNode): Boolean {
        val path = (node.rawArchivePath ?: node.virtualPath).lowercase()
        return node.kind == NodeKind.LUA_SCRIPT ||
            path.endsWith(".lua") ||
            path.endsWith(".luac") ||
            path.endsWith(".lub") ||
            path.endsWith(".luau")
    }

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: workspaceArchive.name
        val bytes = readBoundedBytes(workspaceArchive, rawPath)

        val isLuauCompiled = LuauBytecodeParser.isLuauBytecode(bytes)
        val isLuaCompiled = LuaBytecodeParser.isLuaBytecode(bytes) ||
            rawPath.endsWith(".luac", ignoreCase = true) ||
            rawPath.endsWith(".lub", ignoreCase = true)

        if (isLuauCompiled) {
            val parsed = LuauBytecodeParser.parseLuauBytecode(bytes)
            val content = LuauBytecodeParser.decompileLuau(parsed)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = if (parsed.isValidLuauBytecode) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.GENERATED_APPROXIMATION,
                confidence = if (parsed.isValidLuauBytecode && parsed.protos.isNotEmpty()) 0.84f else 0.55f,
                metadataNotes = listOf(
                    "Detected static Luau bytecode v${parsed.version} (types v${parsed.typesVersion}); reconstructed ${parsed.protos.size} prototype(s) and ${parsed.stringTable.size} string(s)."
                ),
                availableBackends = listOf(BackendType.LUA, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L),
                isFallbackStub = !parsed.isValidLuauBytecode
            )
        }

        if (!isLuaCompiled) {
            val isLuauSource = rawPath.endsWith(".luau", ignoreCase = true)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = String(bytes, Charsets.UTF_8),
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 1.0f,
                metadataNotes = listOf(if (isLuauSource) "Original Luau (.luau) script source." else "Original Lua (.lua) script source."),
                availableBackends = listOf(BackendType.LUA, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val parsed = LuaBytecodeParser.parseLuaBytecode(bytes)
        val content = LuaBytecodeParser.decompileLua(parsed, bytes)
        val provenance = when {
            !parsed.isValidLuaBytecode -> SourceProvenance.GENERATED_APPROXIMATION
            parsed.isLuaJit -> SourceProvenance.RECONSTRUCTED_METADATA
            else -> SourceProvenance.DECOMPILED_REPRESENTATION
        }
        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = content,
            provenance = provenance,
            confidence = when {
                !parsed.isValidLuaBytecode -> 0.40f
                parsed.isLuaJit -> 0.68f
                else -> 0.88f
            },
            metadataNotes = listOf(
                "Detected ${parsed.versionLabel} (${parsed.endianness}); ${if (parsed.isLuaJit) "extracted LuaJIT constants & metadata." else "reconstructed Lua chunk prototypes & register operations."}"
            ),
            availableBackends = listOf(BackendType.LUA, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L),
            isFallbackStub = !parsed.isValidLuaBytecode
        )
    }

    private fun readBoundedBytes(workspaceArchive: File, rawPath: String): ByteArray {
        return when {
            archiveReader.isZipArchive(workspaceArchive) ->
                archiveReader.readEntryBounded(workspaceArchive, rawPath, 2 * 1024 * 1024).bytes
            workspaceArchive.exists() && workspaceArchive.isFile -> {
                val cap = workspaceArchive.length().coerceAtMost(2L * 1024L * 1024L).toInt()
                workspaceArchive.inputStream().use { inp ->
                    val buf = ByteArray(cap)
                    val read = inp.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            }
            else -> ByteArray(0)
        }
    }
}
