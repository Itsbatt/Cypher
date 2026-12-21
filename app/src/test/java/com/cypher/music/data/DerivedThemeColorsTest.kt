package com.cypher.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DerivedThemeColorsTest {

    @Test
    fun `fromAccent guarantees readable WCAG contrast across all extreme hues`() {
        val testColors = listOf(
            0xFF9D7BB0L, // Lavender
            0xFFFF0000L, // Pure red
            0xFFFFFF00L, // Pure yellow
            0xFF00FF00L, // Pure green
            0xFF00E5FFL, // Electric cyan
            0xFF0B1233L, // Very dark navy
            0xFF000000L, // Pure black
            0xFFFFFFFFL, // Pure white
            0xFFFF334BL  // Coral
        )

        testColors.forEach { input ->
            val derived = DerivedThemeColors.fromAccent(input)
            val onAccent = DerivedThemeColors.bestOnColor(derived.accent)

            val primaryOnBg = DerivedThemeColors.contrastRatio(derived.textPrimary, derived.background)
            val primaryOnCard = DerivedThemeColors.contrastRatio(derived.textPrimary, derived.card)
            val secondaryOnCard = DerivedThemeColors.contrastRatio(derived.textSecondary, derived.card)
            val accentOnCard = DerivedThemeColors.contrastRatio(derived.accent, derived.card)
            val textOnAccent = DerivedThemeColors.contrastRatio(onAccent, derived.accent)

            assertTrue("Primary text on bg contrast too low ($primaryOnBg) for #${input.toString(16)}", primaryOnBg >= 12f)
            assertTrue("Primary text on card contrast too low ($primaryOnCard) for #${input.toString(16)}", primaryOnCard >= 10f)
            assertTrue("Secondary text on card contrast too low ($secondaryOnCard) for #${input.toString(16)}", secondaryOnCard >= 5.5f)
            assertTrue("Accent on card contrast too low ($accentOnCard) for #${input.toString(16)}", accentOnCard >= 3.0f)
            assertTrue("OnAccent text contrast too low ($textOnAccent) for #${input.toString(16)}", textOnAccent >= 4.4f)
        }
    }

    @Test
    fun `bestOnColor selects dark ink on bright accents and white on dark accents`() {
        val onYellow = DerivedThemeColors.bestOnColor(0xFFFFFF00L)
        val onWhite = DerivedThemeColors.bestOnColor(0xFFFFFFFFL)
        val onCyan = DerivedThemeColors.bestOnColor(0xFF00E5FFL)
        val onDeepPurple = DerivedThemeColors.bestOnColor(0xFF651FFFL)

        assertTrue("Yellow should use dark ink", DerivedThemeColors.relativeLuminance(onYellow) < 0.1f)
        assertTrue("White should use dark ink", DerivedThemeColors.relativeLuminance(onWhite) < 0.1f)
        assertTrue("Cyan should use dark ink", DerivedThemeColors.relativeLuminance(onCyan) < 0.1f)
        assertTrue("Deep purple should use white ink", DerivedThemeColors.relativeLuminance(onDeepPurple) > 0.9f)
    }

    @Test
    fun `fromAccent keeps grayscale neutral for white accents`() {
        val derived = DerivedThemeColors.fromAccent(0xFFFFFFFFL)
        val bgHsv = HsvColor.fromArgb(derived.background)
        val cardHsv = HsvColor.fromArgb(derived.card)
        assertEquals(0f, bgHsv.saturation, 0.01f)
        assertEquals(0f, cardHsv.saturation, 0.01f)
    }

    @Test
    fun `withAdaptiveAccent updates surfaces text and liquid glass colors together`() {
        val updated = ThemePreferences().withAdaptiveAccent(0xFFFF334BL)
        assertEquals(0xFFFF334BL, updated.accentColor)
        assertEquals(0xFFFF334BL, updated.liquidGlassConfig.customColor1)
        assertNotEquals(ThemePreferences().customBackground, updated.customBackground)
        assertNotEquals(ThemePreferences().customCard, updated.customCard)
        assertTrue(updated.customSeparator != null)
        assertTrue(updated.customTextPrimary != null)
        assertTrue(updated.customTextSecondary != null)
    }
}
