package com.example.desktop

import android.content.Context
import androidx.compose.ui.ImageComposeScene
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.nativecore.NativeBridge
import com.example.core.security.AndroidAssetThreatModuleSource
import com.example.core.security.MalwareAnalysisEngine
import com.example.core.security.ThreatDatabaseRepository
import com.example.core.updater.UpdateCheckState
import com.example.desktop.ui.ByteLabDesktopAccent
import com.example.desktop.ui.ByteLabDesktopTheme
import com.example.desktop.ui.DesktopExperimentalWorkbenchScreen
import com.example.desktop.ui.DesktopInspectorPane
import com.example.desktop.ui.DesktopInspectorState
import com.example.desktop.ui.DesktopMalwareAnalysisScreen
import com.example.desktop.ui.DesktopPreferences
import com.example.desktop.ui.DesktopSandboxScreen
import com.example.desktop.ui.DesktopSettingsScreen
import com.example.desktop.ui.DesktopWorkbenchScreen
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO

class DesktopUiStartupProbeTest {

    @Test
    fun probePreWindowStartupAndAssets() = runTest {
        System.setProperty("skiko.renderApi", "SOFTWARE")
        System.setProperty("sun.java2d.d3d", "false")
        System.setProperty("sun.java2d.noddraw", "true")

        val tempDir = Files.createTempDirectory("bytelab-probe").toFile()
        try {
            val ctx = Context(tempDir)
            val cache = CacheManager(File(ctx.cacheDir, "spill"))
            val resMgr = ResourceManager(ctx, cache)
            val corpusMgr = ReferenceCorpusManager(ctx)
            val engine = SourceReconstructionEngine(ctx, cache, resMgr, corpusMgr)
            assertNotNull(engine)

            val threatRepo = ThreatDatabaseRepository(AndroidAssetThreatModuleSource(ctx))
            val summaries = threatRepo.ensureIndexed(forceRebuild = true)
            val stats = threatRepo.getModuleStats()
            println("Threat DB indexed: ${stats.size} modules, ${summaries.size} entries")
            assertTrue("Expected threat DB modules", stats.isNotEmpty())
            assertTrue("Expected threat DB entries", summaries.isNotEmpty())

            val malware = MalwareAnalysisEngine(threatRepo)
            assertNotNull(malware)

            val snapshot = resMgr.refreshMemoryState()
            println("Memory snapshot: used=${snapshot.jvmUsedMb}MB max=${snapshot.jvmMaxMb}MB tier=${snapshot.tier}")

            // Load icon and fonts like Desktop main() does
            val loader = object {}.javaClass.classLoader
            val iconStream = loader.getResourceAsStream("icons/bytelab_logo_v2.png")
            assertNotNull("icons/bytelab_logo_v2.png missing", iconStream)
            iconStream!!.use {
                val img = ImageIO.read(it)
                assertNotNull("ImageIO failed to decode icon", img)
                println("Icon decoded: ${img.width}x${img.height}")
            }

            listOf(
                "fonts/space_grotesk.ttf",
                "fonts/inter.ttf",
                "fonts/jetbrains_mono.ttf",
                "fonts/fira_code.ttf",
                "fonts/roboto_mono.ttf",
                "fonts/source_code_pro.ttf"
            ).forEach { path ->
                val s = loader.getResourceAsStream(path)
                assertNotNull("Font missing: $path", s)
                println("Font found: $path (${s!!.use { it.readBytes().size }} bytes)")
            }

            println("NativeBridge available=${NativeBridge.isAvailable}")
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun probeRenderAllDesktopScreensWithSoftwareSkiko() {
        System.setProperty("skiko.renderApi", "SOFTWARE")
        System.setProperty("java.awt.headless", "true")

        val tempDir = Files.createTempDirectory("bytelab-render-probe").toFile()
        try {
            val ctx = Context(tempDir)
            val cache = CacheManager(File(ctx.cacheDir, "spill"))
            val resMgr = ResourceManager(ctx, cache)
            val snap = resMgr.refreshMemoryState()
            val sandboxMgr = DesktopSandboxManager(tempDir)
            val updater = DesktopGitHubUpdater(tempDir)
            val prefs = DesktopPreferences()
            // Render Experimental Workbench (default screen!)
            val expScene = ImageComposeScene(width = 1280, height = 840) {
                ByteLabDesktopTheme(darkTheme = true, accentColor = ByteLabDesktopAccent.CRIMSON_RED) {
                    DesktopExperimentalWorkbenchScreen(
                        recentProjects = emptyList(),
                        activeBundle = null,
                        memorySnapshot = snap,
                        progress = AnalysisProgress.Idle,
                        nativeCoreAvailable = false,
                        activeScanReport = null,
                        updateState = UpdateCheckState.Idle,
                        fileSizeUnit = "AUTO",
                        onOpenFileDialog = {},
                        onOpenDeviceExplorer = {},
                        onOpenDownloads = {},
                        onOpenDecompiler = {},
                        onOpenSearch = {},
                        onOpenMalwareAnalysis = {},
                        onOpenSandboxSecurity = {},
                        onOpenSettings = {},
                        onOpenCommandPalette = {},
                        onSelectRecentProject = {},
                        onDeleteRecentProject = {},
                        onClearCaches = {},
                        onRefreshTelemetry = {},
                        onOpenRuntimeModal = {},
                        onCancelAnalysis = {},
                        onDismissProgress = {},
                        onCheckUpdates = {},
                        onDownloadUpdate = {},
                        onCancelDownload = {},
                        onDismissUpdateBanner = {},
                        onOpenVerifiedFolder = {},
                        onOpenReleasePage = {}
                    )
                }
            }
            try {
                val img = expScene.render(nanoTime = 1_000_000L)
                println("Rendered Experimental Workbench: ${img.width}x${img.height}")
                assertTrue(img.width == 1280 && img.height == 840)
                val img2 = expScene.render(nanoTime = 33_000_000L)
                assertTrue(img2.width == 1280 && img2.height == 840)
            } finally {
                expScene.close()
            }

            // Render Classic Workbench
            val classicScene = ImageComposeScene(width = 1280, height = 840) {
                ByteLabDesktopTheme(darkTheme = false, accentColor = ByteLabDesktopAccent.CRIMSON_RED) {
                    DesktopWorkbenchScreen(
                        recentProjects = emptyList(),
                        activeBundle = null,
                        memorySnapshot = snap,
                        progress = AnalysisProgress.Idle,
                        nativeCoreAvailable = false,
                        darkTheme = false,
                        updateState = UpdateCheckState.Idle,
                        fileSizeUnit = "AUTO",
                        onToggleTheme = {},
                        onOpenFileDialog = {},
                        onOpenDeviceExplorer = {},
                        onOpenDownloads = {},
                        onOpenDecompiler = {},
                        onOpenSearch = {},
                        onOpenMalwareAnalysis = {},
                        onOpenSandboxSecurity = {},
                        onOpenSettings = {},
                        onSwitchToExperimentalUi = {},
                        onCheckUpdates = {},
                        onDownloadUpdate = {},
                        onCancelDownload = {},
                        onDismissUpdateBanner = {},
                        onOpenVerifiedFolder = {},
                        onOpenReleasePage = {},
                        onSelectRecentProject = {},
                        onDeleteRecentProject = {},
                        onExportActiveZip = {},
                        onClearCaches = {},
                        onSimulateTrim = {},
                        onRefreshTelemetry = {},
                        onOpenRuntimeModal = {},
                        onCancelAnalysis = {},
                        onDismissProgress = {}
                    )
                }
            }
            try {
                val img = classicScene.render(nanoTime = 1_000_000L)
                println("Rendered Classic Workbench: ${img.width}x${img.height}")
            } finally {
                classicScene.close()
            }

            // Render Malware Analysis
            val malwareScene = ImageComposeScene(width = 1280, height = 840) {
                ByteLabDesktopTheme(darkTheme = true, accentColor = ByteLabDesktopAccent.CRIMSON_RED) {
                    DesktopMalwareAnalysisScreen(
                        activeReport = null,
                        scanHistory = emptyList(),
                        isScanning = false,
                        hasActiveProject = false,
                        threatDbModules = emptyList(),
                        threatDbSummaries = emptyList(),
                        selectedThreatDetail = null,
                        initialTab = 0,
                        onBack = {},
                        onRescanActiveProject = {},
                        onSelectHistoryReport = {},
                        onDeleteHistoryReport = {},
                        onClearHistory = {},
                        onInspectRuleDetail = {},
                        onDismissRuleDetail = {},
                        onReloadDatabase = {},
                        onOpenSandbox = {}
                    )
                }
            }
            try {
                val img = malwareScene.render(nanoTime = 1_000_000L)
                println("Rendered Malware Analysis: ${img.width}x${img.height}")
            } finally {
                malwareScene.close()
            }

            // Render Sandbox Security
            val sandboxScene = ImageComposeScene(width = 1280, height = 840) {
                ByteLabDesktopTheme(darkTheme = true, accentColor = ByteLabDesktopAccent.CRIMSON_RED) {
                    DesktopSandboxScreen(
                        config = sandboxMgr.config.value,
                        auditLog = emptyList(),
                        lastInspection = null,
                        lastDynamicTrace = null,
                        onBack = {},
                        onUpdateConfig = {},
                        onInspectActiveSample = {},
                        onRunDisposableTrace = {},
                        onClearAuditLog = {}
                    )
                }
            }
            try {
                val img = sandboxScene.render(nanoTime = 1_000_000L)
                println("Rendered Sandbox Security: ${img.width}x${img.height}")
            } finally {
                sandboxScene.close()
            }

            // Render Settings
            val settingsScene = ImageComposeScene(width = 1280, height = 840) {
                ByteLabDesktopTheme(darkTheme = true, accentColor = ByteLabDesktopAccent.CRIMSON_RED) {
                    DesktopSettingsScreen(
                        prefs = prefs,
                        isDarkResolved = true,
                        sandboxConfig = sandboxMgr.config.value,
                        sandboxAuditCount = 0,
                        threatDbModules = emptyList(),
                        threatDbRuleCount = 44,
                        updateSettings = updater.settings.value,
                        updateState = updater.state.value,
                        updateHistory = emptyList(),
                        onBack = {},
                        onUpdatePrefs = {},
                        onUpdateSandboxConfig = {},
                        onOpenMalwareAnalysis = {},
                        onOpenSandboxSecurity = {},
                        onOpenRuntimeModal = {},
                        onClearCaches = {},
                        onReloadThreatDb = {},
                        onUpdateUpdateSettings = {},
                        onCheckUpdates = {},
                        onDownloadUpdate = {},
                        onCancelUpdateDownload = {},
                        onDismissUpdateBanner = {},
                        onOpenVerifiedFolder = {},
                        onOpenReleasePage = {},
                        onOpenRepositoryUrl = {}
                    )
                }
            }
            try {
                val img = settingsScene.render(nanoTime = 1_000_000L)
                println("Rendered Settings: ${img.width}x${img.height}")
            } finally {
                settingsScene.close()
            }

            // Render Compact + Glassmorphism Workbench & Inspector Multi-Tab
            val compactGlassScene = ImageComposeScene(width = 1280, height = 840) {
                ByteLabDesktopTheme(
                    darkTheme = true,
                    accentColor = ByteLabDesktopAccent.CRIMSON_RED,
                    compactDensity = true,
                    glassmorphismEnabled = true
                ) {
                    DesktopExperimentalWorkbenchScreen(
                        recentProjects = emptyList(),
                        activeBundle = null,
                        memorySnapshot = snap,
                        progress = AnalysisProgress.Idle,
                        nativeCoreAvailable = false,
                        activeScanReport = null,
                        updateState = UpdateCheckState.Idle,
                        fileSizeUnit = "AUTO",
                        onOpenFileDialog = {},
                        onOpenDeviceExplorer = {},
                        onOpenDownloads = {},
                        onOpenDecompiler = {},
                        onOpenSearch = {},
                        onOpenMalwareAnalysis = {},
                        onOpenSandboxSecurity = {},
                        onOpenSettings = {},
                        onOpenCommandPalette = {},
                        onSelectRecentProject = {},
                        onDeleteRecentProject = {},
                        onClearCaches = {},
                        onRefreshTelemetry = {},
                        onOpenRuntimeModal = {},
                        onCancelAnalysis = {},
                        onDismissProgress = {},
                        onCheckUpdates = {},
                        onDownloadUpdate = {},
                        onCancelDownload = {},
                        onDismissUpdateBanner = {},
                        onOpenVerifiedFolder = {},
                        onOpenReleasePage = {},
                        onToggleCompactDensity = {}
                    )
                }
            }
            try {
                val img = compactGlassScene.render(nanoTime = 1_000_000L)
                println("Rendered Compact Glass Workbench: ${img.width}x${img.height}")
            } finally {
                compactGlassScene.close()
            }

            val tabNode = ReconstructedNode(
                projectId = "desk1",
                virtualPath = "src/Sample.kt",
                rawArchivePath = null,
                displayName = "Sample.kt",
                parentPath = "src",
                kind = NodeKind.DEX_CLASS,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                recommendedBackend = BackendType.KOTLIN,
                sizeBytes = 256L,
                confidence = 0.9f,
                isFrameworkGenerated = false
            )
            val tabOut = ReconstructionOutput(
                backend = BackendType.KOTLIN,
                title = "Sample.kt",
                virtualPath = "src/Sample.kt",
                content = "fun main() { println(\"ByteLab\") }",
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                confidence = 0.9f,
                availableBackends = listOf(BackendType.KOTLIN, BackendType.JAVA)
            )
            val tabState = DesktopInspectorState(node = tabNode, output = tabOut, activeBackend = BackendType.KOTLIN)
            val inspectorScene = ImageComposeScene(width = 1024, height = 720) {
                ByteLabDesktopTheme(darkTheme = true, accentColor = ByteLabDesktopAccent.CRIMSON_RED) {
                    DesktopInspectorPane(
                        state = tabState,
                        openTabs = listOf(tabState),
                        onSelectTab = {},
                        onCloseTab = {},
                        zenMode = false,
                        onZenModeChanged = {},
                        onSelectBackend = {},
                        onSaveOutputAs = {},
                        onStatusMessage = {}
                    )
                }
            }
            try {
                val img = inspectorScene.render(nanoTime = 1_000_000L)
                println("Rendered Desktop Inspector Multi-Tab: ${img.width}x${img.height}")
            } finally {
                inspectorScene.close()
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
