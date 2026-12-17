package com.wusper.dec.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.wusper.dec.model.ThemeMode

@Immutable
data class WusperColors(
    val paper: Color,
    val ink: Color,
    val muted: Color,
    val hairline: Color,
    val wash: Color,
    val surface: Color,
    val inverseBg: Color,
    val inverseInk: Color,
    val isDark: Boolean,
)

private val LightWusperColors = WusperColors(
    paper = Color(0xFFFFFFFF),
    ink = Color(0xFF0B0B0C),
    muted = Color(0xFF6E6E73),
    hairline = Color(0xFFE4E4E7),
    wash = Color(0xFFF5F5F7),
    surface = Color(0xFFECECF0),
    inverseBg = Color(0xFF0B0B0C),
    inverseInk = Color(0xFFFFFFFF),
    isDark = false,
)

private val DarkWusperColors = WusperColors(
    paper = Color(0xFF0B0B0C),
    ink = Color(0xFFFFFFFF),
    muted = Color(0xFF9A9AA2),
    hairline = Color(0xFF26262A),
    wash = Color(0xFF151518),
    surface = Color(0xFF1E1E22),
    inverseBg = Color(0xFFFFFFFF),
    inverseInk = Color(0xFF0B0B0C),
    isDark = true,
)

val LocalWusperColors = staticCompositionLocalOf { LightWusperColors }

@Composable
fun WusperDecTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = if (dark) DarkWusperColors else LightWusperColors
    val m3Scheme = if (dark) {
        darkColorScheme(
            primary = palette.ink,
            onPrimary = palette.paper,
            background = palette.paper,
            onBackground = palette.ink,
            surface = palette.wash,
            onSurface = palette.ink,
            outline = palette.hairline,
        )
    } else {
        lightColorScheme(
            primary = palette.ink,
            onPrimary = palette.paper,
            background = palette.paper,
            onBackground = palette.ink,
            surface = palette.wash,
            onSurface = palette.ink,
            outline = palette.hairline,
        )
    }

    CompositionLocalProvider(LocalWusperColors provides palette) {
        MaterialTheme(
            colorScheme = m3Scheme,
            content = content,
        )
    }
}
