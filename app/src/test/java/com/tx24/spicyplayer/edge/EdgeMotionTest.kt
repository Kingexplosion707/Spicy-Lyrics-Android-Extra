package com.tx24.spicyplayer.edge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class EdgeMotionTest {
    private val rate = 44_100
    private val dt = 1f / 30f
    private fun tone(hz: Float, loud: Float) = FloatArray(1024) { loud * sin(2 * PI * hz * it / rate).toFloat() }

    @Test
    fun `bass moves the bottom and highs the top`() {
        val low = EdgeMotion().apply { repeat(20) { hear(tone(80f, 0.5f), rate, dt) } }
        assertTrue(low.band(0.08f) > 0.8f)
        assertTrue(low.band(1f) < 0.3f)
        val high = EdgeMotion().apply { repeat(20) { hear(tone(9_000f, 0.5f), rate, dt) } }
        assertTrue(high.band(1f) > 0.8f)
        assertTrue(high.band(0.1f) < 0.3f)
    }

    @Test
    fun `a quiet song moves as much as a loud one`() {
        fun play(loud: Float) = EdgeMotion().apply { repeat(30) { hear(tone(80f, if (it % 10 < 5) loud else loud * 0.2f), rate, dt) } }.level
        assertEquals(play(0.8f), play(0.05f), 0.08f)
    }

    @Test
    fun `silence isn't heard, and it comes to rest`() {
        val m = EdgeMotion().apply { repeat(20) { hear(tone(80f, 0.5f), rate, dt) } }
        assertFalse(m.hear(FloatArray(1024), rate, dt))
        repeat(60) { m.rest(dt) }
        assertTrue(m.level < 0.01f && m.beat < 0.01f)
    }

    @Test
    fun `each kick is one beat`() {
        val m = EdgeMotion()
        // Two a second for four seconds, over a steady high tone.
        repeat(120) { i ->
            val kick = i % 15 < 2
            val block = tone(5_000f, 0.2f)
            if (kick) tone(60f, 0.7f).forEachIndexed { k, v -> block[k] += v }
            m.hear(block, rate, dt)
        }
        assertTrue("${m.beats}", m.beats in 7..8)
    }

    @Test
    fun `without the sound it moves on the words`() {
        val m = EdgeMotion()
        val times = longArrayOf(1_000, 2_000, 3_000)
        var before = 0f
        for (ms in 0L..3_500L step 33L) {
            m.follow(ms, times, dt)
            if (ms in 900L..990L) before = m.level
            if (ms in 1_080L..1_140L) assertTrue(m.level > before + 0.1f)
            assertTrue(m.bands.all { it in 0f..1f })
        }
        assertEquals(3, m.beats)
    }

    @Test
    fun `no words still breathes`() {
        val m = EdgeMotion()
        repeat(60) { m.follow(it * 33L, LongArray(0), dt) }
        assertTrue(m.level in 0.05f..0.5f)
        assertEquals(0, m.beats)
    }

    @Test
    fun `the word at a time`() {
        val times = longArrayOf(10, 20, 30)
        assertEquals(-1, EdgeMotion.lastAtOrBefore(times, 9))
        assertEquals(0, EdgeMotion.lastAtOrBefore(times, 10))
        assertEquals(2, EdgeMotion.lastAtOrBefore(times, 99))
    }

    @Test fun `a block drawn over several frames moves on as one`() {
        val motion = EdgeMotion()
        val rate = 44_100
        val tone = FloatArray(1024) { kotlin.math.sin(2 * Math.PI * 80 * it / rate).toFloat() * 0.8f }
        assertTrue(motion.hear(tone, rate, 1 / 60f))
        val first = motion.level
        val beats = motion.beats
        repeat(3) { assertTrue(motion.hear(tone, rate, 1 / 60f)) }
        assertTrue(motion.level > first)
        assertEquals(beats, motion.beats)
        // After a rest the same block is taken in afresh.
        repeat(120) { motion.rest(1 / 60f) }
        val rested = motion.level
        motion.hear(tone, rate, 1 / 60f)
        assertTrue(motion.level > rested)
    }

    @Test
    fun `softer settles slower and snappier sooner`() {
        fun left(softness: Float) = EdgeMotion().apply {
            this.softness = softness
            repeat(30) { hear(tone(80f, 0.5f), rate, dt) }
            repeat(6) { rest(dt) }
        }.level
        assertTrue(left(0.3f) < left(1f) * 0.6f)
        assertTrue(left(3f) > left(1f) * 1.4f)
    }

    @Test
    fun `the laptop's levels move it like its own`() {
        val motion = EdgeMotion()
        val loud = FloatArray(EdgeMotion.BANDS) { if (it < 3) 1f else 0.2f }
        motion.take(loud, 250, 0.02f)
        assertEquals("the first count is no beat", 0, motion.beats)
        repeat(20) { motion.take(loud, 251, 0.02f) }
        assertEquals(1, motion.beats)
        assertTrue(motion.bands[0] > 0.9f && motion.bands[10] < 0.25f)
        motion.take(loud, 3, 0.02f)
        assertEquals("several missed are one flash", 2, motion.beats)
        motion.rest(0.02f)
        motion.take(loud, 90, 0.02f)
        assertEquals("another go starts counting afresh", 2, motion.beats)
    }
}
