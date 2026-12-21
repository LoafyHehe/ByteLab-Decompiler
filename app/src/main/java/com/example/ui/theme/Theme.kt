package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val ByteLabLightScheme = lightColorScheme(
    primary = CxIndigo,
    onPrimary = Color.White,
    primaryContainer = CxIndigoSoft,
    onPrimaryContainer = CxIndigo,
    secondary = CxSkyTop,
    onSecondary = Color.White,
    secondaryContainer = LightSkyContainer,
    onSecondaryContainer = CxSkyDark,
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

private val ByteLabDarkScheme = darkColorScheme(
    primary = ElectricCyanDark,
    onPrimary = ObsidianCanvas,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = ElectricCyanDark,
    secondary = SignalAmberDark,
    onSecondary = ObsidianCanvas,
    secondaryContainer = SignalAmberContainer,
    onSecondaryContainer = SignalAmberDark,
    tertiary = KotlinVioletDark,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = KotlinVioletContainer,
    onTertiaryContainer = KotlinVioletDark,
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

private val ByteLabShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun ByteLabTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) ByteLabDarkScheme else ByteLabLightScheme
    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = scheme,
            typography = ByteLabTypography,
            shapes = ByteLabShapes,
            content = content
        )
    }
}
