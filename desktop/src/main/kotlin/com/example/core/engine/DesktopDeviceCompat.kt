package com.example.core.engine

import java.util.Locale

/**
 * Pure-JVM desktop compatibility definitions for ExplorerOrganizer and desktop UI helpers.
 * Mirrors the file extension sets and media classifiers from Android's DeviceFileBrowser/DeviceFileTools
 * without depending on Android Storage Access Framework or MediaStore APIs.
 */
object DeviceFileBrowser {
    val APK_EXTS = setOf("apk", "apks", "xapk", "apkm", "aab", "aar", "dex")
    val DOTNET_EXTS = setOf("dll", "exe", "winmd", "fs", "fsi", "fsx", "vb", "sys", "ocx")
    val IOS_EXTS = setOf("ipa", "dylib", "mobileprovision", "plist")
    val ARCHIVE_CONTAINER_EXTS = setOf(
        "zip", "jar", "war", "ear", "aar", "apk", "xapk", "apks", "apkm",
        "aab", "tar", "gz", "7z", "rar", "bz2", "xz", "tgz", "zst", "asar", "pck"
    )
    val DOC_EXTS = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt",
        "rtf", "odt", "ods", "odp", "csv", "tsv", "log", "md", "markdown"
    )
    val IMAGE_EXTS = setOf(
        "jpg", "jpeg", "png", "gif", "webp", "svg", "bmp", "ico",
        "tif", "tiff", "heic", "heif", "avif", "raw", "ctex", "stex"
    )
    val VIDEO_EXTS = setOf("mp4", "mkv", "webm", "avi", "mov", "wmv", "3gp", "flv", "m4v", "ts", "ogv", "ogm")
    val AUDIO_EXTS = setOf("mp3", "wav", "ogg", "oga", "m4a", "aac", "flac", "opus", "wma", "mid", "midi", "oggvorbisstr", "sample")
    val CODE_EXTS = setOf(
        "java", "kt", "kts", "py", "pyc", "pyo", "cs", "fs", "fsi", "fsx",
        "vb", "cpp", "cc", "c", "cxx", "hpp", "h", "js", "jsx", "ts", "tsx",
        "html", "htm", "css", "scss", "json", "xml", "yaml", "yml", "toml",
        "lua", "luac", "lub", "rs", "go", "swf", "rb", "php", "sh", "bat",
        "ps1", "sql", "smali", "swift", "plist", "tscn", "tres", "gd"
    )

    fun isInspectableBinary(name: String): Boolean {
        val ext = MediaSignatureDetector.effectiveExtension(name)
        return ext in APK_EXTS || ext in DOTNET_EXTS || ext in IOS_EXTS ||
            ext in ARCHIVE_CONTAINER_EXTS || ext in CODE_EXTS ||
            ext == "so" || ext == "dylib" || ext == "class" || ext == "elf" ||
            ext == "res" || ext == "assets" || ext == "bundle"
    }

    fun isArchiveFile(name: String): Boolean {
        val ext = MediaSignatureDetector.effectiveExtension(name)
        return ext in ARCHIVE_CONTAINER_EXTS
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
            "so" -> "ELF"
            "pck" -> "PCK"
            "tscn", "tres", "res" -> "GODOT"
            "assets", "bundle" -> "UNITY"
            "zip", "tar", "gz", "7z", "rar" -> "ARC"
            "mp3", "wav", "flac", "ogg", "oga", "opus", "m4a" -> "AUDIO"
            "mp4", "mkv", "webm", "avi", "mov", "ogv", "ogm" -> "VIDEO"
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "ico", "avif", "ctex", "stex" -> "IMG"
            "txt", "md", "json", "xml", "yaml", "yml" -> "TEXT"
            else -> null
        }
    }
}

object DeviceFileTools {
    fun isImageFile(name: String): Boolean {
        val ext = MediaSignatureDetector.effectiveExtension(name)
        return ext in DeviceFileBrowser.IMAGE_EXTS
    }

    fun isVideoFile(name: String): Boolean {
        val ext = MediaSignatureDetector.effectiveExtension(name)
        return ext in DeviceFileBrowser.VIDEO_EXTS
    }

    fun isAudioFile(name: String): Boolean {
        val ext = MediaSignatureDetector.effectiveExtension(name)
        return ext in DeviceFileBrowser.AUDIO_EXTS
    }

    fun isMediaFile(name: String): Boolean =
        isImageFile(name) || isVideoFile(name) || isAudioFile(name)
}
