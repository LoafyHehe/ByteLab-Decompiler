package com.example.core.engine

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import kotlinx.serialization.Serializable
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * High-level CX File Explorer Library categories for browsing real files on device.
 */
enum class LibrarySection(val label: String) {
    IMAGES("Images"),
    AUDIO("Audio"),
    VIDEOS("Videos"),
    DOCUMENTS("Documents"),
    APKS("Apps / APKs"),
    RECENT("Recent"),
    LARGE("Large Files")
}

@Serializable
data class FolderBookmark(
    val path: String,
    val label: String
)

data class StorageCategoryStat(
    val label: String,
    val bytes: Long,
    val fileCount: Int,
    val colorKey: String
)

data class DuplicateFileGroup(
    val label: String,
    val sizeBytes: Long,
    val files: List<DeviceFileEntry>
) {
    val reclaimableBytes: Long get() = sizeBytes * (files.size - 1).coerceAtLeast(0)
}

data class StorageAnalysisReport(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val categories: List<StorageCategoryStat> = emptyList(),
    val largeFiles: List<DeviceFileEntry> = emptyList(),
    val tempFiles: List<DeviceFileEntry> = emptyList(),
    val duplicateGroups: List<DuplicateFileGroup> = emptyList(),
    val cacheBytes: Long = 0L,
    val workspaceBytes: Long = 0L,
    val hasAllFilesAccess: Boolean = false
)

enum class ClipboardOp {
    COPY,
    MOVE
}

data class FileClipboard(
    val entries: List<DeviceFileEntry>,
    val operation: ClipboardOp
)

/**
 * Companion utilities for CX-style File Explorer features:
 * - All Files Access detection & Settings intent (optional, user-initiated)
 * - Copy / Move / Compress-to-ZIP operations
 * - MediaStore Library scanning (Images, Audio, Video, Documents, Recent, Large)
 * - Storage space breakdown & Large Files analyzer
 * - Share / Open With via FileProvider
 * - Resolving playable Uri for local files, content URIs, and ZIP-nested media
 */
object DeviceFileTools {

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { Environment.isExternalStorageManager() }.getOrDefault(false)
        } else {
            true
        }
    }

    fun buildAllFilesAccessIntent(context: Context): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
            }.getOrElse {
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            }
        } else {
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${context.packageName}")
            )
        }
    }

    fun isImageFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in DeviceFileBrowser.IMAGE_EXTS
    }

    fun isVideoFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in DeviceFileBrowser.VIDEO_EXTS
    }

    fun isAudioFile(name: String): Boolean {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in DeviceFileBrowser.AUDIO_EXTS
    }

    fun isMediaFile(name: String): Boolean =
        isImageFile(name) || isVideoFile(name) || isAudioFile(name)

    fun mimeTypeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return when (ext) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg", "opus" -> "audio/ogg"
            "m4a" -> "audio/mp4"
            "aac" -> "audio/aac"
            "flac" -> "audio/flac"
            "wma" -> "audio/x-ms-wma"
            "mp4", "m4v" -> "video/mp4"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            "avi" -> "video/x-msvideo"
            "mov" -> "video/quicktime"
            "3gp" -> "video/3gpp"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            "heic", "heif" -> "image/heif"
            "pdf" -> "application/pdf"
            "apk", "apks", "xapk" -> "application/vnd.android.package-archive"
            "zip" -> "application/zip"
            "txt", "log", "md", "csv", "json", "xml", "java", "kt", "py", "cs", "js", "html", "css" -> "text/plain"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    fun formatDurationMs(durationMs: Long): String {
        if (durationMs <= 0L) return "0:00"
        val totalSec = durationMs / 1000L
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hrs, mins, secs)
        } else {
            String.format(Locale.US, "%d:%02d", mins, secs)
        }
    }

    fun uriForSharing(context: Context, entry: DeviceFileEntry, cacheDir: File): Uri? {
        return resolvePlayableUri(context, entry, cacheDir)?.let { uri ->
            if (uri.scheme == "file" && uri.path != null) {
                runCatching {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        File(uri.path!!)
                    )
                }.getOrNull()
            } else {
                uri
            }
        }
    }

    fun resolvePlayableUri(context: Context, entry: DeviceFileEntry, cacheDir: File): Uri? {
        // 1. Entry inside a ZIP archive: extract just this file into temp cache for playback/viewing
        val archivePath = entry.archiveInternalPath
        if (archivePath != null && entry.localPath != null && !entry.isDirectory) {
            val zipFile = File(entry.localPath)
            if (zipFile.exists()) {
                val safeName = entry.name.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
                val previewDir = File(cacheDir, "zip_media_preview").apply { mkdirs() }
                val outFile = File(previewDir, "${zipFile.name.hashCode()}_${archivePath.hashCode()}_$safeName")
                if (!outFile.exists() || outFile.length() == 0L) {
                    val ok = DeviceFileBrowser(context).extractSingleZipEntry(zipFile, archivePath, outFile)
                    if (!ok) return null
                }
                return Uri.fromFile(outFile)
            }
        }
        // 2. Direct local file
        if (entry.localPath != null) {
            val f = File(entry.localPath)
            if (f.exists()) return Uri.fromFile(f)
        }
        // 3. SAF / MediaStore content URI
        return entry.documentUri
    }

    fun createOpenWithIntent(context: Context, entry: DeviceFileEntry): Intent? {
        val uri = uriForSharing(context, entry, context.cacheDir) ?: return null
        val mime = mimeTypeFor(entry.name)
        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newRawUri(entry.name, uri)
        }
    }

    fun createShareIntent(context: Context, entries: List<DeviceFileEntry>): Intent? {
        val uris = entries.filter { !it.isDirectory }.mapNotNull { uriForSharing(context, it, context.cacheDir) }
        if (uris.isEmpty()) return null
        return if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeTypeFor(entries.first().name)
                putExtra(Intent.EXTRA_STREAM, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newRawUri(entries.first().name, uris.first())
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    fun copyLocalRecursive(source: File, destDir: File): Result<File> = runCatching {
        require(source.exists()) { "Source '${source.name}' does not exist." }
        destDir.mkdirs()
        val target = nonCollidingTarget(destDir, source.name)
        if (source.isDirectory) {
            val srcCanonical = source.canonicalPath
            val dstCanonical = target.canonicalPath
            require(!dstCanonical.startsWith(srcCanonical + File.separator)) {
                "Cannot copy a folder into itself."
            }
            source.copyRecursively(target, overwrite = false)
        } else {
            copyFileStream(source, target)
        }
        target
    }

    fun moveLocalEntry(source: File, destDir: File): Result<File> = runCatching {
        require(source.exists()) { "Source '${source.name}' does not exist." }
        destDir.mkdirs()
        val target = nonCollidingTarget(destDir, source.name)
        if (source.parentFile?.canonicalPath == destDir.canonicalPath) {
            return@runCatching source
        }
        if (source.isDirectory) {
            val srcCanonical = source.canonicalPath
            val dstCanonical = target.canonicalPath
            require(!dstCanonical.startsWith(srcCanonical + File.separator)) {
                "Cannot move a folder into itself."
            }
        }
        if (source.renameTo(target)) {
            target
        } else {
            if (source.isDirectory) {
                source.copyRecursively(target, overwrite = false)
                source.deleteRecursively()
            } else {
                copyFileStream(source, target)
                source.delete()
            }
            target
        }
    }

    fun copyEntryToLocalDir(context: Context, entry: DeviceFileEntry, destDir: File): Result<File> = runCatching {
        val local = entry.localPath
        if (local != null && entry.archiveInternalPath == null) {
            return copyLocalRecursive(File(local), destDir)
        }
        val uri = entry.documentUri
        if (uri != null) {
            destDir.mkdirs()
            val target = nonCollidingTarget(destDir, entry.name)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(target).use { output ->
                    val buf = ByteArray(32 * 1024)
                    var read = input.read(buf)
                    while (read > 0) {
                        output.write(buf, 0, read)
                        read = input.read(buf)
                    }
                }
            } ?: error("Cannot read '${entry.name}'.")
            return@runCatching target
        }
        error("Unsupported entry for copy.")
    }

    fun compressEntriesToZip(
        context: Context,
        entries: List<DeviceFileEntry>,
        outputZipFile: File
    ): Result<Int> = runCatching {
        require(entries.isNotEmpty()) { "No items selected to compress." }
        outputZipFile.parentFile?.mkdirs()
        var addedCount = 0
        val buf = ByteArray(32 * 1024)

        ZipOutputStream(BufferedOutputStream(FileOutputStream(outputZipFile), 32 * 1024)).use { zos ->
            val seen = HashSet<String>()

            fun writeStream(entryName: String, input: java.io.InputStream) {
                val safe = entryName.trimStart('/')
                if (safe.isEmpty() || !seen.add(safe)) return
                zos.putNextEntry(ZipEntry(safe))
                var read = input.read(buf)
                while (read > 0) {
                    zos.write(buf, 0, read)
                    read = input.read(buf)
                }
                zos.closeEntry()
                addedCount++
            }

            fun addFileRecursive(file: File, basePath: String) {
                if (!file.exists()) return
                if (file.isDirectory) {
                    val children = file.listFiles() ?: return
                    for (child in children) {
                        addFileRecursive(child, "$basePath/${child.name}")
                    }
                } else {
                    runCatching {
                        FileInputStream(file).use { fis -> writeStream(basePath, fis) }
                    }
                }
            }

            for (entry in entries) {
                val local = entry.localPath
                if (local != null && entry.archiveInternalPath == null) {
                    addFileRecursive(File(local), entry.name)
                } else if (entry.documentUri != null && !entry.isDirectory) {
                    runCatching {
                        context.contentResolver.openInputStream(entry.documentUri)?.use { input ->
                            writeStream(entry.name, input)
                        }
                    }
                }
            }
        }
        addedCount
    }

    fun nonCollidingTarget(destDir: File, desiredName: String): File {
        var candidate = File(destDir, desiredName)
        if (!candidate.exists()) return candidate
        val dot = desiredName.lastIndexOf('.')
        val base = if (dot > 0) desiredName.substring(0, dot) else desiredName
        val ext = if (dot > 0) desiredName.substring(dot) else ""
        var i = 1
        while (candidate.exists() && i < 999) {
            candidate = File(destDir, "$base ($i)$ext")
            i++
        }
        return candidate
    }

    private fun copyFileStream(src: File, dst: File) {
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { output ->
                val buf = ByteArray(64 * 1024)
                var read = input.read(buf)
                while (read > 0) {
                    output.write(buf, 0, read)
                    read = input.read(buf)
                }
            }
        }
    }

    /**
     * Queries MediaStore + readable local folders for real Images, Audio, Video, Documents,
     * Recent files, APKs, and Large Files.
     */
    fun queryLibrary(
        context: Context,
        browser: DeviceFileBrowser,
        section: LibrarySection,
        sortMode: DeviceSortMode = DeviceSortMode.DATE_DESC,
        searchQuery: String = ""
    ): DeviceDirectoryListing {
        val seen = HashSet<String>()
        val results = ArrayList<DeviceFileEntry>()
        val q = searchQuery.trim()

        fun addIfMatches(entry: DeviceFileEntry) {
            if (entry.isDirectory) return
            if (q.isNotEmpty() && !entry.name.contains(q, ignoreCase = true)) return
            val key = "${entry.name.lowercase(Locale.US)}:${entry.sizeBytes}"
            if (seen.add(key)) results.add(entry)
        }

        val cr = context.contentResolver
        when (section) {
            LibrarySection.IMAGES -> {
                queryMediaStoreTable(
                    cr = cr,
                    uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    idCol = MediaStore.Images.Media._ID,
                    nameCol = MediaStore.Images.Media.DISPLAY_NAME,
                    sizeCol = MediaStore.Images.Media.SIZE,
                    modCol = MediaStore.Images.Media.DATE_MODIFIED,
                    dataCol = MediaStore.Images.Media.DATA,
                    extraCol = null,
                    subtitleFallback = "Image",
                    onEntry = ::addIfMatches
                )
            }
            LibrarySection.VIDEOS -> {
                queryMediaStoreTable(
                    cr = cr,
                    uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    idCol = MediaStore.Video.Media._ID,
                    nameCol = MediaStore.Video.Media.DISPLAY_NAME,
                    sizeCol = MediaStore.Video.Media.SIZE,
                    modCol = MediaStore.Video.Media.DATE_MODIFIED,
                    dataCol = MediaStore.Video.Media.DATA,
                    extraCol = MediaStore.Video.Media.DURATION,
                    subtitleFallback = "Video",
                    onEntry = ::addIfMatches
                )
            }
            LibrarySection.AUDIO -> {
                queryMediaStoreTable(
                    cr = cr,
                    uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    idCol = MediaStore.Audio.Media._ID,
                    nameCol = MediaStore.Audio.Media.DISPLAY_NAME,
                    sizeCol = MediaStore.Audio.Media.SIZE,
                    modCol = MediaStore.Audio.Media.DATE_MODIFIED,
                    dataCol = MediaStore.Audio.Media.DATA,
                    extraCol = MediaStore.Audio.Media.DURATION,
                    subtitleFallback = "Audio",
                    onEntry = ::addIfMatches
                )
            }
            LibrarySection.DOCUMENTS, LibrarySection.APKS, LibrarySection.RECENT, LibrarySection.LARGE -> {
                val filesUri = MediaStore.Files.getContentUri("external")
                queryMediaStoreTable(
                    cr = cr,
                    uri = filesUri,
                    idCol = MediaStore.Files.FileColumns._ID,
                    nameCol = MediaStore.Files.FileColumns.DISPLAY_NAME,
                    sizeCol = MediaStore.Files.FileColumns.SIZE,
                    modCol = MediaStore.Files.FileColumns.DATE_MODIFIED,
                    dataCol = MediaStore.Files.FileColumns.DATA,
                    extraCol = null,
                    subtitleFallback = null,
                    limit = 500
                ) { entry ->
                    val ext = entry.extension.lowercase(Locale.US)
                    val keep = when (section) {
                        LibrarySection.DOCUMENTS -> ext in DeviceFileBrowser.DOC_EXTS
                        LibrarySection.APKS -> ext in DeviceFileBrowser.APK_EXTS
                        LibrarySection.LARGE -> entry.sizeBytes >= 10L * 1024L * 1024L
                        else -> entry.sizeBytes > 0L
                    }
                    if (keep) addIfMatches(entry)
                }
            }
        }

        // Also scan readable local folders (covers everything immediately when All Files Access is granted)
        val roots = listOf(
            browser.internalStorageRoot(),
            browser.downloadsFolder(),
            browser.documentsFolder(),
            File(browser.internalStorageRoot(), "DCIM"),
            File(browser.internalStorageRoot(), "Pictures"),
            File(browser.internalStorageRoot(), "Music"),
            File(browser.internalStorageRoot(), "Movies")
        ).distinctBy { it.absolutePath }

        for (root in roots) {
            if (!root.exists() || !root.canRead()) continue
            walkFilesBounded(root, maxDepth = if (hasAllFilesAccess()) 4 else 2, maxFiles = 600) { f ->
                val ext = f.extension.lowercase(Locale.US)
                val keep = when (section) {
                    LibrarySection.IMAGES -> ext in DeviceFileBrowser.IMAGE_EXTS
                    LibrarySection.VIDEOS -> ext in DeviceFileBrowser.VIDEO_EXTS
                    LibrarySection.AUDIO -> ext in DeviceFileBrowser.AUDIO_EXTS
                    LibrarySection.DOCUMENTS -> ext in DeviceFileBrowser.DOC_EXTS
                    LibrarySection.APKS -> ext in DeviceFileBrowser.APK_EXTS
                    LibrarySection.LARGE -> f.length() >= 10L * 1024L * 1024L
                    LibrarySection.RECENT -> true
                }
                if (keep) {
                    addIfMatches(
                        DeviceFileEntry(
                            id = "file:${f.absolutePath}",
                            name = f.name,
                            isDirectory = false,
                            sizeBytes = f.length(),
                            lastModifiedMs = f.lastModified(),
                            extension = ext,
                            localPath = f.absolutePath,
                            isInspectable = DeviceFileBrowser.isInspectableBinary(f.name),
                            categoryBadge = DeviceFileBrowser.categoryBadgeFor(f.name),
                            subtitleHint = f.parentFile?.name,
                            isArchive = DeviceFileBrowser.isArchiveFile(f.name),
                            category = DeviceFileBrowser.classifyCategory(f.name, ext)
                        )
                    )
                }
            }
        }

        val effectiveSort = when {
            section == LibrarySection.LARGE -> DeviceSortMode.SIZE_DESC
            else -> sortMode
        }
        val sorted = when (effectiveSort) {
            DeviceSortMode.NAME_ASC -> results.sortedBy { it.name.lowercase(Locale.US) }
            DeviceSortMode.NAME_DESC -> results.sortedByDescending { it.name.lowercase(Locale.US) }
            DeviceSortMode.SIZE_DESC -> results.sortedByDescending { it.sizeBytes }
            DeviceSortMode.SIZE_ASC -> results.sortedBy { it.sizeBytes }
            DeviceSortMode.DATE_DESC -> results.sortedByDescending { it.lastModifiedMs }
            DeviceSortMode.DATE_ASC -> results.sortedBy { if (it.lastModifiedMs <= 0L) Long.MAX_VALUE else it.lastModifiedMs }
            DeviceSortMode.TYPE -> results.sortedWith(compareBy({ it.extension }, { it.name.lowercase(Locale.US) }))
        }

        val missingAccess = !hasAllFilesAccess()
        val hint = if (sorted.isEmpty() && missingAccess) {
            "Enable \"All files access\" to see every ${section.label.lowercase(Locale.US)} file directly inside ByteLab."
        } else if (sorted.isEmpty()) {
            "No ${section.label.lowercase(Locale.US)} files found on device."
        } else null

        return DeviceDirectoryListing(
            title = section.label,
            pathLabel = "library://${section.name.lowercase(Locale.US)}",
            breadcrumbs = listOf(section.label to section.name),
            entries = sorted,
            accessRestricted = sorted.isEmpty() && missingAccess,
            restrictionHint = hint,
            isWritable = hasAllFilesAccess()
        )
    }

    fun analyzeStorage(context: Context, browser: DeviceFileBrowser): StorageAnalysisReport {
        val root = browser.internalStorageRoot()
        val (total, free) = runCatching {
            val sf = StatFs(root.absolutePath)
            sf.totalBytes to sf.availableBytes
        }.getOrDefault(0L to 0L)
        val used = (total - free).coerceAtLeast(0L)

        var imgBytes = 0L; var imgCnt = 0
        var vidBytes = 0L; var vidCnt = 0
        var audBytes = 0L; var audCnt = 0
        var docBytes = 0L; var docCnt = 0
        var apkBytes = 0L; var apkCnt = 0
        var arcBytes = 0L; var arcCnt = 0
        var othBytes = 0L; var othCnt = 0

        val allLarge = ArrayList<DeviceFileEntry>()
        val allTemp = ArrayList<DeviceFileEntry>()
        val allScanned = ArrayList<DeviceFileEntry>()
        val seen = HashSet<String>()

        fun accountFile(entry: DeviceFileEntry) {
            val key = "${entry.name}:${entry.sizeBytes}:${entry.localPath ?: entry.documentUri}"
            if (!seen.add(key)) return
            val ext = entry.extension.lowercase(Locale.US)
            val sz = entry.sizeBytes.coerceAtLeast(0L)
            when {
                ext in DeviceFileBrowser.IMAGE_EXTS -> { imgBytes += sz; imgCnt++ }
                ext in DeviceFileBrowser.VIDEO_EXTS -> { vidBytes += sz; vidCnt++ }
                ext in DeviceFileBrowser.AUDIO_EXTS -> { audBytes += sz; audCnt++ }
                ext in DeviceFileBrowser.DOC_EXTS -> { docBytes += sz; docCnt++ }
                ext in DeviceFileBrowser.APK_EXTS -> { apkBytes += sz; apkCnt++ }
                ext in DeviceFileBrowser.ARCHIVE_CONTAINER_EXTS -> { arcBytes += sz; arcCnt++ }
                else -> { othBytes += sz; othCnt++ }
            }
            allScanned.add(entry)
            if (sz >= 5L * 1024L * 1024L) {
                allLarge.add(entry)
            }
            if (isTempOrJunkFile(entry.name)) {
                allTemp.add(entry)
            }
        }

        val allFiles = queryLibrary(context, browser, LibrarySection.RECENT, DeviceSortMode.SIZE_DESC, "")
        allFiles.entries.forEach(::accountFile)

        // Include readable top-level storage walk when permitted
        if (root.exists() && root.canRead()) {
            walkFilesBounded(root, maxDepth = if (hasAllFilesAccess()) 4 else 2, maxFiles = 1200) { f ->
                val ext = f.extension.lowercase(Locale.US)
                accountFile(
                    DeviceFileEntry(
                        id = "file:${f.absolutePath}",
                        name = f.name,
                        isDirectory = false,
                        sizeBytes = f.length(),
                        lastModifiedMs = f.lastModified(),
                        extension = ext,
                        localPath = f.absolutePath,
                        isInspectable = DeviceFileBrowser.isInspectableBinary(f.name),
                        categoryBadge = DeviceFileBrowser.categoryBadgeFor(f.name),
                        subtitleHint = f.parentFile?.name,
                        isArchive = DeviceFileBrowser.isArchiveFile(f.name),
                        category = DeviceFileBrowser.classifyCategory(f.name, ext)
                    )
                )
            }
        }

        val cacheBytes = dirSizeBounded(context.cacheDir)
        val workspaceBytes = dirSizeBounded(WorkspacePaths.workspacesDir(context.filesDir))

        val categories = listOf(
            StorageCategoryStat("Videos", vidBytes, vidCnt, "rose"),
            StorageCategoryStat("Images", imgBytes, imgCnt, "teal"),
            StorageCategoryStat("Audio", audBytes, audCnt, "orange"),
            StorageCategoryStat("Apps / APKs", apkBytes, apkCnt, "amber"),
            StorageCategoryStat("Archives", arcBytes, arcCnt, "indigo"),
            StorageCategoryStat("Documents", docBytes, docCnt, "cobalt"),
            StorageCategoryStat("Other", othBytes, othCnt, "slate")
        ).sortedByDescending { it.bytes }

        return StorageAnalysisReport(
            totalBytes = total,
            usedBytes = used,
            freeBytes = free,
            categories = categories,
            largeFiles = allLarge.sortedByDescending { it.sizeBytes }.take(25),
            tempFiles = allTemp.sortedByDescending { it.sizeBytes }.take(25),
            duplicateGroups = findDuplicateGroups(allScanned),
            cacheBytes = cacheBytes,
            workspaceBytes = workspaceBytes,
            hasAllFilesAccess = hasAllFilesAccess()
        )
    }

    private val TEMP_EXTENSIONS = setOf("tmp", "temp", "bak", "old", "log", "part", "crdownload", "download", "swp", "dmp")
    private val JUNK_EXACT_NAMES = setOf("thumbs.db", ".ds_store", "desktop.ini")

    /**
     * Identifies common temporary, leftover download, and OS junk files without touching user media or documents.
     */
    fun isTempOrJunkFile(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        if (lower in JUNK_EXACT_NAMES) return true
        if (lower.endsWith("~")) return true
        val ext = lower.substringAfterLast('.', "")
        return ext in TEMP_EXTENSIONS
    }

    /**
     * Detects duplicate files using size + name bucketing followed by a bounded head/tail SHA-256
     * fingerprint for local readable files so distinct files sharing a name and size are not falsely grouped.
     */
    fun findDuplicateGroups(
        entries: List<DeviceFileEntry>,
        minSizeBytes: Long = 64L * 1024L,
        maxGroups: Int = 15
    ): List<DuplicateFileGroup> {
        val bySizeAndName = entries
            .asSequence()
            .filter { !it.isDirectory && it.sizeBytes >= minSizeBytes }
            .groupBy { it.sizeBytes to it.name.lowercase(Locale.US) }
            .filterValues { it.size >= 2 }

        val groups = ArrayList<DuplicateFileGroup>()
        for ((key, bucket) in bySizeAndName) {
            val (size, _) = key
            val refined = bucket.groupBy { entry ->
                val path = entry.localPath
                if (path != null) fastContentFingerprint(File(path)) ?: "unreadable:${entry.id}"
                else "uri:${entry.sizeBytes}:${entry.name.lowercase(Locale.US)}"
            }
            for ((fp, matches) in refined) {
                if (matches.size >= 2 && !fp.startsWith("unreadable:")) {
                    groups.add(
                        DuplicateFileGroup(
                            label = matches.first().name,
                            sizeBytes = size,
                            files = matches.sortedBy { it.localPath ?: it.id }
                        )
                    )
                }
            }
        }
        return groups.sortedByDescending { it.reclaimableBytes }.take(maxGroups)
    }

    private fun fastContentFingerprint(file: File): String? = runCatching {
        if (!file.exists() || !file.canRead()) return@runCatching null
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val len = file.length()
        val sample = 64 * 1024
        val buf = ByteArray(minOf(sample.toLong(), len).toInt().coerceAtLeast(1))
        java.io.RandomAccessFile(file, "r").use { raf ->
            val headRead = raf.read(buf)
            if (headRead > 0) digest.update(buf, 0, headRead)
            if (len > sample) {
                raf.seek((len - sample).coerceAtLeast(0L))
                val tailRead = raf.read(buf)
                if (tailRead > 0) digest.update(buf, 0, tailRead)
            }
        }
        digest.digest().take(8).joinToString("") { "%02x".format(it) } + ":$len"
    }.getOrNull()

    private fun queryMediaStoreTable(
        cr: android.content.ContentResolver,
        uri: Uri,
        idCol: String,
        nameCol: String,
        sizeCol: String,
        modCol: String,
        dataCol: String,
        extraCol: String?,
        subtitleFallback: String?,
        limit: Int = 350,
        onEntry: (DeviceFileEntry) -> Unit
    ) {
        runCatching {
            val cols = buildList {
                add(idCol); add(nameCol); add(sizeCol); add(modCol); add(dataCol)
                if (extraCol != null) add(extraCol)
            }.toTypedArray()
            cr.query(uri, cols, null, null, "$modCol DESC")?.use { c ->
                val idIdx = c.getColumnIndex(idCol)
                val nameIdx = c.getColumnIndex(nameCol)
                val sizeIdx = c.getColumnIndex(sizeCol)
                val modIdx = c.getColumnIndex(modCol)
                val dataIdx = c.getColumnIndex(dataCol)
                val extraIdx = extraCol?.let { c.getColumnIndex(it) } ?: -1
                var count = 0
                while (c.moveToNext() && count < limit) {
                    val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                    val rawPath = if (dataIdx >= 0 && !c.isNull(dataIdx)) c.getString(dataIdx) else null
                    val name = (if (nameIdx >= 0 && !c.isNull(nameIdx)) c.getString(nameIdx) else null)
                        ?: rawPath?.substringAfterLast('/')
                        ?: continue
                    if (name.isBlank()) continue
                    val size = if (sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                    val mod = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) * 1000L else 0L
                    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                    val durationMs = if (extraIdx >= 0 && !c.isNull(extraIdx)) c.getLong(extraIdx) else 0L
                    val contentUri = Uri.withAppendedPath(uri, id.toString())
                    val localFile = rawPath?.let { File(it) }?.takeIf { it.exists() && it.canRead() }
                    val subtitle = when {
                        durationMs > 0L -> formatDurationMs(durationMs)
                        subtitleFallback != null -> subtitleFallback
                        else -> localFile?.parentFile?.name
                    }
                    count++
                    onEntry(
                        DeviceFileEntry(
                            id = if (localFile != null) "file:${localFile.absolutePath}" else "ms:$uri:$id",
                            name = name,
                            isDirectory = false,
                            sizeBytes = size,
                            lastModifiedMs = mod,
                            extension = ext,
                            localPath = localFile?.absolutePath,
                            documentUri = contentUri,
                            isInspectable = DeviceFileBrowser.isInspectableBinary(name),
                            categoryBadge = DeviceFileBrowser.categoryBadgeFor(name),
                            subtitleHint = subtitle,
                            isArchive = DeviceFileBrowser.isArchiveFile(name),
                            category = DeviceFileBrowser.classifyCategory(name, ext)
                        )
                    )
                }
            }
        }
    }

    private fun walkFilesBounded(
        root: File,
        maxDepth: Int,
        maxFiles: Int,
        onFile: (File) -> Unit
    ) {
        var visited = 0
        fun walk(dir: File, depth: Int) {
            if (visited >= maxFiles || depth > maxDepth) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (visited >= maxFiles) break
                if (child.name.startsWith(".")) continue
                if (child.isDirectory) {
                    if (child.name == "Android" && depth == 0) continue // skip Android/data restricted tree
                    if (depth < maxDepth) walk(child, depth + 1)
                } else {
                    visited++
                    onFile(child)
                }
            }
        }
        walk(root, 0)
    }

    private fun dirSizeBounded(dir: File, maxFiles: Int = 2000): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        var count = 0
        fun walk(d: File) {
            if (count >= maxFiles) return
            val children = d.listFiles() ?: return
            for (c in children) {
                if (count >= maxFiles) break
                if (c.isDirectory) walk(c)
                else {
                    total += c.length()
                    count++
                }
            }
        }
        walk(dir)
        return total
    }
}
