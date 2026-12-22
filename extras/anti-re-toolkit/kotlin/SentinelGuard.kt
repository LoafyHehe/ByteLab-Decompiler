package com.example.core.security

import com.example.core.nativecore.NativeBridge
import java.io.File
import java.util.zip.ZipFile

/**
 * Independent self-decompilation sentinel guard (separate from SecurityManager integrity checks).
 * Scans APK archives (including multidex classes*.dex and packaged assets) using both
 * Kotlin streaming scans and the Rust native core when loaded.
 */
object SentinelGuard {
    const val SENTINEL_MARKER: String =
        "BYTELAB_SENTINEL_V1::7c9e2b4a8f10d63e5a9b1c4f8e2d7a05b3c6e9f1a4d8b2c7"

    const val REFUSAL_MESSAGE: String =
        "Sorry, ByteLab cannot decompile itself."

    private val markerBytes: ByteArray = SENTINEL_MARKER.toByteArray(Charsets.US_ASCII)
    private const val STREAM_CHUNK = 64 * 1024
    private const val MAX_SCANNED_BYTES_PER_ENTRY = 48L * 1024L * 1024L

    data class SentinelScanResult(
        val detected: Boolean,
        val matchedLocation: String? = null,
        val usedNativeScanner: Boolean = false
    )

    fun scanFile(file: File): SentinelScanResult {
        if (!file.exists() || !file.canRead()) return SentinelScanResult(false)

        // 1. Prefer Rust native sentinel scanner if libbytelab_core.so is packaged
        if (NativeBridge.isAvailable) {
            val nativeHit = NativeBridge.scanFileForSentinel(file.absolutePath, SENTINEL_MARKER)
            if (nativeHit == true) {
                val matchedLocation = if (isZipLike(file)) {
                    runCatching { scanZipArchive(file) }.getOrNull()?.matchedLocation
                } else {
                    null
                } ?: "native:${file.name}"
                return SentinelScanResult(
                    detected = true,
                    matchedLocation = matchedLocation,
                    usedNativeScanner = true
                )
            }
            // If native returned false or null (error), fall through to Kotlin scan for defense-in-depth
        }

        // 2. Kotlin streaming fallback (handles single files and multidex APKs)
        if (isZipLike(file)) {
            val zipResult = runCatching { scanZipArchive(file) }.getOrNull()
            if (zipResult != null) return zipResult
        }

        val hit = scanRawFileStreaming(file)
        return SentinelScanResult(detected = hit, matchedLocation = if (hit) file.name else null)
    }

    /**
     * Checks raw byte slice directly (used by unit tests and single-entry inspections).
     */
    fun containsMarker(bytes: ByteArray): Boolean = indexOfBytes(bytes, markerBytes, bytes.size) >= 0

    private fun scanZipArchive(archive: File): SentinelScanResult {
        ZipFile(archive).use { zip ->
            // Fast path: check dedicated marker asset first
            val markerEntry = zip.getEntry("assets/bytelab_sentinel.marker")
            if (markerEntry != null) {
                zip.getInputStream(markerEntry).use { inp ->
                    if (streamContainsMarker(inp, MAX_SCANNED_BYTES_PER_ENTRY)) {
                        return SentinelScanResult(true, "assets/bytelab_sentinel.marker")
                    }
                }
            }

            // Scan every DEX file (multidex) and small metadata/asset entries
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (entry.isDirectory) continue
                val n = entry.name
                val shouldScan = n.matches(Regex("""^classes\d*\.dex$""")) ||
                    n.endsWith(".marker") ||
                    (n.startsWith("assets/") && entry.size in 1..(2 * 1024 * 1024)) ||
                    n == "AndroidManifest.xml"
                if (!shouldScan) continue
                zip.getInputStream(entry).use { inp ->
                    if (streamContainsMarker(inp, MAX_SCANNED_BYTES_PER_ENTRY)) {
                        return SentinelScanResult(true, n)
                    }
                }
            }
        }
        return SentinelScanResult(false)
    }

    private fun scanRawFileStreaming(file: File): Boolean =
        runCatching {
            file.inputStream().use { inp -> streamContainsMarker(inp, MAX_SCANNED_BYTES_PER_ENTRY) }
        }.getOrDefault(false)

    private fun streamContainsMarker(input: java.io.InputStream, maxBytes: Long): Boolean {
        val overlap = markerBytes.size - 1
        val buf = ByteArray(STREAM_CHUNK + overlap)
        var carry = 0
        var total = 0L

        while (total < maxBytes) {
            val read = input.read(buf, carry, STREAM_CHUNK)
            if (read <= 0) break
            total += read
            val validLen = carry + read
            if (indexOfBytes(buf, markerBytes, validLen) >= 0) return true
            if (validLen >= overlap) {
                System.arraycopy(buf, validLen - overlap, buf, 0, overlap)
                carry = overlap
            } else {
                carry = validLen
            }
        }
        return false
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, length: Int): Int {
        if (needle.isEmpty()) return 0
        val limit = length - needle.size
        var i = 0
        outer@ while (i <= limit) {
            if (haystack[i] == needle[0]) {
                for (j in 1 until needle.size) {
                    if (haystack[i + j] != needle[j]) {
                        i++
                        continue@outer
                    }
                }
                return i
            }
            i++
        }
        return -1
    }

    private fun isZipLike(file: File): Boolean {
        if (file.length() < 4) return false
        return runCatching {
            val m = ByteArray(4)
            file.inputStream().use { it.read(m) }
            m[0] == 0x50.toByte() && m[1] == 0x4B.toByte()
        }.getOrDefault(false)
    }
}
