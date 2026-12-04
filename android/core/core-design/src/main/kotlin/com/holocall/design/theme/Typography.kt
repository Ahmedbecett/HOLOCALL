package com.holocall.design.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.isUnspecified
import androidx.compose.ui.unit.sp

/**
 * HOLOCALL's shared type scale. Android's sans-serif family uses the platform
 * font fallback for Arabic and other scripts while keeping Latin text on the
 * native sans face. Tracking is intentionally neutral so Arabic joining is not
 * visually pulled apart.
 */
private val HoloSans = FontFamily.SansSerif

val HolocallTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Bold,
        fontSize = 48.sp,
        lineHeight = 56.sp,
    ),
    headlineLarge = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 40.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 24.sp,
        lineHeight = 32.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 29.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        lineHeight = 24.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 25.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 23.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = HoloSans,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)


/**
 * The type scale for the user's chosen font personality.
 *
 * Only the family and the tracking change: sizes, weights and line heights stay
 * on one scale so layouts never reflow when the font changes, and Arabic keeps
 * its natural joining because the families are the platform's own.
 */
fun holocallTypographyFor(style: AppFontStyle): Typography {
    if (style == AppFontStyle.SYSTEM) return HolocallTypography
    val family = when (style) {
        AppFontStyle.SERIF -> FontFamily.Serif
        AppFontStyle.MONO -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }
    val extraTracking = if (style == AppFontStyle.WIDE) 0.6.sp else 0.sp
    fun TextStyle.restyled(): TextStyle = copy(
        fontFamily = family,
        // TextUnit has no `+` operator in this Compose version, and Unspecified
        // must stay unspecified so Material keeps its per-style default.
        letterSpacing = if (letterSpacing.isUnspecified || extraTracking.value == 0f) {
            letterSpacing
        } else {
            (letterSpacing.value + extraTracking.value).sp
        },
    )
    return Typography(
        displayLarge = HolocallTypography.displayLarge.restyled(),
        displayMedium = HolocallTypography.displayMedium.restyled(),
        displaySmall = HolocallTypography.displaySmall.restyled(),
        headlineLarge = HolocallTypography.headlineLarge.restyled(),
        headlineMedium = HolocallTypography.headlineMedium.restyled(),
        headlineSmall = HolocallTypography.headlineSmall.restyled(),
        titleLarge = HolocallTypography.titleLarge.restyled(),
        titleMedium = HolocallTypography.titleMedium.restyled(),
        titleSmall = HolocallTypography.titleSmall.restyled(),
        bodyLarge = HolocallTypography.bodyLarge.restyled(),
        bodyMedium = HolocallTypography.bodyMedium.restyled(),
        bodySmall = HolocallTypography.bodySmall.restyled(),
        labelLarge = HolocallTypography.labelLarge.restyled(),
        labelMedium = HolocallTypography.labelMedium.restyled(),
        labelSmall = HolocallTypography.labelSmall.restyled(),
    )
}
