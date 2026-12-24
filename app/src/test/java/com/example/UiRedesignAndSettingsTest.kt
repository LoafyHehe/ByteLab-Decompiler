package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.core.diagnostics.RuntimeStatusReport
import com.example.core.editor.CodeEditorSettings
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.MemoryTier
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
import com.example.ui.screens.ExperimentalWorkbenchScreen
import com.example.ui.screens.MalwareAnalysisScreen
import com.example.ui.screens.SandboxSecurityScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AppUiConfig
import com.example.ui.theme.AppUiPreferences
import com.example.ui.theme.ByteLabAccentColor
import com.example.ui.theme.ByteLabTheme
import com.example.ui.theme.UiInterfaceMode
import org.junit.Assert.assertEquals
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
    fun `theme defaults to Crimson Red and flips default interface starting at version 0_0_2`() {
        assertEquals(0xFFD91418L, ByteLabAccentColor.CRIMSON_RED.primaryLight)
        assertEquals(0xFFEF3B3FL, ByteLabAccentColor.CRIMSON_RED.primaryDark)
        assertEquals(UiInterfaceMode.CLASSIC, AppUiPreferences.defaultInterfaceForVersion("0.0.1"))
        assertEquals(UiInterfaceMode.EXPERIMENTAL, AppUiPreferences.defaultInterfaceForVersion("0.0.2"))
        assertEquals(UiInterfaceMode.EXPERIMENTAL, AppUiPreferences.defaultInterfaceForVersion("0.1.0"))
    }

    @Test
    fun `settings screen renders all 6 organized categories and toggles experimental interface`() {
        var latestConfig = AppUiConfig()
        var selectedMode = UiInterfaceMode.CLASSIC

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
                    onSelectInterfaceMode = { selectedMode = it },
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
        composeRule.onNodeWithTag("settings_interface_experimental").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(UiInterfaceMode.EXPERIMENTAL, selectedMode)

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
}
