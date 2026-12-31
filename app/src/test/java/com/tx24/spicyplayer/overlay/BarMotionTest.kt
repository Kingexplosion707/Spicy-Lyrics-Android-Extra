package com.tx24.spicyplayer.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BarMotionTest {
    private fun line(vararg words: LongRange): BarLine {
        val text = LineText("a".repeat(words.size), words.mapIndexed { i, w -> Span(i, i + 1, w.first, w.last) })
        return BarLine(words.first().first, words.last().last, text, null, null)
    }

    private val lines = listOf(line(1_000L..1_400L, 1_800L..2_000L), line(2_200L..2_600L), line(9_000L..9_500L))

    @Test
    fun `every style starts out of the way and ends in place`() {
        for (style in BarMotion.entries - BarMotion.Off) {
            val start = poseIn(style, 0f)
            assertEquals("$style starts unseen", 0f, start.alpha, 1e-3f)
            val end = poseIn(style, 1f)
            assertEquals("$style dx", 0f, end.dx, 1e-3f)
            assertEquals("$style dy", 0f, end.dy, 1e-3f)
            assertEquals("$style scaleX", 1f, end.scaleX, 1e-3f)
            assertEquals("$style scaleY", 1f, end.scaleY, 1e-3f)
            assertEquals("$style alpha", 1f, end.alpha, 1e-3f)
            assertEquals("$style leaves from its place", BarPose.Still, poseOut(style, 0f).let { it.copy(dx = it.dx + 0f, dy = it.dy + 0f) })
            assertEquals("$style gone", 0f, poseOut(style, 1f).alpha, 1e-3f)
        }
        assertEquals(BarPose.Still, poseIn(BarMotion.Off, 0f))
    }

    @Test
    fun `a cascade's words set off in turn and all arrive`() {
        for (i in 0 until 6) {
            assertEquals(1f, cascadeDrop(i, 6, 0f), 1e-3f)
            assertEquals(0f, cascadeDrop(i, 6, 1f), 1e-3f)
        }
        val halfway = (0 until 6).map { cascadeDrop(it, 6, 0.3f) }
        assertTrue(halfway.first() < halfway.last())
        assertEquals(0f, cascadeDrop(0, 1, 1f), 1e-3f)
    }

    @Test
    fun `without a lead a line shows from its start, through a short gap, and not through a long one`() {
        assertEquals(-1, currentLine(lines, 999))
        assertEquals(0, currentLine(lines, 1_000))
        assertEquals(0, currentLine(lines, 2_199))
        assertEquals(1, currentLine(lines, 2_200))
        assertEquals(1, currentLine(lines, 4_100))
        assertEquals(-1, currentLine(lines, 4_101))
        assertEquals(2, currentLine(lines, 9_000))
        assertEquals(-1, currentLine(emptyList(), 5))
    }

    @Test
    fun `a gap that would be over within a second isn't shown at all`() {
        // The first line is done at 2,000: what's between would show from 3,500.
        fun shows(nextStart: Long, leadMs: Long): Boolean {
            val two = listOf(line(1_000L..2_000L), line(nextStart..nextStart + 500))
            val gap = gapAfter(two, 0, leadMs)
            assertEquals(if (gap) -1 else 0, currentLine(two, 3_501, leadMs))
            assertEquals(if (gap) -1 else 0, currentLine(two, nextStart - leadMs - 1, leadMs))
            assertEquals(1, currentLine(two, nextStart, leadMs))
            return gap
        }
        assertEquals(false, shows(4_400, 0))
        assertEquals(true, shows(4_500, 0))
        assertEquals(false, shows(4_600, 200))
        assertEquals(true, shows(4_700, 200))
        assertEquals(true, gapAfter(lines, lines.lastIndex, 0))
        assertEquals(false, gapAfter(lines, -1, 0))
    }

    @Test
    fun `the pill goes from one line to the next, and comes and goes where there's nothing`() {
        val short = BarPill(100f, 2f, 200f, 38f)
        val long = BarPill(50f, 2f, 400f, 38f)
        assertEquals(short, pillAt(short, long, 0f))
        assertEquals(long, pillAt(short, long, 1f))
        val halfway = pillAt(short, long, 0.3f)!!
        assertTrue(halfway.left in 50f..100f && halfway.right in 200f..400f && halfway.alpha == 1f)
        assertEquals(long.copy(alpha = 0f), pillAt(null, long, 0f))
        assertEquals(short.copy(alpha = 0f), pillAt(short, null, 1f))
        // It comes back round the new line, not from where it last was.
        assertEquals(50f, pillAt(short.copy(alpha = 0f), long, 0.1f)!!.left, 1e-3f)
        assertEquals(null, pillAt(null, null, 0.5f))
    }

    @Test
    fun `with a lead the next line comes early, but never cuts the last one short`() {
        assertEquals(0, currentLine(lines, 850, leadMs = 200))
        assertEquals(-1, currentLine(lines, 750, leadMs = 200))
        // 2,200 less 300 is before the first line's last word is done.
        assertEquals(0, currentLine(lines, 1_950, leadMs = 300))
        assertEquals(1, currentLine(lines, 2_000, leadMs = 300))
        assertEquals(2, currentLine(lines, 8_800, leadMs = 200))
    }

    @Test
    fun `the bar rests exactly until something changes`() {
        // Whatever it answers, the shown line and the word being sung are the same until then.
        for (lead in longArrayOf(0L, 240L)) for (now in 0L..12_000L step 7L) {
            val index = currentLine(lines, now, lead)
            val next = nextChange(lines, index, now, lead, longArrayOf(lines.getOrNull(index)?.endMs ?: 0L))
            assertTrue(next >= now)
            fun sung(at: Long) = lines.getOrNull(index)?.main?.words?.count { it.startMs <= at }
            for (at in now until minOf(next, 12_000L)) {
                assertEquals("line at $at, resting from $now, lead $lead", index, currentLine(lines, at, lead))
                assertEquals(sung(now), sung(at))
            }
            val moving = lines.getOrNull(index)?.main?.words?.any { now >= it.startMs && now < it.endMs } == true
            assertEquals("moving at $now", moving, next == now)
        }
        assertEquals(Long.MAX_VALUE, nextChange(lines, -1, 20_000L, 0L, longArrayOf()))
    }
}
