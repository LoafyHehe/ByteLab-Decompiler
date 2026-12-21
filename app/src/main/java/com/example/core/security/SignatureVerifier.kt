package com.example.core.security

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/**
 * Inspects installed application signing certificates using modern APIs (API 28+ signingInfo,
 * legacy fallback for API 24-27). Distinguishes debug vs release builds without embedding secrets.
 */
class SignatureVerifier(
    private val expectedReleaseCertSha256: Set<String> = emptySet()
) {
    data class SignatureReport(
        val packageName: String,
        val isDebugBuild: Boolean,
        val certSha256Digests: List<String>,
        val hasMultipleSigners: Boolean,
        val matchesExpectedRelease: Boolean?,
        val notes: List<String>
    )

    @Suppress("DEPRECATION")
    fun verifyInstalledApp(context: Context): SignatureReport {
        val pkg = context.packageName
        val isDebug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        val notes = ArrayList<String>()
        val digests = ArrayList<String>()
        var multi = false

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

        val matchesRelease: Boolean? = when {
            expectedReleaseCertSha256.isEmpty() -> {
                notes.add(if (isDebug) "Debug build detected; no release digest pinned." else "No release certificate digest configured for pinning.")
                null
            }
            digests.any { it.lowercase() in expectedReleaseCertSha256.map { d -> d.lowercase() } } -> {
                notes.add("Certificate digest matches trusted release pin.")
                true
            }
            else -> {
                notes.add("Installed certificate does not match expected release pin.")
                false
            }
        }

        return SignatureReport(
            packageName = pkg,
            isDebugBuild = isDebug,
            certSha256Digests = digests,
            hasMultipleSigners = multi,
            matchesExpectedRelease = matchesRelease,
            notes = notes
        )
    }

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256")
                .digest(bytes)
                .joinToString("") { "%02x".format(it) }
    }
}
