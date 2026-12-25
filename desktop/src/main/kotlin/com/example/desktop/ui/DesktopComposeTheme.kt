package com.example.desktop.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.ThemePresetCodec

// CX File Explorer-inspired Light Palette (matches app Color.kt)
val CxSkyTop = Color(0xFF34B1D9)
val CxSkyBottom = Color(0xFF42C0E3)
val CxSkyDark = Color(0xFF1F93BA)
val CxIndigo = Color(0xFF4F6BED)
val CxIndigoSoft = Color(0xFFE8EDFE)
val CxCanvas = Color(0xFFFFFFFF)
val CxTopBarBg = Color(0xFFF5F5F5)
val CxSurfaceSubtle = Color(0xFFFAFAFA)
val CxSurfaceTint = Color(0xFFF0F4F8)
val CxDivider = Color(0xFFE8E8E8)
val CxTextPrimary = Color(0xFF1A1A1A)
val CxTextSecondary = Color(0xFF757575)
val CxTextMuted = Color(0xFF9E9E9E)

// CX Signature Folder & Circular Tile Accents
val CxFolderYellow = Color(0xFFE0C554)
val CxTileOrange = Color(0xFFF59300)
val CxTileIndigo = Color(0xFF5566B8)
val CxTileCharcoal = Color(0xFF212121)
val CxTileSkyBlue = Color(0xFF2196F3)
val CxTileLime = Color(0xFF90C436)
val CxTileSlate = Color(0xFF757E85)
val CxTilePurple = Color(0xFF7B1FA2)
val CxTileTeal = Color(0xFF00897B)
val CxTileCrimson = Color(0xFFD32F2F)
val CxTileCobalt = Color(0xFF2E5EA8)
val CxTileAmber = Color(0xFFF5A623)
val CxTileEmerald = Color(0xFF059669)

// Dark Workbench Palette
val ObsidianCanvas = Color(0xFF0A0F1A)
val SlateSurface = Color(0xFF111827)
val SlateSurfaceHigh = Color(0xFF172033)
val SlateSurfaceHighest = Color(0xFF1E293B)
val HairlineBorder = Color(0xFF24324B)

val ElectricCyan = Color(0xFF0284C7)
val ElectricCyanDark = Color(0xFF22D3EE)
val ElectricCyanContainer = Color(0xFF083344)
val SignalAmber = Color(0xFFD97706)
val SignalAmberDark = Color(0xFFF59E0B)
val SignalAmberContainer = Color(0xFF451A03)
val ProvenanceEmerald = Color(0xFF059669)
val ProvenanceEmeraldDark = Color(0xFF34D399)
val ProvenanceEmeraldContainer = Color(0xFF064E3B)
val AlertRose = Color(0xFFE11D48)
val AlertRoseDark = Color(0xFFFB7185)
val AlertRoseContainer = Color(0xFF4C0519)
val KotlinViolet = Color(0xFF7C3AED)
val KotlinVioletDark = Color(0xFFA78BFA)
val KotlinVioletContainer = Color(0xFF2E1065)

val TextPrimaryDark = Color(0xFFF1F5F9)
val TextSecondaryDark = Color(0xFF94A3B8)
val TextMutedDark = Color(0xFF64748B)

// Light semantic containers
val LightEmeraldContainer = Color(0xFFD1FAE5)
val LightAmberContainer = Color(0xFFFEF3C7)
val LightSkyContainer = Color(0xFFE0F2FE)
val LightRoseContainer = Color(0xFFFFE4E6)
val LightVioletContainer = Color(0xFFEDE9FE)

data class DesktopChristmasConfig(
    val active: Boolean = false,
    val snowEnabled: Boolean = true,
    val lightsEnabled: Boolean = true
)

val LocalIsDarkTheme = staticCompositionLocalOf { true }
val LocalAccentColor = staticCompositionLocalOf { ByteLabDesktopAccent.CRIMSON_RED }
val LocalDesktopCustomAccentHex = staticCompositionLocalOf<String?> { null }
val LocalDesktopHeroGradient = staticCompositionLocalOf<Pair<Color, Color>?> { null }
val LocalDesktopChristmasConfig = staticCompositionLocalOf { DesktopChristmasConfig() }
val LocalDesktopCodeFontChoice = staticCompositionLocalOf { CodeFontChoice.JETBRAINS_MONO }
val LocalDesktopCompactDensity = staticCompositionLocalOf { false }
val LocalDesktopGlassmorphismEnabled = staticCompositionLocalOf { false }

fun buildDesktopColorScheme(
    darkTheme: Boolean,
    accent: ByteLabDesktopAccent,
    customPrimaryHex: String? = null
) = if (darkTheme) {
    val customPrimary = customPrimaryHex?.let { hex ->
        ThemePresetCodec.normalizeHexColor(hex)?.let { Color(ThemePresetCodec.parseColorLong(it)) }
    }
    val primary = customPrimary ?: Color(accent.primaryDark)
    val primaryContainer = if (customPrimary != null) customPrimary.copy(alpha = 0.22f) else Color(accent.containerDark)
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
        surfaceContainerHighest = Color(0xFF253349),
        outline = HairlineBorder,
        outlineVariant = Color(0xFF1D293D),
        error = AlertRoseDark,
        onError = ObsidianCanvas,
        errorContainer = AlertRoseContainer,
        onErrorContainer = AlertRoseDark
    )
} else {
    val customPrimary = customPrimaryHex?.let { hex ->
        ThemePresetCodec.normalizeHexColor(hex)?.let { Color(ThemePresetCodec.parseColorLong(it)) }
    }
    val primary = customPrimary ?: Color(accent.primaryLight)
    val primaryContainer = if (customPrimary != null) customPrimary.copy(alpha = 0.14f) else Color(accent.containerLight)
    lightColorScheme(
        primary = primary,
        onPrimary = Color.White,
        primaryContainer = primaryContainer,
        onPrimaryContainer = primary,
        secondary = Color(accent.heroStartLight),
        onSecondary = Color.White,
        secondaryContainer = primaryContainer,
        onSecondaryContainer = CxTextPrimary,
        tertiary = CxTileTeal,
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
        surfaceContainerHighest = Color(0xFFE6ECF2),
        outline = CxDivider,
        outlineVariant = Color(0xFFF0F0F0),
        error = AlertRose,
        onError = Color.White,
        errorContainer = LightRoseContainer,
        onErrorContainer = AlertRose
    )
}

private val ByteLabShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun ByteLabDesktopTheme(
    darkTheme: Boolean = true,
    accentColor: ByteLabDesktopAccent = ByteLabDesktopAccent.CRIMSON_RED,
    customPrimaryHex: String? = null,
    customHeroStartHex: String? = null,
    customHeroEndHex: String? = null,
    christmasConfig: DesktopChristmasConfig = DesktopChristmasConfig(),
    codeFontChoice: CodeFontChoice = CodeFontChoice.JETBRAINS_MONO,
    compactDensity: Boolean = false,
    glassmorphismEnabled: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = buildDesktopColorScheme(darkTheme = darkTheme, accent = accentColor, customPrimaryHex = customPrimaryHex)
    val heroOverride = if (customHeroStartHex != null && customHeroEndHex != null) {
        Color(ThemePresetCodec.parseColorLong(customHeroStartHex, accentColor.heroStartLight)) to
            Color(ThemePresetCodec.parseColorLong(customHeroEndHex, accentColor.heroEndLight))
    } else if (customPrimaryHex != null) {
        scheme.primary.copy(alpha = 0.92f) to scheme.primary
    } else null

    CompositionLocalProvider(
        LocalIsDarkTheme provides darkTheme,
        LocalAccentColor provides accentColor,
        LocalDesktopCustomAccentHex provides customPrimaryHex,
        LocalDesktopHeroGradient provides heroOverride,
        LocalDesktopChristmasConfig provides christmasConfig,
        LocalDesktopCodeFontChoice provides codeFontChoice,
        LocalDesktopCompactDensity provides compactDensity,
        LocalDesktopGlassmorphismEnabled provides glassmorphismEnabled
    ) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ByteLabTypography,
            shapes = ByteLabShapes,
            content = content
        )
    }
}

private fun loadFontFamily(resourcePath: String, fallback: FontFamily, vararg weights: FontWeight): FontFamily {
    val bytes = Thread.currentThread().contextClassLoader?.getResourceAsStream(resourcePath)?.use { it.readBytes() }
        ?: object {}.javaClass.classLoader?.getResourceAsStream(resourcePath)?.use { it.readBytes() }
        ?: return fallback
    return runCatching {
        FontFamily(weights.map { w -> Font(identity = "$resourcePath:${w.weight}", data = bytes, weight = w) })
    }.getOrDefault(fallback)
}

val SpaceGroteskFamily: FontFamily by lazy {
    loadFontFamily("fonts/space_grotesk.ttf", FontFamily.SansSerif, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
}

val InterFamily: FontFamily by lazy {
    loadFontFamily("fonts/inter.ttf", FontFamily.SansSerif, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
}

val JetBrainsMonoFamily: FontFamily by lazy {
    loadFontFamily("fonts/jetbrains_mono.ttf", FontFamily.Monospace, FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)
}

val FiraCodeFamily: FontFamily by lazy {
    loadFontFamily("fonts/fira_code.ttf", FontFamily.Monospace, FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)
}

val RobotoMonoFamily: FontFamily by lazy {
    loadFontFamily("fonts/roboto_mono.ttf", FontFamily.Monospace, FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)
}

val SourceCodeProFamily: FontFamily by lazy {
    loadFontFamily("fonts/source_code_pro.ttf", FontFamily.Monospace, FontWeight.Normal, FontWeight.Medium, FontWeight.Bold)
}

fun resolveDesktopCodeFontFamily(choice: CodeFontChoice): FontFamily = when (choice) {
    CodeFontChoice.JETBRAINS_MONO -> JetBrainsMonoFamily
    CodeFontChoice.FIRA_CODE -> FiraCodeFamily
    CodeFontChoice.ROBOTO_MONO -> RobotoMonoFamily
    CodeFontChoice.SOURCE_CODE_PRO -> SourceCodeProFamily
    CodeFontChoice.SYSTEM_MONO -> FontFamily.Monospace
}

val ByteLabTypography: Typography by lazy {
    Typography(
        displaySmall = TextStyle(
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 30.sp,
            lineHeight = 36.sp,
            letterSpacing = (-0.5).sp
        ),
        headlineMedium = TextStyle(
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 24.sp,
            lineHeight = 30.sp,
            letterSpacing = (-0.25).sp
        ),
        headlineSmall = TextStyle(
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            lineHeight = 26.sp
        ),
        titleLarge = TextStyle(
            fontFamily = SpaceGroteskFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 18.sp,
            lineHeight = 24.sp
        ),
        titleMedium = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            letterSpacing = 0.1.sp
        ),
        titleSmall = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            letterSpacing = 0.1.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.sp,
            lineHeight = 20.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 13.sp,
            lineHeight = 18.sp
        ),
        bodySmall = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 12.sp,
            lineHeight = 16.sp
        ),
        labelLarge = TextStyle(
            fontFamily = InterFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp,
            lineHeight = 18.sp
        ),
        labelMedium = TextStyle(
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            letterSpacing = 0.3.sp
        ),
        labelSmall = TextStyle(
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            letterSpacing = 0.4.sp
        )
    )
}
