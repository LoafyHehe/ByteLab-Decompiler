package com.example.core.engine

import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.util.zip.ZipFile

/**
 * Pure-JVM Split-Screen Line Diff & APK / Package Version Diffing engine.
 */
object PackageDiffEngine {

    enum class DiffLineKind {
        EQUAL,
        ADDED,
        REMOVED,
        MODIFIED
    }

    data class SideBySideDiffRow(
        val leftLineNum: Int?,
        val rightLineNum: Int?,
        val leftText: String,
        val rightText: String,
        val kind: DiffLineKind
    )

    data class SideBySideDiffResult(
        val rows: List<SideBySideDiffRow>,
        val addedLines: Int,
        val removedLines: Int,
        val modifiedLines: Int,
        val equalLines: Int
    )

    enum class ArchiveEntryDiffStatus {
        ADDED,
        REMOVED,
        MODIFIED,
        UNCHANGED
    }

    data class ArchiveEntryDiff(
        val path: String,
        val status: ArchiveEntryDiffStatus,
        val oldSize: Long,
        val newSize: Long
    ) {
        val deltaBytes: Long get() = newSize - oldSize
    }

    data class PackageDiffReport(
        val leftName: String,
        val rightName: String,
        val leftSizeBytes: Long,
        val rightSizeBytes: Long,
        val addedEntries: List<ArchiveEntryDiff>,
        val removedEntries: List<ArchiveEntryDiff>,
        val modifiedEntries: List<ArchiveEntryDiff>,
        val unchangedCount: Int,
        val addedPermissions: List<String>,
        val removedPermissions: List<String>,
        val notes: List<String>
    )

    fun computeSideBySideDiff(leftText: String, rightText: String, maxLines: Int = 2500): SideBySideDiffResult {
        val left = leftText.lines().take(maxLines)
        val right = rightText.lines().take(maxLines)

        // Myers / DP LCS bounded safely for responsive UI
        val n = left.size
        val m = right.size
        val useSimpleFallback = n * m > 1_200_000

        val rawOps = ArrayList<Triple<DiffLineKind, Int?, Int?>>()
        if (!useSimpleFallback) {
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) {
                val lLine = left[i]
                for (j in m - 1 downTo 0) {
                    dp[i][j] = if (lLine == right[j]) {
                        1 + dp[i + 1][j + 1]
                    } else {
                        maxOf(dp[i + 1][j], dp[i][j + 1])
                    }
                }
            }
            var i = 0
            var j = 0
            while (i < n && j < m) {
                when {
                    left[i] == right[j] -> {
                        rawOps.add(Triple(DiffLineKind.EQUAL, i, j))
                        i++; j++
                    }
                    dp[i + 1][j] >= dp[i][j + 1] -> {
                        rawOps.add(Triple(DiffLineKind.REMOVED, i, null))
                        i++
                    }
                    else -> {
                        rawOps.add(Triple(DiffLineKind.ADDED, null, j))
                        j++
                    }
                }
            }
            while (i < n) rawOps.add(Triple(DiffLineKind.REMOVED, i++, null))
            while (j < m) rawOps.add(Triple(DiffLineKind.ADDED, null, j++))
        } else {
            val max = maxOf(n, m)
            for (idx in 0 until max) {
                val l = left.getOrNull(idx)
                val r = right.getOrNull(idx)
                when {
                    l != null && r != null && l == r -> rawOps.add(Triple(DiffLineKind.EQUAL, idx, idx))
                    l != null && r != null -> {
                        rawOps.add(Triple(DiffLineKind.REMOVED, idx, null))
                        rawOps.add(Triple(DiffLineKind.ADDED, null, idx))
                    }
                    l != null -> rawOps.add(Triple(DiffLineKind.REMOVED, idx, null))
                    r != null -> rawOps.add(Triple(DiffLineKind.ADDED, null, idx))
                }
            }
        }

        // Pair consecutive REMOVED + ADDED into MODIFIED side-by-side rows cleanly
        val rows = ArrayList<SideBySideDiffRow>(rawOps.size)
        var idx = 0
        var added = 0
        var removed = 0
        var modified = 0
        var equal = 0
        while (idx < rawOps.size) {
            val cur = rawOps[idx]
            if (cur.first == DiffLineKind.REMOVED) {
                val remList = ArrayList<Int>()
                while (idx < rawOps.size && rawOps[idx].first == DiffLineKind.REMOVED) {
                    remList.add(rawOps[idx].second!!)
                    idx++
                }
                val addList = ArrayList<Int>()
                while (idx < rawOps.size && rawOps[idx].first == DiffLineKind.ADDED) {
                    addList.add(rawOps[idx].third!!)
                    idx++
                }
                val paired = minOf(remList.size, addList.size)
                for (k in 0 until paired) {
                    val li = remList[k]
                    val ri = addList[k]
                    rows.add(SideBySideDiffRow(li + 1, ri + 1, left[li], right[ri], DiffLineKind.MODIFIED))
                    modified++
                }
                for (k in paired until remList.size) {
                    val li = remList[k]
                    rows.add(SideBySideDiffRow(li + 1, null, left[li], "", DiffLineKind.REMOVED))
                    removed++
                }
                for (k in paired until addList.size) {
                    val ri = addList[k]
                    rows.add(SideBySideDiffRow(null, ri + 1, "", right[ri], DiffLineKind.ADDED))
                    added++
                }
            } else if (cur.first == DiffLineKind.ADDED) {
                val ri = cur.third!!
                rows.add(SideBySideDiffRow(null, ri + 1, "", right[ri], DiffLineKind.ADDED))
                added++
                idx++
            } else {
                val li = cur.second!!
                val ri = cur.third!!
                rows.add(SideBySideDiffRow(li + 1, ri + 1, left[li], right[ri], DiffLineKind.EQUAL))
                equal++
                idx++
            }
        }

        return SideBySideDiffResult(
            rows = rows,
            addedLines = added,
            removedLines = removed,
            modifiedLines = modified,
            equalLines = equal
        )
    }

    fun diffArchives(
        leftFile: File,
        rightFile: File,
        archiveReader: StreamingArchiveReader = StreamingArchiveReader()
    ): PackageDiffReport {
        val leftIsZip = archiveReader.isZipArchive(leftFile)
        val rightIsZip = archiveReader.isZipArchive(rightFile)
        val notes = ArrayList<String>()

        val added = ArrayList<ArchiveEntryDiff>()
        val removed = ArrayList<ArchiveEntryDiff>()
        val modified = ArrayList<ArchiveEntryDiff>()
        var unchanged = 0

        var usedRustDiff = false
        if (leftIsZip && rightIsZip && NativeBridge.isAvailable) {
            val raw = NativeBridge.diffArchivesJson(leftFile.absolutePath, rightFile.absolutePath)
            if (raw != null) {
                val parsed = runCatching {
                    val obj = Json.parseToJsonElement(raw).jsonObject
                    if (obj["ok"]?.jsonPrimitive?.booleanOrNull == true) {
                        fun parseList(key: String, status: ArchiveEntryDiffStatus): List<ArchiveEntryDiff> =
                            obj[key]?.jsonArray?.mapNotNull { el ->
                                val item = el.jsonObject
                                val p = item["path"]?.jsonPrimitive?.content ?: return@mapNotNull null
                                ArchiveEntryDiff(
                                    path = p,
                                    status = status,
                                    oldSize = item["old_size"]?.jsonPrimitive?.longOrNull ?: 0L,
                                    newSize = item["new_size"]?.jsonPrimitive?.longOrNull ?: 0L
                                )
                            }.orEmpty()
                        added.addAll(parseList("added_entries", ArchiveEntryDiffStatus.ADDED))
                        removed.addAll(parseList("removed_entries", ArchiveEntryDiffStatus.REMOVED))
                        modified.addAll(parseList("modified_entries", ArchiveEntryDiffStatus.MODIFIED))
                        unchanged = obj["unchanged_count"]?.jsonPrimitive?.intOrNull ?: 0
                        true
                    } else false
                }.getOrDefault(false)
                usedRustDiff = parsed
            }
        }

        if (!usedRustDiff) {
            val leftEntries = if (leftIsZip) {
                archiveReader.listEntriesLazily(leftFile).filter { !it.isDirectory }.associateBy { it.path }
            } else {
                mapOf(leftFile.name to ArchiveEntryMeta(leftFile.name, leftFile.length(), leftFile.length(), leftFile.length(), 0, false))
            }
            val rightEntries = if (rightIsZip) {
                archiveReader.listEntriesLazily(rightFile).filter { !it.isDirectory }.associateBy { it.path }
            } else {
                mapOf(rightFile.name to ArchiveEntryMeta(rightFile.name, rightFile.length(), rightFile.length(), rightFile.length(), 0, false))
            }

            for ((path, rMeta) in rightEntries) {
                val lMeta = leftEntries[path]
                if (lMeta == null) {
                    added.add(ArchiveEntryDiff(path, ArchiveEntryDiffStatus.ADDED, 0L, rMeta.uncompressedSize))
                } else if (lMeta.crc32 != rMeta.crc32 || lMeta.uncompressedSize != rMeta.uncompressedSize) {
                    modified.add(ArchiveEntryDiff(path, ArchiveEntryDiffStatus.MODIFIED, lMeta.uncompressedSize, rMeta.uncompressedSize))
                } else {
                    unchanged++
                }
            }
            for ((path, lMeta) in leftEntries) {
                if (!rightEntries.containsKey(path)) {
                    removed.add(ArchiveEntryDiff(path, ArchiveEntryDiffStatus.REMOVED, lMeta.uncompressedSize, 0L))
                }
            }
        } else {
            notes.add("Diff computed by native Rust central-directory engine")
        }

        val leftPerms = extractManifestPermissions(leftFile, leftIsZip, archiveReader)
        val rightPerms = extractManifestPermissions(rightFile, rightIsZip, archiveReader)
        val addedPerms = (rightPerms - leftPerms).sorted()
        val removedPerms = (leftPerms - rightPerms).sorted()

        val sizeDelta = rightFile.length() - leftFile.length()
        notes.add("Package size delta: ${if (sizeDelta >= 0) "+" else ""}$sizeDelta bytes")
        if (addedPerms.isNotEmpty()) notes.add("+${addedPerms.size} new Android permission(s)")
        if (removedPerms.isNotEmpty()) notes.add("-${removedPerms.size} removed Android permission(s)")

        return PackageDiffReport(
            leftName = leftFile.name,
            rightName = rightFile.name,
            leftSizeBytes = leftFile.length(),
            rightSizeBytes = rightFile.length(),
            addedEntries = added.sortedByDescending { it.newSize },
            removedEntries = removed.sortedByDescending { it.oldSize },
            modifiedEntries = modified.sortedByDescending { kotlin.math.abs(it.deltaBytes) },
            unchangedCount = unchanged,
            addedPermissions = addedPerms,
            removedPermissions = removedPerms,
            notes = notes
        )
    }

    fun readEntryTextForDiff(file: File, entryPath: String, maxBytes: Int = 256 * 1024): String {
        return runCatching {
            ZipFile(file).use { zf ->
                val entry = zf.getEntry(entryPath) ?: return "// Entry not present in ${file.name}: $entryPath"
                val bytes = zf.getInputStream(entry).use { it.readNBytes(maxBytes) }
                if (entryPath.endsWith("AndroidManifest.xml", ignoreCase = true) ||
                    (bytes.size >= 4 && bytes[0] == 0x03.toByte() && bytes[1] == 0x00.toByte())
                ) {
                    AxmlDecoder.decode(bytes)
                } else if (WasmDecompiler.isWasmBinary(bytes)) {
                    WasmDecompiler.renderDecompiledOutput(entryPath, bytes)
                } else {
                    val printable = bytes.count { b ->
                        val c = b.toInt() and 0xFF
                        c == 9 || c == 10 || c == 13 || c in 32..126
                    }
                    if (bytes.isEmpty() || printable.toFloat() / bytes.size.toFloat() > 0.72f) {
                        String(bytes, Charsets.UTF_8)
                    } else {
                        bytes.take(2048).chunked(16).mapIndexed { row, chunk ->
                            val hex = chunk.joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }
                            String.format("%06X: %s", row * 16, hex)
                        }.joinToString("\n")
                    }
                }
            }
        }.getOrElse { "// Unable to read $entryPath: ${it.message}" }
    }

    private fun extractManifestPermissions(
        file: File,
        isZip: Boolean,
        archiveReader: StreamingArchiveReader
    ): Set<String> {
        if (!isZip) return emptySet()
        return runCatching {
            val entries = archiveReader.listEntriesLazily(file)
            val mf = entries.firstOrNull {
                it.path == "AndroidManifest.xml" || it.path == "base/manifest/AndroidManifest.xml"
            } ?: return emptySet()
            val bytes = archiveReader.readEntryBounded(file, mf.path, 192 * 1024).bytes
            val xml = AxmlDecoder.decode(bytes)
            AxmlDecoder.extractManifestSummary(xml).permissions.toSet()
        }.getOrDefault(emptySet())
    }
}
