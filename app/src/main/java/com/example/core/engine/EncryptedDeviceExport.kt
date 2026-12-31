package com.example.core.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Streaming cross-device encrypted export bundle (`.blenc`) so users can offload large
 * decompiled ByteLab projects to another device protected by a password or generated device key.
 *
 * Format (`BLENC1` header, big-endian):
 *   - 6 bytes  : magic ASCII `"BLENC1"`
 *   - 4 bytes  : PBKDF2 iteration count (default 120_000)
 *   - 16 bytes : random salt
 *   - 12 bytes : random AES-GCM IV
 *   - remaining: AES-256-GCM ciphertext + 128-bit auth tag (payload is a standard ZIP archive)
 *
 * Authenticated Associated Data (AAD) binds the magic, iterations, and salt to the ciphertext
 * to prevent header downgrade/tampering attacks.
 */
object EncryptedDeviceExport {

    private val MAGIC = "BLENC1".toByteArray(Charsets.US_ASCII)
    const val DEFAULT_ITERATIONS = 120_000
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val KEY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val MAX_HEADER_ITERATIONS = 2_000_000
    private const val MIN_HEADER_ITERATIONS = 10_000
    private const val MAX_UNZIP_BYTES = 512L * 1024L * 1024L

    data class ExportResult(
        val outputFile: File,
        val fileCount: Int,
        val encryptedBytes: Long,
        val sha256Hex: String
    )

    data class ImportResult(
        val destDir: File,
        val extractedFiles: List<String>,
        val totalBytes: Long
    )

    /**
     * Generates a human-friendly 16-character device transfer key formatted as `XXXX-XXXX-XXXX-XXXX`.
     */
    fun generateDeviceKey(random: SecureRandom = SecureRandom()): String {
        val groups = (0 until 4).map {
            buildString(4) {
                repeat(4) {
                    append(KEY_ALPHABET[random.nextInt(KEY_ALPHABET.length)])
                }
            }
        }
        return groups.joinToString("-")
    }

    /**
     * Checks whether a stream starts with the `BLENC1` magic prefix.
     */
    fun isEncryptedBundle(headerBytes: ByteArray): Boolean {
        if (headerBytes.size < MAGIC.size) return false
        return MAGIC.indices.all { headerBytes[it] == MAGIC[it] }
    }

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        secret: String,
        iterations: Int = DEFAULT_ITERATIONS
    ) {
        require(secret.length >= 6) { "Password or device key must be at least 6 characters." }
        require(iterations in MIN_HEADER_ITERATIONS..MAX_HEADER_ITERATIONS) {
            "Invalid KDF iteration count."
        }

        val rng = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { rng.nextBytes(it) }
        val key = deriveKey(secret, salt, iterations)
        val header = buildHeader(iterations, salt, iv)
        val aad = header.copyOfRange(0, MAGIC.size + 4 + SALT_LEN)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)

        output.write(header)
        CipherOutputStream(output, cipher).use { cos ->
            input.copyTo(cos, bufferSize = 32 * 1024)
        }
    }

    /**
     * Decrypts a `BLENC1` stream. Throws [GeneralSecurityException] on wrong key or tampering.
     */
    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        secret: String
    ) {
        val headerSize = MAGIC.size + 4 + SALT_LEN + IV_LEN
        val header = readExact(input, headerSize)
        if (!isEncryptedBundle(header)) {
            throw IllegalArgumentException("Not a valid ByteLab encrypted export bundle (.blenc).")
        }
        val iterations = ByteBuffer.wrap(header, MAGIC.size, 4).order(ByteOrder.BIG_ENDIAN).int
        if (iterations !in MIN_HEADER_ITERATIONS..MAX_HEADER_ITERATIONS) {
            throw IllegalArgumentException("Unsupported KDF iteration count: $iterations")
        }
        val salt = header.copyOfRange(MAGIC.size + 4, MAGIC.size + 4 + SALT_LEN)
        val iv = header.copyOfRange(MAGIC.size + 4 + SALT_LEN, headerSize)
        val aad = header.copyOfRange(0, MAGIC.size + 4 + SALT_LEN)

        val key = deriveKey(secret, salt, iterations)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)

        val buf = ByteArray(32 * 1024)
        try {
            CipherInputStream(input, cipher).use { cis ->
                while (true) {
                    val n = cis.read(buf)
                    if (n <= 0) break
                    output.write(buf, 0, n)
                }
            }
        } catch (e: java.io.IOException) {
            val sec = e.cause as? GeneralSecurityException
            if (sec != null) throw sec
            throw e
        }
    }

    /**
     * Packages a directory or list of files into an encrypted `.blenc` bundle with SHA-256 receipt.
     */
    fun exportFilesToEncryptedBundle(
        baseDir: File,
        outputFile: File,
        secret: String,
        iterations: Int = DEFAULT_ITERATIONS
    ): ExportResult {
        require(baseDir.exists()) { "Source directory does not exist: ${baseDir.absolutePath}" }
        val files = baseDir.walkTopDown().filter { it.isFile }.toList()
        outputFile.parentFile?.mkdirs()

        val tempZip = File.createTempFile("blenc_stage_", ".zip", outputFile.parentFile)
        try {
            ZipOutputStream(tempZip.outputStream().buffered()).use { zos ->
                files.forEach { file ->
                    val rel = file.relativeTo(baseDir).path.replace('\\', '/')
                    zos.putNextEntry(ZipEntry(rel))
                    file.inputStream().buffered().use { it.copyTo(zos, 16 * 1024) }
                    zos.closeEntry()
                }
            }

            tempZip.inputStream().buffered().use { inp ->
                outputFile.outputStream().buffered().use { out ->
                    encryptStream(inp, out, secret, iterations)
                }
            }

            return ExportResult(
                outputFile = outputFile,
                fileCount = files.size,
                encryptedBytes = outputFile.length(),
                sha256Hex = sha256File(outputFile)
            )
        } finally {
            tempZip.delete()
        }
    }

    /**
     * Decrypts a `.blenc` bundle and safely unpacks entries into [destDir] with path-traversal guards.
     */
    fun importEncryptedBundleToDir(
        bundleFile: File,
        destDir: File,
        secret: String
    ): ImportResult {
        destDir.mkdirs()
        val canonicalDest = destDir.canonicalFile
        val tempZip = File.createTempFile("blenc_dec_", ".zip", destDir)
        val extracted = mutableListOf<String>()
        var totalBytes = 0L

        try {
            bundleFile.inputStream().buffered().use { inp ->
                tempZip.outputStream().buffered().use { out ->
                    decryptStream(inp, out, secret)
                }
            }

            ZipInputStream(tempZip.inputStream().buffered()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) {
                        zis.closeEntry()
                        continue
                    }
                    val target = File(canonicalDest, entry.name).canonicalFile
                    if (!target.path.startsWith(canonicalDest.path + File.separator)) {
                        throw SecurityException("Blocked unsafe archive path: ${entry.name}")
                    }
                    target.parentFile?.mkdirs()
                    target.outputStream().buffered().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = zis.read(buf)
                            if (n <= 0) break
                            totalBytes += n
                            if (totalBytes > MAX_UNZIP_BYTES) {
                                throw SecurityException("Decrypted bundle exceeds maximum unpack size.")
                            }
                            out.write(buf, 0, n)
                        }
                    }
                    extracted.add(entry.name)
                    zis.closeEntry()
                }
            }

            return ImportResult(destDir = destDir, extractedFiles = extracted, totalBytes = totalBytes)
        } finally {
            tempZip.delete()
        }
    }

    private fun deriveKey(secret: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val normalized = secret.trim().toCharArray()
        val spec = PBEKeySpec(normalized, salt, iterations, KEY_BITS)
        return try {
            val encoded = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(encoded, "AES")
        } finally {
            spec.clearPassword()
            normalized.fill('\u0000')
        }
    }

    private fun buildHeader(iterations: Int, salt: ByteArray, iv: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(MAGIC.size + 4 + SALT_LEN + IV_LEN)
        out.write(MAGIC)
        out.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(iterations).array())
        out.write(salt)
        out.write(iv)
        return out.toByteArray()
    }

    private fun readExact(input: InputStream, count: Int): ByteArray {
        val buf = ByteArray(count)
        var off = 0
        while (off < count) {
            val n = input.read(buf, off, count - off)
            if (n < 0) throw IllegalArgumentException("Unexpected EOF while reading BLENC1 header.")
            off += n
        }
        return buf
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { inp ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
