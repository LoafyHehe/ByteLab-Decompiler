package com.example.desktop.ui

import com.example.core.engine.BackendType
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.CustomThemePreset
import com.example.core.engine.HolidayThemePolicy
import com.example.core.security.ScanSensitivity
import kotlinx.serialization.Serializable

const val DESKTOP_APP_VERSION = "0.0.3"

enum class DesktopScreen {
    WORKBENCH,
    DEVICE_EXPLORER,
    DECOMPILER,
    SEARCH,
    MALWARE_ANALYSIS,
    SANDBOX_SECURITY,
    PROMPT_COMPACTOR,
    CODE_CONSOLE,
    DEVTOOLS_INSPECTOR,
    VM_MANAGER,
    DIFF_VIEWER,
    CALL_GRAPH,
    GAME_ASSETS,
    BATCH_QUEUE,
    PROJECT_TOOLS,
    APK_REPACK,
    THEME_PRESETS,
    SETTINGS
}

@Serializable
enum class DesktopUiMode(val label: String, val subtitle: String) {
    CLASSIC("Classic Interface", "Traditional multi-tab file explorer and workbench layout"),
    EXPERIMENTAL("New Interface (Experimental)", "Modern rounded reverse-engineering workspace with floating dock")
}

@Serializable
enum class DesktopThemeMode(val label: String) {
    DARK("Obsidian Dark"),
    LIGHT("Crisp Light"),
    SYSTEM("Follow System")
}

@Serializable
enum class ByteLabDesktopAccent(
    val label: String,
    val primaryLight: Long,
    val primaryDark: Long,
    val heroStartDark: Long,
    val heroEndDark: Long,
    val heroStartLight: Long,
    val heroEndLight: Long,
    val containerLight: Long,
    val containerDark: Long
) {
    CRIMSON_RED(
        label = "ByteLab Red (Default)",
        primaryLight = 0xFFD91418,
        primaryDark = 0xFFEF3B3F,
        heroStartDark = 0xFF42080D,
        heroEndDark = 0xFF8C1018,
        heroStartLight = 0xFFB91015,
        heroEndLight = 0xFFE1272C,
        containerLight = 0xFFFFE4E6,
        containerDark = 0xFF3A0E13
    ),
    ELECTRIC_CYAN(
        label = "Electric Cyan",
        primaryLight = 0xFF0284C7,
        primaryDark = 0xFF38BDF8,
        heroStartDark = 0xFF0B354B,
        heroEndDark = 0xFF135C80,
        heroStartLight = 0xFF1D94C4,
        heroEndLight = 0xFF3BB8E0,
        containerLight = 0xFFE0F2FE,
        containerDark = 0xFF0B2F44
    ),
    COBALT_INDIGO(
        label = "Cobalt Indigo",
        primaryLight = 0xFF4F6BED,
        primaryDark = 0xFF8197FF,
        heroStartDark = 0xFF161E4A,
        heroEndDark = 0xFF283980,
        heroStartLight = 0xFF3B53CC,
        heroEndLight = 0xFF5D78F5,
        containerLight = 0xFFE8EDFE,
        containerDark = 0xFF1E264F
    ),
    EMERALD_MATRIX(
        label = "Emerald Matrix",
        primaryLight = 0xFF059669,
        primaryDark = 0xFF34D399,
        heroStartDark = 0xFF073427,
        heroEndDark = 0xFF0E6047,
        heroStartLight = 0xFF047857,
        heroEndLight = 0xFF10B981,
        containerLight = 0xFFD1FAE5,
        containerDark = 0xFF09392B
    ),
    AMBER_FORGE(
        label = "Amber Forge",
        primaryLight = 0xFFD97706,
        primaryDark = 0xFFFBBF24,
        heroStartDark = 0xFF3D2204,
        heroEndDark = 0xFF754208,
        heroStartLight = 0xFFB45309,
        heroEndLight = 0xFFF59E0B,
        containerLight = 0xFFFEF3C7,
        containerDark = 0xFF422607
    ),
    VIOLET_PULSE(
        label = "Violet Pulse",
        primaryLight = 0xFF7C3AED,
        primaryDark = 0xFFA78BFA,
        heroStartDark = 0xFF27134D,
        heroEndDark = 0xFF4B258F,
        heroStartLight = 0xFF6D28D9,
        heroEndLight = 0xFF8B5CF6,
        containerLight = 0xFFEDE9FE,
        containerDark = 0xFF2D1658
    )
}

@Serializable
data class DesktopCodeEditorSettings(
    val syntaxHighlighting: Boolean = true,
    val showLineNumbers: Boolean = true,
    val fontSizeSp: Int = 13,
    val wordWrap: Boolean = false,
    val tabSize: Int = 4,
    val highlightCurrentLine: Boolean = true,
    val fontChoice: CodeFontChoice = CodeFontChoice.JETBRAINS_MONO,
    val lineSpacingMultiplier: Float = 1.25f
)

enum class ExplorerFilter(val label: String) {
    ALL("All Files"),
    CODE("All Code"),
    ORIGINAL("Original Sources"),
    DECOMPILED("Decompiled"),
    METADATA("Metadata / Inferred"),
    NATIVE("Native / Binary"),
    ASSETS("Assets & Resources"),
    IMAGES("Images"),
    MEDIA("Audio & Video")
}

enum class DesktopDeviceCategory(val label: String) {
    ALL("All"),
    INSPECTABLE("All Binaries"),
    APK_DEX("APK / DEX"),
    DOTNET_PE(".NET / PE DLL / EXE"),
    IOS_IPA("iOS / IPA"),
    IMAGES("Images"),
    MEDIA("Media"),
    DOCUMENTS("Documents"),
    ARCHIVES("Archives")
}

enum class DesktopSortMode(val label: String) {
    NAME_ASC("Name (A–Z)"),
    NAME_DESC("Name (Z–A)"),
    SIZE_DESC("Size (Largest)"),
    SIZE_ASC("Size (Smallest)"),
    DATE_DESC("Date (Newest)"),
    DATE_ASC("Date (Oldest)")
}

@Serializable
data class RecentDesktopProject(
    val projectId: String,
    val displayName: String,
    val archivePath: String,
    val projectDir: String,
    val primaryLanguage: String,
    val primaryFramework: String,
    val fileSizeBytes: Long = 0L,
    val classCount: Int = 0,
    val overallConfidence: Float = 0.7f,
    val timestampMs: Long
)

@Serializable
data class DesktopPreferences(
    val darkTheme: Boolean = true,
    val themeMode: DesktopThemeMode = DesktopThemeMode.DARK,
    val accentColor: ByteLabDesktopAccent = ByteLabDesktopAccent.CRIMSON_RED,
    val customPrimaryHex: String? = null,
    val customHeroStartHex: String? = null,
    val customHeroEndHex: String? = null,
    val uiMode: DesktopUiMode = DesktopUiMode.EXPERIMENTAL,
    val fileSizeUnit: String = "AUTO",
    val autoMalwareScan: Boolean = true,
    val scanSensitivity: ScanSensitivity = ScanSensitivity.BALANCED,
    val preferredDecompiler: BackendType = BackendType.JAVA,
    val maxAnalysisMemoryMb: Int = 1024,
    val compactDensity: Boolean = false,
    val glassmorphismEnabled: Boolean = false,
    val christmasThemeEnabled: Boolean = true,
    val christmasSnowEnabled: Boolean = true,
    val christmasLightsEnabled: Boolean = true,
    val newYearThemeEnabled: Boolean = true,
    val newYearConfettiEnabled: Boolean = true,
    val newYearPreviewForced: Boolean = false,
    val profilerOverlayEnabled: Boolean = false,
    val pinnedProjectIds: Set<String> = emptySet(),
    val recentFilePaths: List<String> = emptyList(),
    val savedThemePresets: List<CustomThemePreset> = emptyList(),
    val editorSettings: DesktopCodeEditorSettings = DesktopCodeEditorSettings()
) {
    fun isChristmasActive(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        christmasThemeEnabled && HolidayThemePolicy.isChristmasSeasonAvailable(nowEpochMs) && !newYearPreviewForced

    fun isNewYearActive(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        newYearThemeEnabled && (newYearPreviewForced || HolidayThemePolicy.isNewYearSeasonAvailable(nowEpochMs))
}
