package com.example.core.engine.apps

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.util.LruCache
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Play-policy-compliant Android implementation of [InstalledAppProvider].
 * Uses the zero-permission `<queries>` MAIN/LAUNCHER intent filter in AndroidManifest.xml
 * instead of the sensitive `QUERY_ALL_PACKAGES` permission.
 * Streams base APKs and split-APK `.apks` bundles using a bounded 64 KB buffer so peak RAM stays minimal.
 */
class AndroidInstalledAppProvider(
    private val context: Context
) : InstalledAppProvider {

    override val platform: AppPlatformTarget = AppPlatformTarget.ANDROID

    private val iconCache = LruCache<String, Drawable>(96)

    override fun listInstalledApps(includeSystemApps: Boolean): List<InstalledAppEntry> {
        val pm = context.packageManager
        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolvedPackages = LinkedHashSet<String>()
        val resolveInfos = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    launchIntent,
                    PackageManager.ResolveInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(launchIntent, 0)
            }
        }.getOrDefault(emptyList())

        for (ri in resolveInfos) {
            ri.activityInfo?.packageName?.let { resolvedPackages.add(it) }
        }
        // Always include ByteLab itself so SentinelGuard self-check remains testable
        resolvedPackages.add(context.packageName)

        val entries = ArrayList<InstalledAppEntry>(resolvedPackages.size)
        for (pkgName in resolvedPackages) {
            val pkgInfo = runCatching { getPackageInfoCompat(pm, pkgName) }.getOrNull() ?: continue
            val appInfo = pkgInfo.applicationInfo ?: continue
            val isSystem = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
            if (!includeSystemApps && isSystem && pkgName != context.packageName) continue

            val basePath = appInfo.sourceDir ?: continue
            val baseFile = File(basePath)
            val splits = appInfo.splitSourceDirs?.filter { it.isNotBlank() }.orEmpty()
            var totalBytes = if (baseFile.exists()) baseFile.length() else 0L
            for (sp in splits) {
                val sf = File(sp)
                if (sf.exists()) totalBytes += sf.length()
            }

            val label = runCatching { pm.getApplicationLabel(appInfo).toString() }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
                ?: pkgName

            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }

            entries.add(
                InstalledAppEntry(
                    id = "android:$pkgName",
                    appName = label,
                    packageId = pkgName,
                    versionName = pkgInfo.versionName ?: "—",
                    versionCode = versionCode,
                    platform = AppPlatformTarget.ANDROID,
                    primaryPackagePath = basePath,
                    splitPackagePaths = splits,
                    totalSizeBytes = totalBytes,
                    isSystemApp = isSystem,
                    lastUpdatedMs = pkgInfo.lastUpdateTime,
                    canExtractDirectly = baseFile.canRead(),
                    isSelfApp = pkgName == context.packageName,
                    installLocationLabel = if (splits.isEmpty()) "Single APK" else "Split Bundle (${splits.size + 1} APKs)"
                )
            )
        }

        return entries.sortedBy { it.appName.lowercase() }
    }

    fun loadAppIcon(packageName: String): Drawable? {
        iconCache.get(packageName)?.let { return it }
        val loaded = runCatching {
            context.packageManager.getApplicationIcon(packageName)
        }.getOrNull()
        if (loaded != null) {
            iconCache.put(packageName, loaded)
        }
        return loaded
    }

    fun defaultExportDirectory(): Pair<File, Boolean> {
        @Suppress("DEPRECATION")
        val publicDownloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (publicDownloads != null) {
            val target = File(publicDownloads, "ByteLab_APKs")
            val writable = runCatching {
                if (!target.exists()) target.mkdirs()
                target.exists() && target.canWrite()
            }.getOrDefault(false)
            if (writable) return target to false
        }
        val appDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val fallback = File(appDir, "ByteLab_APKs").apply { mkdirs() }
        return fallback to true
    }

    override fun extractAppPackage(
        entry: InstalledAppEntry,
        destinationDir: File,
        forceBaseOnly: Boolean,
        onProgress: (Float) -> Unit
    ): Result<AppExtractionResult> = runCatching {
        destinationDir.mkdirs()
        val destCanonical = destinationDir.canonicalPath
        val outName = entry.suggestedExportFileName(forceBaseOnly = forceBaseOnly)
        val outFile = File(destinationDir, outName)
        require(outFile.canonicalPath.startsWith(destCanonical + File.separator)) {
            "Unsafe output filename."
        }
        val useSplitBundle = entry.hasSplitPackages && !forceBaseOnly
        var bytesWritten = 0L
        outFile.outputStream().use { fos ->
            bytesWritten = writeAppPackageToStream(
                entry = entry,
                outputStream = fos,
                forceBaseOnly = forceBaseOnly,
                onProgress = onProgress
            ).getOrThrow()
        }
        AppExtractionResult(
            appName = entry.appName,
            packageId = entry.packageId,
            outputPath = outFile.absolutePath,
            bytesWritten = bytesWritten,
            isSplitBundle = useSplitBundle,
            entryCount = if (useSplitBundle) entry.splitPackagePaths.size + 1 else 1
        )
    }

    fun extractToDefaultDownloads(
        entry: InstalledAppEntry,
        forceBaseOnly: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<AppExtractionResult> {
        val (dir, isFallback) = defaultExportDirectory()
        return extractAppPackage(entry, dir, forceBaseOnly, onProgress).map {
            it.copy(usedAppPrivateFallback = isFallback)
        }
    }

    fun exportToUri(
        entry: InstalledAppEntry,
        outputUri: Uri,
        forceBaseOnly: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<Long> = runCatching {
        val out = context.contentResolver.openOutputStream(outputUri)
            ?: throw IllegalStateException("Cannot open destination document for writing.")
        out.use { stream ->
            writeAppPackageToStream(entry, stream, forceBaseOnly, onProgress).getOrThrow()
        }
    }

    override fun writeAppPackageToStream(
        entry: InstalledAppEntry,
        outputStream: OutputStream,
        forceBaseOnly: Boolean,
        onProgress: (Float) -> Unit
    ): Result<Long> = runCatching {
        val baseFile = File(entry.primaryPackagePath)
        require(baseFile.exists() && baseFile.canRead()) {
            "Cannot read installed APK at ${entry.primaryPackagePath}"
        }
        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        val useSplitBundle = entry.hasSplitPackages && !forceBaseOnly

        if (!useSplitBundle) {
            val total = baseFile.length().coerceAtLeast(1L)
            var copied = 0L
            BufferedOutputStream(outputStream, STREAM_BUFFER_BYTES).use { bos ->
                FileInputStream(baseFile).use { fis ->
                    var read = fis.read(buffer)
                    while (read > 0) {
                        bos.write(buffer, 0, read)
                        copied += read
                        onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        read = fis.read(buffer)
                    }
                }
                bos.flush()
            }
            copied
        } else {
            val allFiles = buildList {
                add("base.apk" to baseFile)
                entry.splitPackagePaths.forEachIndexed { idx, path ->
                    val sf = File(path)
                    if (sf.exists() && sf.canRead()) {
                        val safeEntry = sf.name.ifBlank { "split_$idx.apk" }
                        add(safeEntry to sf)
                    }
                }
            }
            val totalBytes = allFiles.sumOf { it.second.length() }.coerceAtLeast(1L)
            var copied = 0L
            ZipOutputStream(BufferedOutputStream(outputStream, STREAM_BUFFER_BYTES)).use { zos ->
                // APKs are already ZIP-compressed internally; store without re-compressing for max speed & low CPU
                zos.setLevel(Deflater.NO_COMPRESSION)
                val seenNames = HashSet<String>()
                for ((rawName, file) in allFiles) {
                    val zipEntryName = if (seenNames.add(rawName)) rawName else "${seenNames.size}_$rawName"
                    zos.putNextEntry(ZipEntry(zipEntryName))
                    FileInputStream(file).use { fis ->
                        var read = fis.read(buffer)
                        while (read > 0) {
                            zos.write(buffer, 0, read)
                            copied += read
                            onProgress((copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                            read = fis.read(buffer)
                        }
                    }
                    zos.closeEntry()
                }
                zos.flush()
            }
            copied
        }
    }

    private fun getPackageInfoCompat(pm: PackageManager, packageName: String): PackageInfo {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(packageName, 0)
        }
    }

    companion object {
        private const val STREAM_BUFFER_BYTES = 64 * 1024
    }
}
