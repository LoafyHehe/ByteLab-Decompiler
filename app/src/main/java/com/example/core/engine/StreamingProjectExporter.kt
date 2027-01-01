package com.example.core.engine

import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * High-throughput streaming project ZIP exporter.
 *
 * Optimizations:
 * 1. Checks archive magic ONCE and opens a single reusable [StreamingArchiveReader.ZipSession]
 *    for the entire export instead of re-parsing the APK central directory per asset.
 * 2. When exporting to a real file path with Rust available ([exportProjectZipFastToFile]),
 *    raw APK assets/native libs/`.pck`/`.sparsepck` transfer via `zip::ZipWriter::raw_copy_file_rename`
 *    with ZERO decompression and ZERO recompression.
 * 3. Uses 128 KB buffered streams and fast deflate (level 1).
 */
class StreamingProjectExporter(
    private val archiveReader: StreamingArchiveReader
) {

    @kotlinx.serialization.Serializable
    private data class NativeRawCopy(val src: String, val dst: String)

    @kotlinx.serialization.Serializable
    private data class NativeExtraFile(val dst: String, val file_path: String, val store: Boolean = false)

    @kotlinx.serialization.Serializable
    private data class NativeExportManifest(
        val raw_copies: List<NativeRawCopy>,
        val extra_files: List<NativeExtraFile>
    )

    suspend fun exportProjectZip(
        sourceFile: File,
        projectName: String,
        nodes: List<ReconstructedNode>,
        metadataJson: String,
        outputStream: OutputStream,
        renderNodeContent: suspend (ReconstructedNode) -> ReconstructionOutput,
        onProgress: (Int, Int, String) -> Unit,
        maxEntries: Int = MAX_EXPORT_ENTRIES
    ): ExportSummary {
        var exportedFiles = 0
        var skippedFiles = 0
        var totalBytesOut = 0L

        val prioritized = prioritizeExportNodes(nodes, metadataJson)
        val totalCandidates = prioritized.size
        val exportable = prioritized.take(maxEntries.coerceAtLeast(1))
        val wasTruncated = totalCandidates > exportable.size
        val total = exportable.size.coerceAtLeast(1)
        val usedPaths = HashSet<String>(exportable.size + 4)

        val sourceIsZip = archiveReader.isZipArchive(sourceFile)
        val zipSession = if (sourceIsZip) runCatching { archiveReader.openZipSession(sourceFile) }.getOrNull() else null

        try {
            ZipOutputStream(BufferedOutputStream(outputStream, STREAM_BUF)).use { zipOut ->
                zipOut.setLevel(Deflater.BEST_SPEED)

                // 1. Write ByteLab provenance manifest & metadata
                val readme = buildProvenanceReadme(
                    projectName = projectName,
                    allCandidates = prioritized,
                    exportedSubset = exportable,
                    wasTruncated = wasTruncated,
                    maxEntries = maxEntries.coerceAtLeast(1)
                )
        usedPaths.add("bytelab_reconstruction_report.md")
        totalBytesOut += writeTextEntry(zipOut, "BYTELAB_RECONSTRUCTION_REPORT.md", readme)
        usedPaths.add("bytelab_metadata.json")
        totalBytesOut += writeTextEntry(zipOut, "bytelab_metadata.json", metadataJson)
        exportedFiles += 2

        var lastProgressMs = 0L
        val rawQueue = ArrayList<Pair<ReconstructedNode, String>>()
        val nonRawQueue = ArrayList<Pair<ReconstructedNode, String>>()

        for (node in exportable) {
            val safePath = archiveReader.sanitizeZipPath(node.virtualPath) ?: continue
            val rawPath = node.rawArchivePath
            val canStreamRaw = zipSession != null &&
                rawPath != null &&
                isRawStreamKind(node.kind) &&
                node.sizeBytes <= MAX_STREAM_ASSET_BYTES &&
                (!rawPath.contains("!/") || sourceIsZip)
            if (canStreamRaw) {
                rawQueue.add(node to safePath)
            } else {
                nonRawQueue.add(node to safePath)
            }
        }

                // Write raw compressed assets sequentially in archive order with zero barriers while
                // worker coroutines render source files concurrently in a bounded Channel pipeline.
                data class RenderedExportItem(
                    val safePath: String,
                    val displayName: String,
                    val output: Result<ReconstructionOutput>
                )

                val parallelism = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
                coroutineScope {
                    val renderedChannel = Channel<RenderedExportItem>(capacity = 32)
                    val producer = launch(Dispatchers.Default) {
                        try {
                            nonRawQueue.chunked(parallelism * 3).forEach { chunk ->
                                val renderedChunk = chunk.map { (node, safePath) ->
                                    async {
                                        RenderedExportItem(
                                            safePath = safePath,
                                            displayName = node.displayName,
                                            output = runCatching { renderNodeContent(node) }
                                        )
                                    }
                                }.awaitAll()
                                for (item in renderedChunk) {
                                    renderedChannel.send(item)
                                }
                            }
                        } finally {
                            renderedChannel.close()
                        }
                    }

                    var processed = 0
                    fun reportStep(label: String) {
                        processed++
                        val step = processed.coerceAtMost(total)
                        val nowMs = System.currentTimeMillis()
                        if (processed == 1 || step == total || step % PROGRESS_INTERVAL_COUNT == 0 || nowMs - lastProgressMs >= PROGRESS_INTERVAL_MS) {
                            lastProgressMs = nowMs
                            onProgress(step, total, label)
                        }
                    }

                    for ((node, safePath) in rawQueue) {
                        reportStep(node.displayName)
                        // Opportunistically drain any already-rendered source items without stalling
                        while (true) {
                            val ready = renderedChannel.tryReceive().getOrNull() ?: break
                            reportStep(ready.displayName)
                            ready.output.onSuccess { rendered ->
                                runCatching {
                                    val resolvedPath = resolveExportPath(ready.safePath, rendered)
                                    val uniquePath = deduplicateZipPath(resolvedPath, usedPaths)
                                    zipOut.setLevel(Deflater.BEST_SPEED)
                                    totalBytesOut += writeTextEntry(zipOut, uniquePath, rendered.content)
                                    exportedFiles++
                                }.onFailure { skippedFiles++ }
                            }.onFailure { skippedFiles++ }
                        }

                        runCatching {
                            val rawPath = node.rawArchivePath ?: return@runCatching
                            val uniquePath = deduplicateZipPath(safePath, usedPaths)
                            val entry = ZipEntry(uniquePath)
                            val skipCompress = isAlreadyCompressedPath(uniquePath)
                            zipOut.setLevel(if (skipCompress) Deflater.NO_COMPRESSION else Deflater.BEST_SPEED)
                            zipOut.putNextEntry(entry)
                            val copied = if (rawPath.contains("!/")) {
                                val nestedBytes = archiveReader.readEntryBounded(
                                    sourceFile,
                                    rawPath,
                                    MAX_STREAM_ASSET_BYTES.toInt()
                                ).bytes
                                zipOut.write(nestedBytes)
                                nestedBytes.size.toLong()
                            } else {
                                zipSession!!.copyEntryToStreamBounded(
                                    rawPath,
                                    zipOut,
                                    MAX_STREAM_ASSET_BYTES
                                )
                            }
                            zipOut.closeEntry()
                            totalBytesOut += copied
                            exportedFiles++
                        }.onFailure {
                            skippedFiles++
                        }
                    }

                    zipOut.setLevel(Deflater.BEST_SPEED)
                    for (ready in renderedChannel) {
                        reportStep(ready.displayName)
                        ready.output.onSuccess { rendered ->
                            runCatching {
                                val resolvedPath = resolveExportPath(ready.safePath, rendered)
                                val uniquePath = deduplicateZipPath(resolvedPath, usedPaths)
                                totalBytesOut += writeTextEntry(zipOut, uniquePath, rendered.content)
                                exportedFiles++
                            }.onFailure { skippedFiles++ }
                        }.onFailure { skippedFiles++ }
                    }
                    producer.join()
                }
            }
        } finally {
            zipSession?.close()
        }

        return ExportSummary(
            exportedFiles = exportedFiles,
            skippedFiles = skippedFiles,
            approxBytesWritten = totalBytesOut,
            totalCandidates = totalCandidates,
            wasTruncated = wasTruncated
        )
    }

    /**
     * Zero-recompression file-to-file ZIP exporter backed by Rust (`raw_copy_file_rename`).
     * Falls back seamlessly to the optimized single-session Kotlin [exportProjectZip] if
     * `libbytelab_core` is unavailable or fails.
     */
    suspend fun exportProjectZipFastToFile(
        sourceFile: File,
        targetZipFile: File,
        projectName: String,
        nodes: List<ReconstructedNode>,
        metadataJson: String,
        renderNodeContent: suspend (ReconstructedNode) -> ReconstructionOutput,
        onProgress: (Int, Int, String) -> Unit,
        maxEntries: Int = MAX_EXPORT_ENTRIES
    ): ExportSummary {
        targetZipFile.parentFile?.mkdirs()
        if (!NativeBridge.isAvailable || !archiveReader.isZipArchive(sourceFile)) {
            targetZipFile.outputStream().use { out ->
                return exportProjectZip(
                    sourceFile, projectName, nodes, metadataJson, out, renderNodeContent, onProgress, maxEntries
                )
            }
        }

        val prioritized = prioritizeExportNodes(nodes, metadataJson)
        val totalCandidates = prioritized.size
        val exportable = prioritized.take(maxEntries.coerceAtLeast(1))
        val wasTruncated = totalCandidates > exportable.size
        val total = exportable.size.coerceAtLeast(1)
        val usedPaths = HashSet<String>(exportable.size + 4)

        val stageDir = File(targetZipFile.parentFile ?: File("."), ".bytelab_stage_${System.nanoTime()}").apply { mkdirs() }
        try {
            val rawCopies = ArrayList<NativeRawCopy>()
            val extraFiles = ArrayList<NativeExtraFile>()
            var stageIndex = 0
            var skipped = 0

            val readmeFile = File(stageDir, "f_${stageIndex++}.tmp")
            readmeFile.writeText(
                buildProvenanceReadme(
                    projectName = projectName,
                    allCandidates = prioritized,
                    exportedSubset = exportable,
                    wasTruncated = wasTruncated,
                    maxEntries = maxEntries.coerceAtLeast(1)
                ),
                Charsets.UTF_8
            )
            usedPaths.add("bytelab_reconstruction_report.md")
            extraFiles.add(NativeExtraFile("BYTELAB_RECONSTRUCTION_REPORT.md", readmeFile.absolutePath))

            val metaFile = File(stageDir, "f_${stageIndex++}.tmp")
            metaFile.writeText(metadataJson, Charsets.UTF_8)
            usedPaths.add("bytelab_metadata.json")
            extraFiles.add(NativeExtraFile("bytelab_metadata.json", metaFile.absolutePath))

            var lastProgressMs = 0L
            val nonRawWork = ArrayList<Triple<ReconstructedNode, String, Int>>()
            var completed = 0
            fun reportFastStep(label: String) {
                completed++
                val step = completed.coerceAtMost(total)
                val nowMs = System.currentTimeMillis()
                if (completed == 1 || step == total || step % PROGRESS_INTERVAL_COUNT == 0 || nowMs - lastProgressMs >= PROGRESS_INTERVAL_MS) {
                    lastProgressMs = nowMs
                    onProgress(step, total, label)
                }
            }

            for (node in exportable) {
                val safePath = archiveReader.sanitizeZipPath(node.virtualPath) ?: continue
                val rawPath = node.rawArchivePath
                if (rawPath != null &&
                    !rawPath.contains("!/") &&
                    isRawStreamKind(node.kind) &&
                    node.sizeBytes <= MAX_STREAM_ASSET_BYTES
                ) {
                    val uniquePath = deduplicateZipPath(safePath, usedPaths)
                    rawCopies.add(NativeRawCopy(src = rawPath, dst = uniquePath))
                    reportFastStep(node.displayName)
                } else {
                    nonRawWork.add(Triple(node, safePath, stageIndex++))
                }
            }

            // Render & write non-raw and nested split-APK raw files in parallel across worker cores
            val parallelism = Runtime.getRuntime().availableProcessors().coerceIn(2, 6)
            coroutineScope {
                nonRawWork.chunked(parallelism * 4).forEach { chunk ->
                    val results = chunk.map { (node, safePath, tmpIdx) ->
                        async(Dispatchers.Default) {
                            runCatching {
                                val rawPath = node.rawArchivePath
                                if (rawPath != null &&
                                    rawPath.contains("!/") &&
                                    isRawStreamKind(node.kind) &&
                                    node.sizeBytes <= MAX_STREAM_ASSET_BYTES
                                ) {
                                    val nestedBytes = archiveReader.readEntryBounded(
                                        sourceFile,
                                        rawPath,
                                        MAX_STREAM_ASSET_BYTES.toInt()
                                    ).bytes
                                    val tmp = File(stageDir, "f_$tmpIdx.tmp")
                                    BufferedOutputStream(FileOutputStream(tmp), 32 * 1024).use { bos ->
                                        bos.write(nestedBytes)
                                    }
                                    Triple(node.displayName, safePath, tmp.absolutePath)
                                } else {
                                    val rendered = renderNodeContent(node)
                                    val resolvedPath = resolveExportPath(safePath, rendered)
                                    val tmp = File(stageDir, "f_$tmpIdx.tmp")
                                    BufferedOutputStream(FileOutputStream(tmp), 32 * 1024).use { bos ->
                                        bos.write(rendered.content.toByteArray(Charsets.UTF_8))
                                    }
                                    Triple(node.displayName, resolvedPath, tmp.absolutePath)
                                }
                            }
                        }
                    }.awaitAll()
                    for (res in results) {
                        res.onSuccess { (displayName, resolvedPath, tmpPath) ->
                            val uniquePath = deduplicateZipPath(resolvedPath, usedPaths)
                            extraFiles.add(
                                NativeExtraFile(
                                    dst = uniquePath,
                                    file_path = tmpPath,
                                    store = isAlreadyCompressedPath(uniquePath)
                                )
                            )
                            reportFastStep(displayName)
                        }.onFailure {
                            skipped++
                            reportFastStep("Skipped entry")
                        }
                    }
                }
            }

            onProgress(total, total, "Packing ZIP natively (Rust raw copy)…")
            val manifestJson = Json.encodeToString(NativeExportManifest(rawCopies, extraFiles))
            val nativeRaw = NativeBridge.exportZipRawCopyJson(sourceFile.absolutePath, targetZipFile.absolutePath, manifestJson)
            if (nativeRaw != null) {
                val parsed = runCatching {
                    val obj = Json.parseToJsonElement(nativeRaw).jsonObject
                    if (obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
                        val copied = obj["raw_copied_count"]?.jsonPrimitive?.intOrNull ?: 0
                        val extras = obj["extra_written_count"]?.jsonPrimitive?.intOrNull ?: 0
                        val nativeSkipped = obj["skipped_count"]?.jsonPrimitive?.intOrNull ?: 0
                        val bytes = obj["bytes_written"]?.jsonPrimitive?.longOrNull ?: 0L
                        ExportSummary(
                            exportedFiles = copied + extras,
                            skippedFiles = skipped + nativeSkipped,
                            approxBytesWritten = bytes,
                            totalCandidates = totalCandidates,
                            wasTruncated = wasTruncated
                        )
                    } else null
                }.getOrNull()
                if (parsed != null) return parsed
            }
        } finally {
            runCatching { stageDir.deleteRecursively() }
        }

        // Safe fallback to single-session JVM streaming export
        targetZipFile.outputStream().use { out ->
            return exportProjectZip(
                sourceFile, projectName, nodes, metadataJson, out, renderNodeContent, onProgress, maxEntries
            )
        }
    }

    private fun isRawStreamKind(kind: NodeKind): Boolean =
        kind == NodeKind.ASSET ||
            kind == NodeKind.NATIVE_LIB ||
            kind == NodeKind.FLUTTER_AOT ||
            kind == NodeKind.GODOT_PCK ||
            kind == NodeKind.RESOURCE_TABLE

    private fun isAlreadyCompressedPath(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in ALREADY_COMPRESSED_EXTS
    }

    private fun writeTextEntry(zipOut: ZipOutputStream, path: String, content: String): Long {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val entry = ZipEntry(path)
        if (isAlreadyCompressedPath(path)) {
            val crc = CRC32()
            crc.update(bytes)
            entry.method = ZipEntry.STORED
            entry.size = bytes.size.toLong()
            entry.compressedSize = bytes.size.toLong()
            entry.crc = crc.value
        }
        zipOut.putNextEntry(entry)
        zipOut.write(bytes)
        zipOut.closeEntry()
        return bytes.size.toLong()
    }

    private fun deduplicateZipPath(path: String, usedPathsLower: MutableSet<String>): String {
        if (usedPathsLower.add(path.lowercase())) return path
        val dot = path.lastIndexOf('.')
        val slash = path.lastIndexOf('/')
        val base = if (dot > slash) path.substring(0, dot) else path
        val ext = if (dot > slash) path.substring(dot) else ""
        var i = 1
        while (true) {
            val candidate = "${base}_$i$ext"
            if (usedPathsLower.add(candidate.lowercase())) return candidate
            i++
        }
    }

    private fun buildProvenanceReadme(
        projectName: String,
        allCandidates: List<ReconstructedNode>,
        exportedSubset: List<ReconstructedNode>,
        wasTruncated: Boolean,
        maxEntries: Int
    ): String {
        val fullCounts = allCandidates.groupingBy { it.provenance }.eachCount()
        val exportedCounts = exportedSubset.groupingBy { it.provenance }.eachCount()
        return buildString {
            appendLine("# ByteLab Reconstruction Report — $projectName")
            appendLine()
            appendLine("Generated with bounded streaming export. ByteLab strictly distinguishes original recovered source from decompiled or inferred output.")
            appendLine()
            if (wasTruncated) {
                appendLine("> **Export Note:** Exported **${exportedSubset.size}** of **${allCandidates.size}** available project items (cap: $maxEntries).")
                appendLine("> Manifests, original source, resources, and app-package classes were prioritized ahead of obfuscated short packages and third-party libraries.")
                appendLine()
            } else {
                appendLine("Exported **${exportedSubset.size}** project items (complete bounded set).")
                appendLine()
            }
            appendLine("## Provenance Breakdown")
            SourceProvenance.entries.forEach { p ->
                val exp = exportedCounts[p] ?: 0
                val tot = fullCounts[p] ?: 0
                val countLabel = if (wasTruncated && tot != exp) "$exp exported ($tot indexed)" else "$exp items"
                appendLine("- **${p.shortLabel}**: $countLabel — ${p.description}")
            }
            appendLine()
            appendLine("Note: Comments, local variable names, and original formatting stripped during compilation cannot be recovered.")
        }
    }

    data class ExportSummary(
        val exportedFiles: Int,
        val skippedFiles: Int,
        val approxBytesWritten: Long,
        val totalCandidates: Int = exportedFiles,
        val wasTruncated: Boolean = false
    )

    companion object {
        private const val STREAM_BUF = 512 * 1024
        private const val PROGRESS_INTERVAL_COUNT = 25
        private const val PROGRESS_INTERVAL_MS = 120L
        const val MAX_EXPORT_ENTRIES = 8000
        private const val MAX_STREAM_ASSET_BYTES = 16L * 1024L * 1024L
        private val ALREADY_COMPRESSED_EXTS = setOf(
            "png", "jpg", "jpeg", "webp", "gif", "mp3", "mp4", "m4a", "ogg", "opus",
            "flac", "aac", "zip", "jar", "apk", "aab", "gz", "xz", "7z", "zst", "pck", "woff2"
        )
        private val PACKAGE_JSON_REGEX = Regex(""""packageName"\s*:\s*"([^"]+)"""")

        class DexClassLookup(
            private val byBinaryName: Map<String, DexClassSummary>,
            private val bySimpleName: Map<String, DexClassSummary>
        ) {
            fun findForNode(node: ReconstructedNode): DexClassSummary? {
                if (node.kind != NodeKind.DEX_CLASS) return null
                val stripped = stripVirtualPathToBinaryName(node.virtualPath)
                byBinaryName[stripped]?.let { return it }
                val simple = node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
                return bySimpleName[simple]
            }
        }

        fun buildDexClassLookup(classes: List<DexClassSummary>): DexClassLookup {
            val byBinary = HashMap<String, DexClassSummary>(classes.size * 2)
            val bySimple = HashMap<String, DexClassSummary>(classes.size * 2)
            for (cls in classes) {
                byBinary.putIfAbsent(cls.binaryName, cls)
                bySimple.putIfAbsent(cls.simpleName, cls)
            }
            return DexClassLookup(byBinary, bySimple)
        }

        fun stripVirtualPathToBinaryName(virtualPath: String): String = virtualPath
            .removePrefix("App Source (Flutter)/")
            .removePrefix("App Source (JS)/")
            .removePrefix("App Source/")
            .removePrefix("Android Wrapper (Java)/")
            .removePrefix("Libraries & Framework/")
            .removePrefix("Unity Assets/")
            .removePrefix("Godot Project/")
            .removePrefix("app/src/main/kotlin_reconstructed/")
            .removePrefix("app/src/main/java_decompiled/")
            .removePrefix("decompiled/framework/")
            .removePrefix("lib_reconstructed/")
            .removePrefix("src_js_bundle/")
            .removePrefix("Assets_reconstructed/")
            .removePrefix("godot_project/")
            .removeSuffix(".kt.meta")
            .removeSuffix(".java")
            .replace('/', '.')

        fun resolveExportPath(safePath: String, rendered: ReconstructionOutput): String {
            val isSmali = rendered.backend == BackendType.SMALI ||
                rendered.content.trimStart().startsWith("# ByteLab SmaliBackend")
            if (isSmali) {
                return when {
                    safePath.endsWith(".kt.meta", ignoreCase = true) ->
                        safePath.dropLast(".kt.meta".length) + ".smali"
                    safePath.endsWith(".java", ignoreCase = true) ->
                        safePath.dropLast(".java".length) + ".smali"
                    safePath.endsWith(".kt", ignoreCase = true) ->
                        safePath.dropLast(".kt".length) + ".smali"
                    else -> safePath
                }
            }
            if (rendered.backend == BackendType.KOTLIN && safePath.endsWith(".java", ignoreCase = true)) {
                return safePath.dropLast(".java".length) + ".kt.meta"
            }
            return safePath
        }

        fun prioritizeExportNodes(
            nodes: List<ReconstructedNode>,
            metadataJson: String
        ): List<ReconstructedNode> {
            val appPkg = extractPackageName(metadataJson)
            val appRootPrefix = appPkg?.let { pkg ->
                val parts = pkg.split('.').filter { it.isNotBlank() }
                if (parts.size >= 2) "${parts[0]}.${parts[1]}" else pkg
            }

            return nodes
                .asSequence()
                .filter { it.kind != NodeKind.FOLDER }
                .sortedWith(
                    compareBy<ReconstructedNode> { bucketFor(it, appPkg, appRootPrefix) }
                        .thenBy { it.virtualPath }
                )
                .toList()
        }

        private fun bucketFor(
            node: ReconstructedNode,
            appPkg: String?,
            appRootPrefix: String?
        ): Int {
            if (node.kind == NodeKind.MANIFEST || node.kind == NodeKind.GRADLE_META) return 0
            if (node.virtualPath.startsWith("Godot Project/") &&
                (node.virtualPath.endsWith("project.godot", true) ||
                    node.virtualPath.endsWith("BYTELAB_GODOT_RECOVERY_REPORT.md", true))
            ) return 0
            if (node.virtualPath.startsWith("Unity Scripts/") &&
                (node.virtualPath.endsWith("MOVEMENT_INDEX.md", true) ||
                    node.virtualPath.endsWith("NETWORK_P2P_INDEX.md", true) ||
                    node.virtualPath.endsWith("UI_INDEX.md", true) ||
                    node.virtualPath.endsWith("dump.cs", true))
            ) return 0
            if (node.provenance == SourceProvenance.ORIGINAL_SOURCE) return 1
            if (node.virtualPath.startsWith("Unity Scripts/Movement & Locomotion/") ||
                node.virtualPath.startsWith("Unity Scripts/Networking & Multiplayer/") ||
                node.virtualPath.startsWith("Unity Scripts/UI & Menus/")
            ) return 1
            if (node.virtualPath.startsWith("Godot Project/") && !node.isFrameworkGenerated) return 1
            if (node.isFrameworkGenerated || node.virtualPath.startsWith("Android Wrapper (Java)/")) return 7
            if (isCodeNode(node)) {
                if (node.virtualPath.startsWith("Unity Scripts/")) return 2
                val pkg = extractPackageFromVirtualPath(node.virtualPath)
                if (matchesAppPackage(pkg, appPkg, appRootPrefix)) return 2
                return if (looksObfuscatedShortPackage(pkg)) 5 else 4
            }
            if (node.kind == NodeKind.RESOURCE_XML ||
                node.kind == NodeKind.PLIST ||
                node.kind == NodeKind.DOTNET_PROJECT ||
                node.kind == NodeKind.CPP_HEADER
            ) {
                return 3
            }
            return 6
        }

        private fun isCodeNode(node: ReconstructedNode): Boolean = when (node.kind) {
            NodeKind.DEX_CLASS,
            NodeKind.JVM_CLASS,
            NodeKind.DOTNET_CLASS,
            NodeKind.DOTNET_FSHARP,
            NodeKind.DOTNET_VB,
            NodeKind.UNITY_META,
            NodeKind.CPP_UNIT,
            NodeKind.GO_PACKAGE,
            NodeKind.RUST_CRATE,
            NodeKind.PYTHON_MODULE,
            NodeKind.LUA_SCRIPT,
            NodeKind.JS_BUNDLE,
            NodeKind.SCRIPT_SOURCE,
            NodeKind.WASM_MODULE,
            NodeKind.ACTIONSCRIPT,
            NodeKind.IOS_SYMBOL -> true
            else -> false
        }

        private fun extractPackageName(metadataJson: String): String? {
            val match = PACKAGE_JSON_REGEX.find(metadataJson)?.groupValues?.getOrNull(1)?.trim()
            return match?.takeIf { it.contains('.') && !it.equals("unknown", ignoreCase = true) }
        }

        private fun extractPackageFromVirtualPath(virtualPath: String): String {
            val withoutRoot = virtualPath.trimStart('/').substringAfter('/', "")
            val folder = withoutRoot.substringBeforeLast('/', "")
            return folder.replace('/', '.')
        }

        private fun matchesAppPackage(pkg: String, appPkg: String?, appRootPrefix: String?): Boolean {
            if (pkg.isBlank()) return false
            if (appPkg != null && (pkg == appPkg || pkg.startsWith("$appPkg."))) return true
            if (appRootPrefix != null && (pkg == appRootPrefix || pkg.startsWith("$appRootPrefix."))) return true
            return false
        }

        private fun looksObfuscatedShortPackage(pkg: String): Boolean {
            if (pkg.isBlank()) return true
            val segments = pkg.split('.').filter { it.isNotBlank() }
            if (segments.isEmpty()) return true
            return segments.all { it.length <= 2 }
        }
    }
}
