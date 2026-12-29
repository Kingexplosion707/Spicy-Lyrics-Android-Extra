package com.tx24.spicyplayer.edge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class EdgeMeshTest {
    private val wide = EdgeMesh().across

    private fun outline(corner: Float = 118f, inset: Float = 5f) =
        EdgeOutline(1080f, 2424f, inset, FloatArray(4) { corner }, 288, turns = 12)

    private fun mesh(o: EdgeOutline, width: Float = 10f, glow: Float = 1f, alpha: Float = 1f, into: (Int) -> Float = { 0f }) =
        EdgeMesh().apply {
            fit(o.count)
            for (i in 0 until o.count) put(o, i, 0x3366FF, alpha, width, glow, into(i))
            close()
        }

    private fun EdgeMesh.alpha(row: Int, k: Int) = (colors[row * wide + k] ushr 24) / 255f
    private fun EdgeMesh.x(row: Int, k: Int) = places[(row * wide + k) * 2]
    private fun EdgeMesh.y(row: Int, k: Int) = places[(row * wide + k) * 2 + 1]
    /** How far in from the outline point [k] of [row] is. */
    private fun EdgeMesh.depth(o: EdgeOutline, row: Int, k: Int) = (x(row, k) - o.x[row]) * o.inX[row] + (y(row, k) - o.y[row]) * o.inY[row]

    /** How bright [row] is [depth] pixels in, between its points. */
    private fun EdgeMesh.light(o: EdgeOutline, row: Int, depth: Float): Float {
        for (k in 1 until wide) {
            val a = depth(o, row, k - 1)
            val b = depth(o, row, k)
            if (depth in a..b && b > a) return alpha(row, k - 1) + (alpha(row, k) - alpha(row, k - 1)) * (depth - a) / (b - a)
        }
        return 0f
    }

    /** How many times it covers a place. */
    private fun EdgeMesh.over(px: Float, py: Float): Int {
        fun side(ax: Float, ay: Float, bx: Float, by: Float) = (bx - ax).toDouble() * (py - ay) - (by - ay).toDouble() * (px - ax)
        fun within(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float): Boolean {
            val a = side(ax, ay, bx, by)
            val b = side(bx, by, cx, cy)
            val c = side(cx, cy, ax, ay)
            return a > 0 && b > 0 && c > 0 || a < 0 && b < 0 && c < 0
        }
        var times = 0
        for (row in 0 until rows - 1) for (k in 0 until wide - 1) {
            val ax = x(row, k); val ay = y(row, k)
            val cx = x(row + 1, k + 1); val cy = y(row + 1, k + 1)
            if (within(ax, ay, x(row, k + 1), y(row, k + 1), cx, cy)) times++
            if (within(ax, ay, cx, cy, x(row + 1, k), y(row + 1, k))) times++
        }
        return times
    }

    @Test
    fun `it goes all the way round and ends where it starts`() {
        val o = outline()
        val m = mesh(o)
        assertEquals(o.count + 1, m.rows)
        assertEquals(m.rows * wide, m.colors.size)
        for (k in 0 until wide) {
            assertEquals(m.x(0, k), m.x(m.rows - 1, k), 0f)
            assertEquals(m.y(0, k), m.y(m.rows - 1, k), 0f)
            assertEquals(m.colors[k], m.colors[(m.rows - 1) * wide + k])
        }
        assertTrue(m.places.all { it.isFinite() })
        assertTrue(m.colors.all { it and 0xFFFFFF == 0x3366FF })
    }

    @Test
    fun `it fades to nothing at both sides, and is whole along the line`() {
        for (glow in listOf(0f, 0.5f, 1f, 2f)) for (width in listOf(0.4f, 3f, 10f, 40f)) for (into in listOf(-20f, 0f, 60f)) {
            val o = outline()
            val m = mesh(o, width, glow, into = { into })
            for (row in 0 until o.count) {
                assertEquals(0f, m.alpha(row, 0), 0f)
                assertEquals(0f, m.alpha(row, wide - 1), 0f)
                // A line thinner than a pixel is fainter instead.
                assertEquals(if (width < 1.2f) width / 1.2f else 1f, m.light(o, row, into), if (width < 1.2f) 0.25f else 0.01f)
                for (k in 1 until wide) assertTrue(m.depth(o, row, k) >= m.depth(o, row, k - 1) - 0.001f)
            }
        }
    }

    @Test
    fun `its glow gives as much light as three separate ones would`() {
        val o = outline()
        for (glow in listOf(0.5f, 1f, 1.5f)) for (alpha in listOf(0.4f, 1f)) {
            val width = 10f
            val m = mesh(o, width, glow, alpha)
            // On a straight stretch, outwards from the line's middle.
            val row = o.count / 4
            fun strokes(d: Float): Float {
                var clear = if (d < width / 2f) 1f - alpha else 1f
                for (g in EDGE_GLOW_WIDER.indices) {
                    if (d < width * (1f + EDGE_GLOW_WIDER[g] * glow) / 2f) clear *= 1f - (EDGE_GLOW_FAINT[g] * alpha * glow).coerceAtMost(1f)
                }
                return 1f - clear
            }
            var was = 0f
            var now = 0f
            for (d in 0 until 900) {
                was += strokes(d / 10f)
                now += m.light(o, row, -d / 10f)
            }
            assertEquals("glow $glow, $alpha bright", 1f, now / was, 0.05f)
        }
    }

    @Test
    fun `it covers every place once, in corners tighter than it is wide too`() {
        val random = Random(7)
        for (corner in listOf(0f, 30f, 118f, 300f)) for (width in listOf(6f, 40f)) for (into in listOf(0f, 50f)) {
            val o = outline(corner)
            val m = mesh(o, width, glow = 1f, into = { into })
            // From where to where it goes, all the way round.
            val reach = into + width / 2f * (1f + EDGE_GLOW_WIDER[0])
            val from = into - width / 2f * (1f + EDGE_GLOW_WIDER[0])
            repeat(300) {
                // Anywhere near the bottom left corner.
                val dx = random.nextFloat() * (reach + corner)
                val dy = random.nextFloat() * (reach + corner)
                // How far in from the outline that is: by its corner's round, or by the nearer side.
                val round = (corner - 5f).coerceAtLeast(0f)
                val depth = if (dx < round && dy < round) round - kotlin.math.hypot(round - dx, round - dy) else minOf(dx, dy)
                if (abs(depth - from) < 1f || abs(depth - reach) < 1f) return@repeat
                val times = m.over(o.bounds.left + dx, o.bounds.bottom - dy)
                val wanted = if (depth > from && depth < reach) 1 else 0
                assertEquals("corner $corner, $width wide, $into in, at $dx, $dy", wanted, times)
            }
        }
    }

    @Test
    fun `without a glow it is only the line, from one side to the other`() {
        val o = outline()
        val m = EdgeMesh(glows = false).apply {
            fit(o.count)
            for (i in 0 until o.count) put(o, i, 0xFF0000, 0.3f, 40f, 1f, into = 15f)
            close()
        }
        assertEquals(4, m.across)
        val row = o.count / 4
        fun depth(k: Int) = (m.places[(row * 4 + k) * 2] - o.x[row]) * o.inX[row] + (m.places[(row * 4 + k) * 2 + 1] - o.y[row]) * o.inY[row]
        assertEquals(listOf(-5.6f, -4.4f, 34.4f, 35.6f), (0 until 4).map { Math.round(depth(it) * 10) / 10f })
        assertEquals(listOf(0, 77, 77, 0), (0 until 4).map { m.colors[row * 4 + it] ushr 24 })
    }

    @Test
    fun `its colours are the ones asked for`() {
        fun hex(hue: Double, saturation: Float) = Integer.toHexString(brightHue(hue, saturation))
        assertEquals("ffff0000", hex(0.0, 1f))
        assertEquals("ffffff00", hex(60.0, 1f))
        assertEquals("ff00ff00", hex(120.0, 1f))
        assertEquals("ff0000ff", hex(240.0, 1f))
        assertEquals("ff0000ff", hex(-120.0, 1f))
        assertEquals("ff0000ff", hex(240.0 + 360 * 1000, 1f))
        assertEquals("ffff8000", hex(30.0, 1f))
        assertEquals("ffffffff", hex(200.0, 0f))
        assertEquals("ffff8080", hex(360.0, 0.5f))
    }

    @Test
    fun `each window gets the parts it shows, and little else`() {
        val o = outline()
        val look = EdgeLook(style = EdgeStyle.Wave, thickness = 4f)
        val dp = 2.625f
        val m = mesh(o, look.thickness * dp * 0.8f, into = { i -> 5f + 20f * (i % 40) / 40f })
        var drawn = 0
        for (part in edgeStrips(1080, 2424, look.depth * dp, 118f)) {
            val rows = BooleanArray(m.rows)
            m.stretches(part) { row, long ->
                assertTrue(long > 0 && row >= 0 && row + long < m.rows)
                for (r in row until row + long) {
                    assertTrue("$r twice", !rows[r])
                    rows[r] = true
                }
                drawn += long
            }
            for (row in 0 until m.rows - 1) if (!rows[row]) for (k in 0 until wide) {
                val inside = m.x(row, k) > part.left && m.x(row, k) < part.right && m.y(row, k) > part.top && m.y(row, k) < part.bottom
                assertTrue("row $row is missing in $part", !inside)
            }
        }
        assertTrue("$drawn rows for ${m.rows}", drawn < m.rows * 1.5f)
        var whole = 0
        m.stretches(null) { row, long -> whole += long; assertEquals(0, row) }
        assertEquals(m.rows - 1, whole)
    }
}
