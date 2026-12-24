package com.example.core.updater

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import com.example.BuildConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Checks official GitHub Releases for `LoafyHehe/ByteLab-Decompiler`, streams release APKs over HTTPS,
 * verifies SHA-256 + signing identity, and hands off updates in a Play-Creator-Program-compliant flow.
 */
class GitHubUpdateManager(
    private val context: Context
) {
    companion object {
        const val REPO_OWNER = "LoafyHehe"
        const val REPO_NAME = "ByteLab-Decompiler"
        const val REPO_URL = "https://github.com/$REPO_OWNER/$REPO_NAME"
        const val RELEASES_API_LATEST = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
        const val RELEASES_API_LIST = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases?per_page=10"

        private val ALLOWED_HTTPS_HOSTS = setOf(
            "api.github.com",
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com"
        )

        private val SHA256_REGEX = Regex("""(?i)\b([0-9a-f]{64})\b""")

        private const val PREFS_NAME = "bytelab_updater_prefs"
        private const val KEY_SETTINGS = "update_settings_json"
        private const val KEY_HISTORY = "update_history_json"
        private const val MAX_DOWNLOAD_BYTES = 250L * 1024 * 1024

        fun normalizeVersion(rawTag: String): String =
            rawTag.trim().removePrefix("v").removePrefix("V").substringBefore('+').trim()

        /**
         * Returns > 0 if [candidate] > [installed], 0 if equal, < 0 if older.
         */
        fun compareSemVer(candidate: String, installed: String): Int {
            val cClean = normalizeVersion(candidate)
            val iClean = normalizeVersion(installed)
            val cBase = cClean.substringBefore('-')
            val iBase = iClean.substringBefore('-')
            val cParts = cBase.split('.').map { it.toIntOrNull() ?: 0 }
            val iParts = iBase.split('.').map { it.toIntOrNull() ?: 0 }
            val maxLen = maxOf(cParts.size, iParts.size, 3)
            for (i in 0 until maxLen) {
                val cv = cParts.getOrElse(i) { 0 }
                val iv = iParts.getOrElse(i) { 0 }
                if (cv != iv) return cv.compareTo(iv)
            }
            val cPre = cClean.contains('-')
            val iPre = iClean.contains('-')
            return when {
                !cPre && iPre -> 1
                cPre && !iPre -> -1
                else -> 0
            }
        }

        fun isTrustedHttpsUrl(urlStr: String): Boolean {
            val parsed = runCatching { URL(urlStr) }.getOrNull() ?: return false
            if (!parsed.protocol.equals("https", ignoreCase = true)) return false
            val host = parsed.host.lowercase(Locale.ROOT)
            return host in ALLOWED_HTTPS_HOSTS || host.endsWith(".githubusercontent.com")
        }

        fun parseReleaseJson(jsonText: String): GitHubReleaseInfo? {
            val obj = runCatching { Json.parseToJsonElement(jsonText).jsonObject }.getOrNull() ?: return null
            return parseReleaseObject(obj)
        }

        fun parseReleaseListJson(jsonText: String): List<GitHubReleaseInfo> {
            val arr = runCatching { Json.parseToJsonElement(jsonText).jsonArray }.getOrNull() ?: return emptyList()
            return arr.mapNotNull { el -> (el as? JsonObject)?.let(::parseReleaseObject) }
        }

        private fun parseReleaseObject(obj: JsonObject): GitHubReleaseInfo? {
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
            val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { tag } ?: tag
            val body = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val publishedAt = obj["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val prerelease = obj["prerelease"]?.jsonPrimitive?.booleanOrNull ?: false

            val assetsArr: JsonArray? = obj["assets"] as? JsonArray
            val assets = assetsArr?.mapNotNull { assetEl ->
                val ao = assetEl as? JsonObject ?: return@mapNotNull null
                val name = ao["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val url = ao["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                if (!isTrustedHttpsUrl(url)) return@mapNotNull null
                val size = ao["size"]?.jsonPrimitive?.longOrNull ?: 0L
                val ctype = ao["content_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val digestRaw = ao["digest"]?.jsonPrimitive?.contentOrNull
                GitHubReleaseAsset(name = name, downloadUrl = url, sizeBytes = size, contentType = ctype, digest = digestRaw)
            }.orEmpty()

            // Prefer signed release APK when available, else universal APK
            val apkAsset = assets
                .filter { it.name.endsWith(".apk", ignoreCase = true) }
                .sortedByDescending { nameScore(it.name) }
                .firstOrNull()

            val checksumAsset = assets.firstOrNull { asset ->
                val l = asset.name.lowercase(Locale.ROOT)
                l.endsWith(".sha256") || l.endsWith(".sha256sum") || l.contains("checksum")
            }

            val digestFromAsset = apkAsset?.digest
                ?.removePrefix("sha256:")
                ?.trim()
                ?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }

            val digestFromBody = extractSha256FromText(body, apkAsset?.name)

            return GitHubReleaseInfo(
                tagName = tag,
                normalizedVersion = normalizeVersion(tag),
                title = title,
                changelogBody = body,
                publishedAt = publishedAt,
                htmlUrl = htmlUrl,
                isPrerelease = prerelease,
                apkAsset = apkAsset,
                checksumAsset = checksumAsset,
                expectedSha256 = digestFromAsset ?: digestFromBody
            )
        }

        private fun nameScore(name: String): Int {
            val l = name.lowercase(Locale.ROOT)
            return when {
                l.contains("release") && !l.contains("unsigned") -> 3
                !l.contains("debug") -> 2
                else -> 1
            }
        }

        fun extractSha256FromText(text: String, assetName: String? = null): String? {
            if (text.isBlank()) return null
            if (!assetName.isNullOrBlank()) {
                val matchingLine = text.lineSequence().firstOrNull { it.contains(assetName, ignoreCase = true) }
                if (matchingLine != null) {
                    SHA256_REGEX.find(matchingLine)?.groupValues?.getOrNull(1)?.let { return it.lowercase(Locale.ROOT) }
                }
            }
            val labeledLine = text.lineSequence().firstOrNull {
                it.contains("sha256", ignoreCase = true) || it.contains("sha-256", ignoreCase = true)
            }
            if (labeledLine != null) {
                SHA256_REGEX.find(labeledLine)?.groupValues?.getOrNull(1)?.let { return it.lowercase(Locale.ROOT) }
            }
            return null
        }
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<UpdateSettings> = _settings.asStateFlow()

    private val _state = MutableStateFlow<UpdateCheckState>(UpdateCheckState.Idle)
    val state: StateFlow<UpdateCheckState> = _state.asStateFlow()

    private val _history = MutableStateFlow(loadHistory())
    val history: StateFlow<List<UpdateHistoryEntry>> = _history.asStateFlow()

    @Volatile
    private var downloadCancelled = false

    fun updateSettings(updated: UpdateSettings) {
        _settings.value = updated
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(updated)).apply()
    }

    fun dismissReleaseBanner(tag: String) {
        updateSettings(_settings.value.copy(dismissedTag = tag))
        val cur = _state.value
        if (cur is UpdateCheckState.UpdateAvailable && cur.release.tagName == tag) {
            _state.value = cur.copy(isNewerThanDismissed = false)
        }
    }

    fun clearStagedUpdates() {
        runCatching { updatesDir.listFiles()?.forEach { it.delete() } }
    }

    fun cancelDownload() {
        downloadCancelled = true
    }

    suspend fun checkForUpdates(manual: Boolean = false) = withContext(Dispatchers.IO) {
        _state.value = UpdateCheckState.Checking
        runCatching {
            val url = if (_settings.value.includePrereleases) RELEASES_API_LIST else RELEASES_API_LATEST
            val rawJson = fetchHttpsText(url)
            val release = if (_settings.value.includePrereleases) {
                parseReleaseListJson(rawJson).firstOrNull()
            } else {
                parseReleaseJson(rawJson)
            }
            val now = System.currentTimeMillis()
            updateSettings(_settings.value.copy(lastCheckedAtMs = now))

            if (release == null) {
                _state.value = UpdateCheckState.UpToDate(BuildConfig.VERSION_NAME, now)
                appendHistory(BuildConfig.VERSION_NAME, "Checked", "No published releases found on GitHub.", true)
                return@runCatching
            }

            // If checksum isn't in release body/digest, try fetching .sha256 sidecar asset
            val enrichedRelease = if (release.expectedSha256 == null && release.checksumAsset != null) {
                val sidecarText = runCatching { fetchHttpsText(release.checksumAsset.downloadUrl, acceptJson = false) }.getOrNull()
                val parsedHash = sidecarText?.let { extractSha256FromText(it, release.apkAsset?.name) ?: SHA256_REGEX.find(it)?.groupValues?.getOrNull(1) }
                release.copy(expectedSha256 = parsedHash)
            } else {
                release
            }

            val isNewer = compareSemVer(enrichedRelease.normalizedVersion, BuildConfig.VERSION_NAME) > 0
            if (isNewer) {
                val notDismissed = manual || (_settings.value.dismissedTag != enrichedRelease.tagName)
                _state.value = UpdateCheckState.UpdateAvailable(enrichedRelease, isNewerThanDismissed = notDismissed)
                appendHistory(enrichedRelease.tagName, "Update Found", enrichedRelease.title, true)
            } else {
                _state.value = UpdateCheckState.UpToDate(BuildConfig.VERSION_NAME, now)
                appendHistory(BuildConfig.VERSION_NAME, "Up to Date", "Latest tag: ${enrichedRelease.tagName}", true)
            }
        }.onFailure { ex ->
            val msg = if (manual) {
                "Update check failed: ${ex.message ?: ex::class.simpleName}"
            } else {
                "Offline or GitHub unavailable (${ex::class.simpleName})"
            }
            _state.value = UpdateCheckState.Error(msg)
        }
    }

    /**
     * Streams release APK over HTTPS with progress & interrupt protection, then verifies SHA-256
     * and Android signing certificate parity before marking as VerifiedReady.
     */
    suspend fun downloadAndVerifyRelease(release: GitHubReleaseInfo) = withContext(Dispatchers.IO) {
        val asset = release.apkAsset
        if (asset == null) {
            _state.value = UpdateCheckState.Error("Release ${release.tagName} does not include an Android .apk asset.")
            return@withContext
        }
        if (!isTrustedHttpsUrl(asset.downloadUrl)) {
            _state.value = UpdateCheckState.Error("Blocked non-HTTPS or untrusted asset host.")
            return@withContext
        }

        downloadCancelled = false
        clearStagedUpdates()
        val safeName = asset.name.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        val partFile = File(updatesDir, "$safeName.part")
        val finalFile = File(updatesDir, safeName)

        try {
            _state.value = UpdateCheckState.Downloading(release, 0f, 0L, asset.sizeBytes)
            downloadHttpsWithRedirects(asset.downloadUrl, partFile, asset.sizeBytes) { readBytes, total ->
                val frac = if (total > 0L) (readBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.1f
                _state.value = UpdateCheckState.Downloading(release, frac, readBytes, total)
            }
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            _state.value = UpdateCheckState.Verifying(release)
            val installedVersionCode = getInstalledVersionCode()
            val verification = ApkSignatureVerifier.verifyDownloadedApk(
                context = context,
                apkFile = finalFile,
                expectedSha256 = release.expectedSha256,
                installedVersionCode = installedVersionCode,
                requireChecksum = _settings.value.requireChecksumVerification
            )

            if (verification.passed) {
                _state.value = UpdateCheckState.VerifiedReady(release, finalFile.absolutePath, verification)
                appendHistory(release.tagName, "Verified APK", "SHA-256 & signing certificate verified.", true)
            } else {
                finalFile.delete()
                _state.value = UpdateCheckState.VerificationRejected(release, verification)
                appendHistory(
                    release.tagName,
                    "Rejected Update",
                    verification.failureReason ?: "Verification failed",
                    false
                )
            }
        } catch (ce: CancellationException) {
            partFile.delete()
            finalFile.delete()
            _state.value = UpdateCheckState.UpdateAvailable(release, true)
            throw ce
        } catch (ex: Exception) {
            partFile.delete()
            finalFile.delete()
            _state.value = UpdateCheckState.Error("Download interrupted: ${ex.message ?: ex::class.simpleName}")
            appendHistory(release.tagName, "Download Failed", ex.message ?: "Interrupted", false)
        }
    }

    /**
     * Creator-Program-compliant handoff: opens the verified release page in the user's browser
     * without declaring prohibited `REQUEST_INSTALL_PACKAGES` / `PackageInstaller` permissions.
     */
    fun buildOpenReleasePageIntent(release: GitHubReleaseInfo): Intent? {
        val target = release.htmlUrl.takeIf { isTrustedHttpsUrl(it) } ?: REPO_URL
        return Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun exportVerifiedApkToUri(stagedPath: String, destUri: Uri): Result<Long> = runCatching {
        val src = File(stagedPath)
        require(src.exists() && src.isFile) { "Verified APK file is no longer cached." }
        var copied = 0L
        context.contentResolver.openOutputStream(destUri)?.use { out ->
            src.inputStream().use { inp ->
                val buf = ByteArray(32 * 1024)
                var r = inp.read(buf)
                while (r > 0) {
                    out.write(buf, 0, r)
                    copied += r
                    r = inp.read(buf)
                }
            }
        } ?: error("Unable to open destination file stream.")
        copied
    }

    @Suppress("DEPRECATION")
    private fun getInstalledVersionCode(): Long = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else pi.versionCode.toLong()
    }.getOrDefault(BuildConfig.VERSION_CODE.toLong())

    private fun fetchHttpsText(urlStr: String, acceptJson: Boolean = true): String {
        var current = urlStr
        repeat(4) {
            require(isTrustedHttpsUrl(current)) { "Untrusted URL rejected: $current" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8000
                readTimeout = 10000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ByteLab-Android/${BuildConfig.VERSION_NAME}")
                if (acceptJson) setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                    current = loc
                } else if (code in 200..299) {
                    return conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        val text = reader.readText()
                        if (text.length > 2 * 1024 * 1024) error("Response exceeded 2 MB limit")
                        text
                    }
                } else {
                    error("HTTP $code from GitHub API")
                }
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects")
    }

    private fun downloadHttpsWithRedirects(
        urlStr: String,
        destFile: File,
        expectedSize: Long,
        onProgress: (Long, Long) -> Unit
    ) {
        var current = urlStr
        repeat(5) {
            require(isTrustedHttpsUrl(current)) { "Untrusted redirect host blocked: $current" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10000
                readTimeout = 15000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ByteLab-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    current = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                } else if (code in 200..299) {
                    val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedSize
                    if (total > MAX_DOWNLOAD_BYTES) error("Download exceeds 250 MB safety cap")
                    var readTotal = 0L
                    var lastNotify = 0L
                    conn.inputStream.use { inp ->
                        FileOutputStream(destFile).use { fos ->
                            val buf = ByteArray(16 * 1024)
                            var r = inp.read(buf)
                            while (r > 0) {
                                if (downloadCancelled) throw CancellationException("Download cancelled by user")
                                readTotal += r
                                if (readTotal > MAX_DOWNLOAD_BYTES) error("Stream exceeded 250 MB limit")
                                fos.write(buf, 0, r)
                                val now = System.currentTimeMillis()
                                if (now - lastNotify >= 120L) {
                                    lastNotify = now
                                    onProgress(readTotal, total)
                                }
                                r = inp.read(buf)
                            }
                        }
                    }
                    onProgress(readTotal, total)
                    return
                } else {
                    error("HTTP $code downloading release asset")
                }
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects while downloading APK")
    }

    private fun appendHistory(tag: String, status: String, detail: String, verified: Boolean) {
        val item = UpdateHistoryEntry(
            timestampMs = System.currentTimeMillis(),
            versionTag = tag,
            status = status,
            detail = detail,
            verified = verified
        )
        val updated = (listOf(item) + _history.value).take(25)
        _history.value = updated
        prefs.edit().putString(KEY_HISTORY, json.encodeToString(updated)).apply()
    }

    private fun loadSettings(): UpdateSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return UpdateSettings()
        return runCatching { json.decodeFromString<UpdateSettings>(raw) }.getOrDefault(UpdateSettings())
    }

    private fun loadHistory(): List<UpdateHistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching { json.decodeFromString<List<UpdateHistoryEntry>>(raw) }.getOrDefault(emptyList())
    }
}
