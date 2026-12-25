package com.example.mutqan.ui.mushaf

import com.example.mutqan.data.Palette
import com.example.mutqan.ui.theme.paletteColors
import com.example.mutqan.ui.theme.paperColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MushafAccentTest {
    @Test
    fun `the accent can be read on every page, whichever theme the app has`() {
        for (palette in Palette.entries) for (appIsDark in listOf(false, true)) {
            val accent = (paletteColors(palette, appIsDark) ?: paperColors(appIsDark)).primary
            for (page in MushafTheme.entries) {
                val colors = page.colors(appIsDark)
                val shown = contrast(accentOn(colors, accent), colors.bg)
                assertTrue("$palette, dark app $appIsDark, on $page: $shown", shown >= 4.5f)
            }
        }
    }

    @Test
    fun `an accent that is clear already is left as it is`() {
        val green = paperColors(dark = false).primary
        assertEquals(green, accentOn(MushafTheme.PARCHMENT.colors(false), green))
    }
}
