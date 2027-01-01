package com.example.core.engine

import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

/**
 * Sorting options for reconstructed project nodes inside Explorer.
 */
enum class ExplorerSortMode(val label: String) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    SIZE_DESC("Size (Largest)"),
    SIZE_ASC("Size (Smallest)"),
    DATE_DESC("Date (Newest)"),
    DATE_ASC("Date (Oldest)"),
    TYPE("Type")
}

/**
 * File size filter brackets shared between Project Explorer and Device File Explorer.
 */
enum class FileSizeFilter(val label: String) {
    ANY("Any Size"),
    TINY_UNDER_10KB("< 10 KB"),
    MEDIUM_10KB_500KB("10–500 KB"),
    LARGE_OVER_500KB("500 KB–5 MB"),
    HUGE_OVER_5MB("> 5 MB")
}

/**
 * Date filter brackets shared between Project Explorer and Device File Explorer.
 * Entries with missing/unknown timestamps (<= 0L) are excluded when a specific window is active.
 */
enum class FileDateFilter(val label: String) {
    ANY("Any Date"),
    TODAY("Today"),
    LAST_7_DAYS("7 Days"),
    LAST_30_DAYS("30 Days")
}

data class OrganizedExplorerResult(
    val visibleNodes: List<ReconstructedNode>,
    val obfuscatedFolderCount: Int,
    val obfuscatedGroupVirtualPath: String?
)

/**
 * Pure Kotlin organizer for decompiled project trees:
 * - Classifies images, audio, video, and code nodes.
 * - Detects R8/ProGuard obfuscated folder/class names (e.g. `aD`, `aB`, `nJ`, `p0`, `C0012a`).
 * - Groups obfuscated folders into a single collapsible virtual entry to eliminate single-file spam.
 * - Filters and sorts by name, size, real archive entry timestamp, and extension/type.
 * - Extracts embedded media entries safely to app cache for native rendering/playback.
 */
object ExplorerOrganizer {

    const val OBFUSCATED_GROUP_VIRTUAL_PREFIX = "__bytelab_obfuscated_group__::"
    private const val MAX_EXTRACT_BYTES = 64L * 1024L * 1024L
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private val KNOWN_SHORT_NAMES = setOf(
        // Common Android / JVM / web / language top-level names
        "com", "org", "net", "io", "ui", "db", "os", "ai", "ar", "id",
        "en", "fr", "de", "es", "zh", "ja", "ko", "pt", "ru", "it", "hi",
        "nl", "pl", "sv", "tr", "uk", "vi", "th", "cs", "da", "fi", "hu",
        "no", "ro", "sk", "el", "he", "ca", "hr", "sr", "bg", "lt", "lv",
        "et", "sl", "fa", "ur", "bn", "ta", "te", "ml", "kn", "mr", "gu",
        "v4", "v7", "v8", "v9", "res", "lib", "src", "app", "bin", "raw",
        "xml", "dex", "arm", "x86", "api", "sdk", "gen", "jvm", "ktx", "cli",
        "web", "map", "nav", "log", "sql", "ssl", "tls", "zip", "pdf", "png",
        "jpg", "svg", "ttf", "otf", "mp3", "mp4", "ogg", "wav", "apk", "aab",
        "elf", "dll", "exe", "go", "js", "ts", "py", "rb", "rs", "kt", "fs",
        "vb", "css", "img", "ico", "doc", "tmp", "out", "dev", "pro", "opt",
        "sys", "cfg", "ext", "mod", "pkg", "sub", "tab", "top", "bar", "box",
        "btn", "txt", "msg", "err", "req", "rsp", "buf", "ptr", "mem", "cpu",
        "gpu", "fps", "ads", "pay", "sms", "nfc", "ble", "usb", "gps", "cam",
        "mic", "vid", "aud", "gfx", "mvp", "mvc", "di", "rx", "gl", "vr", "xr",
        "ok", "me", "my", "to", "up", "in", "on", "of", "by", "at", "so",
        "zip", "tar", "rar", "jar", "war", "ear", "swf", "lua", "php", "cpp",
        "hpp", "ios", "mac", "win", "nix", "aws", "gcp", "cdn", "dns", "ftp",
        "tcp", "udp", "rpc", "jwt", "gcm", "aes", "rsa", "sha", "md5", "crc",
        "utf", "bmp", "gif", "aac", "m4a", "mkv", "avi", "mov", "flv", "wmv",
        "ani", "geo", "key", "kit", "lab", "max", "min", "new", "old", "one",
        "own", "pad", "pop", "pub", "put", "ref", "reg", "rep", "row", "run",
        "set", "sum", "tag", "tip", "url", "uri", "use", "val", "var", "vec",
        "ver", "zip", "abi", "jni", "ndk", "aot", "jit", "asm", "il", "ast",
        "cfg", "dom", "env", "faq", "gui", "hud", "ide", "ipc", "lan", "lru",
        "mac", "mip", "nat", "oop", "orm", "ota", "pdf", "pid", "poc", "qos",
        "ram", "rom", "rss", "rtf", "sip", "ssh", "std", "str", "tap", "tty",
        "uid", "ups", "ux", "vpn", "wan", "wip", "www", "yml", "ini", "pem"
    )

    private val R8_GENERATED_CLASS_REGEX = Regex(
        """^(Abstract|Interface|ViewOnClickListener|Runnable|Callable|Companion|Enum|DialogInterfaceOnClickListener)?C\d{2,}[a-zA-Z0-9_$]*$"""
    )
    private val SHORT_ALNUM_WITH_DIGIT = Regex("""^[a-zA-Z]\d{1,3}$|^[a-zA-Z]{2}\d{1,2}$""")
    private val MIXED_CASE_SHORT_REGEX = Regex("""^[a-z][A-Z]$|^[A-Z][a-z]$|^[a-z][A-Z][a-zA-Z0-9]$|^[a-zA-Z][a-z][A-Z]$|^[A-Z]{2}[a-z0-9]$|^[a-zA-Z]{2}$""")

    private val CODE_NODE_KINDS = setOf(
        NodeKind.DEX_CLASS, NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB,
        NodeKind.UNITY_META,
        NodeKind.JVM_CLASS, NodeKind.PYTHON_MODULE, NodeKind.LUA_SCRIPT, NodeKind.ACTIONSCRIPT,
        NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE,
        NodeKind.IOS_SYMBOL, NodeKind.SCRIPT_SOURCE, NodeKind.JS_BUNDLE
    )

    fun matchesSize(sizeBytes: Long, filter: FileSizeFilter): Boolean {
        return when (filter) {
            FileSizeFilter.ANY -> true
            FileSizeFilter.TINY_UNDER_10KB -> sizeBytes < 10L * 1024L
            FileSizeFilter.MEDIUM_10KB_500KB -> sizeBytes in (10L * 1024L) until (500L * 1024L)
            FileSizeFilter.LARGE_OVER_500KB -> sizeBytes in (500L * 1024L) until (5L * 1024L * 1024L)
            FileSizeFilter.HUGE_OVER_5MB -> sizeBytes >= 5L * 1024L * 1024L
        }
    }

    fun matchesDate(
        timestampMs: Long,
        filter: FileDateFilter,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        if (filter == FileDateFilter.ANY) return true
        if (timestampMs <= 0L) return false
        val ageMs = (nowMs - timestampMs).coerceAtLeast(0L)
        return when (filter) {
            FileDateFilter.ANY -> true
            FileDateFilter.TODAY -> ageMs <= DAY_MS
            FileDateFilter.LAST_7_DAYS -> ageMs <= 7L * DAY_MS
            FileDateFilter.LAST_30_DAYS -> ageMs <= 30L * DAY_MS
        }
    }

    fun isImageNode(node: ReconstructedNode): Boolean {
        if (node.kind == NodeKind.FOLDER) return false
        return DeviceFileTools.isImageFile(node.displayName) ||
            (node.rawArchivePath != null && DeviceFileTools.isImageFile(node.rawArchivePath))
    }

    fun isAudioNode(node: ReconstructedNode): Boolean {
        if (node.kind == NodeKind.FOLDER) return false
        return DeviceFileTools.isAudioFile(node.displayName) ||
            (node.rawArchivePath != null && DeviceFileTools.isAudioFile(node.rawArchivePath))
    }

    fun isVideoNode(node: ReconstructedNode): Boolean {
        if (node.kind == NodeKind.FOLDER) return false
        return DeviceFileTools.isVideoFile(node.displayName) ||
            (node.rawArchivePath != null && DeviceFileTools.isVideoFile(node.rawArchivePath))
    }

    fun isMediaNode(node: ReconstructedNode): Boolean = isAudioNode(node) || isVideoNode(node)

    fun isCodeNode(node: ReconstructedNode): Boolean {
        if (node.kind == NodeKind.FOLDER) return false
        if (node.kind in CODE_NODE_KINDS) return true
        val ext = node.displayName.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in DeviceFileBrowser.CODE_EXTS
    }

    fun isObfuscatedGroupVirtualPath(virtualPath: String): Boolean {
        return virtualPath.startsWith(OBFUSCATED_GROUP_VIRTUAL_PREFIX)
    }

    /**
     * Detects R8/ProGuard-style obfuscated package/folder segments such as `a`, `b`, `aD`, `aB`, `nJ`, `p0`, `C0012a`.
     * Preserves common readable short names (`com`, `org`, `res`, `lib`, `ui`, `io`, `v4`, `v7`, etc.).
     */
    fun isObfuscatedPackageName(name: String): Boolean {
        val trimmed = name.trim().trim('/')
        if (trimmed.isEmpty()) return false
        if (trimmed.contains('.')) {
            val segments = trimmed.split('.').filter { it.isNotEmpty() }
            if (segments.isEmpty()) return false
            val obfCount = segments.count { isSingleObfuscatedSegment(it) }
            return obfCount == segments.size || (segments.size >= 2 && obfCount >= segments.size - 1 && obfCount >= 2)
        }
        return isSingleObfuscatedSegment(trimmed)
    }

    private fun isSingleObfuscatedSegment(seg: String): Boolean {
        val lower = seg.lowercase(Locale.US)
        if (lower in KNOWN_SHORT_NAMES) return false
        // Skip resource qualifier folders like drawable-hdpi, values-en, layout-v21, mipmap-anydpi-v26
        if (lower.contains('-') || lower.contains('_')) return false
        if (seg.length == 1 && seg[0].isLetter()) return true
        if (SHORT_ALNUM_WITH_DIGIT.matches(seg)) return true
        if (R8_GENERATED_CLASS_REGEX.matches(seg)) return true
        if (seg.length == 2 && seg.all { it.isLetter() }) {
            // Keep standard lowercase language/country or well-known tokens? Most 2-char random R8 names like aD, aB, nJ, zX are mixed-case or unlisted lowercase.
            return MIXED_CASE_SHORT_REGEX.matches(seg)
        }
        if (seg.length == 3 && (seg.any { it.isUpperCase() } && seg.any { it.isLowerCase() })) {
            return true
        }
        return false
    }

    fun isObfuscatedClassName(displayName: String): Boolean {
        val stripped = displayName
            .removeSuffix(".kt.meta")
            .removeSuffix(".java")
            .removeSuffix(".kt")
            .removeSuffix(".smali")
            .removeSuffix(".class")
            .substringBefore('$')
        if (stripped.isEmpty()) return false
        if (R8_GENERATED_CLASS_REGEX.matches(stripped)) return true
        if (stripped.length == 1 && stripped[0].isLetter()) return true
        if (stripped.length == 2 && stripped.all { it.isLetterOrDigit() } && stripped.lowercase(Locale.US) !in KNOWN_SHORT_NAMES) {
            return true
        }
        if (SHORT_ALNUM_WITH_DIGIT.matches(stripped)) return true
        return false
    }

    fun isObfuscatedNode(node: ReconstructedNode): Boolean {
        return if (node.kind == NodeKind.FOLDER) {
            isObfuscatedPackageName(node.displayName)
        } else {
            isObfuscatedClassName(node.displayName)
        }
    }

    fun extensionOf(node: ReconstructedNode): String {
        val clean = node.displayName.removeSuffix(".meta")
        return clean.substringAfterLast('.', "").lowercase(Locale.US)
    }

    fun timestampFor(node: ReconstructedNode, entryTimestampsMs: Map<String, Long>): Long {
        val raw = node.rawArchivePath
        if (raw != null) {
            entryTimestampsMs[raw]?.let { if (it > 0L) return it }
            val trimmed = raw.trimStart('/')
            entryTimestampsMs[trimmed]?.let { if (it > 0L) return it }
        }
        return entryTimestampsMs[node.virtualPath] ?: 0L
    }

    /**
     * Filters, optionally groups obfuscated R8/ProGuard folders, and sorts explorer nodes.
     */
    fun organizeNodes(
        nodes: List<ReconstructedNode>,
        projectId: String,
        currentFolderPath: String,
        sortMode: ExplorerSortMode = ExplorerSortMode.NAME_ASC,
        sizeFilter: FileSizeFilter = FileSizeFilter.ANY,
        dateFilter: FileDateFilter = FileDateFilter.ANY,
        inlineQuery: String = "",
        groupObfuscated: Boolean = true,
        hideObfuscated: Boolean = false,
        viewingObfuscatedGroup: Boolean = false,
        flatFilesMode: Boolean = false,
        entryTimestampsMs: Map<String, Long> = emptyMap(),
        nowMs: Long = System.currentTimeMillis()
    ): OrganizedExplorerResult {
        val q = inlineQuery.trim()
        val hasActiveFileFilter = sizeFilter != FileSizeFilter.ANY || dateFilter != FileDateFilter.ANY

        val filtered = nodes.filter { node ->
            if (flatFilesMode && node.kind == NodeKind.FOLDER) return@filter false
            if (hideObfuscated && isObfuscatedNode(node)) return@filter false
            if (q.isNotEmpty() &&
                !node.displayName.contains(q, ignoreCase = true) &&
                !node.summary.contains(q, ignoreCase = true) &&
                !node.virtualPath.contains(q, ignoreCase = true)
            ) {
                return@filter false
            }
            if (node.kind != NodeKind.FOLDER) {
                if (!matchesSize(node.sizeBytes, sizeFilter)) return@filter false
                val ts = timestampFor(node, entryTimestampsMs)
                if (!matchesDate(ts, dateFilter, nowMs)) return@filter false
            } else if (hasActiveFileFilter) {
                // When filtering strictly by file size or date, hide empty/unmatched folder rows so results are actionable.
                return@filter false
            }
            true
        }

        val comparator = buildComparator(sortMode, flatFilesMode, entryTimestampsMs)

        // Drilling into the collapsed obfuscated group shows only obfuscated folders from this level.
        if (viewingObfuscatedGroup && !flatFilesMode) {
            val onlyObf = filtered.filter { it.kind == NodeKind.FOLDER && isObfuscatedPackageName(it.displayName) }
                .sortedWith(comparator)
            return OrganizedExplorerResult(
                visibleNodes = onlyObf,
                obfuscatedFolderCount = onlyObf.size,
                obfuscatedGroupVirtualPath = null
            )
        }

        // Collapse multiple R8/ProGuard single-file folders (`aD`, `aB`, `nJ`...) into one clean row.
        val shouldGroup = groupObfuscated && !hideObfuscated && !flatFilesMode && q.isEmpty() && !hasActiveFileFilter
        if (shouldGroup) {
            val obfFolders = filtered.filter { it.kind == NodeKind.FOLDER && isObfuscatedPackageName(it.displayName) }
            if (obfFolders.size >= 2) {
                val keepNodes = filtered.filterNot { it.kind == NodeKind.FOLDER && isObfuscatedPackageName(it.displayName) }
                val groupVirtualPath = "$OBFUSCATED_GROUP_VIRTUAL_PREFIX$currentFolderPath"
                val groupNode = ReconstructedNode(
                    projectId = projectId,
                    virtualPath = groupVirtualPath,
                    rawArchivePath = null,
                    displayName = "Obfuscated Packages (${obfFolders.size})",
                    parentPath = currentFolderPath,
                    kind = NodeKind.FOLDER,
                    provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                    recommendedBackend = BackendType.RAW_INFO,
                    sizeBytes = obfFolders.sumOf { it.sizeBytes },
                    confidence = 0.5f,
                    isFrameworkGenerated = false,
                    summary = "${obfFolders.size} short R8/ProGuard folders grouped • tap to browse"
                )
                val sortedKeep = keepNodes.sortedWith(comparator)
                val lastFolderIdx = sortedKeep.indexOfLast { it.kind == NodeKind.FOLDER }
                val merged = ArrayList<ReconstructedNode>(sortedKeep.size + 1)
                if (lastFolderIdx >= 0) {
                    merged.addAll(sortedKeep.subList(0, lastFolderIdx + 1))
                    merged.add(groupNode)
                    merged.addAll(sortedKeep.subList(lastFolderIdx + 1, sortedKeep.size))
                } else {
                    merged.add(groupNode)
                    merged.addAll(sortedKeep)
                }
                return OrganizedExplorerResult(
                    visibleNodes = merged,
                    obfuscatedFolderCount = obfFolders.size,
                    obfuscatedGroupVirtualPath = groupVirtualPath
                )
            }
        }

        return OrganizedExplorerResult(
            visibleNodes = filtered.sortedWith(comparator),
            obfuscatedFolderCount = 0,
            obfuscatedGroupVirtualPath = null
        )
    }

    private fun buildComparator(
        sortMode: ExplorerSortMode,
        flatFilesMode: Boolean,
        entryTimestampsMs: Map<String, Long>
    ): Comparator<ReconstructedNode> {
        val base: Comparator<ReconstructedNode> = when (sortMode) {
            ExplorerSortMode.NAME_ASC -> compareBy { it.displayName.lowercase(Locale.US) }
            ExplorerSortMode.NAME_DESC -> compareByDescending { it.displayName.lowercase(Locale.US) }
            ExplorerSortMode.SIZE_DESC -> compareByDescending<ReconstructedNode> { it.sizeBytes }
                .thenBy { it.displayName.lowercase(Locale.US) }
            ExplorerSortMode.SIZE_ASC -> compareBy<ReconstructedNode> { it.sizeBytes }
                .thenBy { it.displayName.lowercase(Locale.US) }
            ExplorerSortMode.DATE_DESC -> compareByDescending<ReconstructedNode> { timestampFor(it, entryTimestampsMs) }
                .thenBy { it.displayName.lowercase(Locale.US) }
            ExplorerSortMode.DATE_ASC -> compareBy<ReconstructedNode> {
                val ts = timestampFor(it, entryTimestampsMs)
                if (ts <= 0L) Long.MAX_VALUE else ts
            }.thenBy { it.displayName.lowercase(Locale.US) }
            ExplorerSortMode.TYPE -> compareBy<ReconstructedNode> { extensionOf(it) }
                .thenBy { it.displayName.lowercase(Locale.US) }
        }
        return if (flatFilesMode) {
            base
        } else {
            compareBy<ReconstructedNode> { it.kind != NodeKind.FOLDER }.then(base)
        }
    }

    /**
     * Reads ZIP central-directory entry modification timestamps without decompressing payloads.
     */
    fun readZipEntryTimestamps(archiveFile: File): Map<String, Long> {
        if (!archiveFile.exists() || !archiveFile.canRead()) return emptyMap()
        return runCatching {
            val map = HashMap<String, Long>()
            ZipFile(archiveFile).use { zf ->
                val entries = zf.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val t = entry.time
                    if (t > 0L) {
                        map[entry.name] = t
                    }
                }
            }
            map
        }.getOrDefault(emptyMap())
    }

    /**
     * Extracts a single media/image entry from a workspace APK/ZIP into cacheDir safely.
     * Reuses the cached file if it already exists with a non-zero size.
     */
    fun extractArchiveEntryToCache(
        cacheDir: File,
        projectId: String,
        archiveFile: File,
        rawArchivePath: String,
        displayName: String
    ): File? {
        if (!archiveFile.exists() || !archiveFile.canRead()) return null
        val targetDir = File(cacheDir, "decompiled_media/${sanitizeSegment(projectId)}")
        targetDir.mkdirs()
        val safeName = sanitizeSegment(displayName.ifBlank { rawArchivePath.substringAfterLast('/') })
        val keyPrefix = (rawArchivePath.hashCode().toLong() and 0xFFFFFFFFL).toString(16)
        val outFile = File(targetDir, "${keyPrefix}_$safeName")

        // Canonical path containment check
        val dirCanonical = runCatching { targetDir.canonicalPath }.getOrNull() ?: return null
        val outCanonical = runCatching { outFile.canonicalPath }.getOrNull() ?: return null
        if (!outCanonical.startsWith(dirCanonical + File.separator)) return null

        if (outFile.exists() && outFile.length() > 0L) return outFile

        return runCatching {
            ZipFile(archiveFile).use { zf ->
                val entry = zf.getEntry(rawArchivePath)
                    ?: zf.getEntry(rawArchivePath.trimStart('/'))
                    ?: return null
                if (entry.isDirectory || entry.size > MAX_EXTRACT_BYTES) return null
                var totalRead = 0L
                val buf = ByteArray(32 * 1024)
                zf.getInputStream(entry).use { input ->
                    outFile.outputStream().use { output ->
                        var read = input.read(buf)
                        while (read > 0) {
                            totalRead += read
                            if (totalRead > MAX_EXTRACT_BYTES) {
                                outFile.delete()
                                return null
                            }
                            output.write(buf, 0, read)
                            read = input.read(buf)
                        }
                    }
                }
            }
            if (outFile.exists() && outFile.length() > 0L) outFile else null
        }.getOrNull()
    }

    private fun sanitizeSegment(raw: String): String {
        return raw.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifBlank { "item" }
    }
}
