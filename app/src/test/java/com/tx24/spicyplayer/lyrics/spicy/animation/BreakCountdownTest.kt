package com.tx24.spicyplayer.lyrics.spicy.animation

import com.tx24.spicyplayer.lyrics.spicy.RenderConfig
import com.tx24.spicyplayer.lyrics.spicy.canvas.CountdownDigits
import com.tx24.spicyplayer.lyrics.spicy.models.Line
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.lyrics.spicy.models.Word
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class BreakCountdownTest {
    private fun sung(text: String, from: Long, to: Long) = Line(listOf(Word(text, from, to)), from, to)
    private val lines = listOf(
        sung("before", 0L, 2_000L),
        Line(emptyList(), 2_000L, 12_000L, role = LineRole.INTERLUDE),
        sung("after", 12_000L, 14_000L),
    )

    private fun counts(config: RenderConfig, vararg at: Long): List<Int> {
        val animator = LyricsAnimator(CoroutineScope(Dispatchers.Unconfined), config)
        return at.map { animator.animate(lines, it, 0.016f, lyricsType = LyricsType.Syllable)[1].secondsLeft }
    }

    @Test fun `counts whole seconds down to the next line`() = assertEquals(
        listOf(10, 10, 9, 1, 1, 0),
        counts(RenderConfig(breakCountdown = true), 2_000L, 2_400L, 3_000L, 11_000L, 11_990L, 12_500L),
    )

    // Bloom draws a moment behind the song, and so does its count.
    @Test fun `counts under Bloom too`() = assertEquals(
        listOf(10, 9, 1, 0),
        counts(RenderConfig(bloom = true, breakCountdown = true), 2_400L, 3_500L, 11_500L, 12_500L),
    )

    @Test fun `off, there is no count`() = assertEquals(listOf(0, 0), counts(RenderConfig(), 2_400L, 11_000L))

    @Test fun `a break that isn't on keeps its state, so its picture can be kept`() {
        val animator = LyricsAnimator(CoroutineScope(Dispatchers.Unconfined), RenderConfig(breakCountdown = true))
        var last = animator.animate(lines, 100L, 0.016f, lyricsType = LyricsType.Syllable)[1]
        repeat(20) { last = animator.animate(lines, 100L + it * 16, 0.016f, lyricsType = LyricsType.Syllable)[1] }
        val next = animator.animate(lines, 1_200L, 0.016f, lyricsType = LyricsType.Syllable)[1]
        assertSame(last, next)
    }

    @Test fun `written as seconds, then as minutes and seconds`() {
        assertEquals(listOf("5", "59", "1:00", "1:05", "12:34"), listOf(5, 59, 60, 65, 754).map(CountdownDigits::text))
    }
}
