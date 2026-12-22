package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.SwfParser
import java.io.File

/**
 * Adobe Flash `.swf` ActionScript 1/2/3 & embedded asset backend.
 */
class FlashBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.FLASH

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.FLASH_SWF ||
            node.kind == NodeKind.ACTIONSCRIPT ||
            node.rawArchivePath?.endsWith(".swf", ignoreCase = true) == true ||
            node.rawArchivePath?.startsWith("swf_asset:") == true ||
            node.rawArchivePath?.startsWith("swf_script:") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val swfBytes = readSwfBytes(workspaceArchive, node)
        val parsed = SwfParser.parseSwf(swfBytes)

        val fullRaw = node.rawArchivePath.orEmpty()
        val rawPath = fullRaw.substringAfter("::", fullRaw)
        if (rawPath.startsWith("swf_script:")) {
            val targetName = rawPath.removePrefix("swf_script:")
            val abcMatch = parsed.abcScripts.firstOrNull {
                val fq = if (it.packageName.isBlank()) it.className else "${it.packageName}.${it.className}"
                fq == targetName || it.className == targetName
            }
            val as12Match = parsed.as12Scripts.firstOrNull { it.first == targetName }
            val text = abcMatch?.sourceCode ?: as12Match?.second ?: "// Script $targetName not found in SWF"
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = text,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                confidence = if (abcMatch != null || as12Match != null) 0.89f else 0.45f,
                metadataNotes = listOf("Decompiled from Flash SWF ${if (abcMatch != null) "DoABC2 (AS3 AVM2)" else "DoAction (AS1/2)"} tag."),
                availableBackends = listOf(BackendType.FLASH, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        if (rawPath.startsWith("swf_asset:")) {
            val targetFile = rawPath.removePrefix("swf_asset:")
            val asset = parsed.embeddedAssets.firstOrNull { it.fileName == targetFile }
            val preview = if (asset == null) {
                "// Embedded SWF asset $targetFile not found"
            } else {
                buildString {
                    appendLine("// ByteLab Flash Embedded Asset Extractor")
                    appendLine("// File Name    : ${asset.fileName}")
                    appendLine("// SWF Tag      : ${asset.tagName} (Character ID #${asset.characterId})")
                    appendLine("// Kind         : ${asset.kind}")
                    appendLine("// Payload Size : ${asset.data.size} bytes")
                    appendLine()
                    val lim = minOf(asset.data.size, 1024)
                    var off = 0
                    while (off < lim) {
                        append("%04X: ".format(off))
                        val end = minOf(off + 16, lim)
                        for (j in off until end) append("%02X ".format(asset.data[j].toInt() and 0xFF))
                        appendLine()
                        off += 16
                    }
                }
            }
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = preview,
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 0.94f,
                metadataNotes = listOf("Extracted directly from SWF ${asset?.tagName ?: "embedded asset"} tag."),
                availableBackends = listOf(BackendType.FLASH, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val summaryText = buildString {
            appendLine("// ByteLab Adobe Flash (.swf) Inspector")
            appendLine("// Signature     : ${parsed.signature} (${parsed.compression})")
            appendLine("// SWF Version   : ${parsed.version}")
            appendLine("// Stage Size    : ${parsed.widthPx} x ${parsed.heightPx} px")
            appendLine("// Frame Rate    : ${parsed.frameRate} fps (${parsed.frameCount} frame(s))")
            appendLine("// ActionScript  : ${if (parsed.usesActionScript3) "AS3 (AVM2 / DoABC)" else "AS1 / AS2 (DoAction)"}")
            appendLine("// ABC Classes   : ${parsed.abcScripts.size}")
            appendLine("// AS1/2 Blocks  : ${parsed.as12Scripts.size}")
            appendLine("// Assets        : ${parsed.embeddedAssets.size}")
            parsed.error?.let { appendLine("// Notice        : $it") }
            if (parsed.symbolMappings.isNotEmpty()) {
                appendLine()
                appendLine("// --- SymbolClass Exports ---")
                parsed.symbolMappings.take(40).forEach { (id, cls) ->
                    appendLine("//   #$id -> $cls")
                }
            }
            if (parsed.tagSummary.isNotEmpty()) {
                appendLine()
                appendLine("// --- SWF Tags (${parsed.tagSummary.size}) ---")
                parsed.tagSummary.take(60).forEach { appendLine("//   $it") }
            }
        }

        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = summaryText,
            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
            confidence = if (parsed.isValidSwf) 0.92f else 0.35f,
            metadataNotes = listOf("SWF v${parsed.version} (${parsed.compression}): ${parsed.abcScripts.size} AS3 classes, ${parsed.embeddedAssets.size} embedded assets."),
            availableBackends = listOf(BackendType.FLASH, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun readSwfBytes(workspaceArchive: File, node: ReconstructedNode): ByteArray {
        val rawPath = node.rawArchivePath
        val zipPath = rawPath?.substringBefore("::", "")?.takeIf { it.isNotEmpty() && it != rawPath }
            ?: rawPath?.takeIf { !it.startsWith("swf_") }
        if (archiveReader.isZipArchive(workspaceArchive) && zipPath != null) {
            return archiveReader.readEntryBounded(workspaceArchive, zipPath, 8 * 1024 * 1024).bytes
        }
        if (workspaceArchive.exists() && workspaceArchive.isFile) {
            val cap = workspaceArchive.length().coerceAtMost(8L * 1024L * 1024L).toInt()
            return workspaceArchive.inputStream().use { inp ->
                val buf = ByteArray(cap)
                var off = 0
                while (off < cap) {
                    val r = inp.read(buf, off, cap - off)
                    if (r <= 0) break
                    off += r
                }
                if (off == cap) buf else buf.copyOf(off)
            }
        }
        return ByteArray(0)
    }
}
