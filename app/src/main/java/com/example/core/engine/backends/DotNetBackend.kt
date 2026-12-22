package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File

/**
 * Specialized .NET / C# PE (DLL & EXE) reconstruction backend.
 * - For managed .NET assemblies: decompiles individual C# classes (TypeDefs + CIL bodies)
 *   or presents assembly metadata streams & references.
 * - For unmanaged native PE binaries (C/C++): inspects PE headers, sections, imports, and
 *   exports without fabricating C++ bodies.
 */
class DotNetBackend(
    private val archiveReader: StreamingArchiveReader,
    private val peParser: DotNetPeParser = DotNetPeParser()
) : ReconstructionBackend {

    override val type: BackendType = BackendType.DOTNET

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.DOTNET_CLASS ||
            node.kind == NodeKind.DOTNET_ASSEMBLY ||
            node.kind == NodeKind.PE_NATIVE ||
            node.rawArchivePath?.endsWith(".dll", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".exe", ignoreCase = true) == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: workspaceArchive.name

        val bytes = readPeBytesBounded(workspaceArchive, rawPath)
        if (bytes.isEmpty()) {
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = "// Unable to read PE bytes from $rawPath",
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.2f,
                availableBackends = listOf(BackendType.DOTNET, BackendType.RAW_INFO),
                isFallbackStub = true,
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val parsed = peParser.parseBytes(bytes)

        if (node.kind == NodeKind.DOTNET_CLASS) {
            val typeFullName = extractTypeFullName(node)
            val content = peParser.decompileTypeToCSharp(bytes, typeFullName)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = if (parsed.isManagedDotNet) {
                    SourceProvenance.DECOMPILED_REPRESENTATION
                } else {
                    SourceProvenance.GENERATED_APPROXIMATION
                },
                confidence = if (parsed.isManagedDotNet) 0.88f else 0.35f,
                metadataNotes = listOf(
                    "Reconstructed from .NET #~ TypeDef/MethodDef tables & CIL evaluation stack (${parsed.clrVersion})."
                ),
                availableBackends = listOf(BackendType.DOTNET, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val overview = peParser.renderPeOverview(bytes, parsed, label = rawPath)
        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = overview,
            provenance = if (parsed.isManagedDotNet) {
                SourceProvenance.RECONSTRUCTED_METADATA
            } else {
                SourceProvenance.GENERATED_APPROXIMATION
            },
            confidence = if (parsed.isManagedDotNet) 0.86f else 0.72f,
            metadataNotes = if (parsed.isManagedDotNet) {
                listOf("Managed .NET CLR assembly (${parsed.types.size} types discovered).")
            } else {
                listOf("Unmanaged native PE (C/C++) binary: headers, sections, imports & exports only.")
            },
            availableBackends = listOf(BackendType.DOTNET, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun readPeBytesBounded(workspaceArchive: File, rawPath: String): ByteArray {
        return if (archiveReader.isZipArchive(workspaceArchive)) {
            archiveReader.readEntryBounded(workspaceArchive, rawPath, DotNetPeParser.MAX_PE_INSPECT_BYTES).bytes
        } else if (workspaceArchive.exists() && workspaceArchive.isFile) {
            val len = workspaceArchive.length().coerceAtMost(DotNetPeParser.MAX_PE_INSPECT_BYTES.toLong()).toInt()
            val buf = ByteArray(len)
            workspaceArchive.inputStream().use { input ->
                var off = 0
                while (off < len) {
                    val r = input.read(buf, off, len - off)
                    if (r <= 0) break
                    off += r
                }
                if (off == len) buf else buf.copyOf(off)
            }
        } else {
            ByteArray(0)
        }
    }

    private fun extractTypeFullName(node: ReconstructedNode): String {
        val summaryHint = node.summary.substringBefore(" • ").trim()
        if (summaryHint.isNotEmpty() && !summaryHint.contains(' ')) return summaryHint
        return node.virtualPath
            .removePrefix("App Source (C#)/")
            .replace('/', '.')
            .removeSuffix(".cs")
    }
}
