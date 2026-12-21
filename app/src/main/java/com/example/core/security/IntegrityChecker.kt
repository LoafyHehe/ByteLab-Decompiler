package com.example.core.security

import android.content.Context
import android.os.Build
import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/**
 * Performs four distinct client-side checks without claiming independent or unbypassable security:
 * 1. Packaged asset hash verification (self-contained assets/integrity-manifest.json — detects
 *    accidental corruption or partial edits, NOT full repackaging where hashes and assets change together).
 * 2. Release signing certificate verification (via [SignatureVerifier]).
 * 3. Native library presence checks across running ABIs (libbytelab_core.so).
 * 4. Basic readable APK container checks.
 */
class IntegrityChecker(
    private val signatureVerifier: SignatureVerifier
) {
    enum class AssetStatus { VERIFIED, MODIFIED, MISSING }

    data class AssetVerificationResult(
        val assetPath: String,
        val expectedSha256: String,
        val actualSha256: String?,
        val status: AssetStatus
    )

    enum class NativeLibAbiStatus(val label: String) {
        VERIFIED("VERIFIED"),
        MISSING_FOR_RUNNING_ABI("MISSING FOR RUNNING ABI"),
        OPTIONAL_UNAVAILABLE("OPTIONAL / NOT PACKAGED")
    }

    data class NativeLibVerificationResult(
        val libName: String,
        val status: NativeLibAbiStatus,
        val matchedAbis: List<String>,
        val packagedAbis: List<String>
    )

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
        val isIntact: Boolean,
        val manifestPresent: Boolean = false,
        val manifestAssetResults: List<AssetVerificationResult> = emptyList(),
        val nativeLibAbiStatus: NativeLibAbiStatus = NativeLibAbiStatus.OPTIONAL_UNAVAILABLE,
        val verifiedAbis: List<String> = emptyList()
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
        var manifestPresent = false
        var manifestResults: List<AssetVerificationResult> = emptyList()
        var nativeLibStatus = NativeLibAbiStatus.OPTIONAL_UNAVAILABLE
        var verifiedAbis: List<String> = emptyList()

        if (readable) {
            runCatching {
                ZipFile(apkFile!!).use { zip ->
                    val allEntries = ArrayList<String>()
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val e = entries.nextElement()
                        allEntries.add(e.name)
                        if (e.name.startsWith("lib/") && e.name.endsWith(".so")) {
                            nativeCount++
                        }
                    }

                    val corpusEntry = zip.getEntry("assets/$CORPUS_ASSET_PATH")
                    if (corpusEntry != null) {
                        corpusOk = true
                        zip.getInputStream(corpusEntry).use { inp ->
                            corpusSha = streamSha256(inp)
                        }
                    } else {
                        issues.add("Compact reference corpus asset missing from APK (assets/$CORPUS_ASSET_PATH).")
                    }

                    sentinelOk = zip.getEntry("assets/$SENTINEL_ASSET_PATH") != null
                    if (!sentinelOk) {
                        issues.add("Self-decompilation sentinel marker asset missing (assets/$SENTINEL_ASSET_PATH).")
                    }

                    val manifestEntry = zip.getEntry("assets/$MANIFEST_ASSET_PATH")
                    var optionalNativeLibs = listOf(DEFAULT_NATIVE_LIB_NAME)
                    if (manifestEntry != null) {
                        manifestPresent = true
                        val manifestText = zip.getInputStream(manifestEntry).use { it.readBytes().decodeToString() }
                        val parsed = parseManifest(manifestText)
                        if (parsed == null) {
                            issues.add("Integrity manifest (assets/$MANIFEST_ASSET_PATH) could not be parsed.")
                        } else {
                            optionalNativeLibs = parsed.optionalNativeLibs.ifEmpty { listOf(DEFAULT_NATIVE_LIB_NAME) }
                            val actualHashes = HashMap<String, String?>()
                            for (assetPath in parsed.assets.keys) {
                                val entry = zip.getEntry("assets/$assetPath")
                                actualHashes[assetPath] = entry?.let { ze ->
                                    zip.getInputStream(ze).use { inp -> streamSha256(inp) }
                                }
                            }
                            manifestResults = verifyManifestAssets(parsed.assets, actualHashes)
                            manifestResults.forEach { res ->
                                when (res.status) {
                                    AssetStatus.MISSING -> issues.add("Integrity manifest asset missing: assets/${res.assetPath}")
                                    AssetStatus.MODIFIED -> issues.add(
                                        "Integrity manifest hash mismatch: assets/${res.assetPath} " +
                                            "(expected ${res.expectedSha256.take(12)}…, got ${res.actualSha256?.take(12) ?: "null"}…)"
                                    )
                                    AssetStatus.VERIFIED -> Unit
                                }
                            }
                        }
                    } else {
                        issues.add("Build-time integrity manifest missing (assets/$MANIFEST_ASSET_PATH).")
                    }

                    val libCheck = verifyNativeLibPresence(
                        zipEntryNames = allEntries,
                        supportedAbis = Build.SUPPORTED_ABIS ?: emptyArray(),
                        libName = optionalNativeLibs.first()
                    )
                    nativeLibStatus = libCheck.status
                    verifiedAbis = libCheck.matchedAbis
                    if (libCheck.status == NativeLibAbiStatus.MISSING_FOR_RUNNING_ABI) {
                        issues.add(
                            "Native library ${libCheck.libName} packaged for ${libCheck.packagedAbis.joinToString()} " +
                                "but missing for running ABIs."
                        )
                    }
                }
            }.onFailure { ex ->
                issues.add("APK integrity scan failed: ${ex.javaClass.simpleName}")
            }
        } else {
            issues.add("Installed APK path is not readable.")
        }

        if (sig.pinStatus == SignatureVerifier.PinStatus.RELEASE_PIN_MISMATCH) {
            issues.add("Signing certificate mismatch against pinned release digest.")
        } else if (sig.pinStatus == SignatureVerifier.PinStatus.RELEASE_PIN_NOT_CONFIGURED) {
            issues.add(SignatureVerifier.PinStatus.RELEASE_PIN_NOT_CONFIGURED.label)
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
            isIntact = issues.isEmpty(),
            manifestPresent = manifestPresent,
            manifestAssetResults = manifestResults,
            nativeLibAbiStatus = nativeLibStatus,
            verifiedAbis = verifiedAbis
        )
    }

    data class ParsedIntegrityManifest(
        val schemaVersion: Int,
        val assets: Map<String, String>,
        val optionalNativeLibs: List<String>
    )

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

    companion object {
        const val MANIFEST_ASSET_PATH = "integrity-manifest.json"
        const val CORPUS_ASSET_PATH = "reference-corpus/corpus-index.json"
        const val SENTINEL_ASSET_PATH = "bytelab_sentinel.marker"
        const val DEFAULT_NATIVE_LIB_NAME = "libbytelab_core.so"

        fun parseManifest(rawJson: String): ParsedIntegrityManifest? = runCatching {
            val root = Json.parseToJsonElement(rawJson).jsonObject
            val version = root["schemaVersion"]?.jsonPrimitive?.content?.toIntOrNull() ?: 1
            val assetsObj = root["assets"]?.jsonObject ?: return null
            val assetsMap = assetsObj.entries.associate { (k, v) ->
                k to v.jsonPrimitive.content.trim().lowercase()
            }
            val optionalLibs = root["optionalNativeLibs"]?.jsonArray
                ?.map { it.jsonPrimitive.content }
                ?: emptyList()
            ParsedIntegrityManifest(version, assetsMap, optionalLibs)
        }.getOrNull()

        fun verifyManifestAssets(
            expectedHashes: Map<String, String>,
            actualHashes: Map<String, String?>
        ): List<AssetVerificationResult> = expectedHashes.entries
            .sortedBy { it.key }
            .map { (path, expected) ->
                val normExpected = expected.trim().lowercase()
                val actual = actualHashes[path]?.trim()?.lowercase()
                val status = when {
                    actual == null -> AssetStatus.MISSING
                    actual == normExpected -> AssetStatus.VERIFIED
                    else -> AssetStatus.MODIFIED
                }
                AssetVerificationResult(path, normExpected, actual, status)
            }

        fun verifyNativeLibPresence(
            zipEntryNames: Collection<String>,
            supportedAbis: Array<String>,
            libName: String = DEFAULT_NATIVE_LIB_NAME
        ): NativeLibVerificationResult {
            val suffix = "/$libName"
            val packagedAbis = zipEntryNames
                .filter { it.startsWith("lib/") && it.endsWith(suffix) }
                .map { it.removePrefix("lib/").removeSuffix(suffix) }
                .distinct()
                .sorted()

            if (packagedAbis.isEmpty()) {
                return NativeLibVerificationResult(
                    libName = libName,
                    status = NativeLibAbiStatus.OPTIONAL_UNAVAILABLE,
                    matchedAbis = emptyList(),
                    packagedAbis = emptyList()
                )
            }
            val matched = supportedAbis.filter { it in packagedAbis }
            val status = if (matched.isNotEmpty()) {
                NativeLibAbiStatus.VERIFIED
            } else {
                NativeLibAbiStatus.MISSING_FOR_RUNNING_ABI
            }
            return NativeLibVerificationResult(
                libName = libName,
                status = status,
                matchedAbis = matched,
                packagedAbis = packagedAbis
            )
        }
    }
}
