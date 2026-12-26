package com.example.ui.theme

import android.content.Context
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.core.engine.BackendType
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.CustomThemePreset
import com.example.core.engine.HolidayThemePolicy
import com.example.core.engine.ThemePresetCodec
import com.example.core.security.ScanSensitivity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class ByteLabAccentColor(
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
enum class UiInterfaceMode(val label: String, val subtitle: String) {
    CLASSIC("Classic Interface", "Traditional multi-tab file explorer and workbench layout"),
    EXPERIMENTAL("ByteLab Workspace", "Modern rounded reverse-engineering workspace with floating dock")
}

@Serializable
enum class ThemeDisplayMode(val label: String) {
    DARK("Obsidian Dark"),
    LIGHT("Crisp Light"),
    SYSTEM("Follow System")
}

@Serializable
data class AppUiConfig(
    val themeMode: ThemeDisplayMode = ThemeDisplayMode.DARK,
    val accentColor: ByteLabAccentColor = ByteLabAccentColor.CRIMSON_RED,
    val customPrimaryHex: String? = null,
    val customHeroStartHex: String? = null,
    val customHeroEndHex: String? = null,
    val interfaceMode: UiInterfaceMode = UiInterfaceMode.EXPERIMENTAL,
    val interfaceModeManuallyChosen: Boolean = true,
    val fileSizeUnit: String = "AUTO",
    val compactDensity: Boolean = false,
    val autoMalwareScan: Boolean = true,
    val scanSensitivity: ScanSensitivity = ScanSensitivity.BALANCED,
    val preferredDecompiler: BackendType = BackendType.JAVA,
    val maxAnalysisMemoryMb: Int = 512,
    val glassmorphismEnabled: Boolean = false,
    val hapticFeedbackEnabled: Boolean = true,
    val christmasThemeEnabled: Boolean = true,
    val christmasSnowEnabled: Boolean = true,
    val christmasLightsEnabled: Boolean = true,
    val newYearThemeEnabled: Boolean = true,
    val newYearConfettiEnabled: Boolean = true,
    val newYearPreviewForced: Boolean = false,
    val profilerOverlayEnabled: Boolean = false,
    val pinnedProjectIds: Set<String> = emptySet(),
    val recentFilePaths: List<String> = emptyList(),
    val savedThemePresets: List<CustomThemePreset> = emptyList()
) {
    fun isChristmasActive(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        christmasThemeEnabled && HolidayThemePolicy.isChristmasSeasonAvailable(nowEpochMs) && !newYearPreviewForced

    fun isNewYearActive(nowEpochMs: Long = System.currentTimeMillis()): Boolean =
        newYearThemeEnabled && (newYearPreviewForced || HolidayThemePolicy.isNewYearSeasonAvailable(nowEpochMs))
}

object AppUiPreferences {
    private const val PREFS_NAME = "bytelab_ui_prefs_v2"
    private const val KEY_CONFIG = "app_ui_config_json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /**
     * Starting in v0.0.2, the modern ByteLab workspace is permanently selected.
     */
    @Suppress("UNUSED_PARAMETER")
    fun defaultInterfaceForVersion(versionName: String): UiInterfaceMode = UiInterfaceMode.EXPERIMENTAL

    fun load(context: Context, versionName: String): AppUiConfig {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CONFIG, null)
        val parsed = raw?.let { runCatching { json.decodeFromString<AppUiConfig>(it) }.getOrNull() }
        val base = parsed ?: AppUiConfig()
        // v0.0.2+: enforce new UI unconditionally; cannot switch back to legacy interface
        return base.copy(
            interfaceMode = UiInterfaceMode.EXPERIMENTAL,
            interfaceModeManuallyChosen = true
        )
    }

    fun save(context: Context, config: AppUiConfig) {
        val locked = config.copy(
            interfaceMode = UiInterfaceMode.EXPERIMENTAL,
            interfaceModeManuallyChosen = true
        )
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONFIG, json.encodeToString(locked))
            .apply()
    }
}

data class ChristmasVisualConfig(
    val active: Boolean = false,
    val snowEnabled: Boolean = true,
    val lightsEnabled: Boolean = true
)

data class NewYearVisualConfig(
    val active: Boolean = false,
    val confettiEnabled: Boolean = true
)

val LocalIsDarkTheme = staticCompositionLocalOf { true }
val LocalAccentColor = staticCompositionLocalOf { ByteLabAccentColor.CRIMSON_RED }
val LocalCustomAccentHex = staticCompositionLocalOf<String?> { null }
val LocalHeroGradientColors = staticCompositionLocalOf<Pair<Color, Color>?> { null }
val LocalChristmasConfig = staticCompositionLocalOf { ChristmasVisualConfig() }
val LocalNewYearConfig = staticCompositionLocalOf { NewYearVisualConfig() }
val LocalCodeFontChoice = staticCompositionLocalOf { CodeFontChoice.JETBRAINS_MONO }
val LocalCompactDensity = staticCompositionLocalOf { false }
val LocalGlassmorphismEnabled = staticCompositionLocalOf { false }
val LocalHapticEnabled = staticCompositionLocalOf { true }

fun buildByteLabColorScheme(
    darkTheme: Boolean,
    accent: ByteLabAccentColor,
    customPrimaryHex: String? = null,
    christmasActive: Boolean = false,
    newYearActive: Boolean = false
): ColorScheme {
    val customPrimary = customPrimaryHex?.let { hex ->
        ThemePresetCodec.normalizeHexColor(hex)?.let { Color(ThemePresetCodec.parseColorLong(it)) }
    }
    val primary = when {
        customPrimary != null -> customPrimary
        newYearActive -> if (darkTheme) Color(0xFFF5B82E) else Color(0xFFB47800)
        else -> Color(if (darkTheme) accent.primaryDark else accent.primaryLight)
    }
    val primaryContainer = when {
        customPrimary != null -> customPrimary.copy(alpha = if (darkTheme) 0.22f else 0.14f)
        newYearActive -> if (darkTheme) Color(0xFF3B2B08) else Color(0xFFFEF3C7)
        else -> Color(if (darkTheme) accent.containerDark else accent.containerLight)
    }
    val festiveTertiary = when {
        newYearActive -> if (darkTheme) Color(0xFFFDE68A) else Color(0xFFD97706)
        christmasActive -> if (darkTheme) Color(0xFF34D399) else Color(0xFF0B7A4B)
        else -> if (darkTheme) ProvenanceEmeraldDark else ProvenanceEmerald
    }
    return if (darkTheme) {
        darkColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = primary,
            secondary = Color(accent.heroEndDark),
            onSecondary = Color.White,
            secondaryContainer = primaryContainer,
            onSecondaryContainer = TextPrimaryDark,
            tertiary = festiveTertiary,
            onTertiary = ObsidianCanvas,
            tertiaryContainer = ProvenanceEmeraldContainer,
            onTertiaryContainer = festiveTertiary,
            background = ObsidianCanvas,
            onBackground = TextPrimaryDark,
            surface = SlateSurface,
            onSurface = TextPrimaryDark,
            surfaceVariant = SlateSurfaceHigh,
            onSurfaceVariant = TextSecondaryDark,
            surfaceContainerLowest = ObsidianCanvas,
            surfaceContainerLow = SlateSurface,
            surfaceContainer = SlateSurfaceHigh,
            surfaceContainerHigh = SlateSurfaceHighest,
            surfaceContainerHighest = Color(0xFF2C2C3A),
            outline = HairlineBorder,
            outlineVariant = Color(0xFF1F1F29),
            error = AlertRoseDark,
            onError = ObsidianCanvas,
            errorContainer = AlertRoseContainer,
            onErrorContainer = AlertRoseDark
        )
    } else {
        lightColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = primaryContainer,
            onPrimaryContainer = primary,
            secondary = Color(accent.heroStartLight),
            onSecondary = Color.White,
            secondaryContainer = primaryContainer,
            onSecondaryContainer = CxTextPrimary,
            tertiary = festiveTertiary,
            onTertiary = Color.White,
            tertiaryContainer = LightEmeraldContainer,
            onTertiaryContainer = festiveTertiary,
            background = CxCanvas,
            onBackground = CxTextPrimary,
            surface = CxCanvas,
            onSurface = CxTextPrimary,
            surfaceVariant = CxTopBarBg,
            onSurfaceVariant = CxTextSecondary,
            surfaceContainerLowest = CxCanvas,
            surfaceContainerLow = CxSurfaceSubtle,
            surfaceContainer = CxTopBarBg,
            surfaceContainerHigh = CxSurfaceTint,
            surfaceContainerHighest = Color(0xFFE4E6ED),
            outline = CxDivider,
            outlineVariant = Color(0xFFF1F2F6),
            error = AlertRose,
            onError = Color.White,
            errorContainer = LightRoseContainer,
            onErrorContainer = AlertRose
        )
    }
}

private val ByteLabShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ByteLabTheme(
    darkTheme: Boolean = true,
    accentColor: ByteLabAccentColor = ByteLabAccentColor.CRIMSON_RED,
    customPrimaryHex: String? = null,
    customHeroStartHex: String? = null,
    customHeroEndHex: String? = null,
    christmasConfig: ChristmasVisualConfig = ChristmasVisualConfig(),
    newYearConfig: NewYearVisualConfig = NewYearVisualConfig(),
    codeFontChoice: CodeFontChoice = CodeFontChoice.JETBRAINS_MONO,
    compactDensity: Boolean = false,
    glassmorphismEnabled: Boolean = false,
    hapticFeedbackEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val scheme = buildByteLabColorScheme(
        darkTheme = darkTheme,
        accent = accentColor,
        customPrimaryHex = customPrimaryHex,
        christmasActive = christmasConfig.active,
        newYearActive = newYearConfig.active
    )
    val heroOverride = if (customHeroStartHex != null && customHeroEndHex != null) {
        Color(ThemePresetCodec.parseColorLong(customHeroStartHex, accentColor.heroStartLight)) to
            Color(ThemePresetCodec.parseColorLong(customHeroEndHex, accentColor.heroEndLight))
    } else if (customPrimaryHex != null) {
        val c = scheme.primary
        c.copy(alpha = 0.92f) to c
    } else if (newYearConfig.active) {
        if (darkTheme) Color(0xFF3A2506) to Color(0xFF8C6214) else Color(0xFF9A6700) to Color(0xFFD99A16)
    } else {
        null
    }
    CompositionLocalProvider(
        LocalIsDarkTheme provides darkTheme,
        LocalAccentColor provides accentColor,
        LocalCustomAccentHex provides customPrimaryHex,
        LocalHeroGradientColors provides heroOverride,
        LocalChristmasConfig provides christmasConfig,
        LocalNewYearConfig provides newYearConfig,
        LocalCodeFontChoice provides codeFontChoice,
        LocalCompactDensity provides compactDensity,
        LocalGlassmorphismEnabled provides glassmorphismEnabled,
        LocalHapticEnabled provides hapticFeedbackEnabled
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ByteLabTypography,
            shapes = ByteLabShapes,
            content = content
        )
    }
}
