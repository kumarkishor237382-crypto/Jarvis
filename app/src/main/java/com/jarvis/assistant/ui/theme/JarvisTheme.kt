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
    val liveDot: Color,
    val isDark: Boolean
)

val StarkCyanPalette = JarvisPalette(
    scheme = HudColorScheme.STARK_CYAN,
    background = Color(0xFF03060A),
    surface = Color(0xC7060D16),
    primary = Color(0xFFF0FAFF),
    secondary = Color(0xFF7CA7C8),
    divider = Color(0x3800E5FF),
    gridBorder = Color(0x5200E5FF),
    accentCyan = Color(0xFF00E5FF),
    accentBlue = Color(0xFF0088CC),
    highlight = Color(0xFFE0FFFF),
    accentIndigo = Color(0xFF061321),
    accentGold = Color(0xFFFFB800),
    accentAlert = Color(0xFFFF2A4B),
    liveDot = Color(0xFF00FF88),
    isDark = true
)

val JarvisGoldPalette = JarvisPalette(
    scheme = HudColorScheme.JARVIS_GOLD,
    background = Color(0xFF060401),
    surface = Color(0xC7140D03),
    primary = Color(0xFFFFFBEB),
    secondary = Color(0xFFC9A978),
    divider = Color(0x38FFB800),
    gridBorder = Color(0x52FFB800),
    accentCyan = Color(0xFFFFB800),
    accentBlue = Color(0xFFCC7A00),
    highlight = Color(0xFFFFF3C4),
    accentIndigo = Color(0xFF1A1104),
    accentGold = Color(0xFFFFB800),
    accentAlert = Color(0xFFFF2A4B),
    liveDot = Color(0xFF00FF88),
    isDark = true
)

val ShadowMonarchPalette = JarvisPalette(
    scheme = HudColorScheme.SHADOW_MONARCH,
    background = Color(0xFF05020A),
    surface = Color(0xC70E071A),
    primary = Color(0xFFF5F0FF),
    secondary = Color(0xFFA78BFA),
    divider = Color(0x389D4EDD),
    gridBorder = Color(0x529D4EDD),
    accentCyan = Color(0xFF9D4EDD),
    accentBlue = Color(0xFF00D4FF),
    highlight = Color(0xFFE0F7FF),
    accentIndigo = Color(0xFF160B29),
    accentGold = Color(0xFF00D4FF),
    accentAlert = Color(0xFFFF2A4B),
    liveDot = Color(0xFF00FF88),
    isDark = true
)

val Mark85CrimsonPalette = JarvisPalette(
    scheme = HudColorScheme.MARK_85_CRIMSON,
    background = Color(0xFF090204),
    surface = Color(0xC719070B),
    primary = Color(0xFFFFF1F3),
    secondary = Color(0xFFC98A95),
    divider = Color(0x38FF2A4B),
    gridBorder = Color(0x52FF2A4B),
    accentCyan = Color(0xFFFF2A4B),
    accentBlue = Color(0xFFFFB800),
    highlight = Color(0xFFFFE5B4),
    accentIndigo = Color(0xFF21070C),
    accentGold = Color(0xFFFFB800),
    accentAlert = Color(0xFFFF2A4B),
    liveDot = Color(0xFF00FF88),
    isDark = true
)

val MayaRosePalette = JarvisPalette(
    scheme = HudColorScheme.MAYA_ROSE,
    background = Color(0xFF0A0308),
    surface = Color(0xC7180814),
    primary = Color(0xFFFFF1F6),
    secondary = Color(0xFFD8A8C0),
    divider = Color(0x38FF4DA6),
    gridBorder = Color(0x52FF4DA6),
    accentCyan = Color(0xFFFF4DA6),
    accentBlue = Color(0xFFC026D3),
    highlight = Color(0xFFFFD6EB),
    accentIndigo = Color(0xFF200A1B),
    accentGold = Color(0xFFFF9EC7),
    accentAlert = Color(0xFFFF3B5C),
    liveDot = Color(0xFF00FF88),
    isDark = true
)

val LightMayaRosePalette = JarvisPalette(
    scheme = HudColorScheme.MAYA_ROSE,
    background = Color(0xFFFFF5F9),
    surface = Color(0xE6FFFFFF),
    primary = Color(0xFF2B0B1E),
    secondary = Color(0xFF7E4968),
    divider = Color(0x40D91E7F),
    gridBorder = Color(0x52D91E7F),
    accentCyan = Color(0xFFD91E7F),
    accentBlue = Color(0xFF9333EA),
    highlight = Color(0xFFF472B6),
    accentIndigo = Color(0xFFFCE7F3),
    accentGold = Color(0xFFBE185D),
    accentAlert = Color(0xFFD92647),
    liveDot = Color(0xFF00A859),
    isDark = false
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
    liveDot = Color(0xFF00A859),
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
    liveDot = Color(0xFF00A859),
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
        isDark && hudScheme == HudColorScheme.SHADOW_MONARCH -> ShadowMonarchPalette
        isDark && hudScheme == HudColorScheme.MARK_85_CRIMSON -> Mark85CrimsonPalette
        isDark && hudScheme == HudColorScheme.MAYA_ROSE -> MayaRosePalette
        isDark -> StarkCyanPalette
        hudScheme == HudColorScheme.JARVIS_GOLD -> LightJarvisGoldPalette
        hudScheme == HudColorScheme.MAYA_ROSE -> LightMayaRosePalette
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
