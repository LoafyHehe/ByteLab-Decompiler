package com.example.core.engine

import java.io.ByteArrayOutputStream
import java.io.File
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Date
import java.util.jar.Attributes
import java.util.jar.Manifest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Pure-JVM APK Repacker & v1 Debug Signer (Feature #17).
 * Allows replacing/patching entries (e.g. configs, assets, decoded resources, scripts)
 * inside a source APK/ZIP and signing the output APK with a 2048-bit RSA SHA-256
 * debug certificate + standard META-INF/MANIFEST.MF + BYTELAB.SF + BYTELAB.RSA CMS block.
 */
object ApkRepackSigner {

    data class RepackResult(
        val outputFile: File,
        val entryCount: Int,
        val patchedEntries: List<String>,
        val certSha256: String,
        val elapsedMs: Long
    )

    fun repackAndDebugSign(
        sourceArchive: File,
        outputApk: File,
        overrides: Map<String, ByteArray> = emptyMap(),
        signerAlias: String = "BYTELAB"
    ): RepackResult {
        val start = System.currentTimeMillis()
        require(sourceArchive.exists()) { "Source APK/ZIP does not exist: ${sourceArchive.name}" }
        outputApk.parentFile?.mkdirs()

        val keyPair = generateDebugKeyPair()
        val cert = buildSelfSignedX509(keyPair)
        val certSha256 = sha256Hex(cert.encoded)

        val entriesData = LinkedHashMap<String, Pair<ByteArray, Int>>()
        ZipFile(sourceArchive).use { zf ->
            val e = zf.entries()
            while (e.hasMoreElements()) {
                val entry = e.nextElement()
                if (entry.isDirectory) continue
                // Strip old META-INF signatures before re-signing
                if (entry.name.startsWith("META-INF/", ignoreCase = true) && (
                        entry.name.equals("META-INF/MANIFEST.MF", ignoreCase = true) ||
                            entry.name.endsWith(".SF", ignoreCase = true) ||
                            entry.name.endsWith(".RSA", ignoreCase = true) ||
                            entry.name.endsWith(".DSA", ignoreCase = true) ||
                            entry.name.endsWith(".EC", ignoreCase = true)
                        )
                ) {
                    continue
                }
                val bytes = overrides[entry.name] ?: zf.getInputStream(entry).use { it.readBytes() }
                entriesData[entry.name] = bytes to entry.method
            }
        }
        for ((path, data) in overrides) {
            if (!entriesData.containsKey(path)) {
                entriesData[path] = data to ZipEntry.DEFLATED
            }
        }

        // Build MANIFEST.MF + BYTELAB.SF
        val manifest = Manifest()
        manifest.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
        manifest.mainAttributes[Attributes.Name("Created-By")] = "ByteLab 0.0.2 Debug Signer"

        val md = MessageDigest.getInstance("SHA-256")
        for ((path, pair) in entriesData) {
            val digestB64 = Base64.getEncoder().encodeToString(md.digest(pair.first))
            val attrs = Attributes()
            attrs[Attributes.Name("SHA-256-Digest")] = digestB64
            manifest.entries[path] = attrs
        }

        val manifestBytes = ByteArrayOutputStream().apply { manifest.write(this) }.toByteArray()
        val manifestDigestB64 = Base64.getEncoder().encodeToString(md.digest(manifestBytes))
        val sfText = buildString {
            append("Signature-Version: 1.0\r\n")
            append("Created-By: ByteLab 0.0.2 Debug Signer\r\n")
            append("SHA-256-Digest-Manifest: $manifestDigestB64\r\n\r\n")
            for ((path, attrs) in manifest.entries) {
                val entryHeader = "Name: $path\r\nSHA-256-Digest: ${attrs.getValue("SHA-256-Digest")}\r\n\r\n"
                val secDigest = Base64.getEncoder().encodeToString(md.digest(entryHeader.toByteArray(StandardCharsets.UTF_8)))
                append("Name: $path\r\n")
                append("SHA-256-Digest: $secDigest\r\n\r\n")
            }
        }
        val sfBytes = sfText.toByteArray(StandardCharsets.UTF_8)
        val cmsBytes = buildPkcs7SignedData(sfBytes, cert, keyPair.private)

        ZipOutputStream(outputApk.outputStream().buffered()).use { zos ->
            fun writeEntry(name: String, data: ByteArray, preferStored: Boolean) {
                val ze = ZipEntry(name)
                if (preferStored) {
                    ze.method = ZipEntry.STORED
                    ze.size = data.size.toLong()
                    ze.compressedSize = data.size.toLong()
                    ze.crc = CRC32().apply { update(data) }.value
                } else {
                    ze.method = ZipEntry.DEFLATED
                }
                zos.putNextEntry(ze)
                zos.write(data)
                zos.closeEntry()
            }

            writeEntry("META-INF/MANIFEST.MF", manifestBytes, preferStored = false)
            writeEntry("META-INF/$signerAlias.SF", sfBytes, preferStored = false)
            writeEntry("META-INF/$signerAlias.RSA", cmsBytes, preferStored = false)

            for ((path, pair) in entriesData) {
                val keepStored = pair.second == ZipEntry.STORED &&
                    (path.endsWith(".arsc", ignoreCase = true) || path.endsWith(".so", ignoreCase = true))
                writeEntry(path, pair.first, preferStored = keepStored)
            }
        }

        return RepackResult(
            outputFile = outputApk,
            entryCount = entriesData.size + 3,
            patchedEntries = overrides.keys.toList(),
            certSha256 = certSha256,
            elapsedMs = System.currentTimeMillis() - start
        )
    }

    private fun generateDebugKeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(2048)
        return kpg.generateKeyPair()
    }

    private fun buildSelfSignedX509(keyPair: KeyPair): X509Certificate {
        val nowMs = System.currentTimeMillis()
        val serial = derInteger(BigInteger.valueOf((nowMs and 0x7FFFFFFFL).coerceAtLeast(1L)))
        val sigAlg = derSequence(derOid(OID_SHA256_WITH_RSA) + derNull())
        val issuerDn = derSequence(
            derSet(derSequence(derOid(OID_CN) + derUtf8String("ByteLab Debug"))),
            derSet(derSequence(derOid(OID_O) + derUtf8String("ByteLab Workbench")))
        )
        val validity = derSequence(
            derUtcTime(Date(nowMs - 86_400_000L)),
            derUtcTime(Date(nowMs + 3650L * 86_400_000L))
        )
        val spki = keyPair.public.encoded
        val version = derContextExplicit(0, derInteger(BigInteger.valueOf(2)))
        val tbsCert = derSequence(version, serial, sigAlg, issuerDn, validity, issuerDn, spki)

        val sig = Signature.getInstance("SHA256withRSA").apply {
            initSign(keyPair.private)
            update(tbsCert)
        }.sign()

        val fullCertDer = derSequence(tbsCert, sigAlg, derBitString(sig))
        val cf = CertificateFactory.getInstance("X.509")
        return cf.generateCertificate(fullCertDer.inputStream()) as X509Certificate
    }

    private fun buildPkcs7SignedData(
        sfBytes: ByteArray,
        cert: X509Certificate,
        privateKey: PrivateKey
    ): ByteArray {
        val sfSig = Signature.getInstance("SHA256withRSA").apply {
            initSign(privateKey)
            update(sfBytes)
        }.sign()

        val digestAlgId = derSequence(derOid(OID_SHA256) + derNull())
        val sigAlgId = derSequence(derOid(OID_RSA_ENCRYPTION) + derNull())
        val digestAlgsSet = derSet(digestAlgId)
        val encapContentInfo = derSequence(derOid(OID_PKCS7_DATA))
        val certsImplicit = derContextImplicitConstructed(0, cert.encoded)

        val issuerAndSerial = derSequence(cert.issuerX500Principal.encoded, derInteger(cert.serialNumber))
        val signerInfo = derSequence(
            derInteger(BigInteger.ONE),
            issuerAndSerial,
            digestAlgId,
            sigAlgId,
            derOctetString(sfSig)
        )
        val signerInfos = derSet(signerInfo)

        val signedData = derSequence(
            derInteger(BigInteger.ONE),
            digestAlgsSet,
            encapContentInfo,
            certsImplicit,
            signerInfos
        )
        return derSequence(
            derOid(OID_PKCS7_SIGNED_DATA),
            derContextExplicit(0, signedData)
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(":") { "%02X".format(it) }

    // Minimal ASN.1 DER primitives
    private val OID_SHA256 = intArrayOf(2, 16, 840, 1, 101, 3, 4, 2, 1)
    private val OID_RSA_ENCRYPTION = intArrayOf(1, 2, 840, 113549, 1, 1, 1)
    private val OID_SHA256_WITH_RSA = intArrayOf(1, 2, 840, 113549, 1, 1, 11)
    private val OID_PKCS7_DATA = intArrayOf(1, 2, 840, 113549, 1, 7, 1)
    private val OID_PKCS7_SIGNED_DATA = intArrayOf(1, 2, 840, 113549, 1, 7, 2)
    private val OID_CN = intArrayOf(2, 5, 4, 3)
    private val OID_O = intArrayOf(2, 5, 4, 10)

    private fun derTlv(tag: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = body.size
        when {
            len < 128 -> out.write(len)
            len < 256 -> { out.write(0x81); out.write(len) }
            len < 65536 -> { out.write(0x82); out.write(len shr 8); out.write(len and 0xFF) }
            else -> {
                out.write(0x83)
                out.write((len shr 16) and 0xFF)
                out.write((len shr 8) and 0xFF)
                out.write(len and 0xFF)
            }
        }
        out.write(body)
        return out.toByteArray()
    }

    private fun derSequence(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return derTlv(0x30, out.toByteArray())
    }

    private fun derSet(vararg parts: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        parts.forEach { out.write(it) }
        return derTlv(0x31, out.toByteArray())
    }

    private fun derInteger(v: BigInteger): ByteArray = derTlv(0x02, v.toByteArray())
    private fun derBitString(bytes: ByteArray): ByteArray = derTlv(0x03, byteArrayOf(0x00) + bytes)
    private fun derOctetString(bytes: ByteArray): ByteArray = derTlv(0x04, bytes)
    private fun derNull(): ByteArray = byteArrayOf(0x05, 0x00)
    private fun derUtf8String(text: String): ByteArray = derTlv(0x0C, text.toByteArray(StandardCharsets.UTF_8))
    private fun derContextExplicit(tagNo: Int, inner: ByteArray): ByteArray = derTlv(0xA0 or tagNo, inner)
    private fun derContextImplicitConstructed(tagNo: Int, inner: ByteArray): ByteArray = derTlv(0xA0 or tagNo, inner)

    private fun derOid(arc: IntArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(arc[0] * 40 + arc[1])
        for (i in 2 until arc.size) {
            var v = arc[i]
            val stack = IntArray(6)
            var sp = 0
            stack[sp++] = v and 0x7F
            v = v ushr 7
            while (v > 0) {
                stack[sp++] = (v and 0x7F) or 0x80
                v = v ushr 7
            }
            for (j in sp - 1 downTo 0) out.write(stack[j])
        }
        return derTlv(0x06, out.toByteArray())
    }

    private fun derUtcTime(date: Date): ByteArray {
        val fmt = java.text.SimpleDateFormat("yyMMddHHmmss'Z'", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }
        return derTlv(0x17, fmt.format(date).toByteArray(StandardCharsets.US_ASCII))
    }
}
