package com.example.core.updater

import kotlinx.serialization.Serializable

@Serializable
data class GitHubReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val contentType: String = "",
    val digest: String? = null
)

@Serializable
data class GitHubReleaseInfo(
    val tagName: String,
    val normalizedVersion: String,
    val title: String,
    val changelogBody: String,
    val publishedAt: String,
    val htmlUrl: String,
    val isPrerelease: Boolean,
    val apkAsset: GitHubReleaseAsset? = null,
    val checksumAsset: GitHubReleaseAsset? = null,
    val expectedSha256: String? = null
)

@Serializable
data class UpdateVerificationResult(
    val passed: Boolean,
    val sha256Computed: String,
    val sha256Expected: String?,
    val sha256Matched: Boolean,
    val apkPackageName: String? = null,
    val apkVersionName: String? = null,
    val apkVersionCode: Long = 0L,
    val installedCertSha256s: Set<String> = emptySet(),
    val candidateCertSha256s: Set<String> = emptySet(),
    val signatureMatched: Boolean = false,
    val failureReason: String? = null
)

@Serializable
data class UpdateSettings(
    val autoCheckOnLaunch: Boolean = true,
    val includePrereleases: Boolean = false,
    val requireChecksumVerification: Boolean = true,
    val dismissedTag: String? = null,
    val lastCheckedAtMs: Long = 0L
)

@Serializable
data class UpdateHistoryEntry(
    val timestampMs: Long,
    val versionTag: String,
    val status: String,
    val detail: String,
    val verified: Boolean
)

sealed interface UpdateCheckState {
    data object Idle : UpdateCheckState
    data object Checking : UpdateCheckState
    data class UpToDate(val currentVersion: String, val checkedAtMs: Long) : UpdateCheckState
    data class UpdateAvailable(val release: GitHubReleaseInfo, val isNewerThanDismissed: Boolean) : UpdateCheckState
    data class Downloading(
        val release: GitHubReleaseInfo,
        val fraction: Float,
        val bytesDownloaded: Long,
        val totalBytes: Long
    ) : UpdateCheckState
    data class Verifying(val release: GitHubReleaseInfo) : UpdateCheckState
    data class VerifiedReady(
        val release: GitHubReleaseInfo,
        val stagedFilePath: String,
        val verification: UpdateVerificationResult
    ) : UpdateCheckState
    data class VerificationRejected(
        val release: GitHubReleaseInfo,
        val verification: UpdateVerificationResult
    ) : UpdateCheckState
    data class Error(val message: String) : UpdateCheckState
}
