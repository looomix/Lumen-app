package com.lumen.network.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import com.lumen.network.data.ThemeMode

data class LumenColors(
    val bg: Color,
    val bgElevated: Color,
    val surface: Color,
    val surfaceStrong: Color,
    val border: Color,
    val text: Color,
    val textSub: Color,
    val primary: Color,
    val secondary: Color,
    val tertiary: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val isDark: Boolean
)

val DarkColors = LumenColors(
    bg = Color(0xFF070B14),
    bgElevated = Color(0xFF0B1220),
    surface = Color(0xFF121B2B),
    surfaceStrong = Color(0xFF1A2538),
    border = Color(0x22FFFFFF),
    text = Color(0xFFF3F6FF),
    textSub = Color(0xFF96A3BC),
    primary = Color(0xFF7C9CFF),
    secondary = Color(0xFFA97BFF),
    tertiary = Color(0xFF35D8E8),
    success = Color(0xFF3EDDA6),
    warning = Color(0xFFFFC46B),
    danger = Color(0xFFFF6F85),
    isDark = true
)

val LightColors = LumenColors(
    bg = Color(0xFFF5F7FB),
    bgElevated = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceStrong = Color(0xFFEDF1F8),
    border = Color(0x1A1B2A41),
    text = Color(0xFF131B2E),
    textSub = Color(0xFF6B7891),
    primary = Color(0xFF3B63E8),
    secondary = Color(0xFF7B45D6),
    tertiary = Color(0xFF0FA8BC),
    success = Color(0xFF12A97B),
    warning = Color(0xFFD98718),
    danger = Color(0xFFE14B65),
    isDark = false
)

val MidnightColors = LumenColors(
    bg = Color(0xFF030509),
    bgElevated = Color(0xFF080D18),
    surface = Color(0xFF0D1524),
    surfaceStrong = Color(0xFF151F33),
    border = Color(0x26AFC6FF),
    text = Color(0xFFE9F0FF),
    textSub = Color(0xFF8494B3),
    primary = Color(0xFF5B8DEF),
    secondary = Color(0xFF8B6DFF),
    tertiary = Color(0xFF2BC7DB),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF6B),
    danger = Color(0xFFFF6B81),
    isDark = true
)

val OceanColors = LumenColors(
    bg = Color(0xFF04141C),
    bgElevated = Color(0xFF08202C),
    surface = Color(0xFF0C2C3C),
    surfaceStrong = Color(0xFF123A4E),
    border = Color(0x2A7FE7FF),
    text = Color(0xFFE6F8FF),
    textSub = Color(0xFF8FB8C9),
    primary = Color(0xFF2FC6E0),
    secondary = Color(0xFF4D9BFF),
    tertiary = Color(0xFF67E8C8),
    success = Color(0xFF3FE0B0),
    warning = Color(0xFFFFC86B),
    danger = Color(0xFFFF7089),
    isDark = true
)

val AuroraColors = LumenColors(
    bg = Color(0xFF071016),
    bgElevated = Color(0xFF0C1A22),
    surface = Color(0xFF11242E),
    surfaceStrong = Color(0xFF193441),
    border = Color(0x2694FFE0),
    text = Color(0xFFF0FFF8),
    textSub = Color(0xFF9ABAB3),
    primary = Color(0xFF4BE3A8),
    secondary = Color(0xFF63D2FF),
    tertiary = Color(0xFFD18CFF),
    success = Color(0xFF4BE3A8),
    warning = Color(0xFFFFD166),
    danger = Color(0xFFFF7B8E),
    isDark = true
)

val SunsetColors = LumenColors(
    bg = Color(0xFF120A0C),
    bgElevated = Color(0xFF1C1014),
    surface = Color(0xFF28161B),
    surfaceStrong = Color(0xFF362027),
    border = Color(0x2AFFB08A),
    text = Color(0xFFFFF3EC),
    textSub = Color(0xFFC2A29A),
    primary = Color(0xFFFF9A62),
    secondary = Color(0xFFFF6F91),
    tertiary = Color(0xFFFFD166),
    success = Color(0xFF6FE0A8),
    warning = Color(0xFFFFC857),
    danger = Color(0xFFFF5C7A),
    isDark = true
)

val SakuraColors = LumenColors(
    bg = Color(0xFFFFF6F9),
    bgElevated = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceStrong = Color(0xFFFDE9F1),
    border = Color(0x24D9528A),
    text = Color(0xFF3B1C2A),
    textSub = Color(0xFF8E6A7B),
    primary = Color(0xFFE0568F),
    secondary = Color(0xFF9B6BF2),
    tertiary = Color(0xFF2FB8C6),
    success = Color(0xFF1FA97F),
    warning = Color(0xFFD98A1F),
    danger = Color(0xFFE0455F),
    isDark = false
)

val NordColors = LumenColors(
    bg = Color(0xFF1C222B),
    bgElevated = Color(0xFF232B36),
    surface = Color(0xFF2A3340),
    surfaceStrong = Color(0xFF333F4E),
    border = Color(0x26D8DEE9),
    text = Color(0xFFECEFF4),
    textSub = Color(0xFF9AA7B8),
    primary = Color(0xFF88C0D0),
    secondary = Color(0xFFB48EAD),
    tertiary = Color(0xFF8FBCBB),
    success = Color(0xFFA3BE8C),
    warning = Color(0xFFEBCB8B),
    danger = Color(0xFFBF616A),
    isDark = true
)

val LocalLumenColors: ProvidableCompositionLocal<LumenColors> = compositionLocalOf { DarkColors }

@Composable
fun LumenTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val colors = when (themeMode) {
        ThemeMode.LIGHT -> LightColors
        ThemeMode.DARK -> DarkColors
        ThemeMode.MIDNIGHT -> MidnightColors
        ThemeMode.OCEAN -> OceanColors
        ThemeMode.AURORA -> AuroraColors
        ThemeMode.SUNSET -> SunsetColors
        ThemeMode.SAKURA -> SakuraColors
        ThemeMode.NORD -> NordColors
        ThemeMode.SYSTEM -> if (androidx.compose.foundation.isSystemInDarkTheme()) DarkColors else LightColors
    }
    val scheme = if (colors.isDark) {
        darkColorScheme(
            primary = colors.primary,
            secondary = colors.secondary,
            tertiary = colors.tertiary,
            background = colors.bg,
            surface = colors.surface,
            onPrimary = Color.White,
            onBackground = colors.text,
            onSurface = colors.text
        )
    } else {
        lightColorScheme(
            primary = colors.primary,
            secondary = colors.secondary,
            tertiary = colors.tertiary,
            background = colors.bg,
            surface = colors.surface,
            onPrimary = Color.White,
            onBackground = colors.text,
            onSurface = colors.text
        )
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalLumenColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}