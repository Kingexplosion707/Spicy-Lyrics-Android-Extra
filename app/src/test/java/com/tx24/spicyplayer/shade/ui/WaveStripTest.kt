package com.tx24.spicyplayer.shade.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.toArgb
import com.tx24.spicyplayer.shade.ui.WaveStrip.Companion.ACROSS
import com.tx24.spicyplayer.shade.ui.WaveStrip.Companion.ROUND
import com.tx24.spicyplayer.shade.ui.WaveStrip.Companion.SOFT
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

class WaveStripTest {
    private val thick = 9.5f
    private val long = 68f
    private val tall = 9f

    private fun WaveStrip.lay(x: Float, phase: Float = 1f, tall: Float = this@WaveStripTest.tall, color: Color = Color.Red, width: Float = 700f) =
        lay(width, 4.2f, x - 18f, x, 47f, thick, long, tall, phase, color)

    private val Vertices.rows get() = positions.size / 2 / ACROSS
    private fun Vertices.x(row: Int, k: Int) = positions[(row * ACROSS + k) * 2]
    private fun Vertices.y(row: Int, k: Int) = positions[(row * ACROSS + k) * 2 + 1]
    private fun Vertices.wide(row: Int, from: Int, to: Int) = hypot(x(row, to) - x(row, from), y(row, to) - y(row, from))
    /** The middle of the line at [row]. */
    private fun Vertices.middle(row: Int) = (x(row, 1) + x(row, 2)) / 2 to (y(row, 1) + y(row, 2)) / 2
    /** Its rows between the round ends. */
    private val Vertices.along get() = ROUND until rows - ROUND

    @Test fun `it follows the wave, as thick all along, and lies flat where it meets the handle`() {
        for (x in listOf(30f, 90f, 400f, 700f)) for (phase in listOf(0f, 1f, 4f)) {
            val s = WaveStrip().lay(x, phase)
            for (row in s.along) {
                val (at, high) = s.middle(row)
                val ease = ((x - at) / long).coerceIn(0f, 1f)
                assertEquals(47f + sin(at / long * 2 * PI.toFloat() - phase) * tall * ease, high, 0.01f)
                assertEquals(thick - 2 * SOFT, s.wide(row, 1, 2), 0.01f)
                assertEquals(thick + 2 * SOFT, s.wide(row, 0, 3), 0.01f)
            }
            assertEquals(0f, s.middle(s.along.first).first, 0.01f)
            assertEquals(x - 18f, s.middle(s.along.last).first, 0.01f)
        }
    }

    @Test fun `its ends are round, and reach no further than half its thickness`() {
        val s = WaveStrip().lay(400f)
        for ((end, rows) in listOf(ROUND to (0 until ROUND), s.rows - 1 - ROUND to (s.rows - ROUND until s.rows))) {
            val (x, y) = s.middle(end)
            for (row in rows) for (k in 0 until ACROSS) {
                assertEquals(thick / 2 + if (k == 0 || k == 3) SOFT else -SOFT, hypot(s.x(row, k) - x, s.y(row, k) - y), 0.01f)
            }
        }
        // The very tip is one point, so it closes.
        assertEquals(0f, s.wide(0, 0, 3), 0.01f)
        assertEquals(0f, s.wide(s.rows - 1, 1, 2), 0.01f)
        assertTrue(s.positions.filterIndexed { i, _ -> i % 2 == 0 }.all { it in -(thick / 2 + SOFT + 0.01f)..(400f - 18f + thick / 2 + SOFT + 0.01f) })
    }

    @Test fun `it's lit in the middle, fades to nothing at both sides, and takes a new colour`() {
        val wave = WaveStrip()
        for (color in listOf(Color.Red, Color(0xFF8AB4F8), Color.White.copy(alpha = 0.5f))) {
            val s = wave.lay(400f, color = color)
            for (row in 0 until s.rows) {
                assertEquals(listOf(0, color.toArgb(), color.toArgb(), 0), (0 until ACROSS).map { k -> s.colors[row * ACROSS + k].let { if (it ushr 24 == 0) 0 else it } })
                assertEquals(color.toArgb() and 0xFFFFFF, s.colors[row * ACROSS])
            }
        }
    }

    @Test fun `one strip serves until the bar is another width`() {
        val wave = WaveStrip()
        val first = wave.lay(30f)
        assertSame(first, wave.lay(600f, phase = 3f, color = Color.Blue))
        assertNotSame(first, wave.lay(600f, width = 900f))
        // Every corner of every triangle is a point there is.
        for (i in first.indices) assertTrue(i in 0 until first.rows * ACROSS)
        assertEquals((first.rows - 1) * (ACROSS - 1) * 6, first.indices.size)
    }
}
