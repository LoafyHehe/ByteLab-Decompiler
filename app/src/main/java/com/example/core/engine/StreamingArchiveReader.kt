package com.example.core.engine

import android.content.Context
import android.net.Uri
import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * Low-memory, high-throughput streaming archive inspector with strict ZIP-bomb,
 * path traversal, and bounded decompression protections.
 *
 * Uses 128 KB streaming buffers, Rust central-directory parsing up to 20,000 entries,
 * and reusable [ZipSession] handles so bulk export/extraction never re-parses the
 * ZIP central directory per entry.
 */
class StreamingArchiveReader {

    /**
     * Reusable open [ZipFile] session backed by a single 128 KB transfer buffer.
     * Prevents O(N^2) central-directory re-parsing during bulk export or batch reads.
     */
    class ZipSession internal constructor(
        private val zip: ZipFile,
        private val maxDefaultExtractBytes: Long
    ) : Closeable {
        private val buffer = ByteArray(STREAM_BUFFER_SIZE)

        fun hasEntry(entryPath: String): Boolean = zip.getEntry(entryPath) != null

        fun copyEntryToStreamBounded(
            entryPath: String,
            out: OutputStream,
            maxBytes: Long = maxDefaultExtractBytes
        ): Long {
            val entry = zip.getEntry(entryPath) ?: return 0L
            val compressedRef = entry.compressedSize.coerceAtLeast(1L)
            zip.getInputStream(entry).use { input ->
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        throw SecurityException("Streaming limit exceeded on $entryPath")
                    }
                    if (total > 1024L * 1024L && entry.compressedSize > 0 &&
                        total / compressedRef > MAX_EXPANSION_RATIO
                    ) {
                        throw SecurityException("Potential ZIP bomb detected in $entryPath.")
                    }
                    out.write(buffer, 0, read)
                }
                return total
            }
        }

        override fun close() {
            runCatching { zip.close() }
        }
    }

    fun openZipSession(archiveFile: File): ZipSession =
        ZipSession(ZipFile(archiveFile), MAX_SINGLE_ENTRY_EXTRACT_BYTES)

    /**
     * Copies a SAF content URI to an app-private workspace file using a bounded 128 KB buffer,
     * computing its SHA-256 digest in a single streaming pass. Writes atomically via a temp file.
     */
    fun copyUriToWorkspaceStreaming(
        context: Context,
        uri: Uri,
        destinationFile: File,
        maxBytes: Long = MAX_ARCHIVE_FILE_BYTES,
        isCancelled: () -> Boolean = { false },
        onProgress: ((Long) -> Unit)? = null
    ): Pair<Long, String> {
        destinationFile.parentFile?.mkdirs()
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var totalWritten = 0L
        var nextProgressAt = PROGRESS_BYTES_STEP

        val inputStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open selected document stream.")

        try {
            inputStream.use { rawIn ->
                BufferedInputStream(rawIn, STREAM_BUFFER_SIZE).use { input ->
                    FileOutputStream(tempFile).use { out ->
                        while (true) {
                            if (isCancelled() || Thread.currentThread().isInterrupted) {
                                throw java.util.concurrent.CancellationException("Archive streaming cancelled.")
                            }
                            val read = input.read(buffer)
                            if (read <= 0) break
                            totalWritten += read
                            if (totalWritten > maxBytes) {
                                throw SecurityException("Archive exceeds safe inspection limit (${maxBytes / (1024 * 1024)} MB).")
                            }
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            if (totalWritten >= nextProgressAt) {
                                onProgress?.invoke(totalWritten)
                                nextProgressAt = totalWritten + PROGRESS_BYTES_STEP
                            }
                        }
                        out.fd.sync()
                    }
                }
            }
            if (destinationFile.exists()) destinationFile.delete()
            if (!tempFile.renameTo(destinationFile)) {
                tempFile.copyTo(destinationFile, overwrite = true)
                tempFile.delete()
            }
        } catch (t: Throwable) {
            tempFile.delete()
            if (t is java.util.concurrent.CancellationException) destinationFile.delete()
            throw t
        }
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        return totalWritten to sha
    }

    /**
     * Computes SHA-256 hash of a local file using bounded streaming reads.
     * Prefers Rust native SHA-256 when available and no cancellation callback is active.
     */
    fun hashFileStreaming(
        file: File,
        isCancelled: () -> Boolean = { false }
    ): String {
        if (!isCancelled() && NativeBridge.isAvailable && file.exists() && file.canRead()) {
            NativeBridge.sha256File(file.absolutePath)?.let { return it }
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        file.inputStream().buffered(STREAM_BUFFER_SIZE).use { input ->
            while (true) {
                if (isCancelled() || Thread.currentThread().isInterrupted) {
                    throw java.util.concurrent.CancellationException("Hashing cancelled.")
                }
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Streams central directory entries from a ZIP/APK/AAB without decompressing payloads.
     * Prefers Rust native central-directory parser up to [maxEntries] (default 20,000),
     * falling back cleanly to streaming Java [ZipFile] enumeration.
     */
    fun listEntriesLazily(
        archiveFile: File,
        maxEntries: Int = MAX_ARCHIVE_ENTRIES
    ): List<ArchiveEntryMeta> {
        if (NativeBridge.isAvailable && archiveFile.exists() && archiveFile.canRead()) {
            parseNativeArchiveEntries(archiveFile.absolutePath, maxEntries)?.let { return it }
        }
        val result = ArrayList<ArchiveEntryMeta>(512)
        ZipFile(archiveFile).use { zip ->
            val entries = zip.entries()
            var count = 0
            while (entries.hasMoreElements() && count < maxEntries) {
                val entry = entries.nextElement()
                val safePath = sanitizeZipPath(entry.name) ?: continue
                result.add(
                    ArchiveEntryMeta(
                        path = safePath,
                        compressedSize = entry.compressedSize.coerceAtLeast(-1L),
                        uncompressedSize = entry.size.coerceAtLeast(-1L),
                        crc32 = entry.crc,
                        method = entry.method,
                        isDirectory = entry.isDirectory
                    )
                )
                count++
            }
        }
        return result
    }

    private fun parseNativeArchiveEntries(path: String, maxEntries: Int): List<ArchiveEntryMeta>? {
        val raw = NativeBridge.inspectArchiveEntriesLimitJson(path, maxEntries)
            ?: NativeBridge.inspectArchiveEntriesJson(path)
            ?: return null
        return runCatching {
            val root = Json.parseToJsonElement(raw).jsonObject
            if (root["ok"]?.jsonPrimitive?.booleanOrNull != true) return null
            if (root["truncated"]?.jsonPrimitive?.booleanOrNull == true) return null
            val arr = root["entries"]?.jsonArray ?: return null
            val out = ArrayList<ArchiveEntryMeta>(arr.size.coerceAtMost(maxEntries))
            for (elem in arr) {
                if (out.size >= maxEntries) break
                val obj = elem.jsonObject
                val entryPath = obj["path"]?.jsonPrimitive?.content ?: continue
                val safe = sanitizeZipPath(entryPath) ?: continue
                out.add(
                    ArchiveEntryMeta(
                        path = safe,
                        compressedSize = obj["compressed_size"]?.jsonPrimitive?.longOrNull ?: -1L,
                        uncompressedSize = obj["uncompressed_size"]?.jsonPrimitive?.longOrNull ?: -1L,
                        crc32 = obj["crc32"]?.jsonPrimitive?.longOrNull ?: 0L,
                        method = obj["method"]?.jsonPrimitive?.intOrNull ?: -1,
                        isDirectory = obj["is_directory"]?.jsonPrimitive?.booleanOrNull ?: safe.endsWith("/")
                    )
                )
            }
            out
        }.getOrNull()
    }

    /**
     * Reads at most [maxBytes] of a single ZIP entry (or nested `outer.apk!/inner/entry` path)
     * while enforcing decompression ratio checks.
     */
    fun readEntryBounded(
        archiveFile: File,
        entryPath: String,
        maxBytes: Int = MAX_TEXT_PREVIEW_BYTES
    ): ReadResult {
        val nestedIdx = entryPath.indexOf("!/")
        if (nestedIdx >= 0) {
            return readNestedZipEntryBounded(archiveFile, entryPath, maxBytes)
        }
        ZipFile(archiveFile).use { zip ->
            val entry = zip.getEntry(entryPath)
                ?: return ReadResult(ByteArray(0), isTruncated = false, actualBytesRead = 0L)
            zip.getInputStream(entry).use { input ->
                return readStreamBounded(input, entry.compressedSize, maxBytes)
            }
        }
    }

    /**
     * Reads a bounded slice regardless of whether [sourceFile] is a standalone file,
     * a direct ZIP entry, or a nested archive entry (`base.apk!/assets/index.android.bundle`).
     */
    fun readEntryOrStandaloneBounded(
        sourceFile: File,
        entryPath: String,
        maxBytes: Int = MAX_TEXT_PREVIEW_BYTES
    ): ReadResult {
        if (!sourceFile.exists() || !sourceFile.isFile) {
            return ReadResult(ByteArray(0), isTruncated = false, actualBytesRead = 0L)
        }
        return if (isZipArchive(sourceFile)) {
            readEntryBounded(sourceFile, entryPath, maxBytes)
        } else {
            sourceFile.inputStream().use { input ->
                readStreamBounded(input, sourceFile.length(), maxBytes)
            }
        }
    }

    private fun readNestedZipEntryBounded(
        outerArchive: File,
        combinedPath: String,
        maxBytes: Int
    ): ReadResult {
        val sepIdx = combinedPath.indexOf("!/")
        if (sepIdx <= 0) return ReadResult(ByteArray(0), isTruncated = false, actualBytesRead = 0L)
        val outerEntryPath = combinedPath.substring(0, sepIdx)
        val innerEntryPath = combinedPath.substring(sepIdx + 2).replace('\\', '/').trimStart('/')
        if (innerEntryPath.isEmpty()) return ReadResult(ByteArray(0), isTruncated = false, actualBytesRead = 0L)

        return runCatching {
            ZipFile(outerArchive).use { zip ->
                val outerEntry = zip.getEntry(outerEntryPath)
                    ?: return@use ReadResult(ByteArray(0), isTruncated = false, actualBytesRead = 0L)
                var matched: ReadResult? = null
                zip.getInputStream(outerEntry).use { raw ->
                    java.util.zip.ZipInputStream(raw.buffered(STREAM_BUFFER_SIZE)).use { zis ->
                        var sub = zis.nextEntry
                        while (sub != null) {
                            val subNorm = sub.name.replace('\\', '/').trimStart('/')
                            if (!sub.isDirectory && subNorm == innerEntryPath) {
                                matched = readStreamBounded(zis, sub.compressedSize, maxBytes)
                                break
                            }
                            sub = zis.nextEntry
                        }
                    }
                }
                matched ?: ReadResult(ByteArray(0), isTruncated = false, actualBytesRead = 0L)
            }
        }.getOrElse {
            ReadResult(ByteArray(0), isTruncated = false, actualBytesRead = 0L)
        }
    }

    /**
     * Streams a single ZIP entry directly to an output file atomically (tmp -> rename).
     * Never trusts declared entry sizes; enforces actual byte count, expansion ratio, and cancellation.
     * [syncToDisk] defaults to false to avoid fsync stalls during multi-file extraction.
     */
    fun extractEntryToFileBounded(
        archiveFile: File,
        entryPath: String,
        destinationFile: File,
        maxBytes: Long = MAX_SINGLE_ENTRY_EXTRACT_BYTES,
        isCancelled: () -> Boolean = { false },
        syncToDisk: Boolean = false
    ): Long {
        destinationFile.parentFile?.mkdirs()
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.part")
        try {
            ZipFile(archiveFile).use { zip ->
                val entry: ZipEntry = zip.getEntry(entryPath)
                    ?: throw IllegalArgumentException("Entry not found: $entryPath")
                val compressedRef = entry.compressedSize.coerceAtLeast(1L)
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var total = 0L

                zip.getInputStream(entry).use { input ->
                    FileOutputStream(tempFile).use { out ->
                        while (true) {
                            if (isCancelled() || Thread.currentThread().isInterrupted) {
                                throw java.util.concurrent.CancellationException("Extraction cancelled.")
                            }
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > maxBytes) {
                                throw SecurityException("Entry $entryPath exceeds bounded extract limit.")
                            }
                            if (total > 1024L * 1024L && entry.compressedSize > 0 &&
                                total / compressedRef > MAX_EXPANSION_RATIO
                            ) {
                                throw SecurityException("Potential ZIP bomb detected in $entryPath.")
                            }
                            out.write(buffer, 0, read)
                        }
                        if (syncToDisk) out.fd.sync()
                    }
                }
                if (destinationFile.exists()) destinationFile.delete()
                if (!tempFile.renameTo(destinationFile)) {
                    tempFile.copyTo(destinationFile, overwrite = true)
                    tempFile.delete()
                }
                return total
            }
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    /**
     * Copies an entry stream into any OutputStream with bounded 128 KB buffer and byte validation.
     * For bulk exports, prefer [openZipSession] so the central directory is parsed only once.
     */
    fun copyEntryToStreamBounded(
        archiveFile: File,
        entryPath: String,
        out: OutputStream,
        maxBytes: Long = MAX_SINGLE_ENTRY_EXTRACT_BYTES
    ): Long {
        openZipSession(archiveFile).use { session ->
            return session.copyEntryToStreamBounded(entryPath, out, maxBytes)
        }
    }

    /**
     * Quick check whether a file has ZIP/APK magic bytes (`PK\x03\x04` or empty archive `PK\x05\x06`).
     */
    fun isZipArchive(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        return runCatching {
            val magic = ByteArray(4)
            file.inputStream().use { it.read(magic) }
            magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte() &&
                (magic[2] == 0x03.toByte() || magic[2] == 0x05.toByte()) &&
                (magic[3] == 0x04.toByte() || magic[3] == 0x06.toByte())
        }.getOrDefault(false)
    }

    private fun readStreamBounded(
        input: InputStream,
        compressedSize: Long,
        maxBytes: Int
    ): ReadResult {
        val out = ByteArrayOutputStream(minOf(maxBytes, 32 * 1024))
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        var total = 0L
        var truncated = false
        val compressedRef = compressedSize.coerceAtLeast(1L)

        while (true) {
            val remaining = maxBytes - total.toInt()
            if (remaining <= 0) {
                if (input.read() != -1) truncated = true
                break
            }
            val read = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (read <= 0) break
            total += read
            if (total > 512L * 1024L && compressedSize > 0 && total / compressedRef > MAX_EXPANSION_RATIO) {
                throw SecurityException("Potential ZIP bomb detected while reading entry.")
            }
            out.write(buffer, 0, read)
        }
        return ReadResult(out.toByteArray(), isTruncated = truncated, actualBytesRead = total)
    }

    /**
     * Rejects absolute paths, null bytes, and parent-directory traversal (`..`).
     */
    fun sanitizeZipPath(raw: String): String? {
        if (raw.contains('\u0000')) return null
        val normalized = raw.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) return null
        val segments = normalized.split('/')
        if (segments.any { it == ".." }) return null
        return normalized
    }

    data class ReadResult(
        val bytes: ByteArray,
        val isTruncated: Boolean,
        val actualBytesRead: Long
    )

    companion object {
        const val STREAM_BUFFER_SIZE = 128 * 1024
        private const val PROGRESS_BYTES_STEP = 512L * 1024L
        const val MAX_ARCHIVE_FILE_BYTES = 512L * 1024L * 1024L
        const val MAX_SINGLE_ENTRY_EXTRACT_BYTES = 128L * 1024L * 1024L
        const val MAX_TEXT_PREVIEW_BYTES = 512 * 1024
        const val MAX_ARCHIVE_ENTRIES = 20_000
        const val MAX_EXPANSION_RATIO = 200L
    }
}
