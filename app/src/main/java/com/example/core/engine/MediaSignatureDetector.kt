package com.example.core.engine

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.min

/**
 * Pure-JVM hex magic-byte detector, `.import` resolver, Godot compressed-texture unwrapper,
 * and Ogg/OGV (Theora/Vorbis/Opus) container metadata parser.
 */
object MediaSignatureDetector {

    enum class MediaCategory(val label: String) {
        IMAGE("Image"),
        VIDEO("Video"),
        AUDIO("Audio"),
        GAME_ASSET("Game Asset"),
        ARCHIVE("Archive"),
        EXECUTABLE("Executable / Binary"),
        DOCUMENT("Document"),
        TEXT("Text / Metadata"),
        UNKNOWN("Unknown Binary")
    }

    data class DetectedSignature(
        val formatId: String,
        val displayName: String,
        val mimeType: String,
        val suggestedExtension: String,
        val category: MediaCategory,
        val magicHex: String,
        val isHeaderConfirmed: Boolean,
        val filenameExtension: String,
        val effectiveExtension: String,
        val isImportWrapped: Boolean,
        val extensionMismatch: Boolean,
        val mismatchNote: String? = null,
        val embeddedPayloadOffset: Int = 0,
        val oggInfo: OggStreamInfo? = null,
        val godotImport: GodotImportDescriptor? = null
    )

    data class OggStreamInfo(
        val codec: String,
        val isVideo: Boolean,
        val width: Int = 0,
        val height: Int = 0,
        val fps: Double = 0.0,
        val sampleRate: Int = 0,
        val channels: Int = 0,
        val pageCount: Int = 0,
        val streams: List<String> = emptyList(),
        val estimatedDurationSec: Double? = null
    )

    data class GodotImportDescriptor(
        val importer: String? = null,
        val type: String? = null,
        val uid: String? = null,
        val sourceFile: String? = null,
        val importedPath: String? = null,
        val destFiles: List<String> = emptyList()
    )

    data class EmbeddedPayload(
        val offset: Int,
        val formatId: String,
        val displayName: String,
        val mimeType: String,
        val suggestedExtension: String,
        val category: MediaCategory
    )

    private val KNOWN_IMAGE_EXTS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "svg", "bmp", "ico",
        "tif", "tiff", "heic", "heif", "avif", "raw", "psd", "tga", "dds", "ktx", "ctex", "stex"
    )
    private val KNOWN_VIDEO_EXTS = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "wmv", "3gp", "flv", "m4v", "ts", "ogv", "ogm", "mpg", "mpeg"
    )
    private val KNOWN_AUDIO_EXTS = setOf(
        "mp3", "wav", "ogg", "oga", "m4a", "aac", "flac", "opus", "wma", "mid", "midi", "oggvorbisstr", "sample"
    )

    /**
     * Strips trailing `.import` (one or more times) so files like `hero.webp.import` or
     * `cutscene.ogv.import` yield their real inner name (`hero.webp`, `cutscene.ogv`).
     */
    fun stripImportSuffix(fileName: String): String {
        var result = fileName
        while (result.lowercase(Locale.US).endsWith(".import")) {
            result = result.dropLast(".import".length)
        }
        return result.ifBlank { fileName }
    }

    fun isImportFile(fileName: String): Boolean =
        fileName.lowercase(Locale.US).endsWith(".import")

    fun effectiveExtension(fileName: String): String {
        val stripped = stripImportSuffix(fileName)
        return stripped.substringAfterLast('.', "").lowercase(Locale.US)
    }

    fun rawExtension(fileName: String): String =
        fileName.substringAfterLast('.', "").lowercase(Locale.US)

    /**
     * Returns true when a file is a media filename (including `.webp.import`, `.ogg.import`,
     * `.ogv.import`, `.png.import`, etc.).
     */
    fun isRenderableMediaName(fileName: String): Boolean {
        val ext = effectiveExtension(fileName)
        return ext in KNOWN_IMAGE_EXTS || ext in KNOWN_VIDEO_EXTS || ext in KNOWN_AUDIO_EXTS
    }

    /**
     * Reads leading bytes of a file and detects the true format via hex magic bytes.
     */
    fun detectFile(file: File): DetectedSignature {
        if (!file.exists() || !file.isFile) {
            return detectBytes(ByteArray(0), file.name, file.length())
        }
        val readLen = min(file.length(), 65_536L).toInt().coerceAtLeast(0)
        val header = if (readLen > 0) {
            runCatching {
                RandomAccessFile(file, "r").use { raf ->
                    val buf = ByteArray(readLen)
                    val got = raf.read(buf)
                    if (got <= 0) ByteArray(0) else if (got < buf.size) buf.copyOf(got) else buf
                }
            }.getOrDefault(ByteArray(0))
        } else {
            ByteArray(0)
        }
        val detected = detectBytes(header, file.name, file.length())
        // If it's an Ogg container, parse deeper stream info across the file header pages
        if (detected.formatId == "ogg" || detected.formatId == "ogv" || detected.formatId == "opus") {
            val oggInfo = runCatching { parseOggInfo(file) }.getOrNull()
            if (oggInfo != null) {
                val isVideo = oggInfo.isVideo || detected.effectiveExtension == "ogv"
                val finalCat = if (isVideo) MediaCategory.VIDEO else MediaCategory.AUDIO
                val finalId = when {
                    isVideo -> "ogv"
                    oggInfo.codec.contains("Opus", ignoreCase = true) -> "opus"
                    else -> "ogg"
                }
                val finalMime = if (isVideo) "video/ogg" else "audio/ogg"
                val finalExt = if (isVideo) "ogv" else if (finalId == "opus") "opus" else "ogg"
                val mismatch = checkExtensionMismatch(detected.effectiveExtension, finalCat, finalId)
                return detected.copy(
                    formatId = finalId,
                    displayName = if (isVideo) "OGV / Ogg Theora Video" else "Ogg ${oggInfo.codec} Audio",
                    mimeType = finalMime,
                    suggestedExtension = finalExt,
                    category = finalCat,
                    extensionMismatch = mismatch != null,
                    mismatchNote = mismatch,
                    oggInfo = oggInfo
                )
            }
        }
        return detected
    }

    /**
     * Inspects raw bytes (header or full payload) and returns hex-signature-verified metadata.
     */
    fun detectBytes(
        bytes: ByteArray,
        fileName: String,
        totalSizeBytes: Long = bytes.size.toLong()
    ): DetectedSignature {
        val rawExt = rawExtension(fileName)
        val effExt = effectiveExtension(fileName)
        val wrapped = isImportFile(fileName)
        val magicHex = toHexPrefix(bytes, 12)

        // Check Godot .import text descriptor first if text-like
        val godotImport = if (wrapped && isLikelyUtf8Text(bytes)) {
            parseGodotImportFile(String(bytes, StandardCharsets.UTF_8))
        } else {
            null
        }

        // Godot GST2 / GDST compressed texture container — check for embedded PNG/WebP/JPEG payload
        if (bytes.size >= 4 && (matchesAscii(bytes, 0, "GST2") || matchesAscii(bytes, 0, "GDST"))) {
            val containerTag = if (matchesAscii(bytes, 0, "GST2")) "GST2" else "GDST"
            val embedded = findEmbeddedMediaPayload(bytes, startOffset = 4, maxScanBytes = min(bytes.size, 65_536))
            val embeddedDesc = embedded?.suggestedExtension?.uppercase(Locale.US) ?: "Compressed"
            return DetectedSignature(
                formatId = "godot_ctex",
                displayName = "Godot Texture ($embeddedDesc inside $containerTag)",
                mimeType = embedded?.mimeType ?: "application/octet-stream",
                suggestedExtension = embedded?.suggestedExtension ?: "ctex",
                category = MediaCategory.IMAGE,
                magicHex = magicHex,
                isHeaderConfirmed = true,
                filenameExtension = rawExt,
                effectiveExtension = effExt,
                isImportWrapped = wrapped,
                extensionMismatch = false,
                embeddedPayloadOffset = embedded?.offset ?: 0
            )
        }

        // Godot RSRC / RSCC / .oggvorbisstr / .oggstr / .sample wrapping real Ogg, WAV, or image streams
        val isGodotBinaryContainer = (bytes.size >= 4 && (matchesAscii(bytes, 0, "RSRC") || matchesAscii(bytes, 0, "RSCC"))) ||
            effExt in setOf("oggvorbisstr", "oggstr", "sample", "ctex", "stex")
        if (isGodotBinaryContainer) {
            val embedded = findEmbeddedMediaPayload(bytes, startOffset = 4, maxScanBytes = min(bytes.size, 65_536))
            if (embedded != null) {
                return DetectedSignature(
                    formatId = "godot_${embedded.formatId}",
                    displayName = "Godot ${embedded.displayName}",
                    mimeType = embedded.mimeType,
                    suggestedExtension = embedded.suggestedExtension,
                    category = embedded.category,
                    magicHex = magicHex,
                    isHeaderConfirmed = true,
                    filenameExtension = rawExt,
                    effectiveExtension = effExt,
                    isImportWrapped = wrapped,
                    extensionMismatch = false,
                    embeddedPayloadOffset = embedded.offset
                )
            }
        }

        // Standard magic-byte signatures
        data class SigMatch(
            val id: String,
            val name: String,
            val mime: String,
            val ext: String,
            val cat: MediaCategory
        )

        val match: SigMatch? = when {
            startsWith(bytes, 0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) ->
                SigMatch("png", "PNG Image", "image/png", "png", MediaCategory.IMAGE)
            startsWith(bytes, 0, 0xFF, 0xD8, 0xFF) ->
                SigMatch("jpeg", "JPEG Image", "image/jpeg", "jpg", MediaCategory.IMAGE)
            bytes.size >= 6 && (matchesAscii(bytes, 0, "GIF87a") || matchesAscii(bytes, 0, "GIF89a")) ->
                SigMatch("gif", "GIF Image", "image/gif", "gif", MediaCategory.IMAGE)
            bytes.size >= 12 && matchesAscii(bytes, 0, "RIFF") && matchesAscii(bytes, 8, "WEBP") ->
                SigMatch("webp", "WebP Image", "image/webp", "webp", MediaCategory.IMAGE)
            bytes.size >= 2 && startsWith(bytes, 0, 0x42, 0x4D) && totalSizeBytes >= 54L ->
                SigMatch("bmp", "BMP Bitmap Image", "image/bmp", "bmp", MediaCategory.IMAGE)
            bytes.size >= 4 && startsWith(bytes, 0, 0x00, 0x00, 0x01, 0x00) ->
                SigMatch("ico", "ICO Icon", "image/x-icon", "ico", MediaCategory.IMAGE)
            bytes.size >= 4 && (startsWith(bytes, 0, 0x49, 0x49, 0x2A, 0x00) || startsWith(bytes, 0, 0x4D, 0x4D, 0x00, 0x2A)) ->
                SigMatch("tiff", "TIFF Image", "image/tiff", "tiff", MediaCategory.IMAGE)
            bytes.size >= 4 && matchesAscii(bytes, 0, "8BPS") ->
                SigMatch("psd", "Adobe PSD Image", "image/vnd.adobe.photoshop", "psd", MediaCategory.IMAGE)
            bytes.size >= 4 && matchesAscii(bytes, 0, "DDS ") ->
                SigMatch("dds", "DirectDraw Surface Texture (DDS)", "image/vnd-ms.dds", "dds", MediaCategory.IMAGE)
            bytes.size >= 12 && startsWith(bytes, 0, 0xAB, 0x4B, 0x54, 0x58) ->
                SigMatch("ktx", "Khronos KTX Texture", "image/ktx", "ktx", MediaCategory.IMAGE)

            // Ogg container (check for Theora video, Vorbis, Opus, FLAC)
            bytes.size >= 4 && matchesAscii(bytes, 0, "OggS") -> {
                val hasTheora = containsBytes(bytes, byteArrayOf(0x80.toByte(), 't'.code.toByte(), 'h'.code.toByte(), 'e'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'a'.code.toByte()))
                val hasOpus = containsAscii(bytes, "OpusHead")
                val hasVorbis = containsBytes(bytes, byteArrayOf(0x01, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte()))
                val hasFlac = containsAscii(bytes, "FLAC")
                when {
                    hasTheora || effExt == "ogv" || effExt == "ogm" ->
                        SigMatch("ogv", "OGV / Ogg Theora Video", "video/ogg", "ogv", MediaCategory.VIDEO)
                    hasOpus ->
                        SigMatch("opus", "Ogg Opus Audio", "audio/ogg", "opus", MediaCategory.AUDIO)
                    hasFlac ->
                        SigMatch("oga", "Ogg FLAC Audio", "audio/ogg", "oga", MediaCategory.AUDIO)
                    hasVorbis ->
                        SigMatch("ogg", "Ogg Vorbis Audio", "audio/ogg", "ogg", MediaCategory.AUDIO)
                    else ->
                        SigMatch("ogg", "Ogg Media Container", "application/ogg", "ogg", MediaCategory.AUDIO)
                }
            }

            // ISO Base Media (MP4 / MOV / M4A / HEIF / AVIF)
            bytes.size >= 12 && matchesAscii(bytes, 4, "ftyp") -> {
                val brand = String(bytes, 8, 4, StandardCharsets.US_ASCII).lowercase(Locale.US)
                when {
                    brand.startsWith("avif") || brand.startsWith("avis") ->
                        SigMatch("avif", "AVIF Image", "image/avif", "avif", MediaCategory.IMAGE)
                    brand.startsWith("heic") || brand.startsWith("heix") || brand.startsWith("hevc") || brand.startsWith("mif1") ->
                        SigMatch("heic", "HEIF / HEIC Image", "image/heif", "heic", MediaCategory.IMAGE)
                    brand.startsWith("m4a") || brand.startsWith("m4b") ->
                        SigMatch("m4a", "M4A Audio", "audio/mp4", "m4a", MediaCategory.AUDIO)
                    brand.startsWith("qt") ->
                        SigMatch("mov", "QuickTime MOV Video", "video/quicktime", "mov", MediaCategory.VIDEO)
                    else ->
                        SigMatch("mp4", "MP4 Video ($brand)", "video/mp4", "mp4", MediaCategory.VIDEO)
                }
            }

            // EBML (WebM / MKV)
            bytes.size >= 4 && startsWith(bytes, 0, 0x1A, 0x45, 0xDF, 0xA3) -> {
                val isWebm = containsAscii(bytes, "webm")
                if (isWebm) {
                    SigMatch("webm", "WebM Video", "video/webm", "webm", MediaCategory.VIDEO)
                } else {
                    SigMatch("mkv", "Matroska MKV Video", "video/x-matroska", "mkv", MediaCategory.VIDEO)
                }
            }

            // RIFF AVI / WAVE
            bytes.size >= 12 && matchesAscii(bytes, 0, "RIFF") && matchesAscii(bytes, 8, "AVI ") ->
                SigMatch("avi", "AVI Video", "video/x-msvideo", "avi", MediaCategory.VIDEO)
            bytes.size >= 12 && matchesAscii(bytes, 0, "RIFF") && matchesAscii(bytes, 8, "WAVE") ->
                SigMatch("wav", "WAV Audio", "audio/wav", "wav", MediaCategory.AUDIO)

            // FLV / Audio
            bytes.size >= 4 && matchesAscii(bytes, 0, "FLV") ->
                SigMatch("flv", "Flash FLV Video", "video/x-flv", "flv", MediaCategory.VIDEO)
            bytes.size >= 4 && matchesAscii(bytes, 0, "fLaC") ->
                SigMatch("flac", "FLAC Lossless Audio", "audio/flac", "flac", MediaCategory.AUDIO)
            bytes.size >= 3 && matchesAscii(bytes, 0, "ID3") ->
                SigMatch("mp3", "MP3 Audio (ID3)", "audio/mpeg", "mp3", MediaCategory.AUDIO)
            bytes.size >= 2 && startsWith(bytes, 0, 0xFF, 0xFB) ||
                bytes.size >= 2 && startsWith(bytes, 0, 0xFF, 0xF3) ||
                bytes.size >= 2 && startsWith(bytes, 0, 0xFF, 0xF2) ->
                SigMatch("mp3", "MP3 Audio Stream", "audio/mpeg", "mp3", MediaCategory.AUDIO)
            bytes.size >= 2 && (startsWith(bytes, 0, 0xFF, 0xF1) || startsWith(bytes, 0, 0xFF, 0xF9)) ->
                SigMatch("aac", "AAC ADTS Audio", "audio/aac", "aac", MediaCategory.AUDIO)
            bytes.size >= 4 && matchesAscii(bytes, 0, "MThd") ->
                SigMatch("mid", "MIDI Sequence", "audio/midi", "mid", MediaCategory.AUDIO)

            // Game engines
            bytes.size >= 4 && matchesAscii(bytes, 0, "GDPC") ->
                SigMatch("godot_pck", "Godot PCK Archive", "application/x-godot-pack", "pck", MediaCategory.GAME_ASSET)
            bytes.size >= 4 && (matchesAscii(bytes, 0, "RSRC") || matchesAscii(bytes, 0, "RSCC")) ->
                SigMatch("godot_res", "Godot Binary Resource", "application/x-godot-resource", "res", MediaCategory.GAME_ASSET)
            bytes.size >= 7 && (matchesAscii(bytes, 0, "UnityFS") || matchesAscii(bytes, 0, "UnityRaw") || matchesAscii(bytes, 0, "UnityWeb")) ->
                SigMatch("unity_fs", "Unity AssetBundle (UnityFS)", "application/x-unity-bundle", "bundle", MediaCategory.GAME_ASSET)
            bytes.size >= 4 && startsWith(bytes, 0, 0xAF, 0x1B, 0xB1, 0xFA) ->
                SigMatch("il2cpp", "Unity IL2CPP Metadata", "application/octet-stream", "dat", MediaCategory.GAME_ASSET)

            // Archives / Executables / Docs
            bytes.size >= 4 && startsWith(bytes, 0, 0x50, 0x4B, 0x03, 0x04) ->
                SigMatch("zip", "ZIP / APK / JAR Archive", "application/zip", "zip", MediaCategory.ARCHIVE)
            bytes.size >= 4 && matchesAscii(bytes, 0, "dex\n") ->
                SigMatch("dex", "Android DEX Bytecode", "application/octet-stream", "dex", MediaCategory.EXECUTABLE)
            bytes.size >= 4 && startsWith(bytes, 0, 0x7F, 0x45, 0x4C, 0x46) ->
                SigMatch("elf", "ELF Native Binary", "application/x-elf", "so", MediaCategory.EXECUTABLE)
            bytes.size >= 2 && matchesAscii(bytes, 0, "MZ") ->
                SigMatch("pe", "Windows PE / EXE / DLL", "application/vnd.microsoft.portable-executable", "exe", MediaCategory.EXECUTABLE)
            bytes.size >= 4 && matchesAscii(bytes, 0, "%PDF") ->
                SigMatch("pdf", "PDF Document", "application/pdf", "pdf", MediaCategory.DOCUMENT)
            bytes.size >= 4 && startsWith(bytes, 0, 0x00, 0x61, 0x73, 0x6D) ->
                SigMatch("wasm", "WebAssembly Module", "application/wasm", "wasm", MediaCategory.EXECUTABLE)
            bytes.size >= 16 && matchesAscii(bytes, 0, "SQLite format 3") ->
                SigMatch("sqlite", "SQLite 3 Database", "application/x-sqlite3", "db", MediaCategory.ARCHIVE)

            // SVG XML text check
            isSvgText(bytes) ->
                SigMatch("svg", "SVG Vector Image", "image/svg+xml", "svg", MediaCategory.IMAGE)

            // Godot .import text descriptor
            godotImport != null ->
                SigMatch("godot_import", "Godot Import Descriptor", "text/plain", "import", MediaCategory.TEXT)

            else -> null
        }

        if (match != null) {
            val mismatch = if (match.id == "godot_import") {
                null
            } else {
                checkExtensionMismatch(effExt, match.cat, match.id)
            }
            return DetectedSignature(
                formatId = match.id,
                displayName = match.name,
                mimeType = match.mime,
                suggestedExtension = match.ext,
                category = match.cat,
                magicHex = magicHex,
                isHeaderConfirmed = true,
                filenameExtension = rawExt,
                effectiveExtension = effExt,
                isImportWrapped = wrapped,
                extensionMismatch = mismatch != null,
                mismatchNote = mismatch,
                godotImport = godotImport
            )
        }

        // Unrecognized binary header — flag clearly if it claimed to be an image/video/audio!
        val claimedMedia = isRenderableMediaName(fileName)
        val likelyText = bytes.isNotEmpty() && isLikelyUtf8Text(bytes)
        val fallbackCat = if (likelyText) MediaCategory.TEXT else MediaCategory.UNKNOWN
        val mismatchNote = if (claimedMedia && bytes.isNotEmpty()) {
            "Not a valid .$effExt header — actual leading bytes are $magicHex"
        } else {
            null
        }
        return DetectedSignature(
            formatId = if (likelyText) "text" else "unknown",
            displayName = when {
                likelyText -> "Plain Text / Config"
                bytes.isEmpty() -> "Empty File (0 bytes)"
                else -> "Unrecognized Binary"
            },
            mimeType = if (likelyText) "text/plain" else "application/octet-stream",
            suggestedExtension = effExt.ifBlank { if (likelyText) "txt" else "bin" },
            category = fallbackCat,
            magicHex = magicHex,
            isHeaderConfirmed = false,
            filenameExtension = rawExt,
            effectiveExtension = effExt,
            isImportWrapped = wrapped,
            extensionMismatch = mismatchNote != null,
            mismatchNote = mismatchNote,
            godotImport = godotImport
        )
    }

    /**
     * Parses a Godot `.import` INI file so ByteLab can locate and render the real companion asset.
     */
    fun parseGodotImportFile(text: String): GodotImportDescriptor? {
        if (!text.contains("[remap]") && !text.contains("importer=") && !text.contains("source_file=")) {
            return null
        }
        var importer: String? = null
        var type: String? = null
        var uid: String? = null
        var sourceFile: String? = null
        var importedPath: String? = null
        val destFiles = mutableListOf<String>()

        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#") || line.startsWith(";")) continue
            when {
                line.startsWith("importer=") -> importer = line.substringAfter('=').trim().trim('"')
                line.startsWith("type=") -> type = line.substringAfter('=').trim().trim('"')
                line.startsWith("uid=") -> uid = line.substringAfter('=').trim().trim('"')
                line.startsWith("source_file=") -> sourceFile = line.substringAfter('=').trim().trim('"')
                line.startsWith("path=") -> importedPath = line.substringAfter('=').trim().trim('"')
                line.startsWith("dest_files=") -> {
                    val inner = line.substringAfter('[').substringBeforeLast(']')
                    inner.split(',').forEach { token ->
                        val cleaned = token.trim().trim('"')
                        if (cleaned.isNotEmpty()) destFiles.add(cleaned)
                    }
                }
            }
        }
        return GodotImportDescriptor(
            importer = importer,
            type = type,
            uid = uid,
            sourceFile = sourceFile,
            importedPath = importedPath,
            destFiles = destFiles
        )
    }

    /**
     * Resolves the real media bytes for a file on disk:
     * - If the file itself has valid media magic bytes (even if named `.webp.import` or `.png`), returns them.
     * - If it's a Godot `GST2`/`GDST` texture container, extracts the embedded PNG/WebP/JPEG payload.
     * - If it's a Godot `.import` text descriptor, tries to resolve the referenced `path` / `dest_files` / stripped sibling file.
     */
    fun resolveCompanionFile(file: File): File? {
        val strippedName = stripImportSuffix(file.name)
        val stem = strippedName.substringBeforeLast('.', strippedName).lowercase(Locale.US)
        val parent = file.parentFile ?: return null
        // 1. Check sibling without `.import`
        if (strippedName != file.name) {
            val direct = File(parent, strippedName)
            if (direct.exists() && direct.isFile) return direct
        }
        // 2. Parse `.import` text descriptor for `path` / `dest_files` / `source_file`
        val desc = if (isImportFile(file.name) && file.length() in 1L..65_536L) {
            val text = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull()
            if (text != null) parseGodotImportFile(text) else null
        } else {
            null
        }
        if (desc != null) {
            val candidates = buildList {
                desc.sourceFile?.let { add(it) }
                desc.importedPath?.let { add(it) }
                addAll(desc.destFiles)
            }
            // Prefer raw source file first (if present) then imported `.ctex`/`.stex`/`.oggvorbisstr`/`.sample`
            for (resPath in candidates) {
                val rel = resPath.removePrefix("res://").replace('/', File.separatorChar)
                val targetName = File(rel).name
                var cur: File? = parent
                repeat(6) {
                    if (cur != null) {
                        val candidate = File(cur, rel)
                        if (candidate.exists() && candidate.isFile && candidate.absolutePath != file.absolutePath) return candidate
                        val flatSibling = File(cur, targetName)
                        if (flatSibling.exists() && flatSibling.isFile && flatSibling.absolutePath != file.absolutePath) return flatSibling
                        cur = cur.parentFile
                    }
                }
            }
        }
        // 3. Fuzzy stem match inside `.godot/imported/` or `.import/` folders up the tree
        val importedDirs = listOf(".godot${File.separator}imported", ".import")
        val targetExts = setOf(
            "webp", "png", "jpg", "jpeg", "gif", "bmp", "svg",
            "ogg", "oga", "opus", "wav", "mp3", "ogv", "ogm", "mp4", "webm",
            "ctex", "stex", "oggvorbisstr", "oggstr", "sample"
        )
        var cur: File? = parent
        repeat(6) {
            if (cur != null && stem.length >= 2) {
                for (sub in importedDirs) {
                    val dir = File(cur, sub)
                    if (dir.isDirectory) {
                        val match = dir.listFiles()?.firstOrNull { child ->
                            if (!child.isFile) return@firstOrNull false
                            val low = child.name.lowercase(Locale.US)
                            val ext = low.substringAfterLast('.', "")
                            ext in targetExts && (
                                low.startsWith("$stem.") ||
                                    low.startsWith("$stem-") ||
                                    low.startsWith("${strippedName.lowercase(Locale.US)}-")
                                )
                        }
                        if (match != null) return match
                    }
                }
                cur = cur.parentFile
            }
        }
        return null
    }

    /**
     * Resolves a Godot `.import` descriptor's real companion entry path inside a ZIP/APK/JAR archive.
     * Supports `source_file`, `path`, `dest_files`, stripped sibling, and fuzzy `.godot/imported/` / `.import/` stem match.
     */
    fun resolveGodotImportCompanionInZip(
        zipFile: File,
        archiveInternalPath: String,
        importText: String
    ): String? {
        if (!zipFile.exists()) return null
        val normImport = archiveInternalPath.replace('\\', '/').trimStart('/')
        val parentDir = normImport.substringBeforeLast('/', "")
        val rawName = normImport.substringAfterLast('/')
        val strippedName = stripImportSuffix(rawName)
        val stem = strippedName.substringBeforeLast('.', strippedName).lowercase(Locale.US)
        val desc = parseGodotImportFile(importText)

        return runCatching {
            java.util.zip.ZipFile(zipFile).use { zf ->
                val allNames = zf.entries().asSequence()
                    .filter { !it.isDirectory }
                    .map { it.name.replace('\\', '/') }
                    .toList()
                val byLower = allNames.associateBy { it.lowercase(Locale.US) }

                // 1. Direct sibling without `.import`
                val siblingPath = if (parentDir.isEmpty()) strippedName else "$parentDir/$strippedName"
                if (siblingPath != normImport) {
                    byLower[siblingPath.lowercase(Locale.US)]?.let { return@use it }
                }

                // 2. Exact `source_file`, `path`, `dest_files` lookup (with optional archive prefix stripping)
                if (desc != null) {
                    val targets = buildList {
                        desc.sourceFile?.let { add(it) }
                        desc.importedPath?.let { add(it) }
                        addAll(desc.destFiles)
                    }
                    for (resPath in targets) {
                        val rel = resPath.removePrefix("res://").replace('\\', '/').trimStart('/')
                        val relLow = rel.lowercase(Locale.US)
                        byLower[relLow]?.let { if (it != normImport) return@use it }
                        // Also match when Godot project sits inside a subfolder like `assets/` inside APK
                        allNames.firstOrNull { name ->
                            val nl = name.lowercase(Locale.US)
                            nl != normImport.lowercase(Locale.US) && nl.endsWith("/$relLow")
                        }?.let { return@use it }
                        val targetBase = rel.substringAfterLast('/').lowercase(Locale.US)
                        if (targetBase.isNotBlank()) {
                            allNames.firstOrNull { name ->
                                val nl = name.lowercase(Locale.US)
                                nl != normImport.lowercase(Locale.US) && nl.substringAfterLast('/') == targetBase
                            }?.let { return@use it }
                        }
                    }
                }

                // 3. Fuzzy stem match inside `.godot/imported/` or `.import/`
                val targetExts = setOf(
                    "webp", "png", "jpg", "jpeg", "gif", "bmp", "svg",
                    "ogg", "oga", "opus", "wav", "mp3", "ogv", "ogm", "mp4", "webm",
                    "ctex", "stex", "oggvorbisstr", "oggstr", "sample"
                )
                if (stem.length >= 2) {
                    val strippedLow = strippedName.lowercase(Locale.US)
                    allNames.firstOrNull { name ->
                        val nl = name.lowercase(Locale.US)
                        val isImportedFolder = nl.contains(".godot/imported/") || nl.contains(".import/")
                        val base = nl.substringAfterLast('/')
                        val ext = base.substringAfterLast('.', "")
                        isImportedFolder && ext in targetExts && (
                            base.startsWith("$strippedLow-") ||
                                base.startsWith("$stem.") ||
                                base.startsWith("$stem-")
                            )
                    }?.let { return@use it }
                }
                null
            }
        }.getOrNull()
    }

    /**
     * Streams bytes from [source] starting at [offset] into [dest] without loading large files into RAM.
     */
    fun copyPayloadFromOffset(source: File, offset: Long, dest: File): Boolean {
        if (!source.exists() || offset < 0L || offset >= source.length()) return false
        return runCatching {
            dest.parentFile?.mkdirs()
            RandomAccessFile(source, "r").use { raf ->
                raf.seek(offset)
                dest.outputStream().use { out ->
                    val buf = ByteArray(16_384)
                    while (true) {
                        val read = raf.read(buf)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                    }
                }
            }
            dest.exists() && dest.length() > 0L
        }.getOrDefault(false)
    }

    /**
     * Unwraps embedded PNG/WebP/JPEG bytes from a Godot `GST2`/`GDST` texture byte array if present.
     */
    fun extractRenderableImageBytes(rawBytes: ByteArray): Pair<ByteArray, DetectedSignature> {
        val sig = detectBytes(rawBytes, "asset")
        return if (sig.embeddedPayloadOffset > 0 && sig.embeddedPayloadOffset < rawBytes.size) {
            val slice = rawBytes.copyOfRange(sig.embeddedPayloadOffset, rawBytes.size)
            slice to detectBytes(slice, "asset.${sig.suggestedExtension}")
        } else {
            rawBytes to sig
        }
    }

    /**
     * Parses Ogg page headers to detect Theora video dimensions/FPS, Vorbis/Opus audio params, and duration.
     */
    fun parseOggInfo(file: File): OggStreamInfo? {
        if (!file.exists() || file.length() < 28L) return null
        val fileLen = file.length()
        val headBytes = RandomAccessFile(file, "r").use { raf ->
            val len = min(fileLen, 65_536L).toInt()
            val buf = ByteArray(len)
            val got = raf.read(buf)
            if (got <= 0) return null
            if (got < buf.size) buf.copyOf(got) else buf
        }
        return parseOggBytes(headBytes, tailGranule = readLastOggGranule(file))
    }

    fun parseOggBytes(data: ByteArray, tailGranule: Long = -1L): OggStreamInfo? {
        if (data.size < 27 || !matchesAscii(data, 0, "OggS")) return null
        var offset = 0
        var pages = 0
        var isVideo = false
        var width = 0
        var height = 0
        var fps = 0.0
        var sampleRate = 0
        var channels = 0
        val streams = LinkedHashSet<String>()

        while (offset + 27 <= data.size && pages < 64) {
            if (!matchesAscii(data, offset, "OggS")) break
            val segCount = data[offset + 26].toInt() and 0xFF
            val tableEnd = offset + 27 + segCount
            if (tableEnd > data.size) break
            var bodyLen = 0
            for (i in 0 until segCount) {
                bodyLen += data[offset + 27 + i].toInt() and 0xFF
            }
            val bodyStart = tableEnd
            val bodyEnd = min(bodyStart + bodyLen, data.size)
            val bodySize = bodyEnd - bodyStart

            if (bodySize >= 7) {
                // Theora identification header (\x80theora)
                if (data[bodyStart] == 0x80.toByte() && matchesAscii(data, bodyStart + 1, "theora")) {
                    isVideo = true
                    streams.add("Theora Video")
                    if (bodySize >= 42) {
                        width = ((data[bodyStart + 14].toInt() and 0xFF) shl 16) or
                            ((data[bodyStart + 15].toInt() and 0xFF) shl 8) or
                            (data[bodyStart + 16].toInt() and 0xFF)
                        height = ((data[bodyStart + 17].toInt() and 0xFF) shl 16) or
                            ((data[bodyStart + 18].toInt() and 0xFF) shl 8) or
                            (data[bodyStart + 19].toInt() and 0xFF)
                        val buf = ByteBuffer.wrap(data, bodyStart + 22, 8).order(ByteOrder.BIG_ENDIAN)
                        val frn = buf.int.toLong() and 0xFFFFFFFFL
                        val frd = buf.int.toLong() and 0xFFFFFFFFL
                        if (frd > 0L) fps = frn.toDouble() / frd.toDouble()
                    }
                }
                // Vorbis identification header (\x01vorbis)
                else if (data[bodyStart] == 0x01.toByte() && matchesAscii(data, bodyStart + 1, "vorbis")) {
                    streams.add("Vorbis Audio")
                    if (bodySize >= 16) {
                        channels = data[bodyStart + 11].toInt() and 0xFF
                        val buf = ByteBuffer.wrap(data, bodyStart + 12, 4).order(ByteOrder.LITTLE_ENDIAN)
                        sampleRate = buf.int
                    }
                }
                // Opus identification header (OpusHead)
                else if (bodySize >= 19 && matchesAscii(data, bodyStart, "OpusHead")) {
                    streams.add("Opus Audio")
                    channels = data[bodyStart + 9].toInt() and 0xFF
                    val buf = ByteBuffer.wrap(data, bodyStart + 12, 4).order(ByteOrder.LITTLE_ENDIAN)
                    sampleRate = buf.int.takeIf { it > 0 } ?: 48_000
                }
                // FLAC in Ogg
                else if (matchesAscii(data, bodyStart + 1, "FLAC")) {
                    streams.add("FLAC Audio")
                }
            }

            pages++
            offset = bodyEnd
        }

        val codecLabel = when {
            streams.isEmpty() -> "Ogg"
            else -> streams.joinToString(" + ")
        }
        val duration = when {
            tailGranule > 0L && sampleRate > 0 && !isVideo -> tailGranule.toDouble() / sampleRate.toDouble()
            else -> null
        }
        return OggStreamInfo(
            codec = codecLabel,
            isVideo = isVideo,
            width = width,
            height = height,
            fps = fps,
            sampleRate = sampleRate,
            channels = channels,
            pageCount = pages,
            streams = streams.toList(),
            estimatedDurationSec = duration
        )
    }

    private fun readLastOggGranule(file: File): Long {
        if (file.length() < 28L) return -1L
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val tailLen = min(file.length(), 65_536L).toInt()
                raf.seek(file.length() - tailLen)
                val buf = ByteArray(tailLen)
                val got = raf.read(buf)
                if (got < 27) return -1L
                for (i in (got - 27) downTo 0) {
                    if (matchesAscii(buf, i, "OggS")) {
                        val gran = ByteBuffer.wrap(buf, i + 6, 8).order(ByteOrder.LITTLE_ENDIAN).long
                        if (gran > 0L) return gran
                    }
                }
                -1L
            }
        }.getOrDefault(-1L)
    }

    /**
     * Generates a clean classic hex-dump view (offset | hex bytes | ASCII) for side-by-side preview (#6).
     */
    fun formatHexDump(
        bytes: ByteArray,
        bytesPerRow: Int = 8,
        maxBytes: Int = 512
    ): String {
        if (bytes.isEmpty()) return "(empty file — 0 bytes)"
        val limit = min(bytes.size, maxBytes)
        val sb = StringBuilder()
        var offset = 0
        while (offset < limit) {
            sb.append(String.format(Locale.US, "%04X  ", offset))
            val rowEnd = min(offset + bytesPerRow, limit)
            for (i in offset until offset + bytesPerRow) {
                if (i < rowEnd) {
                    sb.append(String.format(Locale.US, "%02X ", bytes[i].toInt() and 0xFF))
                } else {
                    sb.append("   ")
                }
            }
            sb.append(" ")
            for (i in offset until rowEnd) {
                val c = bytes[i].toInt() and 0xFF
                sb.append(if (c in 32..126) c.toChar() else '.')
            }
            if (rowEnd < limit) sb.append('\n')
            offset += bytesPerRow
        }
        if (bytes.size > maxBytes) {
            sb.append("\n… (+${bytes.size - maxBytes} more bytes)")
        }
        return sb.toString()
    }

    fun toHexPrefix(bytes: ByteArray, count: Int = 12): String {
        if (bytes.isEmpty()) return "(empty)"
        return bytes.take(count).joinToString(" ") { String.format(Locale.US, "%02X", it.toInt() and 0xFF) }
    }

    fun findEmbeddedImagePayloadOffset(bytes: ByteArray): Int {
        val payload = findEmbeddedMediaPayload(bytes, startOffset = 4, maxScanBytes = min(bytes.size, 65_536))
        return if (payload?.category == MediaCategory.IMAGE) payload.offset else -1
    }

    /**
     * Scans container headers (Godot `GST2`/`GDST`/`RSRC`/`RSCC`, `.ctex`, `.stex`, `.oggvorbisstr`,
     * `.oggstr`, `.sample`) for real embedded PNG, WebP, JPEG, Ogg/Theora/Vorbis/Opus, or WAV payloads.
     */
    fun findEmbeddedMediaPayload(
        bytes: ByteArray,
        startOffset: Int = 4,
        maxScanBytes: Int = min(bytes.size, 65_536)
    ): EmbeddedPayload? {
        val limit = min(bytes.size, maxScanBytes)
        if (limit <= startOffset + 8) return null
        for (i in startOffset until limit - 8) {
            val b0 = bytes[i].toInt() and 0xFF
            // PNG
            if (b0 == 0x89 && startsWith(bytes, i, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)) {
                return EmbeddedPayload(i, "png", "PNG Image", "image/png", "png", MediaCategory.IMAGE)
            }
            // RIFF (WEBP or WAVE)
            if (b0 == 'R'.code && i + 12 <= bytes.size && matchesAscii(bytes, i, "RIFF")) {
                if (matchesAscii(bytes, i + 8, "WEBP")) {
                    return EmbeddedPayload(i, "webp", "WebP Image", "image/webp", "webp", MediaCategory.IMAGE)
                }
                if (matchesAscii(bytes, i + 8, "WAVE")) {
                    return EmbeddedPayload(i, "wav", "WAV Audio", "audio/wav", "wav", MediaCategory.AUDIO)
                }
            }
            // JPEG (verify marker byte after FF D8 FF to avoid random 3-byte collisions)
            if (b0 == 0xFF && i + 4 <= bytes.size && startsWith(bytes, i, 0xFF, 0xD8, 0xFF)) {
                val m = bytes[i + 3].toInt() and 0xFF
                if (m in 0xE0..0xEF || m == 0xDB || m == 0xC0 || m == 0xC4) {
                    return EmbeddedPayload(i, "jpeg", "JPEG Image", "image/jpeg", "jpg", MediaCategory.IMAGE)
                }
            }
            // Ogg container (`OggS\x00` — Ogg stream version is always 0x00)
            if (b0 == 'O'.code && i + 14 <= bytes.size && matchesAscii(bytes, i, "OggS") && bytes[i + 4].toInt() == 0) {
                val probeEnd = min(bytes.size, i + 512)
                val probe = bytes.copyOfRange(i, probeEnd)
                val hasTheora = containsBytes(
                    probe,
                    byteArrayOf(0x80.toByte(), 't'.code.toByte(), 'h'.code.toByte(), 'e'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(), 'a'.code.toByte())
                )
                val hasOpus = containsAscii(probe, "OpusHead")
                return when {
                    hasTheora -> EmbeddedPayload(i, "ogv", "OGV / Ogg Theora Video", "video/ogg", "ogv", MediaCategory.VIDEO)
                    hasOpus -> EmbeddedPayload(i, "opus", "Ogg Opus Audio", "audio/ogg", "opus", MediaCategory.AUDIO)
                    else -> EmbeddedPayload(i, "ogg", "Ogg Vorbis Audio", "audio/ogg", "ogg", MediaCategory.AUDIO)
                }
            }
        }
        return null
    }

    private fun checkExtensionMismatch(
        effExt: String,
        detectedCategory: MediaCategory,
        detectedId: String
    ): String? {
        if (effExt.isBlank()) return null
        val claimedIsImage = effExt in KNOWN_IMAGE_EXTS
        val claimedIsVideo = effExt in KNOWN_VIDEO_EXTS
        val claimedIsAudio = effExt in KNOWN_AUDIO_EXTS
        return when {
            claimedIsImage && detectedCategory != MediaCategory.IMAGE ->
                "Mismatch: named .$effExt, actually ${detectedId.uppercase(Locale.US)}"
            claimedIsVideo && detectedCategory != MediaCategory.VIDEO ->
                "Mismatch: named .$effExt, actually ${detectedId.uppercase(Locale.US)}"
            claimedIsAudio && detectedCategory != MediaCategory.AUDIO ->
                "Mismatch: named .$effExt, actually ${detectedId.uppercase(Locale.US)}"
            effExt == "png" && detectedId != "png" && detectedId != "godot_ctex" ->
                "Mismatch: named .png, actually ${detectedId.uppercase(Locale.US)}"
            (effExt == "jpg" || effExt == "jpeg") && detectedId != "jpeg" && detectedId != "godot_ctex" ->
                "Mismatch: named .$effExt, actually ${detectedId.uppercase(Locale.US)}"
            effExt == "webp" && detectedId != "webp" && detectedId != "godot_ctex" ->
                "Mismatch: named .webp, actually ${detectedId.uppercase(Locale.US)}"
            effExt == "gif" && detectedId != "gif" ->
                "Mismatch: named .gif, actually ${detectedId.uppercase(Locale.US)}"
            else -> null
        }
    }

    private fun isSvgText(bytes: ByteArray): Boolean {
        if (bytes.size < 4 || !isLikelyUtf8Text(bytes)) return false
        val preview = String(bytes, 0, min(bytes.size, 512), StandardCharsets.UTF_8).lowercase(Locale.US)
        return preview.contains("<svg") && (preview.contains("xmlns") || preview.contains("viewbox") || preview.contains("</svg>") || preview.trimStart().startsWith("<svg"))
    }

    private fun isLikelyUtf8Text(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val len = min(bytes.size, 512)
        var nonPrintable = 0
        for (i in 0 until len) {
            val b = bytes[i].toInt() and 0xFF
            if (b == 0) return false
            if (b < 0x09 || (b in 0x0E..0x1F)) nonPrintable++
        }
        return nonPrintable * 10 <= len
    }

    private fun startsWith(bytes: ByteArray, offset: Int, vararg pattern: Int): Boolean {
        if (offset < 0 || offset + pattern.size > bytes.size) return false
        for (i in pattern.indices) {
            if ((bytes[offset + i].toInt() and 0xFF) != (pattern[i] and 0xFF)) return false
        }
        return true
    }

    private fun matchesAscii(bytes: ByteArray, offset: Int, text: String): Boolean {
        if (offset < 0 || offset + text.length > bytes.size) return false
        for (i in text.indices) {
            if ((bytes[offset + i].toInt() and 0xFF) != text[i].code) return false
        }
        return true
    }

    private fun containsAscii(bytes: ByteArray, text: String): Boolean =
        containsBytes(bytes, text.toByteArray(StandardCharsets.US_ASCII))

    private fun containsBytes(bytes: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || bytes.size < needle.size) return false
        val maxStart = bytes.size - needle.size
        for (i in 0..maxStart) {
            var ok = true
            for (j in needle.indices) {
                if (bytes[i + j] != needle[j]) {
                    ok = false
                    break
                }
            }
            if (ok) return true
        }
        return false
    }
}
