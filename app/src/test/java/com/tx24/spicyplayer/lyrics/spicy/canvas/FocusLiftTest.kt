package com.tx24.spicyplayer.lyrics.spicy.canvas

import org.junit.Assert.assertEquals
import org.junit.Test

class FocusLiftTest {
    // A phone: focus point 1000 px down, controls and fade from 1500 px, 40 px line gap.
    // Less room below the focus (460 px) than above it (960 px).
    private fun lift(height: Float) = focusLift(height, focusY = 1000f, viewBottom = 1500f, gap = 40f)

    @Test
    fun `a line that fits is centred on the focus point`() {
        assertEquals(100f, lift(200f), 0.01f)
    }

    @Test
    fun `a long wrapped line is lifted until its bottom clears the controls`() {
        // Issue #106: centred, a 1200 px line would end at 1600 px, under the controls.
        val height = 1200f
        val top = 1000f - lift(height)
        assertEquals(1460f, top + height, 0.01f)
    }

    @Test
    fun `a line taller than the view keeps its start in view`() {
        // Too tall for both: the top stops a gap below the edge, the bottom runs off.
        assertEquals(960f, lift(3000f), 0.01f)
    }

    @Test
    fun `a line too tall for the room above keeps its top in view`() {
        // A small window: focus 100 px down, so a 400 px line can rise only 60 px.
        assertEquals(60f, focusLift(400f, focusY = 100f, viewBottom = 900f, gap = 40f), 0.01f)
    }
}
