package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.core.engine.apps.AndroidInstalledAppProvider
import com.example.core.engine.apps.AppPlatformTarget
import com.example.core.engine.apps.InstalledAppEntry
import com.example.core.engine.apps.PlatformInstalledAppAdapters
import com.example.ui.screens.InstalledAppFilter
import com.example.ui.screens.InstalledAppSort
import com.example.ui.screens.InstalledAppsScreen
import com.example.ui.screens.InstalledAppsUiState
import com.example.ui.theme.ByteLabTheme
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class InstalledAppsTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var ctx: Context
    private lateinit var tempDir: File

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        tempDir = File(ctx.cacheDir, "bytelab_apps_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun suggestedFileNameSanitizesAndRespectsSplitAndBaseOnly() {
        val single = InstalledAppEntry(
            id = "android:com.example.demo",
            appName = "My Cool/App:*?",
            packageId = "com.example.demo",
            versionName = "1.2.3+beta",
            versionCode = 12,
            platform = AppPlatformTarget.ANDROID,
            primaryPackagePath = "/tmp/base.apk"
        )
        assertEquals("apk", single.exportExtension)
        assertEquals("My_Cool_App_1.2.3_beta.apk", single.suggestedExportFileName())

        val split = single.copy(
            splitPackagePaths = listOf("/tmp/split_config.arm64_v8a.apk", "/tmp/split_config.en.apk")
        )
        assertTrue(split.hasSplitPackages)
        assertEquals("apks", split.exportExtension)
        assertTrue(split.suggestedExportFileName().endsWith(".apks"))
        assertTrue(split.suggestedExportFileName(forceBaseOnly = true).endsWith(".apk"))

        val ios = single.copy(platform = AppPlatformTarget.IOS, splitPackagePaths = emptyList())
        assertEquals("ipa", ios.exportExtension)
    }

    @Test
    fun crossPlatformAdaptersReportHonestCapabilitiesAndSandboxLimits() {
        assertTrue(AppPlatformTarget.ANDROID.supportsDirectListing)
        assertTrue(AppPlatformTarget.ANDROID.supportsDirectExtraction)
        assertTrue(AppPlatformTarget.WINDOWS.supportsDirectListing)
        assertTrue(AppPlatformTarget.WINDOWS.supportsDirectExtraction)
        assertTrue(AppPlatformTarget.MACOS.supportsDirectListing)
        assertTrue(AppPlatformTarget.MACOS.supportsDirectExtraction)
        assertFalse(AppPlatformTarget.IOS.supportsDirectListing)
        assertFalse(AppPlatformTarget.IOS.supportsDirectExtraction)
        assertTrue(AppPlatformTarget.IOS.limitationNote.contains("sandbox", ignoreCase = true))
        assertEquals(4, PlatformInstalledAppAdapters.allTargets.size)
        assertTrue(PlatformInstalledAppAdapters.currentHostSummary(AppPlatformTarget.ANDROID).contains("Android"))
    }

    @Test
    fun providerExtractsSingleApkExactBytesAndSplitBundleZip() {
        val baseBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3, 4, 5, 6, 7, 8)
        val split1Bytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 9, 10, 11, 12)
        val split2Bytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 13, 14, 15, 16)

        val srcDir = File(tempDir, "src").apply { mkdirs() }
        val baseApk = File(srcDir, "base.apk").apply { writeBytes(baseBytes) }
        val splitArm = File(srcDir, "split_config.arm64_v8a.apk").apply { writeBytes(split1Bytes) }
        val splitEn = File(srcDir, "split_config.en.apk").apply { writeBytes(split2Bytes) }
        val outDir = File(tempDir, "out").apply { mkdirs() }

        val provider = AndroidInstalledAppProvider(ctx)

        val singleEntry = InstalledAppEntry(
            id = "android:com.demo.single",
            appName = "SingleDemo",
            packageId = "com.demo.single",
            versionName = "2.0",
            versionCode = 20,
            platform = AppPlatformTarget.ANDROID,
            primaryPackagePath = baseApk.absolutePath,
            totalSizeBytes = baseBytes.size.toLong()
        )
        val singleResult = provider.extractAppPackage(singleEntry, outDir).getOrThrow()
        assertFalse(singleResult.isSplitBundle)
        assertEquals(1, singleResult.entryCount)
        assertArrayEquals(baseBytes, File(singleResult.outputPath).readBytes())

        val splitEntry = singleEntry.copy(
            id = "android:com.demo.split",
            appName = "SplitDemo",
            packageId = "com.demo.split",
            splitPackagePaths = listOf(splitArm.absolutePath, splitEn.absolutePath),
            totalSizeBytes = (baseBytes.size + split1Bytes.size + split2Bytes.size).toLong()
        )
        val splitResult = provider.extractAppPackage(splitEntry, outDir).getOrThrow()
        assertTrue(splitResult.isSplitBundle)
        assertEquals(3, splitResult.entryCount)
        ZipFile(splitResult.outputPath).use { zf ->
            assertArrayEquals(baseBytes, zf.getInputStream(zf.getEntry("base.apk")).readBytes())
            assertArrayEquals(split1Bytes, zf.getInputStream(zf.getEntry("split_config.arm64_v8a.apk")).readBytes())
            assertArrayEquals(split2Bytes, zf.getInputStream(zf.getEntry("split_config.en.apk")).readBytes())
        }

        // forceBaseOnly should extract only base.apk even for split apps
        val baseOnlyResult = provider.extractAppPackage(splitEntry, outDir, forceBaseOnly = true).getOrThrow()
        assertFalse(baseOnlyResult.isSplitBundle)
        assertEquals(1, baseOnlyResult.entryCount)
        assertTrue(baseOnlyResult.outputPath.endsWith(".apk"))
        assertArrayEquals(baseBytes, File(baseOnlyResult.outputPath).readBytes())
    }

    @Test
    fun installedAppsUiFiltersSearchesOpensPlatformsAndTriggersActions() {
        val sampleApps = listOf(
            InstalledAppEntry(
                id = "android:com.alpha.app",
                appName = "Alpha Notes",
                packageId = "com.alpha.app",
                versionName = "1.0.0",
                versionCode = 1,
                platform = AppPlatformTarget.ANDROID,
                primaryPackagePath = "/data/app/alpha/base.apk",
                totalSizeBytes = 2_000_000L,
                isSystemApp = false
            ),
            InstalledAppEntry(
                id = "android:com.beta.split",
                appName = "Beta Camera",
                packageId = "com.beta.split",
                versionName = "3.2.1",
                versionCode = 32,
                platform = AppPlatformTarget.ANDROID,
                primaryPackagePath = "/data/app/beta/base.apk",
                splitPackagePaths = listOf("/data/app/beta/split_arm64.apk"),
                totalSizeBytes = 15_000_000L,
                isSystemApp = false
            ),
            InstalledAppEntry(
                id = "android:com.android.sys",
                appName = "System Core",
                packageId = "com.android.sys",
                versionName = "16",
                versionCode = 36,
                platform = AppPlatformTarget.ANDROID,
                primaryPackagePath = "/system/app/sys.apk",
                totalSizeBytes = 5_000_000L,
                isSystemApp = true
            )
        )

        var selectedFilter = InstalledAppFilter.USER_ONLY
        var query = ""
        var decompiledPkg = ""
        var extractedPkg = ""

        val initialState = InstalledAppsUiState(
            apps = sampleApps,
            filter = selectedFilter,
            sortMode = InstalledAppSort.NAME
        )
        assertEquals(2, initialState.visibleApps.size)
        assertEquals(1, initialState.copy(filter = InstalledAppFilter.SPLIT_ONLY).visibleApps.size)
        assertEquals(3, initialState.copy(filter = InstalledAppFilter.ALL).visibleApps.size)

        composeRule.setContent {
            ByteLabTheme {
                InstalledAppsScreen(
                    state = initialState,
                    fileSizeUnit = "AUTO",
                    loadIcon = { null },
                    onBack = {},
                    onRefresh = {},
                    onSearchChanged = { query = it },
                    onFilterSelected = { selectedFilter = it },
                    onSortSelected = {},
                    onDecompileApp = { decompiledPkg = it.packageId },
                    onExtractApp = { entry, _ -> extractedPkg = entry.packageId },
                    onSaveAppAs = { _, _ -> },
                    onImportIpaFallback = {}
                )
            }
        }

        composeRule.onNodeWithTag("installed_app_row_com.alpha.app").assertIsDisplayed()
        composeRule.onNodeWithTag("installed_app_row_com.beta.split").assertIsDisplayed()
        composeRule.onNodeWithTag("extract_app_com.alpha.app").performClick()
        assertEquals("com.alpha.app", extractedPkg)

        composeRule.onNodeWithTag("installed_app_row_com.beta.split").performClick()
        assertEquals("com.beta.split", decompiledPkg)

        composeRule.onNodeWithTag("apps_filter_split_only").performClick()
        assertEquals(InstalledAppFilter.SPLIT_ONLY, selectedFilter)

        composeRule.onNodeWithTag("apps_search_input").performTextInput("beta")
        assertTrue(query.contains("beta"))

        // Open cross-platform support dialog and verify Windows/macOS/iOS entries are displayed
        composeRule.onNodeWithTag("apps_platforms_button").performClick()
        composeRule.onNodeWithText("Cross-Platform App Discovery").assertIsDisplayed()
        composeRule.onNodeWithText("Windows (.exe / .dll / .msix)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("macOS (.app / Mach-O)").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("iOS / iPadOS (.ipa / .app)").performScrollTo().assertIsDisplayed()
    }
}
