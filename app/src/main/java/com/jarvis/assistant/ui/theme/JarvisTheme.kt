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

@Immutable
data class JarvisPalette(
    val background: Color,
    val primary: Color,
    val secondary: Color,
    val divider: Color,
    val accentCyan: Color,
    val accentBlue: Color,
    val accentIndigo: Color,
    val accentGold: Color,
    val accentAlert: Color,
    val isDark: Boolean
)

val DarkJarvisPalette = JarvisPalette(
    background = Color(0xFF040812),
    primary = Color(0xFFF2F8FF),
    secondary = Color(0xFF93ADC9),
    divider = Color(0xFF172844),
    accentCyan = Color(0xFF00E5FF),
    accentBlue = Color(0xFF007BFF),
    accentIndigo = Color(0xFF0A1128),
    accentGold = Color(0xFFFFB300),
    accentAlert = Color(0xFFFF3B5C),
    isDark = true
)

val LightJarvisPalette = JarvisPalette(
    background = Color(0xFFF7FAFD),
    primary = Color(0xFF0A1128),
    secondary = Color(0xFF475569),
    divider = Color(0xFFCBD5E1),
    accentCyan = Color(0xFF0077B6),
    accentBlue = Color(0xFF004E98),
    accentIndigo = Color(0xFFE3EEF9),
    accentGold = Color(0xFFB36B00),
    accentAlert = Color(0xFFC62828),
    isDark = false
)

val LocalJarvisPalette = staticCompositionLocalOf { DarkJarvisPalette }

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
        letterSpacing = 2.4.sp
    )
}

@Composable
fun JarvisTheme(
    isDark: Boolean,
    content: @Composable () -> Unit
) {
    val palette = if (isDark) DarkJarvisPalette else LightJarvisPalette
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
