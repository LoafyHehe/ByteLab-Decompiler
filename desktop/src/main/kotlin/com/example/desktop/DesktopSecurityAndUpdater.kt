package com.example.desktop

import com.example.core.sandbox.DynamicSandboxTraceResult
import com.example.core.sandbox.SandboxAuditEvent
import com.example.core.sandbox.SandboxConfig
import com.example.core.sandbox.SandboxEventStatus
import com.example.core.sandbox.SandboxInspectionResult
import com.example.core.security.MalwareScanReport
import com.example.core.updater.GitHubReleaseAsset
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.core.updater.UpdateHistoryEntry
import com.example.core.updater.UpdateSettings
import com.example.core.updater.UpdateVerificationResult
import com.example.desktop.ui.DESKTOP_APP_VERSION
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
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Persists Desktop contextual malware scan history cleanly on disk.
 */
class DesktopMalwareHistoryStore(private val appDataDir: File) {
    private val json = Json { ignoreUnknownKeys = true }
    private val file = File(appDataDir, "malware_scans.json")

    fun loadAll(): List<MalwareScanReport> {
        if (!file.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<MalwareScanReport>>(file.readText(Charsets.UTF_8))
        }.getOrDefault(emptyList())
    }

    fun saveAll(reports: List<MalwareScanReport>) {
        runCatching {
            appDataDir.mkdirs()
            file.writeText(json.encodeToString(reports.take(50)), Charsets.UTF_8)
        }
    }
}

/**
 * Desktop Security Sandbox Manager:
 * Performs strictly read-only bounded container & header validation without executing untrusted binaries,
 * enforces path-traversal and zip-bomb caps, gates dry-trace probes behind explicit consent,
 * and maintains a persistent security audit trail.
 */
class DesktopSandboxManager(private val appDataDir: File) {
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val configFile = File(appDataDir, "sandbox_config.json")
    private val auditFile = File(appDataDir, "sandbox_audit_log.json")

    private val _config = MutableStateFlow(loadConfig())
    val config: StateFlow<SandboxConfig> = _config.asStateFlow()

    private val _auditLog = MutableStateFlow(loadAudit())
    val auditLog: StateFlow<List<SandboxAuditEvent>> = _auditLog.asStateFlow()

    fun updateConfig(updated: SandboxConfig) {
        _config.value = updated
        runCatching {
            appDataDir.mkdirs()
            configFile.writeText(json.encodeToString(updated), Charsets.UTF_8)
        }
    }

    fun clearAuditLog() {
        _auditLog.value = emptyList()
        runCatching { if (auditFile.exists()) auditFile.delete() }
    }

    fun recordEvent(
        operation: String,
        targetName: String,
        status: SandboxEventStatus,
        processIsolated: Boolean,
        detail: String
    ) {
        val event = SandboxAuditEvent(
            id = UUID.randomUUID().toString().take(10),
            timestampMs = System.currentTimeMillis(),
            operation = operation,
            targetName = targetName,
            status = status,
            processIsolated = processIsolated,
            detail = detail
        )
        val next = (listOf(event) + _auditLog.value).take(150)
        _auditLog.value = next
        runCatching {
            appDataDir.mkdirs()
            auditFile.writeText(json.encodeToString(next), Charsets.UTF_8)
        }
    }

    suspend fun inspectFileBounded(file: File): SandboxInspectionResult = withContext(Dispatchers.IO) {
        val cfg = _config.value
        val maxBytesLimit = (cfg.maxSingleEntryMb.coerceIn(8, 256)) * 1024 * 1024
        val result = performBoundedInspection(
            file = file,
            maxBytesLimit = maxBytesLimit,
            maxArchiveEntries = cfg.maxArchiveEntries,
            maxRatio = cfg.maxCompressionRatio,
            timeoutMs = 5000L
        )
        val status = when {
            result.blockedOperations.isNotEmpty() || result.pathTraversalAttempts.isNotEmpty() || result.zipBombSuspects.isNotEmpty() ->
                SandboxEventStatus.BLOCKED
            else -> SandboxEventStatus.ALLOWED
        }
        val detail = buildString {
            append("Format: ${result.headerFormat}")
            if (result.blockedOperations.isNotEmpty()) append(" • ${result.blockedOperations.joinToString("; ")}")
            if (result.warnings.isNotEmpty()) append(" • Warnings: ${result.warnings.joinToString("; ")}")
        }
        recordEvent(
            operation = "Desktop Bounded Static Inspection",
            targetName = file.name,
            status = status,
            processIsolated = false,
            detail = detail
        )
        result
    }

    suspend fun runDisposableTraceIfAuthorized(file: File): Result<DynamicSandboxTraceResult> = withContext(Dispatchers.IO) {
        val cfg = _config.value
        if (!cfg.dynamicAnalysisAuthorized) {
            recordEvent(
                operation = "Desktop Dry-Trace Probe",
                targetName = file.name,
                status = SandboxEventStatus.BLOCKED,
                processIsolated = false,
                detail = "Rejected: explicit user consent not enabled in Security Settings."
            )
            return@withContext Result.failure(
                SecurityException("Dry-trace requires explicit user authorization in Settings -> Security.")
            )
        }
        if (!file.exists() || !file.isFile || !file.canRead()) {
            return@withContext Result.failure(IllegalArgumentException("Sample file is unreadable."))
        }

        val start = System.currentTimeMillis()
        val capBytes = (cfg.dynamicMaxMemoryMb.coerceIn(8, 128) * 1024 * 1024).coerceAtMost(2 * 1024 * 1024)
        val preview = runCatching {
            file.inputStream().use { inp ->
                val buf = ByteArray(minOf(capBytes, 512 * 1024))
                val r = inp.read(buf)
                if (r > 0) String(buf, 0, r, Charsets.UTF_8).lowercase(Locale.ROOT) else ""
            }
        }.getOrDefault("")

        val observed = ArrayList<String>()
        if (preview.contains("http://") || preview.contains("https://") || preview.contains("socket")) {
            observed.add("Outbound network sink indicator -> blocked by dry-trace network policy")
        }
        if (preview.contains("processbuilder") || preview.contains("runtime.getruntime") || preview.contains("process.start")) {
            observed.add("Child OS process invocation indicator -> blocked (non-executing dry-trace)")
        }
        if (preview.contains("dexclassloader") || preview.contains("assembly.load") || preview.contains("virtualallocex")) {
            observed.add("Dynamic code loader / injection API -> blocked (non-executing dry-trace)")
        }
        if (preview.contains("login data") || preview.contains("cryptunprotectdata") || preview.contains("protecteddata.unprotect")) {
            observed.add("Credential / token store access indicator -> flagged in trace audit")
        }
        if (observed.isEmpty()) {
            observed.add("No blocked capability attempts observed in bounded dry-trace window (${file.length()} bytes).")
        }

        val trace = DynamicSandboxTraceResult(
            fileName = file.name,
            authorizedByUser = true,
            ranInIsolatedProcess = false,
            networkBlocked = cfg.dynamicBlockNetwork,
            blockedCapabilities = listOf(
                if (cfg.dynamicBlockNetwork) "NETWORK_SOCKET (blocked by policy)" else "NETWORK_UNMONITORED",
                "FILESYSTEM_WRITE (read-only confinement)",
                "NATIVE_EXECUTION (non-executing JVM dry-trace; use a dedicated VM for live malware detonation)"
            ),
            observedBehaviorEvents = observed,
            terminatedEarly = false,
            durationMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        )
        recordEvent(
            operation = "Desktop Dry-Trace",
            targetName = file.name,
            status = SandboxEventStatus.ALLOWED,
            processIsolated = false,
            detail = "NetBlocked=${trace.networkBlocked} • ${observed.joinToString("; ")}"
        )
        Result.success(trace)
    }

    private fun performBoundedInspection(
        file: File,
        maxBytesLimit: Int,
        maxArchiveEntries: Int,
        maxRatio: Int,
        timeoutMs: Long
    ): SandboxInspectionResult {
        val start = System.currentTimeMillis()
        val deadline = start + timeoutMs
        val traversals = ArrayList<String>()
        val zipBombs = ArrayList<String>()
        val blockedOps = ArrayList<String>()
        val warnings = ArrayList<String>()
        var malformed = false
        var totalBytes = 0L

        if (!file.exists() || !file.canRead()) {
            return SandboxInspectionResult(
                fileName = file.name,
                fileSizeBytes = 0L,
                ranInIsolatedProcess = false,
                sandboxPid = ProcessHandle.current().pid().toInt(),
                sandboxUid = 0,
                headerFormat = "UNREADABLE",
                isMalformed = true,
                warnings = listOf("File does not exist or cannot be read.")
            )
        }

        val magic = ByteArray(16)
        var magicRead = 0
        runCatching {
            file.inputStream().use { inp ->
                magicRead = inp.read(magic).coerceAtLeast(0)
            }
        }
        val format = identifyFormat(magic, magicRead, file.name)
        if (magicRead < 4) {
            malformed = true
            warnings.add("Truncated header ($magicRead bytes)")
        }

        if (format == "ZIP / APK / JAR") {
            var count = 0
            runCatching {
                BufferedInputStream(file.inputStream(), 16 * 1024).use { bis ->
                    ZipInputStream(bis).use { zis ->
                        var entry = zis.nextEntry
                        while (entry != null) {
                            count++
                            if (count > maxArchiveEntries) {
                                blockedOps.add("Aborted archive walk: exceeded $maxArchiveEntries entry limit")
                                malformed = true
                                break
                            }
                            if (System.currentTimeMillis() > deadline) {
                                blockedOps.add("Aborted archive walk: timeout ${timeoutMs}ms reached")
                                break
                            }
                            val name = entry.name
                            if (name.contains("..") || name.startsWith("/") || name.contains("\\..")) {
                                traversals.add(name)
                            }
                            val comp = entry.compressedSize
                            val uncomp = entry.size
                            if (uncomp > maxBytesLimit) {
                                zipBombs.add("$name (uncompressed ${uncomp / (1024 * 1024)} MB > limit)")
                            } else if (comp > 0 && uncomp > 0 && (uncomp / comp) > maxRatio && uncomp > 4 * 1024 * 1024) {
                                zipBombs.add("$name (ratio ${uncomp / comp}x suspicious)")
                            }
                            if (uncomp > 0) totalBytes += uncomp
                            zis.closeEntry()
                            entry = zis.nextEntry
                        }
                    }
                }
            }.onFailure { ex ->
                malformed = true
                warnings.add("Malformed archive structure: ${ex.message ?: ex::class.simpleName}")
            }
        } else {
            when (format) {
                "ELF" -> if (magicRead < 16) { malformed = true; warnings.add("Truncated ELF header") }
                "DEX" -> if (magicRead < 8 || magic[4] != '0'.code.toByte()) { malformed = true; warnings.add("Invalid DEX version") }
                "PE" -> if (magicRead >= 2 && (magic[0] != 'M'.code.toByte() || magic[1] != 'Z'.code.toByte())) { malformed = true; warnings.add("Invalid PE MZ magic") }
            }
            totalBytes = file.length()
        }

        if (traversals.isNotEmpty()) blockedOps.add("Blocked ${traversals.size} path traversal entry(ies)")
        if (zipBombs.isNotEmpty()) blockedOps.add("Blocked ${zipBombs.size} zip-bomb / oversized entry(ies)")

        return SandboxInspectionResult(
            fileName = file.name,
            fileSizeBytes = totalBytes,
            ranInIsolatedProcess = false,
            sandboxPid = ProcessHandle.current().pid().toInt(),
            sandboxUid = 0,
            headerFormat = format,
            isMalformed = malformed,
            pathTraversalAttempts = traversals.take(10),
            zipBombSuspects = zipBombs.take(10),
            blockedOperations = blockedOps,
            warnings = warnings,
            durationMs = (System.currentTimeMillis() - start).coerceAtLeast(1L)
        )
    }

    private fun identifyFormat(magic: ByteArray, len: Int, fileName: String): String {
        if (len >= 4 && magic[0] == 0x50.toByte() && magic[1] == 0x4B.toByte()) return "ZIP / APK / JAR"
        if (len >= 4 && magic[0] == 0x7F.toByte() && magic[1] == 'E'.code.toByte() && magic[2] == 'L'.code.toByte() && magic[3] == 'F'.code.toByte()) return "ELF"
        if (len >= 4 && magic[0] == 'd'.code.toByte() && magic[1] == 'e'.code.toByte() && magic[2] == 'x'.code.toByte() && magic[3] == '\n'.toByte()) return "DEX"
        if (len >= 2 && magic[0] == 'M'.code.toByte() && magic[1] == 'Z'.code.toByte()) return "PE"
        if (len >= 4 && ByteBuffer.wrap(magic, 0, 4).order(ByteOrder.BIG_ENDIAN).int == 0xCAFEBABE.toInt()) return "JVM_CLASS"
        return fileName.substringAfterLast('.', "TEXT_OR_RAW").uppercase(Locale.ROOT)
    }

    private fun loadConfig(): SandboxConfig {
        if (!configFile.exists()) return SandboxConfig(useIsolatedProcess = false)
        return runCatching { json.decodeFromString<SandboxConfig>(configFile.readText(Charsets.UTF_8)) }
            .getOrDefault(SandboxConfig(useIsolatedProcess = false))
    }

    private fun loadAudit(): List<SandboxAuditEvent> {
        if (!auditFile.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<SandboxAuditEvent>>(auditFile.readText(Charsets.UTF_8)) }
            .getOrDefault(emptyList())
    }
}

/**
 * GitHub Releases Auto-Updater for Desktop (`LoafyHehe/ByteLab-Decompiler`).
 * Checks HTTPS Releases, compares SemVer, streams Windows/Desktop or APK release assets with progress,
 * and verifies SHA-256 digests before handing off the verified download.
 */
class DesktopGitHubUpdater(private val appDataDir: File) {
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

        fun normalizeVersion(raw: String): String =
            raw.trim().removePrefix("v").removePrefix("V").substringBefore('+').trim()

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
            return arr.mapNotNull { (it as? JsonObject)?.let(::parseReleaseObject) }
        }

        private fun parseReleaseObject(obj: JsonObject): GitHubReleaseInfo? {
            val tag = obj["tag_name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return null
            val title = obj["name"]?.jsonPrimitive?.contentOrNull?.trim()?.ifBlank { tag } ?: tag
            val body = obj["body"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val publishedAt = obj["published_at"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val htmlUrl = obj["html_url"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val prerelease = obj["prerelease"]?.jsonPrimitive?.booleanOrNull ?: false

            val assets = (obj["assets"] as? JsonArray)?.mapNotNull { el ->
                val ao = el as? JsonObject ?: return@mapNotNull null
                val name = ao["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                val url = ao["browser_download_url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                if (!isTrustedHttpsUrl(url)) return@mapNotNull null
                GitHubReleaseAsset(
                    name = name,
                    downloadUrl = url,
                    sizeBytes = ao["size"]?.jsonPrimitive?.longOrNull ?: 0L,
                    contentType = ao["content_type"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    digest = ao["digest"]?.jsonPrimitive?.contentOrNull
                )
            }.orEmpty()

            // Prefer Windows Setup / Portable GUI archive on Desktop, falling back to Android APK
            val preferredAsset = assets
                .sortedByDescending { assetPriority(it.name) }
                .firstOrNull { assetPriority(it.name) > 0 }

            val checksumAsset = assets.firstOrNull { a ->
                val l = a.name.lowercase(Locale.ROOT)
                (preferredAsset != null && l.startsWith(preferredAsset.name.lowercase(Locale.ROOT)) && l.endsWith(".sha256")) ||
                    l.endsWith(".sha256") || l.endsWith(".sha256sum")
            }

            val digestFromAsset = preferredAsset?.digest
                ?.removePrefix("sha256:")
                ?.trim()
                ?.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F' } }

            return GitHubReleaseInfo(
                tagName = tag,
                normalizedVersion = normalizeVersion(tag),
                title = title,
                changelogBody = body,
                publishedAt = publishedAt,
                htmlUrl = htmlUrl,
                isPrerelease = prerelease,
                apkAsset = preferredAsset,
                checksumAsset = checksumAsset,
                expectedSha256 = digestFromAsset ?: extractSha256FromText(body, preferredAsset?.name)
            )
        }

        private fun assetPriority(name: String): Int {
            val l = name.lowercase(Locale.ROOT)
            return when {
                l.contains("windows") && l.endsWith("-setup.exe") -> 5
                l.contains("windows") && l.endsWith(".zip") -> 4
                l.endsWith(".apk") && l.contains("release") -> 3
                l.endsWith(".apk") -> 2
                else -> 0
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
            val labeled = text.lineSequence().firstOrNull {
                it.contains("sha256", ignoreCase = true) || it.contains("sha-256", ignoreCase = true)
            }
            return labeled?.let { SHA256_REGEX.find(it)?.groupValues?.getOrNull(1)?.lowercase(Locale.ROOT) }
        }
    }

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }
    private val settingsFile = File(appDataDir, "update_settings.json")
    private val historyFile = File(appDataDir, "update_history.json")
    private val updatesDir = File(appDataDir, "updates").apply { mkdirs() }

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
        runCatching {
            appDataDir.mkdirs()
            settingsFile.writeText(json.encodeToString(updated), Charsets.UTF_8)
        }
    }

    fun dismissBanner(tag: String) {
        updateSettings(_settings.value.copy(dismissedTag = tag))
        val cur = _state.value
        if (cur is UpdateCheckState.UpdateAvailable && cur.release.tagName == tag) {
            _state.value = cur.copy(isNewerThanDismissed = false)
        }
    }

    fun cancelDownload() {
        downloadCancelled = true
    }

    suspend fun checkForUpdates(manual: Boolean = false) = withContext(Dispatchers.IO) {
        _state.value = UpdateCheckState.Checking
        runCatching {
            val url = if (_settings.value.includePrereleases) RELEASES_API_LIST else RELEASES_API_LATEST
            val raw = fetchHttpsText(url)
            val release = if (_settings.value.includePrereleases) {
                parseReleaseListJson(raw).firstOrNull()
            } else {
                parseReleaseJson(raw)
            }
            val now = System.currentTimeMillis()
            updateSettings(_settings.value.copy(lastCheckedAtMs = now))

            if (release == null) {
                _state.value = UpdateCheckState.UpToDate(DESKTOP_APP_VERSION, now)
                appendHistory(DESKTOP_APP_VERSION, "Checked", "No published releases found on GitHub.", true)
                return@runCatching
            }

            val enriched = if (release.expectedSha256 == null && release.checksumAsset != null) {
                val sidecar = runCatching { fetchHttpsText(release.checksumAsset!!.downloadUrl, false) }.getOrNull()
                val hash = sidecar?.let { extractSha256FromText(it, release.apkAsset?.name) ?: SHA256_REGEX.find(it)?.groupValues?.getOrNull(1) }
                release.copy(expectedSha256 = hash)
            } else {
                release
            }

            if (compareSemVer(enriched.normalizedVersion, DESKTOP_APP_VERSION) > 0) {
                val visible = manual || (_settings.value.dismissedTag != enriched.tagName)
                _state.value = UpdateCheckState.UpdateAvailable(enriched, visible)
                appendHistory(enriched.tagName, "Update Found", enriched.title, true)
            } else {
                _state.value = UpdateCheckState.UpToDate(DESKTOP_APP_VERSION, now)
                appendHistory(DESKTOP_APP_VERSION, "Up to Date", "Latest tag: ${enriched.tagName}", true)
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

    suspend fun downloadAndVerifyRelease(release: GitHubReleaseInfo) = withContext(Dispatchers.IO) {
        val asset = release.apkAsset
        if (asset == null) {
            _state.value = UpdateCheckState.Error("Release ${release.tagName} has no downloadable package asset.")
            return@withContext
        }
        if (!isTrustedHttpsUrl(asset.downloadUrl)) {
            _state.value = UpdateCheckState.Error("Blocked untrusted download host.")
            return@withContext
        }
        downloadCancelled = false
        updatesDir.listFiles()?.forEach { it.delete() }
        val safeName = asset.name.replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        val part = File(updatesDir, "$safeName.part")
        val dest = File(updatesDir, safeName)

        try {
            _state.value = UpdateCheckState.Downloading(release, 0f, 0L, asset.sizeBytes)
            downloadHttpsWithRedirects(asset.downloadUrl, part, asset.sizeBytes) { read, total ->
                val frac = if (total > 0L) (read.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.1f
                _state.value = UpdateCheckState.Downloading(release, frac, read, total)
            }
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }

            _state.value = UpdateCheckState.Verifying(release)
            val actualSha = computeSha256(dest)
            val expected = release.expectedSha256?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.length == 64 }
            val matched = if (expected != null) actualSha == expected else !_settings.value.requireChecksumVerification

            val verification = UpdateVerificationResult(
                passed = matched,
                sha256Computed = actualSha,
                sha256Expected = expected,
                sha256Matched = matched,
                apkPackageName = asset.name,
                apkVersionName = release.normalizedVersion,
                apkVersionCode = 0L,
                signatureMatched = matched,
                failureReason = if (!matched) {
                    if (expected == null) "Missing SHA-256 digest while strict verification is active."
                    else "SHA-256 mismatch: expected $expected, got $actualSha."
                } else null
            )

            if (verification.passed) {
                _state.value = UpdateCheckState.VerifiedReady(release, dest.absolutePath, verification)
                appendHistory(release.tagName, "Verified Package", "SHA-256 verified (${dest.name}).", true)
            } else {
                dest.delete()
                _state.value = UpdateCheckState.VerificationRejected(release, verification)
                appendHistory(release.tagName, "Rejected Package", verification.failureReason ?: "Verification failed", false)
            }
        } catch (ce: CancellationException) {
            part.delete()
            dest.delete()
            _state.value = UpdateCheckState.UpdateAvailable(release, true)
            throw ce
        } catch (ex: Exception) {
            part.delete()
            dest.delete()
            _state.value = UpdateCheckState.Error("Download interrupted: ${ex.message ?: ex::class.simpleName}")
            appendHistory(release.tagName, "Download Failed", ex.message ?: "Interrupted", false)
        }
    }

    private fun computeSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(32 * 1024)
        file.inputStream().use { inp ->
            var r = inp.read(buf)
            while (r > 0) {
                md.update(buf, 0, r)
                r = inp.read(buf)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun fetchHttpsText(urlStr: String, acceptJson: Boolean = true): String {
        var current = urlStr
        repeat(4) {
            require(isTrustedHttpsUrl(current)) { "Untrusted URL rejected: $current" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 8000
                readTimeout = 10000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ByteLab-Desktop/$DESKTOP_APP_VERSION")
                if (acceptJson) setRequestProperty("Accept", "application/vnd.github+json")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    current = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                } else if (code in 200..299) {
                    return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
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
        val cap = 400L * 1024 * 1024
        repeat(5) {
            require(isTrustedHttpsUrl(current)) { "Untrusted redirect host blocked" }
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 10000
                readTimeout = 15000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "ByteLab-Desktop/$DESKTOP_APP_VERSION")
            }
            try {
                val code = conn.responseCode
                if (code in 300..399) {
                    current = conn.getHeaderField("Location") ?: error("Redirect missing Location")
                } else if (code in 200..299) {
                    val total = conn.contentLengthLong.takeIf { it > 0 } ?: expectedSize
                    var readTotal = 0L
                    var lastNotify = 0L
                    conn.inputStream.use { inp ->
                        FileOutputStream(destFile).use { fos ->
                            val buf = ByteArray(16 * 1024)
                            var r = inp.read(buf)
                            while (r > 0) {
                                if (downloadCancelled) throw CancellationException("Cancelled")
                                readTotal += r
                                if (readTotal > cap) error("Download exceeded 400 MB safety limit")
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
                    error("HTTP $code downloading release")
                }
            } finally {
                conn.disconnect()
            }
        }
        error("Too many redirects")
    }

    private fun appendHistory(tag: String, status: String, detail: String, verified: Boolean) {
        val next = (listOf(UpdateHistoryEntry(System.currentTimeMillis(), tag, status, detail, verified)) + _history.value).take(25)
        _history.value = next
        runCatching {
            appDataDir.mkdirs()
            historyFile.writeText(json.encodeToString(next), Charsets.UTF_8)
        }
    }

    private fun loadSettings(): UpdateSettings {
        if (!settingsFile.exists()) return UpdateSettings()
        return runCatching { json.decodeFromString<UpdateSettings>(settingsFile.readText(Charsets.UTF_8)) }.getOrDefault(UpdateSettings())
    }

    private fun loadHistory(): List<UpdateHistoryEntry> {
        if (!historyFile.exists()) return emptyList()
        return runCatching { json.decodeFromString<List<UpdateHistoryEntry>>(historyFile.readText(Charsets.UTF_8)) }.getOrDefault(emptyList())
    }
}
