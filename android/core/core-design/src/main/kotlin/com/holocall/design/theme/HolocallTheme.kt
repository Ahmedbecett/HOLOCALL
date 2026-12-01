package com.holocall.design.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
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
    // Primary Colors
    val PrimaryBackground = Color(0xFF090B12)       // #090B12 - Main background
    val SecondaryBackground = Color(0xFF121827)      // #121827 - Secondary background
    val PrimaryBlue = Color(0xFF397BFF)              // #397BFF - Primary accent
    val PrimaryPurple = Color(0xFF875BFF)            // #875BFF - Secondary accent

    // Text Colors
    val TextPrimary = Color(0xFFFFFFFF)              // #FFFFFF - Primary text
    val TextSecondary = Color(0xFFA5AEC0)            // #A5AEC0 - Secondary text

    // Status Colors
    val Success = Color(0xFF28C98A)                  // #28C98A - Success
    val Warning = Color(0xFFFFB547)                  // #FFB547 - Warning
    val Error = Color(0xFFF05C69)                    // #F05C69 - Error

    // Gradients
    val GradientBlue = Color(0xFF397BFF)
    val GradientPurple = Color(0xFF875BFF)

    // Surface Colors
    val SurfaceDark = Color(0xFF1A1F2E)
    val SurfaceCard = Color(0xFF1E2333)
    val Divider = Color(0xFF2A3040)

    // Light-mode surfaces (theme follows the device — do NOT force dark)
    val LightSurface = Color(0xFFF6F7FB)
    val LightBubble = Color(0xFFFFFFFF)
    val TextOnLight = Color(0xFF14161D)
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
 * HOLOCALL Theme composable.
 * Follows the DEVICE theme by default (light during the day / dark at night
 * per system setting). The app no longer forces dark mode.
 */
@Composable
fun HolocallTheme(
    useDarkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme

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
                window.statusBarColor = colorScheme.background.toArgb()
                window.navigationBarColor = colorScheme.background.toArgb()
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = !useDarkTheme
                    isAppearanceLightNavigationBars = !useDarkTheme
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
