package com.example.core.integration

import android.os.ParcelFileDescriptor
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import kotlin.system.exitProcess

/**
 * Shizuku UserService implementation providing bounded, read-only file inspection.
 * Never mutates target files, never executes shell commands, and never requires root.
 */
class ByteLabShizukuUserService : IByteLabFileService.Stub() {

    override fun getFileStatJson(path: String?): String {
        val file = validateReadablePath(path) ?: return JSONObject()
            .put("ok", false)
            .put("error", "Invalid or disallowed path")
            .toString()

        return runCatching {
            JSONObject()
                .put("ok", true)
                .put("path", file.canonicalPath)
                .put("exists", file.exists())
                .put("isFile", file.isFile)
                .put("isDirectory", file.isDirectory)
                .put("canRead", file.canRead())
                .put("sizeBytes", if (file.isFile) file.length() else 0L)
                .put("lastModifiedMs", file.lastModified())
                .toString()
        }.getOrElse { ex ->
            JSONObject()
                .put("ok", false)
                .put("error", ex.javaClass.simpleName)
                .toString()
        }
    }

    override fun readFileChunk(path: String?, offset: Long, maxBytes: Int): ByteArray? {
        if (offset < 0L || maxBytes <= 0) return null
        val boundedMax = minOf(maxBytes, MAX_CHUNK_BYTES)
        val file = validateReadablePath(path) ?: return null
        if (!file.exists() || !file.isFile || !file.canRead()) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val fileLen = raf.length()
                if (offset >= fileLen) return@use ByteArray(0)
                val toRead = minOf(boundedMax.toLong(), fileLen - offset).toInt()
                val buf = ByteArray(toRead)
                raf.seek(offset)
                var total = 0
                while (total < toRead) {
                    val n = raf.read(buf, total, toRead - total)
                    if (n <= 0) break
                    total += n
                }
                if (total == buf.size) buf else buf.copyOf(total)
            }
        }.getOrNull()
    }

    override fun openReadOnlyFd(path: String?): ParcelFileDescriptor? {
        val file = validateReadablePath(path) ?: return null
        if (!file.exists() || !file.isFile || !file.canRead()) return null
        return runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }.getOrNull()
    }

    override fun destroy() {
        exitProcess(0)
    }

    private fun validateReadablePath(raw: String?): File? = validatePath(raw)

    companion object {
        const val MAX_CHUNK_BYTES = 256 * 1024
        private val BLOCKED_PREFIXES = listOf(
            "/proc",
            "/sys",
            "/dev",
            "/acct",
            "/config",
            "/debug_ramdisk",
            "/efs",
            "/metadata",
            "/cache/recovery",
            "/data/adb",
            "/data/misc",
            "/data/property",
            "/data/system",
            "/data/system_ce",
            "/data/system_de",
            "/data/user_de"
        )

        /**
         * Strictly read-only path gate rejecting relative paths, null bytes, and sensitive OS/credential roots.
         * Callers of [openReadOnlyFd] must always close the returned ParcelFileDescriptor.
         */
        internal fun validatePath(raw: String?): File? {
            if (raw.isNullOrBlank()) return null
            if (raw.contains('\u0000')) return null
            if (!raw.startsWith("/")) return null
            val canonical = runCatching { File(raw).canonicalFile }.getOrNull() ?: return null
            val p = canonical.path
            if (BLOCKED_PREFIXES.any { p == it || p.startsWith("$it/") }) return null
            return canonical
        }
    }
}
