package com.example.core.security

import android.content.Context
import com.example.core.nativecore.NativeBridge
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Verifies installed ByteLab APK signing identity, packaged core assets, and native libs.
 * Note: Client-side checks provide defense-in-depth and are never claimed unbypassable.
 */
class IntegrityChecker(
    private val signatureVerifier: SignatureVerifier
) {
    data class IntegrityReport(
        val signatureReport: SignatureVerifier.SignatureReport,
        val sourceApkReadable: Boolean,
        val sourceApkSizeBytes: Long,
        val corpusAssetPresent: Boolean,
        val corpusAssetSha256: String?,
        val sentinelAssetPresent: Boolean,
        val nativeLibsChecked: Int,
        val nativeCoreLoaded: Boolean,
        val issues: List<String>,
        val isIntact: Boolean
    )

    fun check(context: Context): IntegrityReport {
        val sig = signatureVerifier.verifyInstalledApp(context)
        val issues = ArrayList<String>()
        val sourcePath = context.applicationInfo.sourceDir
        val apkFile = sourcePath?.let { File(it) }
        val readable = apkFile?.exists() == true && apkFile.canRead()
        val sizeBytes = if (readable) apkFile!!.length() else 0L

        var corpusOk = false
        var corpusSha: String? = null
        var sentinelOk = false
        var nativeCount = 0

        if (readable) {
            runCatching {
                ZipFile(apkFile!!).use { zip ->
                    val corpusEntry = zip.getEntry("assets/reference-corpus/corpus-index.json")
                    if (corpusEntry != null) {
                        corpusOk = true
                        zip.getInputStream(corpusEntry).use { inp ->
                            corpusSha = streamSha256(inp)
                        }
                    } else {
                        issues.add("Compact reference corpus asset missing from APK.")
                    }

                    sentinelOk = zip.getEntry("assets/bytelab_sentinel.marker") != null
                    if (!sentinelOk) {
                        issues.add("Self-decompilation sentinel marker asset missing.")
                    }

                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        if (e.name.startsWith("lib/") && e.name.endsWith(".so")) {
                            nativeCount++
                        }
                    }
                }
            }.onFailure { ex ->
                issues.add("APK integrity scan failed: ${ex.javaClass.simpleName}")
            }
        } else {
            issues.add("Installed APK path is not readable.")
        }

        if (sig.matchesExpectedRelease == false) {
            issues.add("Signing certificate mismatch against pinned release digest.")
        }

        val nativeLoaded = NativeBridge.isAvailable
        return IntegrityReport(
            signatureReport = sig,
            sourceApkReadable = readable,
            sourceApkSizeBytes = sizeBytes,
            corpusAssetPresent = corpusOk,
            corpusAssetSha256 = corpusSha,
            sentinelAssetPresent = sentinelOk,
            nativeLibsChecked = nativeCount,
            nativeCoreLoaded = nativeLoaded,
            issues = issues,
            isIntact = issues.isEmpty()
        )
    }

    private fun streamSha256(input: java.io.InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
