package com.tx24.spicyplayer.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayTapTest {
    @Test
    fun `a long swipe to the side skips, a short or slanted one does nothing`() {
        assertEquals(OverlayTap.Next, swiped(-120f, 10f, 100f))
        assertEquals(OverlayTap.Previous, swiped(120f, -40f, 100f))
        assertEquals(OverlayTap.Nothing, swiped(-90f, 0f, 100f))
        assertEquals(OverlayTap.Nothing, swiped(-120f, 80f, 100f))
        assertEquals(OverlayTap.Nothing, swiped(0f, 300f, 100f))
    }
}
