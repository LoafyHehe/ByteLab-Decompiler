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
import com.example.core.security.ScanSensitivity
import com.example.core.updater.GitHubUpdateManager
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
    EXPERIMENTAL("New Interface (Experimental)", "Modern rounded reverse-engineering workspace with floating dock")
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
    val interfaceMode: UiInterfaceMode = UiInterfaceMode.CLASSIC,
    val interfaceModeManuallyChosen: Boolean = false,
    val fileSizeUnit: String = "AUTO",
    val compactDensity: Boolean = false,
    val autoMalwareScan: Boolean = true,
    val scanSensitivity: ScanSensitivity = ScanSensitivity.BALANCED,
    val preferredDecompiler: BackendType = BackendType.JAVA,
    val maxAnalysisMemoryMb: Int = 512
)

object AppUiPreferences {
    private const val PREFS_NAME = "bytelab_ui_prefs_v2"
    private const val KEY_CONFIG = "app_ui_config_json"
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * In version 0.0.1 the redesigned interface is optional (default Classic);
     * starting with version 0.0.2+, Experimental becomes the default unless manually overridden.
     */
    fun defaultInterfaceForVersion(versionName: String): UiInterfaceMode {
        return if (GitHubUpdateManager.compareSemVer(versionName, "0.0.2") >= 0) {
            UiInterfaceMode.EXPERIMENTAL
        } else {
            UiInterfaceMode.CLASSIC
        }
    }

    fun load(context: Context, versionName: String): AppUiConfig {
        val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_CONFIG, null)
        val parsed = raw?.let { runCatching { json.decodeFromString<AppUiConfig>(it) }.getOrNull() }
        val base = parsed ?: AppUiConfig(interfaceMode = defaultInterfaceForVersion(versionName))
        return if (!base.interfaceModeManuallyChosen) {
            base.copy(interfaceMode = defaultInterfaceForVersion(versionName))
        } else {
            base
        }
    }

    fun save(context: Context, config: AppUiConfig) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_CONFIG, json.encodeToString(config))
            .apply()
    }
}

val LocalIsDarkTheme = staticCompositionLocalOf { true }
val LocalAccentColor = staticCompositionLocalOf { ByteLabAccentColor.CRIMSON_RED }

fun buildByteLabColorScheme(
    darkTheme: Boolean,
    accent: ByteLabAccentColor
): ColorScheme {
    val primary = Color(if (darkTheme) accent.primaryDark else accent.primaryLight)
    val primaryContainer = Color(if (darkTheme) accent.containerDark else accent.containerLight)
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
            tertiary = ProvenanceEmeraldDark,
            onTertiary = ObsidianCanvas,
            tertiaryContainer = ProvenanceEmeraldContainer,
            onTertiaryContainer = ProvenanceEmeraldDark,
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
            tertiary = ProvenanceEmerald,
            onTertiary = Color.White,
            tertiaryContainer = LightEmeraldContainer,
            onTertiaryContainer = ProvenanceEmerald,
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
    content: @Composable () -> Unit
) {
    val scheme = buildByteLabColorScheme(darkTheme = darkTheme, accent = accentColor)
    CompositionLocalProvider(
        LocalIsDarkTheme provides darkTheme,
        LocalAccentColor provides accentColor
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ByteLabTypography,
            shapes = ByteLabShapes,
            content = content
        )
    }
}
