package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.IosBinaryParser
import com.example.core.engine.NodeKind
import com.example.core.engine.PlistDecoder
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File

/**
 * iOS IPA & Mach-O reconstruction backend.
 * Decodes XML / Binary `Info.plist`, `.mobileprovision` profiles, Mach-O headers/load commands,
 * Objective-C classes/selectors, and Swift demangled symbol hints cleanly.
 */
class IosBackend(
    private val archiveReader: StreamingArchiveReader,
    private val iosParser: IosBinaryParser = IosBinaryParser()
) : ReconstructionBackend {

    override val type: BackendType = BackendType.IOS_MACH_O

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.IOS_BINARY ||
            node.kind == NodeKind.IOS_SYMBOL ||
            node.kind == NodeKind.PLIST ||
            node.rawArchivePath?.endsWith(".plist", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".mobileprovision", ignoreCase = true) == true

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

        if (node.kind == NodeKind.PLIST ||
            rawPath.endsWith(".plist", ignoreCase = true) ||
            rawPath.endsWith(".mobileprovision", ignoreCase = true)
        ) {
            val decoded = PlistDecoder.decode(bytes)
            val header = buildString {
                appendLine("<!-- ByteLab Apple Property List Decoder (${decoded.format}) -->")
                if (decoded.bundleId.isNotBlank()) appendLine("<!-- Bundle ID  : ${decoded.bundleId} -->")
                if (decoded.shortVersion.isNotBlank() || decoded.version.isNotBlank()) {
                    appendLine("<!-- Version    : ${decoded.shortVersion} (${decoded.version}) -->")
                }
                if (decoded.minOsVersion.isNotBlank()) appendLine("<!-- Min iOS    : ${decoded.minOsVersion} -->")
                if (decoded.permissions.isNotEmpty()) {
                    appendLine("<!-- Permissions: ${decoded.permissions.size} declared usage description(s) -->")
                }
                appendLine()
                append(decoded.formattedContent)
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = header,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.94f,
                metadataNotes = listOf("Decoded ${decoded.format} cleanly."),
                availableBackends = listOf(BackendType.IOS_MACH_O, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        if (node.kind == NodeKind.IOS_SYMBOL) {
            val parsed = if (iosParser.isMachO(bytes)) iosParser.parseBytes(bytes) else null
            val className = node.displayName.removeSuffix(".swift").removeSuffix(".h")
            val content = buildString {
                appendLine("// ByteLab iOS Symbol Interface Reconstruction")
                appendLine("// Symbol     : $className")
                appendLine("// Mach-O     : $rawPath")
                if (parsed != null) {
                    appendLine("// Arch       : ${parsed.activeArchitecture} (${parsed.fileTypeLabel})")
                    appendLine("// Encrypted  : ${if (parsed.isEncryptedAppStore) "Yes (FairPlay)" else "No"}")
                }
                appendLine()
                if (parsed != null && parsed.linkedDylibs.isNotEmpty()) {
                    parsed.linkedDylibs.take(8).forEach {
                        appendLine("import ${it.substringAfterLast('/').removeSuffix(".dylib")}")
                    }
                    appendLine()
                }
                appendLine("// Compiled native arm64/x86_64 instructions are not decompiled into Swift/ObjC bodies.")
                appendLine("class $className {")
                val matchingSwift = parsed?.swiftSymbols.orEmpty()
                    .filter { it.contains(className, ignoreCase = true) }
                    .take(30)
                if (matchingSwift.isNotEmpty()) {
                    matchingSwift.forEach { sym ->
                        appendLine("    // Swift symbol: $sym")
                    }
                } else {
                    appendLine("    // Objective-C runtime class entry from Mach-O symbol/classname table")
                }
                val matchingSels = parsed?.objcSelectors.orEmpty().take(20)
                if (matchingSels.isNotEmpty()) {
                    appendLine()
                    appendLine("    // Sample ObjC selectors present in binary:")
                    matchingSels.forEach { sel -> appendLine("    // @selector($sel)") }
                }
                appendLine("}")
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.72f,
                metadataNotes = listOf("Structural Swift/ObjC symbol stub from Mach-O metadata; machine code bodies omitted."),
                availableBackends = listOf(BackendType.IOS_MACH_O, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val parsed = iosParser.parseBytes(bytes)
        val report = if (parsed.isValidMachO) {
            iosParser.renderReport(rawPath, parsed)
        } else {
            "// File $rawPath is not a Mach-O binary (${bytes.size} bytes read)."
        }

        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = report,
            provenance = if (parsed.isValidMachO) SourceProvenance.RECONSTRUCTED_METADATA else SourceProvenance.GENERATED_APPROXIMATION,
            confidence = if (parsed.isValidMachO) 0.86f else 0.4f,
            metadataNotes = listOf(
                if (parsed.isValidMachO) {
                    "Parsed Mach-O (${parsed.activeArchitecture}): ${parsed.objcClasses.size} ObjC classes, ${parsed.swiftSymbols.size} Swift symbols."
                } else {
                    "Binary preview only."
                }
            ),
            availableBackends = listOf(BackendType.IOS_MACH_O, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun readBoundedBytes(workspaceArchive: File, rawPath: String): ByteArray {
        return if (archiveReader.isZipArchive(workspaceArchive)) {
            archiveReader.readEntryBounded(workspaceArchive, rawPath, IosBinaryParser.MAX_MACHO_BYTES).bytes
        } else if (workspaceArchive.exists() && workspaceArchive.isFile) {
            val len = workspaceArchive.length().coerceAtMost(IosBinaryParser.MAX_MACHO_BYTES.toLong()).toInt()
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
}
