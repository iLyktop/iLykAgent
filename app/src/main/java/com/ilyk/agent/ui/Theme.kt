package com.ilyk.agent.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

@Immutable
data class IlykPalette(
    val bg: Color,
    val surface: Color,
    val surfaceVariant: Color,
    val accent: Color,
    val accentSoft: Color,
    val userBubble: Color,
    val assistantBubble: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val ok: Color,
    val okSoft: Color,
    val warn: Color,
    val danger: Color,
    val codeBg: Color,
    val codeHeader: Color,
    val codeText: Color,
    val thinkBg: Color,
    val isDark: Boolean
)

val LightIlykPalette = IlykPalette(
    bg = Color(0xFFFAF7F8),
    surface = Color(0xFFFFFFFF),
    surfaceVariant = Color(0xFFF3ECEE),
    accent = Color(0xFFB83B4E),
    accentSoft = Color(0xFFFBECF0),
    userBubble = Color(0xFFF5DFE4),
    assistantBubble = Color(0xFFFFFFFF),
    border = Color(0xFFEBE0E3),
    textPrimary = Color(0xFF1C1719),
    textSecondary = Color(0xFF564C50),
    textMuted = Color(0xFF8C7E83),
    ok = Color(0xFF1E8E5A),
    okSoft = Color(0xFFE7F6EE),
    warn = Color(0xFFD97706),
    danger = Color(0xFFC93434),
    codeBg = Color(0xFF1A191F),
    codeHeader = Color(0xFF282630),
    codeText = Color(0xFFEDEAF2),
    thinkBg = Color(0xFFF9F2F4),
    isDark = false
)

val DarkIlykPalette = IlykPalette(
    bg = Color(0xFF111012),
    surface = Color(0xFF1B191D),
    surfaceVariant = Color(0xFF262228),
    accent = Color(0xFFE86F7E),
    accentSoft = Color(0xFF361F25),
    userBubble = Color(0xFF392128),
    assistantBubble = Color(0xFF1C191F),
    border = Color(0xFF2E2931),
    textPrimary = Color(0xFFF2ECEE),
    textSecondary = Color(0xFFC2B7BC),
    textMuted = Color(0xFF8D8086),
    ok = Color(0xFF4ADE80),
    okSoft = Color(0xFF143322),
    warn = Color(0xFFFBBF24),
    danger = Color(0xFFEF6C6C),
    codeBg = Color(0xFF0E0D11),
    codeHeader = Color(0xFF1E1B24),
    codeText = Color(0xFFE8E4EE),
    thinkBg = Color(0xFF171419),
    isDark = true
)

val LocalIlykPalette = staticCompositionLocalOf { LightIlykPalette }

@Composable
fun IlykAgentTheme(
    themeMode: String = "auto",
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val palette = if (dark) DarkIlykPalette else LightIlykPalette
    val colorScheme = if (dark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            background = palette.bg,
            onBackground = palette.textPrimary,
            surface = palette.surface,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceVariant,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.border,
            error = palette.danger
        )
    }

    CompositionLocalProvider(LocalIlykPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
