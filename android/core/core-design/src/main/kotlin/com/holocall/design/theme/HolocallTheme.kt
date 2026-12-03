package com.holocall.design.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * HOLOCALL Design System - Color Palette
 * Based on the project specification v1.0
 */
object HolocallColors {
    /**
     * ONE source of truth for colour. The palette flips with [HolocallTheme]
     * (system / light / dark) instead of every screen hard-coding dark values,
     * which is what produced black pages next to white chat pages.
     * Call sites keep using `HolocallColors.TextPrimary` etc. — they are
     * backed by snapshot state, so they re-read on every theme change.
     */
    private var dark: Boolean by androidx.compose.runtime.mutableStateOf(true)

    /** True when the current palette is the dark one. */
    val isDark: Boolean get() = dark

    internal fun setDark(value: Boolean) {
        if (dark != value) dark = value
    }

    // Accents are identical in both modes (brand colours).
    val PrimaryBlue = Color(0xFF397BFF)
    val PrimaryPurple = Color(0xFF875BFF)
    val Success = Color(0xFF28C98A)
    val Warning = Color(0xFFFFB547)
    val Error = Color(0xFFF05C69)
    val GradientBlue = Color(0xFF397BFF)
    val GradientPurple = Color(0xFF875BFF)

    // Primary Colors
    val PrimaryBackground: Color get() = if (dark) Color(0xFF090B12) else Color(0xFFF6F7FB)
    val SecondaryBackground: Color get() = if (dark) Color(0xFF121827) else Color(0xFFFFFFFF)

    // Text Colors
    val TextPrimary: Color get() = if (dark) Color(0xFFFFFFFF) else Color(0xFF14161D)
    val TextSecondary: Color get() = if (dark) Color(0xFFA5AEC0) else Color(0xFF5A6478)

    // Surface Colors
    val SurfaceDark: Color get() = if (dark) Color(0xFF1A1F2E) else Color(0xFFFFFFFF)
    val SurfaceCard: Color get() = if (dark) Color(0xFF1E2333) else Color(0xFFFFFFFF)
    val Divider: Color get() = if (dark) Color(0xFF2A3040) else Color(0xFFDCE2EE)

    // Light-mode surfaces
    val LightSurface: Color get() = if (dark) Color(0xFFF6F7FB) else Color(0xFFFFFFFF)
    val LightBubble: Color get() = if (dark) Color(0xFFFFFFFF) else Color(0xFFFFFFFF)
    val TextOnLight: Color get() = Color(0xFF14161D)
}

/**
 * Dark color scheme for HOLOCALL - the primary theme.
 */
private val DarkColorScheme = darkColorScheme(
    primary = HolocallColors.PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
    onPrimaryContainer = HolocallColors.PrimaryBlue,
    secondary = HolocallColors.PrimaryPurple,
    onSecondary = Color.White,
    secondaryContainer = HolocallColors.PrimaryPurple.copy(alpha = 0.2f),
    onSecondaryContainer = HolocallColors.PrimaryPurple,
    background = HolocallColors.PrimaryBackground,
    onBackground = HolocallColors.TextPrimary,
    surface = HolocallColors.SecondaryBackground,
    onSurface = HolocallColors.TextPrimary,
    surfaceVariant = HolocallColors.SurfaceCard,
    onSurfaceVariant = HolocallColors.TextSecondary,
    error = HolocallColors.Error,
    onError = Color.White,
    outline = HolocallColors.Divider,
)

/**
 * Light color scheme — mirrors the dark palette's hues on light surfaces so
 * HOLOCALL adapts to the device theme (user request: do NOT force dark mode;
 * follow the phone).
 */
private val LightColorScheme = lightColorScheme(
    primary = HolocallColors.PrimaryBlue,
    onPrimary = Color.White,
    primaryContainer = HolocallColors.PrimaryBlue.copy(alpha = 0.15f),
    onPrimaryContainer = Color(0xFF0A2A66),
    secondary = HolocallColors.PrimaryPurple,
    onSecondary = Color.White,
    secondaryContainer = HolocallColors.PrimaryPurple.copy(alpha = 0.15f),
    onSecondaryContainer = Color(0xFF3A1B77),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF14161D),
    surface = Color.White,
    onSurface = Color(0xFF14161D),
    surfaceVariant = Color(0xFFE7EAF2),
    onSurfaceVariant = Color(0xFF4A5266),
    error = HolocallColors.Error,
    onError = Color.White,
    outline = Color(0xFFC6CCDA),
)

/**
 * HOLOCALL Material theme.
 *
 * @param useDarkTheme explicit override; when [null] (the default) the theme
 *   follows [ThemePreference] — System / Light / Dark chosen in Settings — and
 *   falls back to the phone's own setting in System mode.
 */
@Composable
fun HolocallTheme(
    useDarkTheme: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val darkTheme = useDarkTheme
        ?: ThemePreference.isDark(ThemePreference.mode, isSystemInDarkTheme())
    HolocallColors.setDark(darkTheme)
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            // Some devices wrap the view context (DecorContext) — unwrap
            // safely instead of a hard cast, and never let status-bar
            // styling crash the app at boot.
            runCatching {
                var ctx: android.content.Context = view.context
                while (ctx is android.content.ContextWrapper && ctx !is Activity) {
                    ctx = ctx.baseContext
                }
                val window = (ctx as? Activity)?.window ?: return@runCatching
                val systemBarColor = colorScheme.background.toArgb()
                window.statusBarColor = systemBarColor
                window.navigationBarColor = systemBarColor
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !darkTheme
                    isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = HolocallTypography,
        content = content,
    )
}
