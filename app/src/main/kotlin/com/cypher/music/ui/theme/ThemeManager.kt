package com.cypher.music.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.cypher.music.data.DerivedThemeColors
import com.cypher.music.data.HsvColor
import com.cypher.music.data.SurfaceStyle
import com.cypher.music.data.ThemePreferences

/** Returns crisp white or dark ink depending on which has higher WCAG contrast on this colour. */
fun Color.contrastingContentColor(): Color =
    Color(DerivedThemeColors.bestOnColor(this.toArgb().toLong() and 0xFFFFFFFFL))

/**
 * Produces a brighter, more saturated variation of this theme accent for active Cypher Connect
 * indicators (e.g. a soft muted lavender becomes a luminous vivid purple) so remote playback
 * stands out without clashing with the user's custom palette.
 */
fun Color.vividConnectAccent(): Color {
    val argb = 0xFF000000L or (this.toArgb().toLong() and 0x00FFFFFFL)
    val hsv = HsvColor.fromArgb(argb)
    if (hsv.saturation < 0.08f) return Color(0xFFFFFFFF)
    val vividSat = (hsv.saturation + 0.30f).coerceIn(0.55f, 0.88f)
    val vividVal = maxOf(hsv.value, 0.96f).coerceIn(0.92f, 1.0f)
    return Color(HsvColor(hsv.hue, vividSat, vividVal).toArgb())
}

data class ResolvedThemeColors(
    val background: Color,
    val cardBackground: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    val primary: Color,
    val separator: Color,
    val isDark: Boolean
) {
    val card: Color get() = cardBackground
}

object ThemeResolver {
    fun resolve(
        prefs: ThemePreferences,
        artworkPalette: AmbientArtworkColors? = null
    ): ResolvedThemeColors {
        val accent = Color(prefs.accentColor)
        val onAccent = Color(DerivedThemeColors.bestOnColor(prefs.accentColor))
        val isDark = prefs.surfaceStyle != SurfaceStyle.LIGHT_CLEAN

        val background = Color(prefs.customBackground)
        val cardBackground = Color(prefs.customCard)
        val border = if (prefs.hasBorder) {
            prefs.customSeparator?.let { Color(it).copy(alpha = 0.55f) } ?: Color.White.copy(alpha = 0.12f)
        } else {
            Color.Transparent
        }

        val textPrimary = if (isDark) {
            prefs.customTextPrimary?.let { Color(it) } ?: Color(0xFFFFFFFF)
        } else {
            Color(0xFF09090B)
        }
        val textSecondary = if (isDark) {
            prefs.customTextSecondary?.let { Color(it) } ?: Color(0xFFA1A1AA)
        } else {
            Color(0xFF71717A)
        }

        return ResolvedThemeColors(
            background = background,
            cardBackground = cardBackground,
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            accent = accent,
            onAccent = onAccent,
            primary = accent,
            separator = border,
            isDark = isDark
        )
    }
}
