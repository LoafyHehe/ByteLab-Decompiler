package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Unity inspection backend distinguishing IL2CPP from Mono builds.
 * Parses global-metadata.dat headers (magic 0xFAB11BAF), Mono CLI assembly markers, and ELF metadata.
 */
class UnityBackend(
    private val archiveReader: StreamingArchiveReader,
    private val nativeCppBackend: NativeCppBackend
) : ReconstructionBackend {

    override val type: BackendType = BackendType.UNITY

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.UNITY_META ||
            node.rawArchivePath?.contains("il2cpp") == true ||
            node.rawArchivePath?.contains("global-metadata.dat") == true ||
            node.rawArchivePath?.contains("libmono") == true ||
            node.rawArchivePath?.endsWith(".cs") == true ||
            node.rawArchivePath?.endsWith(".dll") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.virtualPath

        // Embedded C# source file (rare, e.g., reference fixtures)
        if (rawPath.endsWith(".cs")) {
            val read = archiveReader.readEntryBounded(workspaceArchive, rawPath)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = String(read.bytes, Charsets.UTF_8),
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 1.0f,
                metadataNotes = listOf("Recovered verbatim C# source script."),
                availableBackends = listOf(BackendType.UNITY, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val content = when {
            rawPath.contains("global-metadata.dat") && archiveReader.isZipArchive(workspaceArchive) -> {
                val read = archiveReader.readEntryBounded(workspaceArchive, rawPath, 512 * 1024)
                inspectIl2CppMetadata(rawPath, read.bytes)
            }
            rawPath.endsWith(".dll") && archiveReader.isZipArchive(workspaceArchive) -> {
                val read = archiveReader.readEntryBounded(workspaceArchive, rawPath, 256 * 1024)
                inspectManagedAssembly(rawPath, read.bytes, node.sizeBytes)
            }
            rawPath.endsWith(".so") && archiveReader.isZipArchive(workspaceArchive) -> {
                val bytes = archiveReader.readEntryBounded(workspaceArchive, rawPath, 1024 * 1024).bytes
                val elf = nativeCppBackend.inspectElf(bytes)
                val backendMode = if (rawPath.contains("il2cpp")) "IL2CPP (AOT native)" else "Mono (managed runtime)"
                buildString {
                    appendLine("// ByteLab UnityBackend — $backendMode")
                    appendLine("// Library: $rawPath")
                    if (elf != null) {
                        appendLine("// Arch   : ${elf.architecture} (${elf.elfClass})")
                        appendLine("// Debug  : ${if (elf.hasDebugSymbols) "Present" else "Stripped"}")
                        appendLine("// Needed : ${elf.neededLibraries.joinToString()}")
                        appendLine()
                        elf.exportedSymbols.take(60).forEach { appendLine("// sym: $it") }
                    }
                    if (rawPath.contains("il2cpp")) {
                        appendLine()
                        appendLine("// Note: IL2CPP compiles C# IL into native code; original C# method bodies are unavailable.")
                    }
                }
            }
            else -> "// Unity artifact: $rawPath (${node.sizeBytes} bytes)"
        }

        return ReconstructionOutput(
            backend = type,
            title = "${node.displayName}.unity.txt",
            virtualPath = node.virtualPath,
            content = content,
            provenance = if (rawPath.contains("global-metadata.dat") || rawPath.endsWith(".dll")) {
                SourceProvenance.RECONSTRUCTED_METADATA
            } else {
                SourceProvenance.GENERATED_APPROXIMATION
            },
            confidence = 0.80f,
            metadataNotes = listOf(
                "ByteLab distinguishes Unity IL2CPP from Mono managed assemblies.",
                "Original C# scripts are not reconstructed from stripped IL2CPP machine code."
            ),
            availableBackends = listOf(BackendType.UNITY, BackendType.NATIVE_CPP, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun inspectIl2CppMetadata(path: String, bytes: ByteArray): String {
        if (bytes.size < 16) return "// Malformed global-metadata.dat ($path)"
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val sanity = buf.int
        val version = buf.int
        val validMagic = sanity == -89056337 // 0xFAB11BAF signed LE
        return buildString {
            appendLine("// ByteLab UnityBackend — IL2CPP global-metadata.dat Header")
            appendLine("// Path        : $path")
            appendLine("// Magic Valid : $validMagic (0x${Integer.toHexString(sanity).uppercase()})")
            appendLine("// Format Ver  : $version")
            appendLine("// Mode        : IL2CPP (Original C# bodies compiled to native machine code)")
            if (validMagic && bytes.size >= 40) {
                appendLine("// StringLitOff: 0x${Integer.toHexString(buf.getInt(8))} (size=${buf.getInt(12)})")
                appendLine("// StringOff   : 0x${Integer.toHexString(buf.getInt(16))} (size=${buf.getInt(20)})")
                appendLine("// EventsOff   : 0x${Integer.toHexString(buf.getInt(24))} (size=${buf.getInt(28)})")
                appendLine("// PropsOff    : 0x${Integer.toHexString(buf.getInt(32))} (size=${buf.getInt(36)})")
            }
        }
    }

    private fun inspectManagedAssembly(path: String, bytes: ByteArray, sizeBytes: Long): String {
        val isPe = bytes.size >= 2 && bytes[0] == 'M'.code.toByte() && bytes[1] == 'Z'.code.toByte()
        return buildString {
            appendLine("// ByteLab UnityBackend — Mono Managed Assembly (.NET PE/CLI)")
            appendLine("// Path    : $path ($sizeBytes bytes)")
            appendLine("// PE Magic: ${if (isPe) "Valid MZ header (Managed CIL assembly)" else "Unknown header"}")
            appendLine("// Mode    : Mono (contains CIL metadata and recoverable assembly identifiers)")
        }
    }
}
