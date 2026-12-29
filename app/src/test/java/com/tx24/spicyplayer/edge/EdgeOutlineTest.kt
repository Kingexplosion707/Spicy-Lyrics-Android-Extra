package com.tx24.spicyplayer.edge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import kotlin.math.hypot

class EdgeOutlineTest {
    private val radii = floatArrayOf(110f, 110f, 90f, 90f)
    private fun outline(inset: Float = 0f, cutout: EdgeRect? = null, radii: FloatArray = this.radii) =
        EdgeOutline(1080f, 2424f, inset, radii, 400, cutout, 10f)

    @Test
    fun `every point is on the screen and evenly spaced`() {
        for (inset in listOf(0f, 12f, 60f)) {
            val o = outline(inset)
            val step = o.length / o.count
            for (i in 0 until o.count) {
                assertTrue(o.x[i] in inset - 0.01f..1080f - inset + 0.01f)
                assertTrue(o.y[i] in inset - 0.01f..2424f - inset + 0.01f)
                val next = (i + 1) % o.count
                val gap = hypot(o.x[next] - o.x[i], o.y[next] - o.y[i])
                assertTrue("$gap at $i of $step", gap in step * 0.9f..step * 1.01f)
                assertEquals(1f, hypot(o.inX[i], o.inY[i]), 0.001f)
            }
        }
    }

    @Test
    fun `it points into the screen all the way round`() {
        val o = outline()
        for (i in 0 until o.count) {
            assertTrue(o.x[i] + o.inX[i] * 5f in 0f..1080f)
            assertTrue(o.y[i] + o.inY[i] * 5f in 0f..2424f)
            assertTrue((540f - o.x[i]) * o.inX[i] + (1212f - o.y[i]) * o.inY[i] > 0f)
        }
    }

    @Test
    fun `it starts at the middle of the bottom and goes up the left first`() {
        val o = outline()
        assertEquals(540f, o.x[0], 0.01f)
        assertEquals(2424f, o.y[0], 0.01f)
        assertTrue(o.x[100] < 540f)
        assertEquals(0f, EdgeOutline.climb(o.at[0]), 0f)
        assertEquals(1f, EdgeOutline.climb(o.at[200]), 0f)
        assertEquals(EdgeOutline.climb(o.at[40]), EdgeOutline.climb(o.at[360]), 1e-5f)
    }

    @Test
    fun `square corners and corners bigger than the screen work`() {
        for (r in listOf(0f, 5_000f)) {
            val o = outline(radii = FloatArray(4) { r })
            for (i in 0 until o.count) assertTrue(o.x[i].isFinite() && o.y[i].isFinite() && o.inX[i].isFinite())
        }
    }

    @Test
    fun `it stops short of the camera, only in front of it`() {
        val o = outline(cutout = EdgeRect(490f, 40f, 590f, 140f))
        var held = 0
        for (i in 0 until o.count) {
            if (o.y[i] == 0f && o.x[i] in 480f..600f) {
                assertEquals(30f, o.room[i], 0.01f)
                held++
            } else if (o.x[i] == 0f && o.y[i] > 200f) {
                assertEquals(Float.MAX_VALUE, o.room[i], 0f)
            }
        }
        assertTrue(held > 3)
    }

    @Test
    fun `with steps round the corners it has a point at both ends of each, however tight`() {
        for (r in listOf(0f, 40f, 160f)) {
            val o = EdgeOutline(1080f, 2424f, 4f, FloatArray(4) { r }, 288, turns = 12)
            val radius = (r - 4f).coerceAtLeast(0f)
            for ((cx, cy) in listOf(4f to 2420f, 4f to 4f, 1076f to 4f, 1076f to 2420f)) {
                val onSide = (0 until o.count).filter { i ->
                    val alongX = kotlin.math.abs(kotlin.math.abs(o.x[i] - cx) - radius) < 0.01f && o.y[i] == cy && o.inX[i] == 0f
                    val alongY = kotlin.math.abs(kotlin.math.abs(o.y[i] - cy) - radius) < 0.01f && o.x[i] == cx && o.inY[i] == 0f
                    alongX || alongY
                }
                assertTrue("no straight point where the corner at $cx, $cy of $r starts or ends", onSide.isNotEmpty())
            }
            // The way in turns by a little at a time, all the way round.
            for (i in 0 until o.count) {
                val next = (i + 1) % o.count
                assertTrue(o.inX[i] * o.inX[next] + o.inY[i] * o.inY[next] > 0.98f)
                if (i > 0) assertTrue(o.at[i] >= o.at[i - 1])
            }
        }
    }

    @Test
    fun `it can go round a rectangle anywhere, as the camera`() {
        val o = EdgeOutline(90f, 90f, 0f, FloatArray(4) { 45f }, 48, turns = 12, left = 495f, top = 40f)
        assertEquals(EdgeRect(495f, 40f, 585f, 130f), o.bounds)
        assertEquals(45f, o.most, 0f)
        for (i in 0 until o.count) assertEquals(45f, hypot(o.x[i] - 540f, o.y[i] - 85f), 0.01f)
    }

    @Test fun `the strips hold all of the light and leave the middle free`() {
        val radii = FloatArray(4) { 120f }
        val camera = EdgeRect(495f, 40f, 585f, 130f)
        for (style in EdgeStyle.entries) {
            val look = EdgeLook(style = style)
            val dp = 2.6f
            val ring = EdgeRect(camera.left - 60f, camera.top - 60f, camera.right + 60f, camera.bottom + 60f)
            val strips = edgeStrips(1080, 2424, look.depth * dp, 120f, ring)
            fun held(x: Float, y: Float) = strips.any { it.near(x, y, 0.01f) }
            val o = EdgeOutline(1080f, 2424f, look.inset * dp + look.thickness * dp / 2, radii, 288, camera)
            // The line, and as far in as the style reaches from there.
            val far = look.depth * dp - (look.inset + look.thickness / 2) * dp
            for (i in 0 until o.count) for (part in 0..4) {
                val d = far * part / 4f * 0.99f
                val x = o.x[i] + o.inX[i] * d
                val y = o.y[i] + o.inY[i] * d
                assertTrue("$style point $i at $d", held(x, y))
            }
            assertTrue(held(540f, ring.bottom - 1f))
            assertFalse(held(540f, 1212f))
            // None lies over another: their areas add up to the frame's.
            for ((i, a) in strips.withIndex()) for (b in strips.drop(i + 1)) {
                assertTrue(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
            }
        }
    }

    @Test fun `only the lit sides have a strip, and it holds all of their light`() {
        val dp = 2.6f
        val camera = EdgeRect(495f, 40f, 585f, 130f)
        for (sides in EdgeSides.entries) for (style in EdgeStyle.entries) for (corner in listOf(0f, 120f)) {
            val look = EdgeLook(style = style, sides = sides)
            val out = look.ringDepth * dp
            val ring = EdgeRect(camera.left - out, camera.top - out, camera.right + out, camera.bottom + out)
            val strips = edgeStrips(1080, 2424, look.depth * dp, corner, ring, sides)
            fun held(x: Float, y: Float) = strips.any { it.near(x, y, 0.01f) }
            val o = EdgeOutline(1080f, 2424f, look.inset * dp + look.thickness * dp / 2, FloatArray(4) { corner }, 288, camera)
            val far = look.depth * dp - (look.inset + look.thickness / 2) * dp
            for (i in 0 until o.count) {
                val share = sides.share(o.inX[i], o.inY[i])
                // What's nearly out is too faint to miss.
                if (share > 0.05f) for (part in 0..4) {
                    val d = far * part / 4f * 0.99f
                    assertTrue("$sides $style $corner point $i at $d", held(o.x[i] + o.inX[i] * d, o.y[i] + o.inY[i] * d))
                }
            }
            // The ring too, as far as it's on the screen.
            assertTrue(held(ring.left + 1f, maxOf(ring.top, 0f)) && held(ring.right - 1f, ring.bottom - 1f))
            assertFalse(held(540f, 1212f))
            assertEquals(sides.bottom, held(540f, 2423f))
            assertEquals(sides.flanks, held(1f, 1212f) && held(1079f, 1212f))
            for ((i, a) in strips.withIndex()) for (b in strips.drop(i + 1)) {
                assertTrue(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
            }
        }
    }

    @Test fun `a side is whole along its length and gone halfway round the corner`() {
        assertEquals(1f, EdgeSides.Sides.share(1f, 0f), 0f)
        assertEquals(1f, EdgeSides.Sides.share(-1f, 0f), 0f)
        assertEquals(0f, EdgeSides.Sides.share(0.7071f, 0.7071f), 1e-4f)
        assertEquals(0f, EdgeSides.Sides.share(0f, 1f), 0f)
        assertEquals(1f, EdgeSides.Top.share(0f, 1f), 0f)
        assertEquals(0f, EdgeSides.Top.share(0f, -1f), 0f)
        assertEquals(1f, EdgeSides.Bottom.share(0f, -1f), 0f)
        assertTrue(EdgeSides.Ends.share(0f, 1f) == 1f && EdgeSides.Ends.share(0f, -1f) == 1f)
        for (sides in EdgeSides.entries) assertTrue(sides.share(0.9f, 0.436f) in 0f..1f)
        assertEquals(1f, EdgeSides.All.share(0.7071f, 0.7071f), 0f)
    }

    @Test fun `the strips never reach the middle, however big the light`() {
        for (s in edgeStrips(1080, 2424, 5_000f, 300f)) assertTrue(minOf(s.right - s.left, s.bottom - s.top) <= 361f)
    }
}
