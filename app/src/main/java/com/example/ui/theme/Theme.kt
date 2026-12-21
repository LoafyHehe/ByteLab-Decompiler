package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ByteLabDarkScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = ObsidianCanvas,
    primaryContainer = ElectricCyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = SignalAmber,
    onSecondary = ObsidianCanvas,
    secondaryContainer = SignalAmberContainer,
    onSecondaryContainer = SignalAmber,
    tertiary = KotlinViolet,
    onTertiary = ObsidianCanvas,
    tertiaryContainer = KotlinVioletContainer,
    onTertiaryContainer = KotlinViolet,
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
    error = AlertRose,
    onError = ObsidianCanvas,
    errorContainer = AlertRoseContainer,
    onErrorContainer = AlertRose
)

private val ByteLabLightScheme = lightColorScheme(
    primary = LightCyanPrimary,
    onPrimary = LightSurface,
    primaryContainer = Color(0xFFE0F2FE),
    onPrimaryContainer = Color(0xFF0C4A6E),
    secondary = LightAmberSecondary,
    onSecondary = LightSurface,
    secondaryContainer = Color(0xFFFEF3C7),
    onSecondaryContainer = Color(0xFF78350F),
    background = LightCanvas,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightTextSecondary,
    outline = LightBorder,
    error = Color(0xFFBE123C),
    errorContainer = Color(0xFFFFE4E6)
)

private val ByteLabShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun ByteLabTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val scheme = if (darkTheme) ByteLabDarkScheme else ByteLabLightScheme
    MaterialTheme(
        colorScheme = scheme,
        typography = ByteLabTypography,
        shapes = ByteLabShapes,
        content = content
    )
}

private fun Color(value: Long) = androidx.compose.ui.graphics.Color(value)
