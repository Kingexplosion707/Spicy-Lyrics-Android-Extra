package com.tx24.spicyplayer.lyrics.spicy.animation

import androidx.compose.runtime.BroadcastFrameClock
import com.tx24.spicyplayer.lyrics.spicy.RenderConfig
import com.tx24.spicyplayer.lyrics.spicy.models.Line
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.lyrics.spicy.models.Word
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lines at rest are handed over as they were, and worked out again as soon as something of theirs changes. */
class RestingLinesTest {
    private val clock = BroadcastFrameClock()
    private var nanos = 0L

    private fun line(start: Long) = Line(listOf(Word("one", start, start + 500), Word("two", start + 500, start + 1000)), start)
    private val lines = List(10) { line(it * 1000L) }

    private fun animator(config: RenderConfig) = LyricsAnimator(CoroutineScope(Dispatchers.Unconfined + clock + Job()), config)

    /** Plays from [from] to [to], a frame every 16 ms, and gives the last frame's states. */
    private fun LyricsAnimator.play(from: Long, to: Long, type: LyricsType = LyricsType.Syllable): List<LineAnimState> {
        var states = emptyList<LineAnimState>()
        var t = from
        while (t <= to) {
            nanos += 16_000_000L
            clock.sendFrame(nanos)
            states = animate(lines, t, 0.016f, lyricsType = type)
            t += 16
        }
        return states
    }

    private val configs = listOf(RenderConfig(), RenderConfig(bloom = true), RenderConfig(minimalLyricsMode = true))

    @Test
    fun `lines away from the one being sung keep their state object`() {
        for (config in configs) for (type in listOf(LyricsType.Syllable, LyricsType.Line)) {
            val animator = animator(config)
            val before = animator.play(0, 5600, type)
            val after = animator.play(5616, 5616, type)
            // Upcoming lines, and the ones long sung.
            for (i in listOf(0, 1, 2, 7, 8, 9)) assertSame("line $i of $type under $config", before[i], after[i])
        }
    }

    @Test
    fun `a frame where nothing moves gives back the same list`() {
        for (config in configs) {
            val animator = animator(config)
            animator.play(0, 12_000)
            // The song is over and every line has settled: the position no longer matters.
            assertSame("$config", animator.play(16_000, 20_000), animator.play(20_016, 20_016))
        }
        val static = animator(RenderConfig())
        assertSame(static.play(0, 16, LyricsType.Static), static.play(32, 32, LyricsType.Static))
    }

    @Test
    fun `the line being sung comes to rest while the song is paused`() {
        for (config in configs) for (type in listOf(LyricsType.Syllable, LyricsType.Line)) for (at in listOf(5250L, 5700L)) {
            val animator = animator(config)
            animator.play(0, at, type)
            fun stand(frames: Int): List<LineAnimState> {
                var states = emptyList<LineAnimState>()
                repeat(frames) {
                    nanos += 16_000_000L
                    clock.sendFrame(nanos)
                    states = animator.animate(lines, at, 0.016f, lyricsType = type)
                }
                return states
            }
            val paused = stand(300)
            assertEquals("$type at $at under $config", paused, stand(1))
        }
    }

    @Test
    fun `a resting line is worked out again after a seek`() {
        for (config in configs) {
            val animator = animator(config)
            animator.play(0, 8500)
            val back = animator.play(2016, 2400)
            assertTrue("line 2 is being sung again under $config", back[2].isActive)
            assertEquals(ElementState.NotSung, back[5].state)
            assertEquals(ElementState.NotSung, back[5].wordStates.first().state)
            val fresh = animator(config).play(0, 2400)
            assertEquals("line 9 looks as it does without the seek", fresh[9].wordStates, back[9].wordStates)
        }
    }

    @Test
    fun `a settings change reaches lines at rest`() {
        val animator = animator(RenderConfig())
        val before = animator.play(0, 2400)
        animator.config = RenderConfig(glowEnabled = false)
        val after = animator.play(2416, 2416)
        assertNotSame(before[9], after[9])
        assertTrue(after.all { it.suppressShadows })
    }

    @Test
    fun `scrolling by hand clears the blur of resting lines and gives it back`() {
        val animator = animator(RenderConfig())
        val blurred = animator.play(0, 5600)
        assertTrue(blurred[9].blur > 0f)
        assertEquals(0f, animator.animate(lines, 5616, 0.016f, suppressBlur = true)[9].blur, 0f)
        assertEquals(blurred[9].blur, animator.animate(lines, 5632, 0.016f)[9].blur, 0f)
    }
}
