package com.example.core.engine

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin Electron `.asar` (Chromium Pickle + JSON header) archive parser and streaming entry reader.
 */
object AsarArchiveParser {

    data class AsarEntry(
        val path: String,
        val size: Long,
        val offset: Long,
        val unpacked: Boolean,
        val executable: Boolean
    )

    data class AsarParseResult(
        val isValidAsar: Boolean,
        val baseDataOffset: Long,
        val headerJsonLength: Int,
        val entries: List<AsarEntry>,
        val packageName: String? = null,
        val packageVersion: String? = null,
        val mainEntry: String? = null,
        val electronVersion: String? = null,
        val error: String? = null
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun isAsarFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 20) return false
        return runCatching {
            val head = ByteArray(16)
            file.inputStream().use { if (it.read(head) < 16) return false }
            val buf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
            val pickleDataSize = buf.getInt(0)
            val headerPickleSize = buf.getInt(4)
            val strLen = buf.getInt(12)
            pickleDataSize == 4 && headerPickleSize > 8 && strLen > 2 && strLen < 32 * 1024 * 1024
        }.getOrDefault(false)
    }

    fun parseAsar(file: File, maxEntries: Int = 6000): AsarParseResult {
        if (!file.exists() || file.length() < 20) {
            return AsarParseResult(false, 0L, 0, emptyList(), error = "File too small for ASAR header.")
        }
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val head = ByteArray(16)
                raf.readFully(head)
                val buf = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN)
                val sizeField = buf.getInt(0)
                val headerSize = buf.getInt(4)
                val headerStringSize = buf.getInt(12)
                if (sizeField != 4 || headerStringSize <= 2 || headerStringSize > 24 * 1024 * 1024) {
                    return AsarParseResult(false, 0L, 0, emptyList(), error = "Invalid ASAR Chromium Pickle header.")
                }
                val jsonBytes = ByteArray(headerStringSize)
                raf.readFully(jsonBytes)
                val headerJsonText = String(jsonBytes, Charsets.UTF_8)
                val baseOffset = 8L + headerSize.toLong()

                val rootObj = json.parseToJsonElement(headerJsonText).jsonObject
                val entries = ArrayList<AsarEntry>(256)
                walkFiles(rootObj["files"]?.jsonObject, prefix = "", entries = entries, maxEntries = maxEntries)

                var pkgName: String? = null
                var pkgVer: String? = null
                var mainFile: String? = null
                var electronVer: String? = null

                val pkgMeta = entries.firstOrNull { it.path == "package.json" && !it.unpacked }
                if (pkgMeta != null && pkgMeta.size in 2..128_000) {
                    val pkgBytes = readEntryFromRaf(raf, baseOffset, pkgMeta, 128_000)
                    runCatching {
                        val pkgObj = json.parseToJsonElement(String(pkgBytes, Charsets.UTF_8)).jsonObject
                        pkgName = pkgObj["name"]?.jsonPrimitive?.content
                        pkgVer = pkgObj["version"]?.jsonPrimitive?.content
                        mainFile = pkgObj["main"]?.jsonPrimitive?.content
                        val deps = pkgObj["devDependencies"]?.jsonObject ?: pkgObj["dependencies"]?.jsonObject
                        electronVer = deps?.get("electron")?.jsonPrimitive?.content
                    }
                }

                AsarParseResult(
                    isValidAsar = true,
                    baseDataOffset = baseOffset,
                    headerJsonLength = headerStringSize,
                    entries = entries,
                    packageName = pkgName,
                    packageVersion = pkgVer,
                    mainEntry = mainFile,
                    electronVersion = electronVer
                )
            }
        }.getOrElse { err ->
            AsarParseResult(false, 0L, 0, emptyList(), error = err.message ?: "Failed to parse ASAR archive")
        }
    }

    fun readEntryBounded(file: File, entryPath: String, maxBytes: Int = 512 * 1024): ByteArray {
        val parsed = parseAsar(file, maxEntries = 8000)
        if (!parsed.isValidAsar) return ByteArray(0)
        val target = parsed.entries.firstOrNull { it.path == entryPath } ?: return ByteArray(0)
        if (target.unpacked) {
            return "// File marked as unpacked outside app.asar (${target.path})".toByteArray(Charsets.UTF_8)
        }
        return RandomAccessFile(file, "r").use { raf ->
            readEntryFromRaf(raf, parsed.baseDataOffset, target, maxBytes)
        }
    }

    private fun readEntryFromRaf(
        raf: RandomAccessFile,
        baseOffset: Long,
        entry: AsarEntry,
        maxBytes: Int
    ): ByteArray {
        val absOffset = baseOffset + entry.offset
        if (absOffset < 0 || absOffset >= raf.length()) return ByteArray(0)
        val avail = (raf.length() - absOffset).coerceAtMost(entry.size).coerceAtMost(maxBytes.toLong()).toInt()
        if (avail <= 0) return ByteArray(0)
        raf.seek(absOffset)
        val buf = ByteArray(avail)
        raf.readFully(buf)
        return buf
    }

    private fun walkFiles(
        filesObj: JsonObject?,
        prefix: String,
        entries: ArrayList<AsarEntry>,
        maxEntries: Int
    ) {
        if (filesObj == null || entries.size >= maxEntries) return
        for ((name, elem) in filesObj) {
            if (entries.size >= maxEntries) break
            val obj = elem as? JsonObject ?: continue
            val fullPath = if (prefix.isEmpty()) name else "$prefix/$name"
            val subFiles = obj["files"] as? JsonObject
            if (subFiles != null) {
                walkFiles(subFiles, fullPath, entries, maxEntries)
            } else {
                val size = obj["size"]?.jsonPrimitive?.longOrNull ?: 0L
                val offset = obj["offset"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
                val unpacked = obj["unpacked"]?.jsonPrimitive?.booleanOrNull == true
                val executable = obj["executable"]?.jsonPrimitive?.booleanOrNull == true
                entries.add(
                    AsarEntry(
                        path = fullPath,
                        size = size,
                        offset = offset,
                        unpacked = unpacked,
                        executable = executable
                    )
                )
            }
        }
    }
}
