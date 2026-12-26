package com.example.core.engine

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileInputStream
import java.util.Locale

enum class FileCategory(val label: String) {
    ALL("All Files"),
    ARCHIVES("Archives / Zip"),
    DOCUMENTS("Documents"),
    MEDIA("Photos & Videos"),
    AUDIO("Audio"),
    CODE("Code & Scripts"),
    APKS("APKs / DEX"),
    DOTNET_PE("DLL / EXE"),
    IOS_IPA("iOS IPA")
}

enum class DeviceCategoryFilter(val label: String) {
    ALL("All Files"),
    APKS("APKs / DEX"),
    DOTNET_PE("DLL / EXE"),
    IOS_IPA("iOS IPA"),
    ARCHIVES("Archives / Zip"),
    DOCUMENTS("Documents"),
    MEDIA("Media"),
    AUDIO("Audio"),
    CODE("Code")
}

enum class DeviceSortMode(val label: String) {
    NAME_ASC("Name (A-Z)"),
    NAME_DESC("Name (Z-A)"),
    SIZE_DESC("Size (Largest)"),
    SIZE_ASC("Size (Smallest)"),
    DATE_DESC("Modified (Newest)"),
    DATE_ASC("Modified (Oldest)"),
    TYPE("Type")
}

@Serializable
data class MountedTree(
    val uriString: String,
    val label: String
)

data class DeviceFileEntry(
    val id: String,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val extension: String,
    val localPath: String? = null,
    val documentUri: Uri? = null,
    val treeRootUri: Uri? = null,
    val documentId: String? = null,
    val isInspectable: Boolean = false,
    val categoryBadge: String? = null,
    val subtitleHint: String? = null,
    val isArchive: Boolean = false,
    val archiveInternalPath: String? = null,
    val category: FileCategory = FileCategory.ALL
)

data class DeviceDirectoryListing(
    val title: String,
    val pathLabel: String,
    val breadcrumbs: List<Pair<String, String>>,
    val entries: List<DeviceFileEntry>,
    val accessRestricted: Boolean = false,
    val restrictionHint: String? = null,
    val isWritable: Boolean = false,
    val activeMountedTreeUri: String? = null
)

/**
 * Play-policy-compliant device File Explorer engine backing ByteLab's CX-style browser:
 * - Browses readable local storage, Downloads, Documents, and app workspaces.
 * - Browses user-mounted SAF trees (persisted once via OpenDocumentTree, zero lag afterwards).
 * - Scans Downloads / accessible folders for APK, AAB, DEX, DLL, EXE, IPA, ZIP, SO, PCK targets.
 */
class DeviceFileBrowser(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun internalStorageRoot(): File {
        @Suppress("DEPRECATION")
        val ext = Environment.getExternalStorageDirectory()
        return if (ext != null && ext.exists()) ext else context.filesDir
    }

    fun downloadsFolder(): File {
        @Suppress("DEPRECATION")
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return if (dl != null && dl.exists()) dl else File(internalStorageRoot(), "Download")
    }

    fun documentsFolder(): File {
        @Suppress("DEPRECATION")
        val docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        return if (docs != null && docs.exists()) docs else File(internalStorageRoot(), "Documents")
    }

    fun loadMountedTrees(): List<MountedTree> {
        val raw = prefs.getString(KEY_MOUNTED_TREES, null) ?: return emptyList()
        val saved = runCatching { json.decodeFromString<List<MountedTree>>(raw) }.getOrDefault(emptyList())
        val persistedUris = context.contentResolver.persistedUriPermissions
            .map { it.uri.toString() }
            .toSet()
        // Keep persisted mounts, or fallback gracefully if queried in Robolectric/test environment
        return if (persistedUris.isEmpty()) saved else saved.filter { it.uriString in persistedUris }
    }

    fun saveMountedTree(uri: Uri): MountedTree {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
        }.onFailure {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
        val label = docId.substringAfterLast(':').substringAfterLast('/').ifBlank {
            uri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/') ?: "Mounted Folder"
        }
        val current = loadMountedTrees().filterNot { it.uriString == uri.toString() }
        val added = MountedTree(uriString = uri.toString(), label = label)
        prefs.edit().putString(KEY_MOUNTED_TREES, json.encodeToString(listOf(added) + current)).apply()
        return added
    }

    fun unmountTree(uriString: String) {
        val updated = loadMountedTrees().filterNot { it.uriString == uriString }
        prefs.edit().putString(KEY_MOUNTED_TREES, json.encodeToString(updated)).apply()
        runCatching {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(uriString),
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    fun loadBookmarks(): List<FolderBookmark> {
        val raw = prefs.getString(KEY_BOOKMARKS, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<FolderBookmark>>(raw) }.getOrDefault(emptyList())
    }

    fun toggleBookmark(path: String, label: String): Boolean {
        val current = loadBookmarks()
        return if (current.any { it.path == path }) {
            prefs.edit().putString(KEY_BOOKMARKS, json.encodeToString(current.filterNot { it.path == path })).apply()
            false
        } else {
            val updated = listOf(FolderBookmark(path = path, label = label.ifBlank { path.substringAfterLast('/') })) + current
            prefs.edit().putString(KEY_BOOKMARKS, json.encodeToString(updated.take(20))).apply()
            true
        }
    }

    fun listLocalDirectory(
        dir: File,
        categoryFilter: DeviceCategoryFilter = DeviceCategoryFilter.ALL,
        sortMode: DeviceSortMode = DeviceSortMode.NAME_ASC,
        searchQuery: String = "",
        showHiddenFiles: Boolean = false,
        searchSubfolders: Boolean = false
    ): DeviceDirectoryListing {
        val rootPath = internalStorageRoot().absolutePath
        val rawFiles = if (dir.exists() && dir.isDirectory && dir.canRead()) dir.listFiles() else null
        val isSharedExternal = dir.absolutePath.startsWith(rootPath)
        val hasFullAccess = DeviceFileTools.hasAllFilesAccess()
        val qTrim = searchQuery.trim()

        val sourceFiles: List<File> = if (searchSubfolders && qTrim.isNotEmpty() && dir.exists() && dir.canRead()) {
            val collected = ArrayList<File>(64)
            fun walkSearch(current: File, depth: Int) {
                if (depth > 5 || collected.size >= 300) return
                val children = current.listFiles() ?: return
                for (child in children) {
                    if (collected.size >= 300) break
                    if (!showHiddenFiles && child.name.startsWith(".")) continue
                    if (child.name.startsWith(".android_") || child.name == ".DS_Store") continue
                    if (child.name == "Android" && depth == 0 && current.absolutePath == rootPath) continue
                    val matchesName = child.name.contains(qTrim, ignoreCase = true)
                    if (matchesName) {
                        val isDir = child.isDirectory
                        val ext = if (isDir) "" else child.extension.lowercase(Locale.US)
                        if (isDir || categoryFilter == DeviceCategoryFilter.ALL || matchesCategory(child.name, ext, categoryFilter)) {
                            collected.add(child)
                        }
                    }
                    if (child.isDirectory && depth < 5) {
                        walkSearch(child, depth + 1)
                    }
                }
            }
            walkSearch(dir, 0)
            collected
        } else {
            (rawFiles ?: emptyArray()).toList()
        }

        val mapped = sourceFiles.mapNotNull { file ->
            if (!showHiddenFiles && file.name.startsWith(".")) return@mapNotNull null
            if (file.name.startsWith(".android_") || file.name == ".DS_Store") return@mapNotNull null
            val isDir = file.isDirectory
            val ext = if (isDir) "" else file.extension.lowercase(Locale.US)
            if (!isDir && categoryFilter != DeviceCategoryFilter.ALL && !matchesCategory(file.name, ext, categoryFilter)) {
                return@mapNotNull null
            }
            if (qTrim.isNotEmpty() && !file.name.contains(qTrim, ignoreCase = true)) {
                return@mapNotNull null
            }
            val inspectable = !isDir && isInspectableBinary(file.name)
            val relativeHint = if (searchSubfolders && qTrim.isNotEmpty()) {
                val parentRel = file.parentFile?.absolutePath?.removePrefix(dir.absolutePath)?.trimStart('/')
                if (!parentRel.isNullOrEmpty()) parentRel else null
            } else null
            val childCountHint = if (isDir) {
                val c = runCatching { file.list()?.size }.getOrNull()
                if (c != null) "$c items" else "Protected"
            } else relativeHint

            DeviceFileEntry(
                id = "file:${file.absolutePath}",
                name = file.name,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else file.length(),
                lastModifiedMs = file.lastModified(),
                extension = ext,
                localPath = file.absolutePath,
                isInspectable = inspectable,
                categoryBadge = if (isDir) null else categoryBadgeFor(file.name),
                subtitleHint = childCountHint,
                isArchive = !isDir && isArchiveFile(file.name),
                category = if (isDir) FileCategory.ALL else classifyCategory(file.name, ext)
            )
        }

        val sorted = sortEntries(mapped, sortMode)
        val breadcrumbs = buildLocalBreadcrumbs(dir, rootPath)
        val onlyFoldersVisible = sorted.isNotEmpty() && sorted.all { it.isDirectory }
        val restricted = rawFiles == null || (!hasFullAccess && isSharedExternal && (onlyFoldersVisible || sorted.isEmpty()))
        val hint = when {
            rawFiles == null -> "Enable \"All files access\" to browse ${dir.name.ifBlank { dir.absolutePath }} directly inside ByteLab."
            !hasFullAccess && isSharedExternal && (onlyFoldersVisible || sorted.isEmpty()) ->
                "Android hides files inside ${dir.name.ifBlank { "this folder" }} until \"All files access\" is enabled. Tap Grant Access to browse every file just like CX File Explorer."
            else -> null
        }

        return DeviceDirectoryListing(
            title = if (dir.absolutePath == rootPath) "Internal Storage" else dir.name.ifBlank { dir.absolutePath },
            pathLabel = dir.absolutePath,
            breadcrumbs = breadcrumbs,
            entries = sorted,
            accessRestricted = restricted,
            restrictionHint = hint,
            isWritable = dir.canWrite()
        )
    }

    fun listMountedTree(
        treeUri: Uri,
        documentId: String? = null,
        breadcrumbs: List<Pair<String, String>> = emptyList(),
        categoryFilter: DeviceCategoryFilter = DeviceCategoryFilter.ALL,
        sortMode: DeviceSortMode = DeviceSortMode.NAME_ASC,
        searchQuery: String = ""
    ): DeviceDirectoryListing {
        val targetDocId = documentId ?: DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, targetDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val items = ArrayList<DeviceFileEntry>()
        var queryFailed = false
        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val childId = if (idIdx >= 0) cursor.getString(idIdx) else continue
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "unnamed" else "unnamed"
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "" else ""
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val mod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val isDir = mime == DocumentsContract.Document.MIME_TYPE_DIR
                    val ext = if (isDir) "" else name.substringAfterLast('.', "").lowercase(Locale.US)

                    if (!isDir && categoryFilter != DeviceCategoryFilter.ALL && !matchesCategory(name, ext, categoryFilter)) {
                        continue
                    }
                    if (searchQuery.isNotBlank() && !name.contains(searchQuery.trim(), ignoreCase = true)) {
                        continue
                    }
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    items.add(
                        DeviceFileEntry(
                            id = "saf:$childId",
                            name = name,
                            isDirectory = isDir,
                            sizeBytes = if (isDir) 0L else size,
                            lastModifiedMs = mod,
                            extension = ext,
                            documentUri = docUri,
                            treeRootUri = treeUri,
                            documentId = childId,
                            isInspectable = !isDir && isInspectableBinary(name),
                            categoryBadge = if (isDir) null else categoryBadgeFor(name),
                            isArchive = !isDir && isArchiveFile(name),
                            category = if (isDir) FileCategory.ALL else classifyCategory(name, ext)
                        )
                    )
                }
            }
        }.onFailure {
            queryFailed = true
        }

        val rootLabel = targetDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "Mounted" }
        val crumbs = if (breadcrumbs.isEmpty()) listOf(rootLabel to targetDocId) else breadcrumbs
        return DeviceDirectoryListing(
            title = crumbs.lastOrNull()?.first ?: rootLabel,
            pathLabel = "mounted://${crumbs.joinToString("/") { it.first }}",
            breadcrumbs = crumbs,
            entries = sortEntries(items, sortMode),
            accessRestricted = queryFailed,
            restrictionHint = if (queryFailed) "Permission expired or folder unavailable. Re-mount folder to restore access." else null,
            isWritable = true,
            activeMountedTreeUri = treeUri.toString()
        )
    }

    /**
     * Quick-scan for inspectable binaries (.apk, .aab, .dex, .dll, .exe, .ipa, .zip, .so, .pck)
     * across readable Downloads/Documents + MediaStore.Downloads + mounted SAF folders.
     */
    fun scanQuickCategory(
        categoryFilter: DeviceCategoryFilter,
        sortMode: DeviceSortMode = DeviceSortMode.DATE_DESC,
        searchQuery: String = ""
    ): DeviceDirectoryListing {
        val seenKeys = HashSet<String>()
        val results = ArrayList<DeviceFileEntry>()

        fun addCandidate(entry: DeviceFileEntry) {
            if (entry.isDirectory) return
            if (categoryFilter != DeviceCategoryFilter.ALL &&
                !matchesCategory(entry.name, entry.extension, categoryFilter)
            ) return
            if (searchQuery.isNotBlank() && !entry.name.contains(searchQuery.trim(), ignoreCase = true)) return
            val dedupKey = "${entry.name}:${entry.sizeBytes}"
            if (seenKeys.add(dedupKey)) {
                results.add(entry)
            }
        }

        // Delegate Media / Audio / Documents / APKs / All directly through MediaStore + storage scanner
        when (categoryFilter) {
            DeviceCategoryFilter.MEDIA -> {
                DeviceFileTools.queryLibrary(context, this, LibrarySection.IMAGES, sortMode, searchQuery).entries.forEach(::addCandidate)
                DeviceFileTools.queryLibrary(context, this, LibrarySection.VIDEOS, sortMode, searchQuery).entries.forEach(::addCandidate)
            }
            DeviceCategoryFilter.AUDIO -> {
                DeviceFileTools.queryLibrary(context, this, LibrarySection.AUDIO, sortMode, searchQuery).entries.forEach(::addCandidate)
            }
            DeviceCategoryFilter.DOCUMENTS -> {
                DeviceFileTools.queryLibrary(context, this, LibrarySection.DOCUMENTS, sortMode, searchQuery).entries.forEach(::addCandidate)
            }
            DeviceCategoryFilter.APKS -> {
                DeviceFileTools.queryLibrary(context, this, LibrarySection.APKS, sortMode, searchQuery).entries.forEach(::addCandidate)
            }
            DeviceCategoryFilter.ALL -> {
                DeviceFileTools.queryLibrary(context, this, LibrarySection.RECENT, sortMode, searchQuery).entries.forEach(::addCandidate)
            }
            else -> Unit
        }

        // 1. Direct readable Download / Documents / external storage root
        val roots = listOf(downloadsFolder(), documentsFolder(), internalStorageRoot())
            .distinctBy { it.absolutePath }
        val maxDepth = if (DeviceFileTools.hasAllFilesAccess()) 4 else 2
        val maxFiles = if (DeviceFileTools.hasAllFilesAccess()) 800 else 250
        for (root in roots) {
            if (root.exists() && root.canRead()) {
                collectFilesBounded(root, maxDepth = maxDepth, maxFiles = maxFiles) { file ->
                    val ext = file.extension.lowercase(Locale.US)
                    addCandidate(
                        DeviceFileEntry(
                            id = "file:${file.absolutePath}",
                            name = file.name,
                            isDirectory = false,
                            sizeBytes = file.length(),
                            lastModifiedMs = file.lastModified(),
                            extension = ext,
                            localPath = file.absolutePath,
                            isInspectable = isInspectableBinary(file.name),
                            categoryBadge = categoryBadgeFor(file.name),
                            subtitleHint = file.parentFile?.name,
                            isArchive = isArchiveFile(file.name),
                            category = classifyCategory(file.name, ext)
                        )
                    )
                }
            }
        }

        // 2. Zero-permission MediaStore.Downloads query (API 29+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val proj = arrayOf(
                    MediaStore.Downloads._ID,
                    MediaStore.Downloads.DISPLAY_NAME,
                    MediaStore.Downloads.SIZE,
                    MediaStore.Downloads.DATE_MODIFIED
                )
                context.contentResolver.query(uri, proj, null, null, "${MediaStore.Downloads.DATE_MODIFIED} DESC")?.use { c ->
                    val idIdx = c.getColumnIndex(MediaStore.Downloads._ID)
                    val nameIdx = c.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(MediaStore.Downloads.SIZE)
                    val modIdx = c.getColumnIndex(MediaStore.Downloads.DATE_MODIFIED)
                    var count = 0
                    while (c.moveToNext() && count < 200) {
                        count++
                        val id = if (idIdx >= 0) c.getLong(idIdx) else continue
                        val name = if (nameIdx >= 0) c.getString(nameIdx) ?: continue else continue
                        val size = if (sizeIdx >= 0) c.getLong(sizeIdx) else 0L
                        val mod = if (modIdx >= 0) c.getLong(modIdx) * 1000L else 0L
                        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
                        val contentUri = ContentUris.withAppendedId(uri, id)
                        addCandidate(
                            DeviceFileEntry(
                                id = "ms:$id",
                                name = name,
                                isDirectory = false,
                                sizeBytes = size,
                                lastModifiedMs = mod,
                                extension = ext,
                                documentUri = contentUri,
                                isInspectable = isInspectableBinary(name),
                                categoryBadge = categoryBadgeFor(name),
                                subtitleHint = "Downloads",
                                isArchive = isArchiveFile(name),
                                category = classifyCategory(name, ext)
                            )
                        )
                    }
                }
            }
        }

        // 3. Top-level scan inside any mounted SAF trees
        for (tree in loadMountedTrees()) {
            val treeUri = runCatching { Uri.parse(tree.uriString) }.getOrNull() ?: continue
            val listing = listMountedTree(treeUri, categoryFilter = categoryFilter, searchQuery = searchQuery)
            listing.entries.forEach { addCandidate(it) }
        }

        val needsAccess = results.isEmpty() && !DeviceFileTools.hasAllFilesAccess()
        return DeviceDirectoryListing(
            title = categoryFilter.label,
            pathLabel = "quick://${categoryFilter.name.lowercase(Locale.US)}",
            breadcrumbs = listOf(categoryFilter.label to categoryFilter.name),
            entries = sortEntries(results, sortMode),
            accessRestricted = needsAccess,
            restrictionHint = if (results.isEmpty()) {
                if (needsAccess) {
                    "No ${categoryFilter.label} files visible yet. Enable \"All files access\" to scan every folder on your device directly."
                } else {
                    "No ${categoryFilter.label} files found in device storage."
                }
            } else null,
            isWritable = false
        )
    }

    fun createLocalFolder(parentDir: File, folderName: String): Result<File> = runCatching {
        val clean = sanitizeName(folderName)
        val target = File(parentDir, clean)
        if (target.exists()) error("Folder '$clean' already exists.")
        if (!target.mkdirs()) error("Permission denied creating folder in ${parentDir.name}.")
        target
    }

    fun createMountedFolder(treeUri: Uri, parentDocId: String, folderName: String): Result<Uri> = runCatching {
        val clean = sanitizeName(folderName)
        val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
        DocumentsContract.createDocument(
            context.contentResolver,
            parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            clean
        ) ?: error("Unable to create folder in mounted tree.")
    }

    fun renameEntry(entry: DeviceFileEntry, newName: String): Result<Unit> = runCatching {
        val clean = sanitizeName(newName)
        val localPath = entry.localPath
        if (localPath != null) {
            val src = File(localPath)
            val dst = File(src.parentFile, clean)
            if (!src.renameTo(dst)) error("Unable to rename '${src.name}'.")
        } else if (entry.documentUri != null) {
            DocumentsContract.renameDocument(context.contentResolver, entry.documentUri, clean)
                ?: error("Provider did not allow renaming '${entry.name}'.")
        } else {
            error("Unsupported entry for rename.")
        }
    }

    fun deleteEntry(entry: DeviceFileEntry): Result<Unit> = runCatching {
        val localPath = entry.localPath
        if (localPath != null) {
            val f = File(localPath)
            val ok = if (f.isDirectory) f.deleteRecursively() else f.delete()
            if (!ok) error("Unable to delete '${f.name}'.")
        } else if (entry.documentUri != null) {
            val ok = DocumentsContract.deleteDocument(context.contentResolver, entry.documentUri)
            if (!ok) error("Unable to delete '${entry.name}'.")
        } else {
            error("Unsupported entry for delete.")
        }
    }

    fun readPreview(entry: DeviceFileEntry, maxBytes: Int = 64 * 1024): Result<String> = runCatching {
        val bytes = when {
            entry.localPath != null -> {
                val f = File(entry.localPath)
                FileInputStream(f).use { stream ->
                    val cap = minOf(maxBytes, f.length().coerceAtLeast(0L).toInt().coerceAtMost(maxBytes))
                    val buf = ByteArray(cap.coerceAtLeast(1024))
                    val read = stream.read(buf)
                    if (read <= 0) ByteArray(0) else buf.copyOf(read)
                }
            }
            entry.documentUri != null -> {
                context.contentResolver.openInputStream(entry.documentUri)?.use { stream ->
                    val buf = ByteArray(maxBytes)
                    val read = stream.read(buf)
                    if (read <= 0) ByteArray(0) else buf.copyOf(read)
                } ?: ByteArray(0)
            }
            else -> ByteArray(0)
        }

        if (bytes.isEmpty()) return@runCatching "(empty file)"
        val ext = entry.extension.lowercase(Locale.US)
        if (DeviceFileTools.isMediaFile(entry.name)) {
            return@runCatching "Media file (${DeviceFileTools.mimeTypeFor(entry.name)}, ${entry.sizeBytes} bytes).\n\nTap the file (or choose 'Play Media' / 'View Image' in the menu) to open it in ByteLab's built-in player."
        }
        val looksBinary = bytes.take(minOf(bytes.size, 512)).count { it == 0.toByte() } > 2 ||
            ext in BINARY_EXTENSIONS

        if (!looksBinary) {
            return@runCatching bytes.toString(Charsets.UTF_8)
        }

        val magicNote = detectMagicSummary(bytes)
        buildString {
            appendLine("// File: ${entry.name} (${bytes.size} bytes sampled)")
            appendLine("// Magic: $magicNote")
            appendLine("// Tap 'Decompile / Inspect' to run full ByteLab reconstruction.")
            appendLine()
            val limit = minOf(bytes.size, 1024)
            var off = 0
            while (off < limit) {
                append(String.format(Locale.US, "%04X: ", off))
                val ascii = StringBuilder(16)
                for (i in 0 until 16) {
                    if (off + i < limit) {
                        val b = bytes[off + i].toInt() and 0xFF
                        append(String.format(Locale.US, "%02X ", b))
                        ascii.append(if (b in 32..126) b.toChar() else '.')
                    } else {
                        append("   ")
                    }
                }
                append(" | ").append(ascii).appendLine()
                off += 16
            }
        }
    }

    fun isEditableTextFile(entry: DeviceFileEntry): Boolean {
        if (entry.isDirectory || entry.archiveInternalPath != null) return false
        if (entry.sizeBytes > 512L * 1024L) return false
        val writable = (entry.localPath != null && File(entry.localPath).canWrite()) ||
            (entry.documentUri != null && entry.treeRootUri != null)
        if (!writable) return false
        val ext = entry.extension.lowercase(Locale.US)
        if (ext in BINARY_EXTENSIONS || DeviceFileTools.isMediaFile(entry.name)) return false
        return ext in EDITABLE_TEXT_EXTS || ext.isEmpty()
    }

    fun saveEditableText(entry: DeviceFileEntry, content: String): Result<Unit> = runCatching {
        require(!entry.isDirectory && entry.archiveInternalPath == null) { "Read-only or non-file entry." }
        val bytes = content.toByteArray(Charsets.UTF_8)
        when {
            entry.localPath != null -> {
                val f = File(entry.localPath)
                require(f.exists() && f.canWrite()) { "File '${entry.name}' is read-only." }
                f.writeBytes(bytes)
            }
            entry.documentUri != null -> {
                context.contentResolver.openOutputStream(entry.documentUri, "wt")?.use { out ->
                    out.write(bytes)
                    out.flush()
                } ?: error("Provider denied write access to '${entry.name}'.")
            }
            else -> error("Unsupported file target for saving.")
        }
    }

    private fun detectMagicSummary(bytes: ByteArray): String {
        if (bytes.size >= 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            val b2 = bytes[2].toInt() and 0xFF
            val b3 = bytes[3].toInt() and 0xFF
            if (b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04) return "ZIP / APK / AAB / IPA container (PK\\x03\\x04)"
            if (b0 == 0x4D && b1 == 0x5A) return "Windows PE / .NET Assembly (MZ)"
            if (b0 == 0x7F && b1 == 0x45 && b2 == 0x4C && b3 == 0x46) return "Linux/Android ELF binary (\\x7FELF)"
            if (b0 == 0x64 && b1 == 0x65 && b2 == 0x78 && b3 == 0x0A) return "Android Dalvik Executable (dex\\n)"
            if ((b0 == 0xCF && b1 == 0xFA && b2 == 0xED && b3 == 0xFE) ||
                (b0 == 0xFE && b1 == 0xED && b2 == 0xFA && b3 == 0xCF) ||
                (b0 == 0xCA && b1 == 0xFE && b2 == 0xBA && b3 == 0xBE)
            ) return "Apple Mach-O / Universal Binary"
            if (b0 == 0x62 && b1 == 0x70 && b2 == 0x6C && b3 == 0x69) return "Apple Binary Property List (bplist00)"
        }
        return "Binary payload"
    }

    private fun collectFilesBounded(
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
                    if (depth < maxDepth) walk(child, depth + 1)
                } else {
                    visited++
                    onFile(child)
                }
            }
        }
        walk(root, 0)
    }

    private fun buildLocalBreadcrumbs(dir: File, rootPath: String): List<Pair<String, String>> {
        val abs = dir.absolutePath
        if (!abs.startsWith(rootPath)) {
            return listOf(dir.name.ifBlank { "/" } to abs)
        }
        val rel = abs.removePrefix(rootPath).trim('/')
        val crumbs = ArrayList<Pair<String, String>>()
        crumbs.add("Internal" to rootPath)
        if (rel.isNotEmpty()) {
            var cur = rootPath
            for (seg in rel.split('/')) {
                cur = "$cur/$seg"
                crumbs.add(seg to cur)
            }
        }
        return crumbs
    }

    private fun sortEntries(entries: List<DeviceFileEntry>, mode: DeviceSortMode): List<DeviceFileEntry> {
        val comparator = when (mode) {
            DeviceSortMode.NAME_ASC -> compareBy<DeviceFileEntry> { !it.isDirectory }
                .thenBy { it.name.lowercase(Locale.US) }
            DeviceSortMode.NAME_DESC -> compareBy<DeviceFileEntry> { !it.isDirectory }
                .thenByDescending { it.name.lowercase(Locale.US) }
            DeviceSortMode.SIZE_DESC -> compareBy<DeviceFileEntry> { !it.isDirectory }
                .thenByDescending { it.sizeBytes }
                .thenBy { it.name.lowercase(Locale.US) }
            DeviceSortMode.SIZE_ASC -> compareBy<DeviceFileEntry> { !it.isDirectory }
                .thenBy { it.sizeBytes }
                .thenBy { it.name.lowercase(Locale.US) }
            DeviceSortMode.DATE_DESC -> compareBy<DeviceFileEntry> { !it.isDirectory }
                .thenByDescending { it.lastModifiedMs }
                .thenBy { it.name.lowercase(Locale.US) }
            DeviceSortMode.DATE_ASC -> compareBy<DeviceFileEntry> { !it.isDirectory }
                .thenBy { if (it.lastModifiedMs <= 0L) Long.MAX_VALUE else it.lastModifiedMs }
                .thenBy { it.name.lowercase(Locale.US) }
            DeviceSortMode.TYPE -> compareBy<DeviceFileEntry> { !it.isDirectory }
                .thenBy { it.extension }
                .thenBy { it.name.lowercase(Locale.US) }
        }
        return entries.sortedWith(comparator)
    }

    private fun sanitizeName(raw: String): String {
        val cleaned = raw.trim().replace(Regex("""[/\\<>:"|?*\u0000]"""), "_")
        require(cleaned.isNotBlank() && cleaned != "." && cleaned != "..") { "Invalid name." }
        return cleaned
    }

    /**
     * Browse inside ZIP/archive files (.zip, .jar, .apk, .aar, etc.) as virtual directory hierarchies.
     */
    fun listZipArchive(
        zipFile: File,
        virtualPath: String = "",
        searchQuery: String = "",
        sortMode: DeviceSortMode = DeviceSortMode.NAME_ASC
    ): DeviceDirectoryListing {
        val normalizedVirtual = virtualPath.trim('/').let { if (it.isEmpty()) "" else "$it/" }
        val prefix = normalizedVirtual
        val childDirs = LinkedHashMap<String, Int>()
        val childFiles = ArrayList<DeviceFileEntry>()

        runCatching {
            java.util.zip.ZipFile(zipFile).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val path = entry.name.trimStart('/')
                    if (path.isEmpty()) continue
                    if (prefix.isNotEmpty() && !path.startsWith(prefix)) continue

                    val remainder = path.removePrefix(prefix)
                    if (remainder.isEmpty()) continue

                    val slashIdx = remainder.indexOf('/')
                    if (slashIdx != -1) {
                        val dirName = remainder.substring(0, slashIdx)
                        childDirs[dirName] = (childDirs[dirName] ?: 0) + 1
                    } else if (!entry.isDirectory) {
                        val fileName = remainder
                        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.US)
                        if (searchQuery.isNotBlank() && !fileName.contains(searchQuery.trim(), ignoreCase = true)) {
                            continue
                        }
                        childFiles.add(
                            DeviceFileEntry(
                                id = "zip:${zipFile.absolutePath}!/$path",
                                name = fileName,
                                isDirectory = false,
                                sizeBytes = entry.size.coerceAtLeast(0L),
                                lastModifiedMs = entry.time.coerceAtLeast(zipFile.lastModified()),
                                extension = ext,
                                localPath = zipFile.absolutePath,
                                archiveInternalPath = path,
                                isArchive = isArchiveFile(fileName),
                                isInspectable = isInspectableBinary(fileName),
                                categoryBadge = categoryBadgeFor(fileName),
                                category = classifyCategory(fileName, ext)
                            )
                        )
                    }
                }
            }
        }

        val dirEntries = childDirs.map { (dirName, count) ->
            val subVirtual = if (prefix.isEmpty()) dirName else "$prefix$dirName"
            DeviceFileEntry(
                id = "zip:${zipFile.absolutePath}!/$subVirtual",
                name = dirName,
                isDirectory = true,
                sizeBytes = 0L,
                lastModifiedMs = zipFile.lastModified(),
                extension = "",
                localPath = zipFile.absolutePath,
                archiveInternalPath = subVirtual,
                isArchive = false,
                subtitleHint = "$count items",
                category = FileCategory.ALL
            )
        }

        val allEntries = sortEntries(dirEntries + childFiles, sortMode)
        val breadcrumbs = ArrayList<Pair<String, String>>()
        breadcrumbs.add(zipFile.name to "")
        if (normalizedVirtual.isNotEmpty()) {
            var cur = ""
            for (seg in normalizedVirtual.trimEnd('/').split('/')) {
                cur = if (cur.isEmpty()) seg else "$cur/$seg"
                breadcrumbs.add(seg to cur)
            }
        }

        return DeviceDirectoryListing(
            title = if (virtualPath.isBlank()) zipFile.name else virtualPath.substringAfterLast('/'),
            pathLabel = if (virtualPath.isBlank()) zipFile.name else "${zipFile.name}/$virtualPath",
            breadcrumbs = breadcrumbs,
            entries = allEntries,
            accessRestricted = !zipFile.exists() || !zipFile.canRead(),
            restrictionHint = if (!zipFile.exists() || !zipFile.canRead()) "Cannot read archive ${zipFile.name}" else null,
            isWritable = false
        )
    }

    /**
     * Extract archive to destination directory with Zip Slip path-traversal prevention.
     */
    fun extractZipArchive(
        zipFile: File,
        destinationDir: File,
        onProgress: ((Int, Int) -> Unit)? = null
    ): Int {
        destinationDir.mkdirs()
        val destCanonical = destinationDir.canonicalPath
        var extractedCount = 0

        java.util.zip.ZipFile(zipFile).use { zf ->
            val total = zf.size()
            val entries = zf.entries()
            var current = 0
            val buf = ByteArray(32 * 1024)

            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                current++
                val outFile = File(destinationDir, entry.name)
                val outCanonical = outFile.canonicalPath
                if (!outCanonical.startsWith(destCanonical + File.separator) && outCanonical != destCanonical) {
                    continue
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    zf.getInputStream(entry).use { input ->
                        outFile.outputStream().use { output ->
                            var read = input.read(buf)
                            while (read > 0) {
                                output.write(buf, 0, read)
                                read = input.read(buf)
                            }
                        }
                    }
                    extractedCount++
                }
                onProgress?.invoke(current, total)
            }
        }
        return extractedCount
    }

    /**
     * Extract single archive entry to a designated destination file.
     */
    fun extractSingleZipEntry(
        zipFile: File,
        entryPath: String,
        destinationFile: File
    ): Boolean {
        return runCatching {
            destinationFile.parentFile?.mkdirs()
            java.util.zip.ZipFile(zipFile).use { zf ->
                val entry = zf.getEntry(entryPath) ?: return false
                val buf = ByteArray(32 * 1024)
                zf.getInputStream(entry).use { input ->
                    destinationFile.outputStream().use { output ->
                        var read = input.read(buf)
                        while (read > 0) {
                            output.write(buf, 0, read)
                            read = input.read(buf)
                        }
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val PREFS_NAME = "bytelab_device_mounts"
        private const val KEY_MOUNTED_TREES = "mounted_trees_json"
        private const val KEY_BOOKMARKS = "folder_bookmarks_json"

        val APK_EXTS = setOf("apk", "apks", "xapk", "apkm", "aab", "aar", "dex")
        val DOTNET_EXTS = setOf("dll", "exe", "winmd", "fs", "fsi", "fsx", "vb", "sys", "ocx")
        val IOS_EXTS = setOf("ipa", "dylib", "mobileprovision", "plist")
        val ARCHIVE_CONTAINER_EXTS = setOf("zip", "jar", "war", "ear", "aar", "apk", "xapk", "apks", "apkm", "aab", "tar", "gz", "7z", "rar", "bz2", "xz", "tgz", "zst", "asar", "pck")
        val DOC_EXTS = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp", "csv", "tsv", "log", "md", "markdown")
        val IMAGE_EXTS = setOf("jpg", "jpeg", "png", "gif", "webp", "svg", "bmp", "ico", "tif", "tiff", "heic", "heif", "avif", "raw", "ctex", "stex")
        val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "wmv", "3gp", "flv", "m4v", "ts", "ogv", "ogm")
        val AUDIO_EXTS = setOf("mp3", "wav", "ogg", "oga", "m4a", "aac", "flac", "opus", "wma", "mid", "midi", "oggvorbisstr", "sample")
        val CODE_EXTS = setOf("java", "kt", "kts", "py", "pyc", "pyo", "cs", "fs", "fsi", "fsx", "vb", "cpp", "cc", "c", "cxx", "hpp", "h", "js", "jsx", "ts", "tsx", "html", "htm", "css", "scss", "json", "xml", "yaml", "yml", "toml", "lua", "luac", "lub", "rs", "go", "swf", "rb", "php", "sh", "bat", "ps1", "sql", "tscn", "tres", "gd")
        val EDITABLE_TEXT_EXTS = setOf("txt", "log", "md", "markdown", "csv", "tsv", "json", "xml", "yaml", "yml", "toml", "ini", "cfg", "conf", "properties", "gradle", "kts", "kt", "java", "py", "js", "jsx", "ts", "tsx", "html", "htm", "css", "scss", "sh", "bat", "ps1", "sql", "cpp", "cc", "c", "h", "hpp", "cs", "rs", "go", "rb", "php", "lua", "smali", "pro", "tscn", "tres", "gd", "import")

        private val BINARY_EXTENSIONS = APK_EXTS + DOTNET_EXTS + IOS_EXTS + ARCHIVE_CONTAINER_EXTS + setOf("so", "dylib", "class", "bin", "o", "obj", "elf")

        fun isInspectableBinary(name: String): Boolean {
            val ext = MediaSignatureDetector.effectiveExtension(name)
            return ext in APK_EXTS || ext in DOTNET_EXTS || ext in IOS_EXTS || ext in ARCHIVE_CONTAINER_EXTS || ext in CODE_EXTS || ext == "so" || ext == "dylib" || ext == "res" || ext == "assets" || ext == "bundle"
        }

        fun isArchiveFile(name: String): Boolean {
            val ext = MediaSignatureDetector.effectiveExtension(name)
            return ext in ARCHIVE_CONTAINER_EXTS
        }

        fun classifyCategory(name: String, ext: String): FileCategory {
            val e = MediaSignatureDetector.effectiveExtension(name).ifBlank { ext.lowercase(Locale.US) }
            return when {
                e in APK_EXTS -> FileCategory.APKS
                e in DOTNET_EXTS -> FileCategory.DOTNET_PE
                e in IOS_EXTS -> FileCategory.IOS_IPA
                e in ARCHIVE_CONTAINER_EXTS -> FileCategory.ARCHIVES
                e in DOC_EXTS -> FileCategory.DOCUMENTS
                e in IMAGE_EXTS || e in VIDEO_EXTS -> FileCategory.MEDIA
                e in AUDIO_EXTS -> FileCategory.AUDIO
                e in CODE_EXTS -> FileCategory.CODE
                else -> FileCategory.ALL
            }
        }

        fun matchesCategory(name: String, ext: String, category: DeviceCategoryFilter): Boolean {
            val e = MediaSignatureDetector.effectiveExtension(name).ifBlank { ext.lowercase(Locale.US) }
            return when (category) {
                DeviceCategoryFilter.ALL -> true
                DeviceCategoryFilter.APKS -> e in APK_EXTS
                DeviceCategoryFilter.DOTNET_PE -> e in DOTNET_EXTS
                DeviceCategoryFilter.IOS_IPA -> e in IOS_EXTS
                DeviceCategoryFilter.ARCHIVES -> e in ARCHIVE_CONTAINER_EXTS
                DeviceCategoryFilter.DOCUMENTS -> e in DOC_EXTS
                DeviceCategoryFilter.MEDIA -> e in IMAGE_EXTS || e in VIDEO_EXTS
                DeviceCategoryFilter.AUDIO -> e in AUDIO_EXTS
                DeviceCategoryFilter.CODE -> e in CODE_EXTS
            }
        }

        fun categoryBadgeFor(name: String): String? {
            return when (MediaSignatureDetector.effectiveExtension(name)) {
                "apk", "apks", "xapk", "apkm" -> "APK"
                "aab" -> "AAB"
                "aar" -> "AAR"
                "dex" -> "DEX"
                "dll" -> "DLL"
                "exe" -> "EXE"
                "winmd" -> "WINMD"
                "fs", "fsi", "fsx" -> "F#"
                "vb" -> "VB"
                "class" -> "CLASS"
                "jar" -> "JAR"
                "war" -> "WAR"
                "ear" -> "EAR"
                "py", "pyc", "pyo" -> "PY"
                "lua", "luac", "lub" -> "LUA"
                "swf" -> "SWF"
                "asar" -> "ASAR"
                "rs" -> "RUST"
                "go" -> "GO"
                "cpp", "cc", "c", "hpp", "h" -> "C++"
                "ipa" -> "IPA"
                "dylib" -> "DYLIB"
                "plist" -> "PLIST"
                "mobileprovision" -> "PROV"
                "so" -> "ELF"
                "pck" -> "PCK"
                "zip" -> "ZIP"
                "tar" -> "TAR"
                "gz", "tgz" -> "GZ"
                "7z" -> "7Z"
                "rar" -> "RAR"
                "pdf" -> "PDF"
                "doc", "docx" -> "DOC"
                "xls", "xlsx" -> "XLS"
                "ppt", "pptx" -> "PPT"
                "txt" -> "TXT"
                "md" -> "MD"
                "json" -> "JSON"
                "xml" -> "XML"
                "yaml", "yml" -> "YML"
                "mp3", "wav", "flac", "ogg", "m4a" -> "AUDIO"
                "mp4", "mkv", "webm", "avi", "mov" -> "VIDEO"
                "jpg", "jpeg", "png", "webp", "gif", "svg" -> "IMG"
                else -> null
            }
        }
    }
}
