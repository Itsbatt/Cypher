package com.cypher.shared.theme

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemePaletteMathTest {

    @Test
    fun `deriveFromAccent guarantees readable WCAG contrast across all extreme hues`() {
        val accents = listOf(
            0xFF9D7BB0L,
            0xFFFF0000L,
            0xFFFFFF00L,
            0xFF00FF00L,
            0xFF00E5FFL,
            0xFF0B1233L,
            0xFF000000L,
            0xFFFFFFFFL
        )
        accents.forEach { input ->
            val palette = ThemePaletteMath.deriveFromAccent(input)
            val onAccent = ThemePaletteMath.bestOnColor(palette.accent)
            assertTrue(ThemePaletteMath.contrastRatio(palette.textPrimary, palette.background) >= 12f)
            assertTrue(ThemePaletteMath.contrastRatio(palette.textPrimary, palette.card) >= 10f)
            assertTrue(ThemePaletteMath.contrastRatio(palette.textSecondary, palette.card) >= 5.5f)
            assertTrue(ThemePaletteMath.contrastRatio(palette.accent, palette.card) >= 3.0f)
            assertTrue(ThemePaletteMath.contrastRatio(onAccent, palette.accent) >= 4.4f)
        }
    }

    @Test
    fun `vividConnectArgb boosts muted accents while preserving hue and keeping white for grayscale`() {
        val mutedLavender = 0xFF9D7BB0L
        val vivid = ThemePaletteMath.vividConnectArgb(mutedLavender)
        val origHsv = SharedHsvColor.fromArgb(mutedLavender)
        val vividHsv = SharedHsvColor.fromArgb(vivid)

        assertTrue(vividHsv.saturation > origHsv.saturation)
        assertTrue(vividHsv.value >= 0.92f)
        assertEquals(ThemePaletteMath.WHITE_ARGB, ThemePaletteMath.vividConnectArgb(0xFFFFFFFFL))
    }
}
