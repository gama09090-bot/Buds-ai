package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.budsai.data.preferences.AppThemeMode

private val AmoledDarkColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = Color(0xFF03141E),
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = Color(0xFFB5F5FF),
    secondary = AuroraViolet,
    onSecondary = Color(0xFF0D0624),
    secondaryContainer = VioletContainerDark,
    onSecondaryContainer = Color(0xFFE0D7FF),
    tertiary = EmeraldPulse,
    onTertiary = Color(0xFF022010),
    background = AmoledBlack,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF172238),
    error = CoralAlert,
    onError = Color(0xFF28030B)
)

private val OriginLightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = Color.White,
    primaryContainer = CobaltContainerLight,
    onPrimaryContainer = Color(0xFF00254D),
    secondary = IndigoSecondary,
    onSecondary = Color.White,
    secondaryContainer = IndigoContainerLight,
    onSecondaryContainer = Color(0xFF1C1060),
    tertiary = Color(0xFF00875A),
    onTertiary = Color.White,
    background = FrostCanvas,
    onBackground = TextPrimaryLight,
    surface = FrostCard,
    onSurface = TextPrimaryLight,
    surfaceVariant = FrostSurfaceHigh,
    onSurfaceVariant = TextSecondaryLight,
    outline = FrostBorder,
    outlineVariant = Color(0xFFE0E8F4),
    error = Color(0xFFD32F4F),
    onError = Color.White
)

@Composable
fun BudsAiTheme(
    themeMode: AppThemeMode = AppThemeMode.AMOLED_DARK,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        AppThemeMode.AMOLED_DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (darkTheme) AmoledDarkColorScheme else OriginLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
