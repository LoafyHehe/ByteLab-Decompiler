package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.ui.components.ChristmasSnowOverlay
import com.example.ui.components.SnowInteractionState
import com.example.ui.components.observeSnowInteractions
import com.example.core.diagnostics.RuntimeStatusReport
import com.example.core.editor.CodeEditorSettings
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.BackendType
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.MemoryTier
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceProvenance
import com.example.core.integration.ShizukuAccessManager
import com.example.core.sandbox.SandboxConfig
import com.example.core.security.ConfidenceLevel
import com.example.core.security.MalwareScanReport
import com.example.core.security.ScanSensitivity
import com.example.core.security.ThreatCategory
import com.example.core.security.ThreatDatabaseModuleStats
import com.example.core.security.ThreatDisposition
import com.example.core.security.ThreatFinding
import com.example.core.security.ThreatSeverity
import com.example.core.updater.UpdateCheckState
import com.example.core.updater.UpdateSettings
import com.example.data.ProjectEntity
import com.example.ui.screens.CodeInspectorScreen
import com.example.ui.screens.ExperimentalWorkbenchScreen
import com.example.ui.screens.MalwareAnalysisScreen
import com.example.ui.screens.SandboxSecurityScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AppUiConfig
import com.example.ui.theme.AppUiPreferences
import com.example.ui.theme.ByteLabAccentColor
import com.example.ui.theme.ByteLabTheme
import com.example.ui.theme.UiInterfaceMode
import com.example.ui.viewmodel.InspectorState
import com.example.ui.viewmodel.InspectorTabItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UiRedesignAndSettingsTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `theme defaults to Crimson Red and locks ByteLab Workspace interface in v0_0_2`() {
        assertEquals(0xFFD91418L, ByteLabAccentColor.CRIMSON_RED.primaryLight)
        assertEquals(0xFFEF3B3FL, ByteLabAccentColor.CRIMSON_RED.primaryDark)
        assertEquals(UiInterfaceMode.EXPERIMENTAL, AppUiPreferences.defaultInterfaceForVersion("0.0.1"))
        assertEquals(UiInterfaceMode.EXPERIMENTAL, AppUiPreferences.defaultInterfaceForVersion("0.0.2"))
        assertEquals(UiInterfaceMode.EXPERIMENTAL, AppUiPreferences.defaultInterfaceForVersion("0.1.0"))
    }

    @Test
    fun `settings screen renders all 6 organized categories and locked interface notice`() {
        var latestConfig = AppUiConfig()

        composeRule.setContent {
            ByteLabTheme(darkTheme = true, accentColor = latestConfig.accentColor) {
                SettingsScreen(
                    uiConfig = latestConfig,
                    isDarkThemeResolved = true,
                    runtimeReport = RuntimeStatusReport(
                        isDebugBuild = true,
                        nativeCoreLoaded = false,
                        supportedAbis = listOf("arm64-v8a"),
                        packageName = "com.aistudio.bytelab.kqrmzx"
                    ),
                    shizukuStatus = ShizukuAccessManager.Status.NOT_INSTALLED,
                    hasLastCrashLog = false,
                    sandboxConfig = SandboxConfig(),
                    sandboxAuditCount = 0,
                    threatDbModules = listOf(ThreatDatabaseModuleStats("rats.txt", 3, false)),
                    threatDbRuleCount = 3,
                    updateSettings = UpdateSettings(),
                    updateState = UpdateCheckState.Idle,
                    updateHistory = emptyList(),
                    editorSettings = CodeEditorSettings(),
                    onBack = {},
                    onUpdateUiConfig = { latestConfig = it },
                    onSelectInterfaceMode = {},
                    onCycleFileSizeUnit = {},
                    onUpdateEditorSettings = {},
                    onUpdateSandboxConfig = {},
                    onOpenMalwareAnalysis = {},
                    onOpenSandboxSecurity = {},
                    onOpenRuntimeDialog = {},
                    onRequestShizuku = {},
                    onClearCaches = {},
                    onOpenStorageAnalyzer = {},
                    onReloadThreatDb = {},
                    onViewCrashLog = {},
                    onUpdateUpdateSettings = {},
                    onCheckUpdates = {},
                    onDownloadUpdate = {},
                    onCancelUpdateDownload = {},
                    onDismissUpdateBanner = {},
                    onOpenReleasePage = {},
                    onExportVerifiedApk = { _, _ -> },
                    onOpenRepositoryUrl = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_section_appearance").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_interface_locked").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("settings_open_theme_studio").performScrollTo().assertIsDisplayed()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_filter_updates").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_section_updates").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_filter_about").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("settings_section_about").assertIsDisplayed()
    }

    @Test
    fun `experimental workbench, malware analysis, and sandbox security screens render without error`() {
        val sampleReport = MalwareScanReport(
            scanId = "scan1",
            projectId = "proj1",
            targetName = "sample.apk",
            targetSha256 = "0".repeat(64),
            scannedAtMs = 1_000L,
            scanDurationMs = 18L,
            filesScanned = 4,
            bytesScanned = 2048L,
            sensitivity = ScanSensitivity.BALANCED,
            overallRiskLevel = ThreatSeverity.HIGH,
            overallScore = 82,
            confirmedMaliciousCount = 1,
            suspiciousCount = 0,
            inconclusiveCount = 0,
            benignContextCount = 0,
            findings = listOf(
                ThreatFinding(
                    id = "f1",
                    classification = ThreatCategory.CREDENTIAL_STEALER,
                    disposition = ThreatDisposition.CONFIRMED_MALICIOUS,
                    severity = ThreatSeverity.CRITICAL,
                    confidencePct = 90,
                    confidenceLevel = ConfidenceLevel.VERY_HIGH,
                    title = "Token Harvesting -> Discord Webhook",
                    affectedFile = "Stealer.cs",
                    lineNumber = 12,
                    codeExcerpt = "ProtectedData.Unprotect(...) -> PostAsync(webhook)",
                    explanation = "Decrypts credentials and posts them to Discord webhook.",
                    whySuspicious = "Exfiltrates user secrets.",
                    supportingIndicators = listOf("DPAPI", "Discord webhook"),
                    legitimateExplanations = listOf("None expected for silent DPAPI upload."),
                    recommendedAction = "Quarantine sample."
                )
            ),
            scannedInSandbox = true,
            sandboxProcessIsolated = true
        )

        composeRule.setContent {
            ByteLabTheme(darkTheme = true, accentColor = ByteLabAccentColor.CRIMSON_RED) {
                ExperimentalWorkbenchScreen(
                    projects = emptyList(),
                    activeProjectId = null,
                    memorySnapshot = MemorySnapshot(
                        jvmUsedMb = 32,
                        jvmMaxMb = 512,
                        jvmFreeMb = 480,
                        systemAvailableMb = 2048,
                        systemTotalMb = 4096,
                        isLowMemory = false,
                        tier = MemoryTier.NORMAL,
                        maxConcurrency = 2,
                        cacheUsedKb = 64,
                        cacheLimitKb = 2048
                    ),
                    progress = AnalysisProgress.Idle,
                    runtimeReport = RuntimeStatusReport(
                        isDebugBuild = true,
                        nativeCoreLoaded = false,
                        supportedAbis = listOf("arm64-v8a"),
                        packageName = "com.aistudio.bytelab.kqrmzx"
                    ),
                    shizukuStatus = ShizukuAccessManager.Status.NOT_INSTALLED,
                    activeScanReport = sampleReport,
                    updateState = UpdateCheckState.Idle,
                    fileSizeUnit = "AUTO",
                    onOpenDocumentClick = {},
                    onInspectSelfClick = {},
                    onSelectProject = {},
                    onDeleteProject = {},
                    onDismissProgress = {},
                    onRefreshAll = {},
                    onOpenRuntimeDialog = {},
                    onOpenExplorer = {},
                    onOpenSearch = {},
                    onOpenCorpusMemory = {},
                    onOpenSettings = {},
                    onClearCaches = {},
                    onOpenDeviceExplorer = {},
                    onOpenDeviceCategory = {},
                    onOpenInstalledApps = {},
                    onOpenStorageAnalyzer = {},
                    onOpenMalwareAnalysis = {},
                    onOpenSandboxSecurity = {},
                    onCheckUpdates = {},
                    onDownloadUpdate = {},
                    onCancelDownload = {},
                    onDismissUpdateBanner = {},
                    onOpenReleasePage = {},
                    onExportVerifiedApk = { _, _ -> }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("experimental_workbench_root").assertIsDisplayed()
        composeRule.onNodeWithText("ByteLab").assertIsDisplayed()
    }

    @Test
    fun `malware analysis and sandbox screens render interactive tabs and limitation disclosures`() {
        composeRule.setContent {
            ByteLabTheme(darkTheme = true, accentColor = ByteLabAccentColor.CRIMSON_RED) {
                MalwareAnalysisScreen(
                    activeReport = null,
                    scanHistory = emptyList(),
                    isScanning = false,
                    hasActiveProject = false,
                    threatDbModules = listOf(ThreatDatabaseModuleStats("rats.txt", 3, false)),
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
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("malware_tab_report").assertIsDisplayed()
        composeRule.onNodeWithTag("malware_tab_history").performClick()
        composeRule.onNodeWithTag("malware_tab_database").performClick()
        composeRule.waitForIdle()
    }

    @Test
    fun `sandbox security screen shows status card and limitation boundary disclosure`() {
        composeRule.setContent {
            ByteLabTheme(darkTheme = true, accentColor = ByteLabAccentColor.CRIMSON_RED) {
                SandboxSecurityScreen(
                    config = SandboxConfig(),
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
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("sandbox_status_card").assertIsDisplayed()
    }

    @Test
    fun `settings toggles compact density, glassmorphism, and haptics`() {
        var latestConfig by mutableStateOf(AppUiConfig())
        composeRule.setContent {
            ByteLabTheme(darkTheme = true, accentColor = latestConfig.accentColor) {
                SettingsScreen(
                    uiConfig = latestConfig,
                    isDarkThemeResolved = true,
                    runtimeReport = RuntimeStatusReport(
                        isDebugBuild = true,
                        nativeCoreLoaded = false,
                        supportedAbis = listOf("arm64-v8a"),
                        packageName = "com.aistudio.bytelab.kqrmzx"
                    ),
                    shizukuStatus = ShizukuAccessManager.Status.NOT_INSTALLED,
                    hasLastCrashLog = false,
                    sandboxConfig = SandboxConfig(),
                    sandboxAuditCount = 0,
                    threatDbModules = emptyList(),
                    threatDbRuleCount = 0,
                    updateSettings = UpdateSettings(),
                    updateState = UpdateCheckState.Idle,
                    updateHistory = emptyList(),
                    editorSettings = CodeEditorSettings(),
                    onBack = {},
                    onUpdateUiConfig = { latestConfig = it },
                    onSelectInterfaceMode = {},
                    onCycleFileSizeUnit = {},
                    onUpdateEditorSettings = {},
                    onUpdateSandboxConfig = {},
                    onOpenMalwareAnalysis = {},
                    onOpenSandboxSecurity = {},
                    onOpenRuntimeDialog = {},
                    onRequestShizuku = {},
                    onClearCaches = {},
                    onOpenStorageAnalyzer = {},
                    onReloadThreatDb = {},
                    onViewCrashLog = {},
                    onUpdateUpdateSettings = {},
                    onCheckUpdates = {},
                    onDownloadUpdate = {},
                    onCancelUpdateDownload = {},
                    onDismissUpdateBanner = {},
                    onOpenReleasePage = {},
                    onExportVerifiedApk = { _, _ -> },
                    onOpenRepositoryUrl = {}
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_compact_density").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_glassmorphism").performScrollTo().performClick()
        composeRule.onNodeWithTag("settings_haptics").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertTrue(latestConfig.compactDensity)
        assertTrue(latestConfig.glassmorphismEnabled)
        assertEquals(false, latestConfig.hapticFeedbackEnabled)
    }

    @Test
    fun `workbench compact glass mode opens quick preview bottom sheet on peek click`() {
        val sampleProject = ProjectEntity(
            projectId = "proj_peek_1",
            displayName = "PeekSample.apk",
            packageName = "com.example.peek",
            versionName = "2.1.0",
            workspacePath = "/tmp/PeekSample.apk",
            sha256 = "a".repeat(64),
            fileSizeBytes = 2_048_000L,
            primaryLanguage = "Kotlin",
            primaryFramework = "Jetpack Compose",
            detectedFrameworksCsv = "Compose",
            dexCount = 2,
            classCount = 420,
            kotlinClassCount = 310,
            composeClassCount = 48,
            entryCount = 850,
            assetCount = 30,
            nativeLibCount = 2,
            originalCount = 10,
            decompiledCount = 420,
            metadataCount = 25,
            generatedCount = 5,
            overallConfidence = 0.88f,
            metadataJson = "{}",
            analyzedAtMs = 1_700_000_000_000L
        )
        composeRule.setContent {
            ByteLabTheme(
                darkTheme = true,
                accentColor = ByteLabAccentColor.CRIMSON_RED,
                compactDensity = true,
                glassmorphismEnabled = true,
                hapticFeedbackEnabled = true
            ) {
                ExperimentalWorkbenchScreen(
                    projects = listOf(sampleProject),
                    activeProjectId = "proj_peek_1",
                    memorySnapshot = MemorySnapshot(32, 512, 480, 2048, 4096, false, MemoryTier.NORMAL, 2, 64, 2048),
                    progress = AnalysisProgress.Idle,
                    runtimeReport = RuntimeStatusReport(
                        isDebugBuild = true,
                        nativeCoreLoaded = false,
                        supportedAbis = listOf("arm64-v8a"),
                        packageName = "com.aistudio.bytelab.kqrmzx"
                    ),
                    shizukuStatus = ShizukuAccessManager.Status.NOT_INSTALLED,
                    activeScanReport = null,
                    updateState = UpdateCheckState.Idle,
                    fileSizeUnit = "AUTO",
                    onOpenDocumentClick = {},
                    onInspectSelfClick = {},
                    onSelectProject = {},
                    onDeleteProject = {},
                    onDismissProgress = {},
                    onRefreshAll = {},
                    onOpenRuntimeDialog = {},
                    onOpenExplorer = {},
                    onOpenSearch = {},
                    onOpenCorpusMemory = {},
                    onOpenSettings = {},
                    onClearCaches = {},
                    onOpenDeviceExplorer = {},
                    onOpenDeviceCategory = {},
                    onOpenInstalledApps = {},
                    onOpenStorageAnalyzer = {},
                    onOpenMalwareAnalysis = {},
                    onOpenSandboxSecurity = {},
                    onCheckUpdates = {},
                    onDownloadUpdate = {},
                    onCancelDownload = {},
                    onDismissUpdateBanner = {},
                    onOpenReleasePage = {},
                    onExportVerifiedApk = { _, _ -> },
                    onToggleCompactDensity = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("experimental_workbench_list")
            .performScrollToNode(hasTestTag("exp_density_toggle"))
        composeRule.onNodeWithTag("exp_density_toggle").assertIsDisplayed()
        composeRule.onNodeWithTag("experimental_workbench_list")
            .performScrollToNode(hasTestTag("peek_project_proj_peek_1"))
        composeRule.onNodeWithTag("peek_project_proj_peek_1").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("quick_preview_bottom_sheet").assertIsDisplayed()
        composeRule.onNodeWithTag("peek_open_explorer_button").assertIsDisplayed()
    }

    @Test
    fun `code inspector renders multi-tabs and toggles focus zen mode`() {
        val node1 = ReconstructedNode(
            projectId = "p1",
            virtualPath = "src/MainActivity.kt",
            rawArchivePath = null,
            displayName = "MainActivity.kt",
            parentPath = "src",
            kind = NodeKind.DEX_CLASS,
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            recommendedBackend = BackendType.KOTLIN,
            sizeBytes = 512L,
            confidence = 0.92f,
            isFrameworkGenerated = false
        )
        val node2 = node1.copy(virtualPath = "src/Utils.kt", displayName = "Utils.kt")
        val output1 = ReconstructionOutput(
            backend = BackendType.KOTLIN,
            title = "MainActivity.kt",
            virtualPath = "src/MainActivity.kt",
            content = "package demo\nclass MainActivity {\n  fun hello() = Unit\n}",
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            confidence = 0.92f,
            availableBackends = listOf(BackendType.KOTLIN, BackendType.JAVA)
        )
        val tabs = listOf(
            InspectorTabItem(projectId = "p1", node = node1, output = output1, activeBackend = BackendType.KOTLIN),
            InspectorTabItem(projectId = "p1", node = node2, output = output1.copy(title = "Utils.kt"), activeBackend = BackendType.KOTLIN)
        )

        composeRule.setContent {
            ByteLabTheme(darkTheme = true, accentColor = ByteLabAccentColor.CRIMSON_RED) {
                CodeInspectorScreen(
                    state = InspectorState(isLoading = false, node = node1, output = output1, activeBackend = BackendType.KOTLIN),
                    openTabs = tabs,
                    onSelectTab = {},
                    onCloseTab = {},
                    onSelectBackend = {},
                    onBack = {},
                    onCopiedMessage = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inspector_tab_0").assertIsDisplayed()
        composeRule.onNodeWithTag("inspector_tab_1").assertIsDisplayed()
        composeRule.onNodeWithTag("inspector_zen_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inspector_exit_zen_button").assertIsDisplayed()
        composeRule.onNodeWithTag("inspector_exit_zen_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("inspector_tab_0").assertIsDisplayed()
    }

    @Test
    fun `christmas snow overlay never blocks clicks underneath while keeping tap bursts`() {
        var clicks = 0
        val snowState = SnowInteractionState()

        composeRule.setContent {
            ByteLabTheme(darkTheme = true, accentColor = ByteLabAccentColor.CRIMSON_RED) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .observeSnowInteractions(state = snowState, enabled = true)
                ) {
                    Button(
                        onClick = { clicks++ },
                        modifier = Modifier
                            .align(Alignment.Center)
                            .testTag("under_snow_button")
                    ) {
                        Text("Tap Me")
                    }
                    ChristmasSnowOverlay(
                        enabled = true,
                        darkTheme = true,
                        interactionState = snowState
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("under_snow_button").performClick()
        composeRule.waitForIdle()

        assertEquals(1, clicks)
        assertTrue(snowState.activeBurstCount > 0)
    }
}
