package com.tx24.spicyplayer.ui.share

import com.tx24.spicyplayer.ui.background.CoverColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsCardColorsTest {
    private val red = 0xFFD03030.toInt()
    private val blue = 0xFF3050D0.toInt()
    private val yellow = 0xFFF5E663.toInt()

    private fun hue(color: Int): Char {
        val r = color shr 16 and 0xFF
        val g = color shr 8 and 0xFF
        val b = color and 0xFF
        return if (r >= g && r >= b) 'r' else if (g >= b) 'g' else 'b'
    }

    @Test
    fun `a cover of two colours gives both`() {
        val (first, second) = LyricsCard.twoColors(IntArray(2_304) { if (it % 3 == 0) blue else red })
        assertEquals(setOf('r', 'b'), setOf(hue(first), hue(second)))
    }

    @Test
    fun `a cover of one colour gives two shades of it`() {
        val (first, second) = LyricsCard.twoColors(IntArray(2_304) { red })
        assertEquals('r', hue(first))
        assertEquals('r', hue(second))
        assertNotEquals(first, second)
    }

    @Test
    fun `white text reads on whatever comes out`() {
        listOf(red, blue, yellow, 0xFFFFFFFF.toInt(), 0xFF000000.toInt()).forEach { color ->
            val (first, second) = LyricsCard.twoColors(IntArray(2_304) { if (it % 2 == 0) color else yellow })
            assertTrue(CoverColors.contrastWithWhite(first) >= 4.4)
            assertTrue(CoverColors.contrastWithWhite(second) >= 4.4)
        }
    }
}
