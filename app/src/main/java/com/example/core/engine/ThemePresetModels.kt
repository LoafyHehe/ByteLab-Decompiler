package com.example.core.engine

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
enum class CodeFontChoice(
    val id: String,
    val label: String,
    val resourceFile: String
) {
    JETBRAINS_MONO("jetbrains_mono", "JetBrains Mono", "jetbrains_mono.ttf"),
    FIRA_CODE("fira_code", "Fira Code", "fira_code.ttf"),
    ROBOTO_MONO("roboto_mono", "Roboto Mono", "roboto_mono.ttf"),
    SOURCE_CODE_PRO("source_code_pro", "Source Code Pro", "source_code_pro.ttf"),
    SYSTEM_MONO("system_mono", "System Monospace", "")
}

@Serializable
data class CustomThemePreset(
    val id: String,
    val name: String,
    val isDark: Boolean = true,
    val primaryHex: String = "#EF3B3F",
    val heroStartHex: String = "#42080D",
    val heroEndHex: String = "#8C1018",
    val codeFont: CodeFontChoice = CodeFontChoice.JETBRAINS_MONO,
    val fontSizeSp: Int = 13,
    val tabSize: Int = 4,
    val christmasEffectsEnabled: Boolean = false
)

object ThemePresetCodec {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val builtInPresets: List<CustomThemePreset> = listOf(
        CustomThemePreset(
            id = "bytelab_crimson",
            name = "ByteLab Crimson",
            isDark = true,
            primaryHex = "#EF3B3F",
            heroStartHex = "#42080D",
            heroEndHex = "#8C1018",
            codeFont = CodeFontChoice.JETBRAINS_MONO,
            fontSizeSp = 13,
            tabSize = 4
        ),
        CustomThemePreset(
            id = "nord_frost",
            name = "Arctic Frost",
            isDark = true,
            primaryHex = "#38BDF8",
            heroStartHex = "#0B354B",
            heroEndHex = "#135C80",
            codeFont = CodeFontChoice.FIRA_CODE,
            fontSizeSp = 13,
            tabSize = 4
        ),
        CustomThemePreset(
            id = "pine_holiday",
            name = "Holiday Pine & Crimson",
            isDark = false,
            primaryHex = "#D91418",
            heroStartHex = "#B91015",
            heroEndHex = "#0D6E48",
            codeFont = CodeFontChoice.JETBRAINS_MONO,
            fontSizeSp = 13,
            tabSize = 4,
            christmasEffectsEnabled = true
        ),
        CustomThemePreset(
            id = "emerald_terminal",
            name = "Emerald Terminal",
            isDark = true,
            primaryHex = "#34D399",
            heroStartHex = "#073427",
            heroEndHex = "#0E6047",
            codeFont = CodeFontChoice.ROBOTO_MONO,
            fontSizeSp = 13,
            tabSize = 2
        )
    )

    fun exportPresetJson(preset: CustomThemePreset): String = json.encodeToString(preset)

    fun importPresetJson(rawJson: String): Result<CustomThemePreset> = runCatching {
        val parsed = json.decodeFromString<CustomThemePreset>(rawJson.trim())
        require(parsed.name.isNotBlank()) { "Preset name cannot be blank" }
        val normalizedPrimary = normalizeHexColor(parsed.primaryHex)
            ?: throw IllegalArgumentException("Invalid primary hex color: ${parsed.primaryHex}")
        val normalizedStart = normalizeHexColor(parsed.heroStartHex) ?: normalizedPrimary
        val normalizedEnd = normalizeHexColor(parsed.heroEndHex) ?: normalizedPrimary
        parsed.copy(
            id = parsed.id.ifBlank { "custom_${System.currentTimeMillis()}" },
            name = parsed.name.trim().take(48),
            primaryHex = normalizedPrimary,
            heroStartHex = normalizedStart,
            heroEndHex = normalizedEnd,
            fontSizeSp = parsed.fontSizeSp.coerceIn(10, 22),
            tabSize = parsed.tabSize.coerceIn(2, 8)
        )
    }

    fun normalizeHexColor(input: String): String? {
        val clean = input.trim().removePrefix("#").uppercase()
        return when (clean.length) {
            6 -> if (clean.all { it in '0'..'9' || it in 'A'..'F' }) "#$clean" else null
            8 -> if (clean.all { it in '0'..'9' || it in 'A'..'F' }) "#${clean.takeLast(6)}" else null
            else -> null
        }
    }

    fun parseColorLong(hex: String, fallback: Long = 0xFFEF3B3FL): Long {
        val clean = hex.trim().removePrefix("#")
        return when (clean.length) {
            6 -> clean.toLongOrNull(16)?.let { 0xFF000000L or it } ?: fallback
            8 -> clean.toLongOrNull(16) ?: fallback
            else -> fallback
        }
    }
}
