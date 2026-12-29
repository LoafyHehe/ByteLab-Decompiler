package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.PythonBytecodeParser
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Python source & `.pyc`/`.pyo` bytecode decompilation backend.
 */
class PythonBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.PYTHON

    override fun supports(node: ReconstructedNode): Boolean {
        val path = (node.rawArchivePath ?: node.virtualPath).lowercase()
        return node.kind == NodeKind.PYTHON_MODULE ||
            path.endsWith(".py") ||
            path.endsWith(".pyc") ||
            path.endsWith(".pyo")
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

        val isCompiled = rawPath.endsWith(".pyc", ignoreCase = true) ||
            rawPath.endsWith(".pyo", ignoreCase = true) ||
            PythonBytecodeParser.isPycHeader(bytes)

        if (!isCompiled) {
            val text = String(bytes, Charsets.UTF_8)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = text,
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 1.0f,
                metadataNotes = listOf("Original Python (.py) source file."),
                availableBackends = listOf(BackendType.PYTHON, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val parsed = PythonBytecodeParser.parsePyc(bytes)
        val content = if (parsed.isValidPyc) {
            PythonBytecodeParser.decompilePyc(parsed)
        } else {
            buildString {
                appendLine("# ByteLab Python Bytecode Inspector")
                appendLine("# Version Guess : ${parsed.pythonVersion}")
                appendLine("# Error         : ${parsed.error ?: "Unable to parse marshal stream"}")
            }
        }

        val rustSummaryNote: String? = if (!archiveReader.isZipArchive(workspaceArchive) && NativeBridge.isAvailable && workspaceArchive.isFile) {
            NativeBridge.inspectPythonPycJson(workspaceArchive.absolutePath)?.let { raw ->
                runCatching {
                    val obj = Json.parseToJsonElement(raw).jsonObject
                    if (obj["is_valid_pyc"]?.jsonPrimitive?.booleanOrNull == true) {
                        val ver = obj["python_version"]?.jsonPrimitive?.content ?: "Python"
                        val codes = obj["code_object_count"]?.jsonPrimitive?.intOrNull ?: 0
                        "Rust native .pyc engine verified $ver ($codes code objects)."
                    } else null
                }.getOrNull()
            }
        } else null

        val notes = ArrayList<String>(2)
        notes.add(
            if (parsed.isValidPyc) {
                "Detected ${parsed.pythonVersion} (magic ${parsed.magicNumber}); decompiled CPython marshal code objects."
            } else {
                "Python bytecode header parsed (${parsed.pythonVersion}); marshal payload incomplete."
            }
        )
        rustSummaryNote?.let { notes.add(it) }

        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = content,
            provenance = if (parsed.isValidPyc) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.GENERATED_APPROXIMATION,
            confidence = if (parsed.isValidPyc) 0.87f else 0.40f,
            metadataNotes = notes,
            availableBackends = listOf(BackendType.PYTHON, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L),
            isFallbackStub = !parsed.isValidPyc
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
