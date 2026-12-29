package com.tx24.spicyplayer.lyrics.spicy.canvas

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

class WipeFillTest {
    private val lit = Color.White.copy(alpha = 0.85f)
    private val dim = Color.White.copy(alpha = 0.35f)

    @Test
    fun `the gradient is kept while nothing about it changes`() {
        val fill = WipeFill()
        val first = fill.brush(100f, 0.2f, 0.4f, lit, lit, dim, dim)
        assertSame(first, fill.brush(100f, 0.2f, 0.4f, lit, lit, dim, dim))
        assertEquals(Brush.horizontalGradient(0f to lit, 0.2f to lit, 0.4f to dim, 1f to dim, startX = 0f, endX = 100f), first)
    }

    @Test
    fun `any change makes a new one`() {
        val fill = WipeFill()
        var last = fill.brush(100f, 0.2f, 0.4f, lit, lit, dim, dim)
        fun next(brush: Brush) { assertNotSame(last, brush); last = brush }
        next(fill.brush(101f, 0.2f, 0.4f, lit, lit, dim, dim))
        next(fill.brush(101f, 0.3f, 0.4f, lit, lit, dim, dim))
        next(fill.brush(101f, 0.3f, 0.5f, lit, lit, dim, dim))
        next(fill.brush(101f, 0.3f, 0.5f, dim, lit, dim, dim))
        next(fill.brush(101f, 0.3f, 0.5f, dim, dim, dim, dim))
        next(fill.brush(101f, 0.3f, 0.5f, dim, dim, lit, dim))
        next(fill.brush(101f, 0.3f, 0.5f, dim, dim, lit, lit))
    }
}
