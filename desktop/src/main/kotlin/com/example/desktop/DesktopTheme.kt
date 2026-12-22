package com.example.desktop

import com.example.core.engine.SourceProvenance
import java.awt.Color
import java.awt.Component
import java.awt.Cursor
import java.awt.Font
import java.awt.GraphicsEnvironment
import java.awt.Insets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.swing.BorderFactory
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JLabel
import javax.swing.JToggleButton
import javax.swing.border.Border

data class ThemePalette(
    val isDark: Boolean,
    val windowBg: Color,
    val surfaceBg: Color,
    val elevatedBg: Color,
    val sidebarBg: Color,
    val headerBg: Color,
    val codeBg: Color,
    val gutterBg: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val borderColor: Color,
    val accent: Color,
    val accentSoft: Color,
    val accentOnFill: Color,
    val selectionBg: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val info: Color
)

object DesktopTheme {
    val Light = ThemePalette(
        isDark = false,
        windowBg = Color(0xF5, 0xF7, 0xFB),
        surfaceBg = Color(0xFF, 0xFF, 0xFF),
        elevatedBg = Color(0xF0, 0xF4, 0xF9),
        sidebarBg = Color(0xFB, 0xFC, 0xFE),
        headerBg = Color(0xFF, 0xFF, 0xFF),
        codeBg = Color(0xFA, 0xFB, 0xFC),
        gutterBg = Color(0xEE, 0xF2, 0xF7),
        textPrimary = Color(0x11, 0x18, 0x27),
        textSecondary = Color(0x4B, 0x55, 0x63),
        textMuted = Color(0x6B, 0x72, 0x80),
        borderColor = Color(0xDC, 0xE2, 0xEC),
        accent = Color(0x19, 0x93, 0xF0),
        accentSoft = Color(0xE0, 0xF2, 0xFE),
        accentOnFill = Color.WHITE,
        selectionBg = Color(0xDB, 0xEA, 0xFE),
        success = Color(0x0F, 0x9D, 0x58),
        warning = Color(0xD9, 0x77, 0x06),
        danger = Color(0xDC, 0x26, 0x26),
        info = Color(0x02, 0x84, 0xC7)
    )

    val Dark = ThemePalette(
        isDark = true,
        windowBg = Color(0x0F, 0x17, 0x2A),
        surfaceBg = Color(0x16, 0x20, 0x33),
        elevatedBg = Color(0x1E, 0x29, 0x3B),
        sidebarBg = Color(0x13, 0x1C, 0x2E),
        headerBg = Color(0x14, 0x1E, 0x30),
        codeBg = Color(0x0B, 0x12, 0x20),
        gutterBg = Color(0x13, 0x1C, 0x2E),
        textPrimary = Color(0xF1, 0xF5, 0xF9),
        textSecondary = Color(0xCB, 0xD5, 0xE1),
        textMuted = Color(0x94, 0xA3, 0xB8),
        borderColor = Color(0x2A, 0x37, 0x4E),
        accent = Color(0x38, 0xBD, 0xF8),
        accentSoft = Color(0x17, 0x31, 0x4A),
        accentOnFill = Color(0x08, 0x20, 0x32),
        selectionBg = Color(0x1E, 0x3A, 0x5F),
        success = Color(0x34, 0xD3, 0x99),
        warning = Color(0xFB, 0xBF, 0x24),
        danger = Color(0xF8, 0x71, 0x71),
        info = Color(0x60, 0xA5, 0xFA)
    )

    val uiFontFamily: String by lazy {
        val available = runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
        }.getOrDefault(emptySet())
        listOf("Segoe UI", "Inter", "Liberation Sans", "Dialog").firstOrNull { it in available } ?: Font.SANS_SERIF
    }

    val monoFontFamily: String by lazy {
        val available = runCatching {
            GraphicsEnvironment.getLocalGraphicsEnvironment().availableFontFamilyNames.toSet()
        }.getOrDefault(emptySet())
        listOf("Cascadia Mono", "Consolas", "JetBrains Mono", "Liberation Mono", "DejaVu Sans Mono", "Monospaced")
            .firstOrNull { it in available } ?: Font.MONOSPACED
    }

    fun uiFont(size: Int = 13, style: Int = Font.PLAIN): Font = Font(uiFontFamily, style, size)

    fun monoFont(size: Int = 13, style: Int = Font.PLAIN): Font = Font(monoFontFamily, style, size)

    fun cardBorder(palette: ThemePalette, padding: Int = 12): Border = BorderFactory.createCompoundBorder(
        BorderFactory.createLineBorder(palette.borderColor, 1),
        BorderFactory.createEmptyBorder(padding, padding, padding, padding)
    )

    fun stylePrimaryButton(button: JButton, palette: ThemePalette) {
        button.font = uiFont(13, Font.BOLD)
        button.background = palette.accent
        button.foreground = palette.accentOnFill
        button.isOpaque = true
        button.isFocusPainted = false
        button.margin = Insets(7, 14, 7, 14)
        button.border = BorderFactory.createEmptyBorder(7, 14, 7, 14)
        button.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }

    fun styleSecondaryButton(button: JButton, palette: ThemePalette, selected: Boolean = false) {
        button.font = uiFont(12, if (selected) Font.BOLD else Font.PLAIN)
        button.background = if (selected) palette.accentSoft else palette.elevatedBg
        button.foreground = if (selected) palette.accent else palette.textPrimary
        button.isOpaque = true
        button.isFocusPainted = false
        button.border = BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(if (selected) palette.accent else palette.borderColor, 1),
            BorderFactory.createEmptyBorder(5, 10, 5, 10)
        )
        button.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }

    fun styleTogglePill(toggle: JToggleButton, palette: ThemePalette) {
        val selected = toggle.isSelected
        toggle.font = uiFont(12, if (selected) Font.BOLD else Font.PLAIN)
        toggle.background = if (selected) palette.accentSoft else palette.elevatedBg
        toggle.foreground = if (selected) palette.accent else palette.textSecondary
        toggle.isOpaque = true
        toggle.isFocusPainted = false
        toggle.border = BorderFactory.createCompoundBorder(
            BorderFactory.createLineBorder(if (selected) palette.accent else palette.borderColor, 1),
            BorderFactory.createEmptyBorder(4, 10, 4, 10)
        )
        toggle.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }

    fun stylePillLabel(label: JLabel, bg: Color, fg: Color, fontSize: Int = 11) {
        label.isOpaque = true
        label.background = bg
        label.foreground = fg
        label.font = uiFont(fontSize, Font.BOLD)
        label.border = BorderFactory.createEmptyBorder(3, 8, 3, 8)
    }

    fun provenanceColors(provenance: SourceProvenance, palette: ThemePalette): Pair<Color, Color> {
        return when (provenance) {
            SourceProvenance.ORIGINAL_SOURCE ->
                if (palette.isDark) Color(0x06, 0x4E, 0x3B) to Color(0x6E, 0xE7, 0xB7)
                else Color(0xDC, 0xFC, 0xE7) to Color(0x16, 0x65, 0x34)
            SourceProvenance.DECOMPILED_REPRESENTATION ->
                if (palette.isDark) Color(0x1E, 0x3A, 0x5F) to Color(0x7D, 0xD3, 0xFC)
                else Color(0xDB, 0xEA, 0xFE) to Color(0x1D, 0x4E, 0xD8)
            SourceProvenance.RECONSTRUCTED_METADATA ->
                if (palette.isDark) Color(0x45, 0x1A, 0x03) to Color(0xFD, 0xBA, 0x74)
                else Color(0xFF, 0xED, 0xD5) to Color(0x9A, 0x34, 0x12)
            SourceProvenance.GENERATED_APPROXIMATION ->
                if (palette.isDark) Color(0x3B, 0x1D, 0x4E) to Color(0xE9, 0xD5, 0xFF)
                else Color(0xF3, 0xE8, 0xFF) to Color(0x6B, 0x21, 0xA8)
        }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0L) return "—"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun formatTimestamp(ms: Long): String {
        if (ms <= 0L) return "—"
        return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
    }

    fun applyBorderAndBg(comp: JComponent, bg: Color, border: Border? = null) {
        comp.background = bg
        comp.isOpaque = true
        if (border != null) comp.border = border
    }

    fun makeClickable(component: Component) {
        component.cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }
}
