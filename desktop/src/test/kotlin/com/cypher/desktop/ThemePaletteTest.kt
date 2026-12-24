package com.cypher.desktop

import com.cypher.desktop.app.AppState
import com.cypher.desktop.core.ThemeColors
import com.cypher.desktop.ui.toPalette
import com.cypher.desktop.ui.vividConnectAccent
import com.cypher.shared.theme.ThemePaletteMath
import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThemePaletteTest {

    @Test
    fun `setAccent derives full WCAG readable desktop palette and persists themeUpdatedAt`() {
        val state = AppState()
        state.setAccent(0xFF00E5FFL)
        val prefs = state.state.value.data.preferences
        val palette = prefs.colors.toPalette()

        assertEquals(0xFF00E5FFL, prefs.accent)
        assertTrue(state.state.value.data.themeUpdatedAt > 0L)
        assertTrue(ThemePaletteMath.contrastRatio(prefs.colors.textPrimary, prefs.colors.background) >= 12f)
        assertTrue(ThemePaletteMath.contrastRatio(prefs.colors.textSecondary, prefs.colors.card) >= 5.5f)
        assertTrue(palette.card != palette.background)
    }

    @Test
    fun `desktop vividConnectAccent matches shared ThemePaletteMath`() {
        val muted = Color(0xFF9D7BB0)
        val vivid = muted.vividConnectAccent()
        assertEquals(Color(ThemePaletteMath.vividConnectArgb(0xFF9D7BB0L)), vivid)
    }
}
