package com.tx24.spicyplayer.ui

import androidx.compose.runtime.BroadcastFrameClock
import com.tx24.spicyplayer.ui.settings.FrameLimit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePaceTest {
    /** When a second of a screen's frames begin, at [rate] a second. */
    private fun frames(rate: Double): List<Long> = List(rate.toInt()) { 5_000_000_000L + (it * 1e9 / rate).toLong() }

    private fun moving(rate: Double, limit: FrameLimit): Int {
        val pace = FramePace { limit.stepNs }
        return frames(rate).count(pace::moves)
    }

    @Test fun `it keeps to its limit on screens of every rate`() {
        assertEquals(60, moving(120.0, FrameLimit.Usual))
        assertEquals(60, moving(60.0, FrameLimit.Usual))
        assertEquals(45, moving(90.0, FrameLimit.Usual))
        assertEquals(48, moving(144.0, FrameLimit.Usual))
        assertEquals(30, moving(120.0, FrameLimit.Saver))
        assertEquals(30, moving(60.0, FrameLimit.Saver))
        assertEquals(30, moving(90.0, FrameLimit.Saver))
        assertEquals(120, moving(120.0, FrameLimit.Screen))
        assertEquals(144, moving(144.0, FrameLimit.Screen))
    }

    @Test fun `everything asking on one frame gets the same answer`() {
        val pace = FramePace { FrameLimit.Usual.stepNs }
        for (at in frames(120.0)) {
            val first = pace.moves(at)
            repeat(3) { assertEquals(first, pace.moves(at)) }
        }
    }

    @Test fun `what has moved is drawn, whatever the clock says by then`() {
        val pace = FramePace { FrameLimit.Usual.stepNs }
        for (at in frames(120.0)) if (pace.moves(at)) assertTrue(pace.draws(at + 4_000_000L))
    }

    @Test fun `a video beside the lyrics adds no frames of its own`() {
        val pace = FramePace { FrameLimit.Usual.stepNs }
        val screen = frames(120.0)
        var drawn = 0
        var waiting = false
        var late = 0
        for ((i, at) in screen.withIndex()) {
            // Its pictures come 30 a second, on whichever frame: one, then three on from the last even one.
            if (i % 4 == (if (i % 8 < 4) 1 else 3)) waiting = true
            val moves = pace.moves(at)
            if (!moves && !waiting) continue
            if (pace.draws(at)) { drawn++; waiting = false } else late++
        }
        assertEquals(60, drawn)
        assertEquals(30, late)
    }

    @Test fun `a video alone is drawn as it comes`() {
        val pace = FramePace { FrameLimit.Usual.stepNs }
        assertTrue(frames(120.0).filterIndexed { i, _ -> i % 4 == 1 }.all(pace::draws))
    }

    @Test fun `a video alone keeps to a lower limit too`() {
        val pace = FramePace { FrameLimit.Saver.stepNs }
        assertEquals(30, frames(60.0).count(pace::draws))
    }

    @Test fun `a new limit counts from the next frame`() {
        var step = 500_000_000L
        val pace = FramePace { step }
        val screen = frames(120.0)
        assertTrue(pace.moves(screen[0]))
        assertFalse(pace.moves(screen[9]))
        step = 0L
        assertTrue(pace.moves(screen[10]))
        assertTrue(pace.moves(screen[11]))
    }

    @Test fun `a clock set back doesn't stop it`() {
        val pace = FramePace { FrameLimit.Usual.stepNs }
        assertTrue(pace.moves(9_000_000_000L))
        assertTrue(pace.moves(1_000_000_000L))
        assertFalse(pace.moves(1_008_000_000L))
        assertTrue(pace.moves(1_016_600_000L))
    }

    @Test fun `the clock hands on only the frames it takes, and what came of them`() = runBlocking {
        val screen = BroadcastFrameClock()
        val clock = PacedFrameClock(screen, FramePace { FrameLimit.Usual.stepNs })
        val seen = ArrayList<Long>()
        val job = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
            while (true) seen += clock.withFrameNanos { it / 1_000_000L }
        }
        val all = frames(120.0)
        all.forEach(screen::sendFrame)
        job.cancel()
        assertEquals(all.filterIndexed { i, _ -> i % 2 == 0 }.map { it / 1_000_000L }, seen)
    }

    @Test fun `null is an answer like any other`() = runBlocking {
        val screen = BroadcastFrameClock()
        val clock = PacedFrameClock(screen, FramePace { 0L })
        var answers = 0
        val job = launch(Dispatchers.Unconfined, CoroutineStart.UNDISPATCHED) {
            repeat(3) { clock.withFrameNanos<String?> { null }; answers++ }
        }
        frames(60.0).take(3).forEach(screen::sendFrame)
        job.join()
        assertEquals(3, answers)
    }
}
