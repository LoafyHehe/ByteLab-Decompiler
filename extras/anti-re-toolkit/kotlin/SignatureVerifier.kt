package com.example.core.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Inspects installed application signing certificates using modern APIs (API 28+ signingInfo,
 * legacy fallback for API 24-27). Supports comma-separated SHA-256 rotation pins passed via
 * Gradle property/env var BYTELAB_RELEASE_CERT_SHA256 without embedding secrets or private keys.
 */
class SignatureVerifier(
    expectedReleaseCertSha256: Set<String> = emptySet()
) {
    private val normalizedPins: Set<String> = expectedReleaseCertSha256
        .map { normalizeDigest(it) }
        .filter { isValidSha256Hex(it) }
        .toSet()

    enum class PinStatus(val label: String) {
        RELEASE_PIN_VERIFIED("RELEASE PIN VERIFIED"),
        RELEASE_PIN_MISMATCH("RELEASE PIN MISMATCH"),
        RELEASE_PIN_NOT_CONFIGURED("RELEASE PIN NOT CONFIGURED"),
        DEBUG_UNPINNED("DEBUG UNPINNED")
    }

    data class SignatureReport(
        val packageName: String,
        val isDebugBuild: Boolean,
        val certSha256Digests: List<String>,
        val hasMultipleSigners: Boolean,
        val matchesExpectedRelease: Boolean?,
        val notes: List<String>,
        val pinStatus: PinStatus = PinStatus.DEBUG_UNPINNED,
        val configuredPinCount: Int = 0
    )

    @Suppress("DEPRECATION")
    fun verifyInstalledApp(context: Context): SignatureReport {
        val pkg = context.packageName
        val isDebug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val digests = ArrayList<String>()
        var multi = false
        val notes = ArrayList<String>()

        runCatching {
            val pm = context.packageManager
            val certBytesList: List<ByteArray> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
                val signingInfo = info.signingInfo
                if (signingInfo != null) {
                    multi = signingInfo.hasMultipleSigners()
                    val sigs = if (signingInfo.hasMultipleSigners()) {
                        signingInfo.apkContentsSigners
                    } else {
                        signingInfo.signingCertificateHistory
                    }
                    sigs?.map { it.toByteArray() }.orEmpty()
                } else emptyList()
            } else {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
                val sigs = info.signatures
                multi = (sigs?.size ?: 0) > 1
                sigs?.map { it.toByteArray() }.orEmpty()
            }

            certBytesList.forEach { raw ->
                digests.add(sha256Hex(raw))
            }
        }.onFailure { ex ->
            notes.add("Unable to read signing certificate: ${ex.javaClass.simpleName}")
        }

        val evaluated = evaluateDigests(
            packageName = pkg,
            isDebugBuild = isDebug,
            installedDigests = digests,
            hasMultipleSigners = multi,
            extraNotes = notes
        )
        return evaluated
    }

    /**
     * Pure evaluation helper used by both runtime verification and deterministic JVM tests.
     */
    fun evaluateDigests(
        packageName: String,
        isDebugBuild: Boolean,
        installedDigests: List<String>,
        hasMultipleSigners: Boolean = installedDigests.size > 1,
        extraNotes: List<String> = emptyList()
    ): SignatureReport {
        val normalizedInstalled = installedDigests.map { normalizeDigest(it) }
        val notes = ArrayList<String>(extraNotes)

        val (pinStatus, matchesRelease) = when {
            normalizedPins.isEmpty() -> {
                if (isDebugBuild) {
                    notes.add("Debug build detected; no release certificate pin configured.")
                    PinStatus.DEBUG_UNPINNED to null
                } else {
                    notes.add("RELEASE PIN NOT CONFIGURED: set BYTELAB_RELEASE_CERT_SHA256 at build time.")
                    PinStatus.RELEASE_PIN_NOT_CONFIGURED to null
                }
            }
            normalizedInstalled.any { it in normalizedPins } -> {
                notes.add("Certificate digest matches trusted release pin (${normalizedPins.size} pin(s) configured).")
                PinStatus.RELEASE_PIN_VERIFIED to true
            }
            else -> {
                notes.add("Installed certificate does not match any pinned release digest (${normalizedPins.size} pin(s) configured).")
                PinStatus.RELEASE_PIN_MISMATCH to false
            }
        }

        return SignatureReport(
            packageName = packageName,
            isDebugBuild = isDebugBuild,
            certSha256Digests = normalizedInstalled,
            hasMultipleSigners = hasMultipleSigners,
            matchesExpectedRelease = matchesRelease,
            notes = notes,
            pinStatus = pinStatus,
            configuredPinCount = normalizedPins.size
        )
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }

        fun normalizeDigest(raw: String): String =
            raw.replace(":", "").trim().lowercase()

        fun isValidSha256Hex(normalized: String): Boolean =
            normalized.length == 64 && normalized.all { it in '0'..'9' || it in 'a'..'f' }

        /**
         * Parses comma/semicolon/whitespace-separated SHA-256 certificate digests for rotation support.
         */
        fun parseCertDigestPins(raw: String?): Set<String> {
            if (raw.isNullOrBlank()) return emptySet()
            return raw.split(',', ';', ' ', '\n', '\r', '\t')
                .map { normalizeDigest(it) }
                .filter { isValidSha256Hex(it) }
                .toSet()
        }
    }
}
