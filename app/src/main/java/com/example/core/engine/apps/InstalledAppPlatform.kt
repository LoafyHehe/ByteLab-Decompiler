package com.example.core.engine.apps

import java.io.File
import java.io.OutputStream

/**
 * Target operating system descriptors for ByteLab's unified installed-app discovery
 * and package extraction architecture.
 */
enum class AppPlatformTarget(
    val displayName: String,
    val bundleFormat: String,
    val supportsDirectListing: Boolean,
    val supportsDirectExtraction: Boolean,
    val discoveryMechanism: String,
    val limitationNote: String
) {
    ANDROID(
        displayName = "Android",
        bundleFormat = ".apk / .apks",
        supportsDirectListing = true,
        supportsDirectExtraction = true,
        discoveryMechanism = "PackageManager launcher query (<queries> intent filter, zero QUERY_ALL_PACKAGES) + ApplicationInfo.sourceDir & splitSourceDirs",
        limitationNote = "Extracts base and split APK files readable by user apps. Private /data/data app data is never accessed."
    ),
    WINDOWS(
        displayName = "Windows",
        bundleFormat = ".exe / .dll / .msix",
        supportsDirectListing = true,
        supportsDirectExtraction = true,
        discoveryMechanism = "HKLM/HKCU Uninstall registry keys, Program Files scan, and Get-AppxPackage install location for MSIX apps",
        limitationNote = "Copies executable/assembly binaries and side-by-side DLLs; WindowsApps MSIX folders may require elevated read permissions."
    ),
    MACOS(
        displayName = "macOS",
        bundleFormat = ".app / Mach-O",
        supportsDirectListing = true,
        supportsDirectExtraction = true,
        discoveryMechanism = "Enumerates /Applications, ~/Applications, and /System/Applications .app bundles via Info.plist and Contents/MacOS/",
        limitationNote = "Reads and archives .app bundles into .zip/.app; SIP-protected system apps remain read-only."
    ),
    IOS(
        displayName = "iOS / iPadOS",
        bundleFormat = ".ipa / .app",
        supportsDirectListing = false,
        supportsDirectExtraction = false,
        discoveryMechanism = "Sandboxed document picker import (.ipa / .app / Mach-O) via UIDocumentPickerViewController",
        limitationNote = "iOS sandboxing prohibits third-party apps from enumerating or reading other installed apps' bundles or FairPlay-encrypted App Store binaries. Import your own decrypted/ad-hoc .ipa files via Files instead."
    )
}

/**
 * Platform-agnostic representation of an installed application discovered by an
 * [InstalledAppProvider] implementation.
 */
data class InstalledAppEntry(
    val id: String,
    val appName: String,
    val packageId: String,
    val versionName: String,
    val versionCode: Long,
    val platform: AppPlatformTarget,
    val primaryPackagePath: String,
    val splitPackagePaths: List<String> = emptyList(),
    val totalSizeBytes: Long = 0L,
    val isSystemApp: Boolean = false,
    val lastUpdatedMs: Long = 0L,
    val canExtractDirectly: Boolean = true,
    val isSelfApp: Boolean = false,
    val installLocationLabel: String = ""
) {
    val hasSplitPackages: Boolean get() = splitPackagePaths.isNotEmpty()

    val exportExtension: String
        get() = when (platform) {
            AppPlatformTarget.ANDROID -> if (hasSplitPackages) "apks" else "apk"
            AppPlatformTarget.WINDOWS -> "zip"
            AppPlatformTarget.MACOS -> "zip"
            AppPlatformTarget.IOS -> "ipa"
        }

    fun suggestedExportFileName(forceBaseOnly: Boolean = false): String {
        val safeApp = appName
            .ifBlank { packageId }
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .trim('_')
            .take(48)
            .ifBlank { "app" }
        val safeVer = versionName
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .trim('_')
            .take(24)
            .ifBlank { versionCode.toString() }
        val ext = if (forceBaseOnly && platform == AppPlatformTarget.ANDROID) "apk" else exportExtension
        return "${safeApp}_${safeVer}.$ext"
    }
}

/**
 * Outcome of extracting an installed app package to disk or a user-selected stream.
 */
data class AppExtractionResult(
    val appName: String,
    val packageId: String,
    val outputPath: String,
    val bytesWritten: Long,
    val isSplitBundle: Boolean,
    val entryCount: Int,
    val usedAppPrivateFallback: Boolean = false
)

/**
 * Cross-platform contract implemented by Android (real PackageManager), and ready
 * for future ByteLab desktop/mobile ports (Windows, macOS, iOS).
 */
interface InstalledAppProvider {
    val platform: AppPlatformTarget

    fun listInstalledApps(includeSystemApps: Boolean = false): List<InstalledAppEntry>

    fun extractAppPackage(
        entry: InstalledAppEntry,
        destinationDir: File,
        forceBaseOnly: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<AppExtractionResult>

    fun writeAppPackageToStream(
        entry: InstalledAppEntry,
        outputStream: OutputStream,
        forceBaseOnly: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<Long>
}

/**
 * Reference descriptor & honest capability matrix for ByteLab ports on
 * Windows, macOS, and iOS so the UI and architecture share one contract.
 */
object PlatformInstalledAppAdapters {
    val allTargets: List<AppPlatformTarget> = AppPlatformTarget.entries

    fun currentHostSummary(active: AppPlatformTarget): String = when (active) {
        AppPlatformTarget.ANDROID -> "Active: Android PackageManager (<queries> launcher discovery, base & split APK streaming)."
        AppPlatformTarget.WINDOWS -> "Desktop adapter: Windows Registry / Program Files / MSIX install path discovery."
        AppPlatformTarget.MACOS -> "Desktop adapter: macOS /Applications .app bundle discovery & Contents/MacOS extraction."
        AppPlatformTarget.IOS -> "Mobile adapter: iOS sandbox restricts listing other apps; use Files import for .ipa/.app."
    }
}
