package com.tx24.spicyplayer.ui.background

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundFeelTest {
    private fun luma(c: Color) = 0.213f * c.red + 0.715f * c.green + 0.072f * c.blue

    @Test fun `nothing is filtered at 100 percent`() {
        assertNull(BackgroundFeel().filter())
        assertNotNull(BackgroundFeel(colours = 0.5f).filter())
        val color = Color(0.2f, 0.5f, 0.8f, 0.4f)
        assertEquals(color, color.withSaturation(1f))
    }

    @Test fun `colours go grey and get stronger as bright as they were`() {
        val color = Color(0.3f, 0.4f, 0.5f, 0.4f)
        val grey = color.withSaturation(0f)
        assertEquals(grey.red, grey.green, 0.01f)
        assertEquals(grey.green, grey.blue, 0.01f)
        val strong = color.withSaturation(2f)
        assertTrue(strong.blue - strong.red > color.blue - color.red)
        for (c in listOf(grey, strong)) {
            assertTrue(abs(luma(c) - luma(color)) < 0.01f)
            assertEquals(color.alpha, c.alpha, 0.01f)
        }
    }

    @Test fun `the canvas glow takes the strength too`() {
        // One flat orange frame: the glow is that colour, graded.
        val frame = IntArray(16) { 0xFF80603E.toInt() }
        fun shown(colours: Float) = AmbientImage(4, 4, colours).draw(frame, 4, 4)[5]
        fun spread(argb: Int): Int { val r = argb shr 16 and 0xFF; val b = argb and 0xFF; return r - b }
        assertTrue(abs(spread(shown(0f))) <= 1)
        assertTrue(spread(shown(1f)) > spread(shown(0.5f)))
        assertTrue(spread(shown(1.5f)) > spread(shown(1f)))
    }
}
