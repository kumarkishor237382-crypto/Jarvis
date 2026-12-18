package com.jarvis.assistant.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.jarvis.assistant.data.HudColorScheme

@Immutable
data class JarvisPalette(
    val scheme: HudColorScheme,
    val background: Color,
    val surface: Color,
    val primary: Color,
    val secondary: Color,
    val divider: Color,
    val gridBorder: Color,
    val accentCyan: Color,
    val accentBlue: Color,
    val highlight: Color,
    val accentIndigo: Color,
    val accentGold: Color,
    val accentAlert: Color,
    val isDark: Boolean
)

val StarkCyanPalette = JarvisPalette(
    scheme = HudColorScheme.STARK_CYAN,
    background = Color(0xFF030712),
    surface = Color(0xCC091326),
    primary = Color(0xFFF0F9FF),
    secondary = Color(0xFF7FA6C9),
    divider = Color(0x3800E5FF),
    gridBorder = Color(0x4700E5FF),
    accentCyan = Color(0xFF00E5FF),
    accentBlue = Color(0xFF007BFF),
    highlight = Color(0xFFA5F3FC),
    accentIndigo = Color(0xFF091326),
    accentGold = Color(0xFFFFB300),
    accentAlert = Color(0xFFFF3B5C),
    isDark = true
)

val JarvisGoldPalette = JarvisPalette(
    scheme = HudColorScheme.JARVIS_GOLD,
    background = Color(0xFF0B0702),
    surface = Color(0xCC1A1205),
    primary = Color(0xFFFFFBEB),
    secondary = Color(0xFFC9A978),
    divider = Color(0x38FFB300),
    gridBorder = Color(0x47FFB300),
    accentCyan = Color(0xFFFFB300),
    accentBlue = Color(0xFFFF6F00),
    highlight = Color(0xFFFFE082),
    accentIndigo = Color(0xFF1A1205),
    accentGold = Color(0xFFFFB300),
    accentAlert = Color(0xFFFF3B5C),
    isDark = true
)

val LightStarkCyanPalette = JarvisPalette(
    scheme = HudColorScheme.STARK_CYAN,
    background = Color(0xFFF4F8FC),
    surface = Color(0xE6FFFFFF),
    primary = Color(0xFF091326),
    secondary = Color(0xFF475569),
    divider = Color(0x400077B6),
    gridBorder = Color(0x520077B6),
    accentCyan = Color(0xFF0077B6),
    accentBlue = Color(0xFF004E98),
    highlight = Color(0xFF00B4D8),
    accentIndigo = Color(0xFFE3EEF9),
    accentGold = Color(0xFFB36B00),
    accentAlert = Color(0xFFD92647),
    isDark = false
)

val LightJarvisGoldPalette = JarvisPalette(
    scheme = HudColorScheme.JARVIS_GOLD,
    background = Color(0xFFFDF9F0),
    surface = Color(0xE6FFFBEB),
    primary = Color(0xFF1A1205),
    secondary = Color(0xFF6E5734),
    divider = Color(0x40B36B00),
    gridBorder = Color(0x52B36B00),
    accentCyan = Color(0xFFC77700),
    accentBlue = Color(0xFFD95300),
    highlight = Color(0xFFF59E0B),
    accentIndigo = Color(0xFFFEF3C7),
    accentGold = Color(0xFFC77700),
    accentAlert = Color(0xFFD92647),
    isDark = false
)

val LocalJarvisPalette = staticCompositionLocalOf { StarkCyanPalette }

object JarvisTypography {
    val bodyLight = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Light,
        fontSize = 16.sp,
        lineHeight = 22.sp
    )

    val titleLight = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Light,
        fontSize = 20.sp,
        lineHeight = 26.sp
    )

    val statusMono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        letterSpacing = 2.0.sp
    )

    val hudTelemetry = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 10.sp,
        letterSpacing = 1.4.sp
    )
}

@Composable
fun JarvisTheme(
    hudScheme: HudColorScheme = HudColorScheme.STARK_CYAN,
    isDark: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = when {
        isDark && hudScheme == HudColorScheme.JARVIS_GOLD -> JarvisGoldPalette
        isDark -> StarkCyanPalette
        hudScheme == HudColorScheme.JARVIS_GOLD -> LightJarvisGoldPalette
        else -> LightStarkCyanPalette
    }
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val activity = view.context as? Activity ?: return@SideEffect
            val window = activity.window
            val bgArgb = palette.background.toArgb()
            window.statusBarColor = bgArgb
            window.navigationBarColor = bgArgb
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !isDark
            controller.isAppearanceLightNavigationBars = !isDark
        }
    }

    val materialColors = if (isDark) {
        darkColorScheme(
            primary = palette.primary,
            onPrimary = palette.background,
            background = palette.background,
            onBackground = palette.primary,
            surface = palette.background,
            onSurface = palette.primary,
            secondary = palette.secondary,
            outline = palette.divider
        )
    } else {
        lightColorScheme(
            primary = palette.primary,
            onPrimary = palette.background,
            background = palette.background,
            onBackground = palette.primary,
            surface = palette.background,
            onSurface = palette.primary,
            secondary = palette.secondary,
            outline = palette.divider
        )
    }

    CompositionLocalProvider(LocalJarvisPalette provides palette) {
        MaterialTheme(
            colorScheme = materialColors,
            content = content
        )
    }
}
