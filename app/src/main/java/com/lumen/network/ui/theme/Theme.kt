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

val LocalLumenColors: ProvidableCompositionLocal<LumenColors> = compositionLocalOf { DarkColors }

@Composable
fun LumenTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val colors = when (themeMode) {
        ThemeMode.LIGHT -> LightColors
        ThemeMode.DARK -> DarkColors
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
