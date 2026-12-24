package com.example.core.updater

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import com.example.BuildConfig
import java.io.File
import java.security.MessageDigest
import java.util.Locale

/**
 * Cryptographic update verifier:
 * 1. Computes streaming SHA-256 of downloaded APKs and checks against expected release hash.
 * 2. Inspects Android APK signing certificates via PackageManager and ensures the candidate APK
 *    is signed by the exact same signing identity as the currently installed ByteLab build.
 */
object ApkSignatureVerifier {

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        file.inputStream().use { inp ->
            var read = inp.read(buf)
            while (read > 0) {
                digest.update(buf, 0, read)
                read = inp.read(buf)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    fun getInstalledSigningCertSha256s(context: Context): Set<String> {
        val out = LinkedHashSet<String>()
        val pinned = BuildConfig.RELEASE_CERT_SHA256.trim().lowercase(Locale.ROOT)
        if (pinned.length == 64 && pinned.all { it in '0'..'9' || it in 'a'..'f' }) {
            out.add(pinned)
        }
        runCatching {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
            val pkgInfo = pm.getPackageInfo(context.packageName, flags)
            out.addAll(extractSignatureHashes(pkgInfo))
        }
        return out
    }

    @Suppress("DEPRECATION")
    fun extractApkInfoAndCerts(context: Context, apkFile: File): Triple<String?, Long, Pair<String?, Set<String>>> {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: return Triple(null, 0L, null to emptySet())

        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
        val certs = extractSignatureHashes(info)
        return Triple(info.packageName, versionCode, info.versionName to certs)
    }

    fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSha256: String?,
        installedVersionCode: Long,
        requireChecksum: Boolean = true,
        overrideInstalledCerts: Set<String>? = null,
        overrideCandidateInfo: Triple<String?, Long, Pair<String?, Set<String>>>? = null
    ): UpdateVerificationResult {
        if (!apkFile.exists() || apkFile.length() < 128) {
            return UpdateVerificationResult(
                passed = false,
                sha256Computed = "",
                sha256Expected = expectedSha256,
                sha256Matched = false,
                failureReason = "Downloaded APK file is missing or truncated."
            )
        }

        // Verify ZIP/APK header magic
        val header = ByteArray(4)
        apkFile.inputStream().use { it.read(header) }
        if (header[0] != 0x50.toByte() || header[1] != 0x4B.toByte()) {
            return UpdateVerificationResult(
                passed = false,
                sha256Computed = "",
                sha256Expected = expectedSha256,
                sha256Matched = false,
                failureReason = "Downloaded file is not a valid APK/ZIP archive (missing PK magic)."
            )
        }

        val actualSha = computeFileSha256(apkFile).lowercase(Locale.ROOT)
        val cleanExpected = expectedSha256?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val validHexExpected = cleanExpected != null && cleanExpected.length == 64 && cleanExpected.all { it in '0'..'9' || it in 'a'..'f' }
        val shaMatched = if (cleanExpected != null) {
            validHexExpected && actualSha == cleanExpected
        } else {
            !requireChecksum
        }

        if (!shaMatched) {
            val reason = when {
                cleanExpected == null -> "Release is missing a valid SHA-256 checksum; update rejected under strict integrity policy."
                !validHexExpected -> "Release checksum format is invalid ('$cleanExpected')."
                else -> "SHA-256 checksum mismatch: expected $cleanExpected, got $actualSha."
            }
            return UpdateVerificationResult(
                passed = false,
                sha256Computed = actualSha,
                sha256Expected = cleanExpected,
                sha256Matched = false,
                failureReason = reason
            )
        }

        val installedCerts = overrideInstalledCerts ?: getInstalledSigningCertSha256s(context)
        val (pkgName, verCode, verPair) = overrideCandidateInfo ?: extractApkInfoAndCerts(context, apkFile)
        val (verName, candidateCerts) = verPair

        if (pkgName.isNullOrBlank() || pkgName != context.packageName) {
            return UpdateVerificationResult(
                passed = false,
                sha256Computed = actualSha,
                sha256Expected = cleanExpected,
                sha256Matched = true,
                apkPackageName = pkgName,
                apkVersionName = verName,
                apkVersionCode = verCode,
                installedCertSha256s = installedCerts,
                candidateCertSha256s = candidateCerts,
                signatureMatched = false,
                failureReason = "Package ID mismatch: expected '${context.packageName}', found '${pkgName ?: "unreadable"}'."
            )
        }

        if (verCode > 0 && verCode < installedVersionCode) {
            return UpdateVerificationResult(
                passed = false,
                sha256Computed = actualSha,
                sha256Expected = cleanExpected,
                sha256Matched = true,
                apkPackageName = pkgName,
                apkVersionName = verName,
                apkVersionCode = verCode,
                installedCertSha256s = installedCerts,
                candidateCertSha256s = candidateCerts,
                signatureMatched = false,
                failureReason = "Version downgrade blocked (candidate versionCode $verCode < installed $installedVersionCode)."
            )
        }

        val sigMatched = candidateCerts.isNotEmpty() && installedCerts.isNotEmpty() &&
            candidateCerts.any { it in installedCerts }

        if (!sigMatched) {
            val detail = when {
                candidateCerts.isEmpty() -> "Candidate APK has no readable Android signing certificate."
                installedCerts.isEmpty() -> "Installed app signing identity could not be read for comparison."
                else -> "Signing certificate mismatch! Candidate APK is signed by an unrelated key (${candidateCerts.first().take(16)}… vs installed ${installedCerts.first().take(16)}…)."
            }
            return UpdateVerificationResult(
                passed = false,
                sha256Computed = actualSha,
                sha256Expected = cleanExpected,
                sha256Matched = true,
                apkPackageName = pkgName,
                apkVersionName = verName,
                apkVersionCode = verCode,
                installedCertSha256s = installedCerts,
                candidateCertSha256s = candidateCerts,
                signatureMatched = false,
                failureReason = detail
            )
        }

        return UpdateVerificationResult(
            passed = true,
            sha256Computed = actualSha,
            sha256Expected = cleanExpected,
            sha256Matched = true,
            apkPackageName = pkgName,
            apkVersionName = verName,
            apkVersionCode = verCode,
            installedCertSha256s = installedCerts,
            candidateCertSha256s = candidateCerts,
            signatureMatched = true
        )
    }

    @Suppress("DEPRECATION")
    private fun extractSignatureHashes(pkgInfo: PackageInfo): Set<String> {
        val sigs: Array<out Signature>? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val si = pkgInfo.signingInfo
            when {
                si == null -> null
                si.hasMultipleSigners() -> si.apkContentsSigners
                else -> si.signingCertificateHistory
            }
        } else {
            pkgInfo.signatures
        }
        if (sigs.isNullOrEmpty()) return emptySet()
        return sigs.mapNotNull { sig ->
            runCatching {
                val md = MessageDigest.getInstance("SHA-256")
                md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }.toSet()
    }
}
