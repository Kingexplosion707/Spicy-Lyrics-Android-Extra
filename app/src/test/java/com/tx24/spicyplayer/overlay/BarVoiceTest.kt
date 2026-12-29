package com.tx24.spicyplayer.overlay

import com.tx24.spicyplayer.lyrics.spicy.RenderConfig
import com.tx24.spicyplayer.lyrics.spicy.SyllableMerge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarVoiceTest {
    // "one two held on": words of 300 ms from 1000, the third held for two seconds.
    private val text = LineText(
        "one two held on",
        listOf(Span(0, 3, 1_000, 1_300), Span(4, 7, 1_300, 1_600), Span(8, 12, 1_600, 3_600), Span(13, 15, 3_600, 3_900)),
    )
    private val config = RenderConfig(opacityNotSung = 1f, opacitySung = 1f, distanceBlurEnabled = false)

    private fun voice(source: LineText = text, config: RenderConfig = this.config, lift: Float = 1f) = BarVoice(source, config, CoroutineScope(Job()), lift)

    /** Plays from [from] to [to] at 60 frames a second, handing each frame to [each]. */
    private fun BarVoice.play(from: Long, to: Long, each: (Long) -> Unit = {}) {
        var t = from
        while (t <= to) { step(t, 0.016f); each(t); t += 16 }
    }

    @Test
    fun `a word rises and lights up while it's sung, then settles in its place`() {
        val voice = voice()
        voice.play(500, 990)
        val before = voice.pose!!.wordStates[0]
        assertEquals(-20f, before.gradientPosition, 0.01f)
        assertTrue(before.scale < 1f)

        var highest = 0f
        var brightest = 0f
        voice.play(1_000, 1_600) {
            highest = minOf(highest, voice.pose!!.wordStates[0].yOffset)
            brightest = maxOf(brightest, voice.pose!!.wordStates[0].glow)
        }
        assertTrue("rose to $highest", highest < -0.004f)
        assertTrue("glowed $brightest", brightest > 0.3f)
        // The next one hasn't got going before it's its turn.
        assertEquals(100f, voice.pose!!.wordStates[0].gradientPosition, 0.01f)

        voice.play(1_616, 8_000)
        for (word in voice.pose!!.wordStates) {
            assertEquals(1f, word.scale, 0.01f)
            assertEquals(0f, word.yOffset, 0.005f)
            assertEquals(100f, word.gradientPosition, 0.01f)
        }
    }

    @Test
    fun `a held word goes letter by letter and keeps its own times`() {
        val voice = voice()
        val held = voice.line.words[2]
        assertEquals(listOf("h", "e", "l", "d"), held.letters.map { it.char })
        assertEquals(1_600L to 3_600L, voice.text.words[2].let { it.startMs to it.endMs })
        voice.play(1_000, 2_400)
        val letters = voice.pose!!.wordStates[2].letterStates
        assertEquals(4, letters.size)
        assertTrue(letters.first().gradientPosition > letters.last().gradientPosition)
    }

    @Test
    fun `it rests once everything is still, before and after the line`() {
        val voice = voice()
        voice.play(0, 600)
        assertFalse(voice.moving)
        voice.play(1_000, 1_100)
        assertTrue(voice.moving)
        voice.play(1_116, 9_000)
        assertFalse(voice.moving)
        assertFalse(voice.step(9_016, 0.016f))
    }

    @Test
    fun `only the words that move are awake`() {
        val voice = voice()
        voice.play(0, 600)
        assertEquals(listOf(true, true, true, true), List(4) { voice.rests(it) })
        val changes = voice.restChanges
        voice.play(1_000, 1_200)
        assertFalse(voice.rests(0))
        assertTrue(voice.rests(3))
        assertTrue(voice.restChanges > changes)
        voice.play(1_216, 3_500)
        assertTrue(voice.rests(0))
    }

    @Test
    fun `the lift setting raises words further but leaves the resting dip`() {
        val plain = voice()
        val lifted = voice(lift = 2f)
        assertEquals(plain.apply { step(0, 0.016f) }.pose!!.wordStates[0].yOffset, lifted.apply { step(0, 0.016f) }.pose!!.wordStates[0].yOffset, 1e-6f)
        var high = 0f
        var higher = 0f
        plain.play(1_000, 1_500) { high = minOf(high, plain.pose!!.wordStates[0].yOffset) }
        lifted.play(1_000, 1_500) { higher = minOf(higher, lifted.pose!!.wordStates[0].yOffset) }
        assertEquals(high * 2f, higher, 1e-4f)
    }

    @Test
    fun `merged syllables are one word of the row, over their whole time`() {
        val split = LineText("won der ful day", listOf(Span(0, 3, 0, 200), Span(4, 7, 200, 400), Span(8, 11, 400, 600), Span(12, 15, 600, 800)))
        assertEquals(4, voice(split).text.words.size)
        val glued = LineText("wonderful day", listOf(Span(0, 3, 0, 200), Span(3, 6, 200, 400, true), Span(6, 9, 400, 600, true), Span(10, 13, 600, 800)))
        val merged = voice(glued, config.copy(syllableMerge = SyllableMerge.Full))
        assertEquals(listOf(0 to 9, 10 to 13), merged.text.words.map { it.start to it.end })
        assertEquals(0L to 600L, merged.text.words[0].let { it.startMs to it.endMs })
        assertEquals("wonderful", merged.line.words[0].text)
    }

    @Test
    fun `Bloom's words stay up once sung`() {
        val voice = voice(config = RenderConfig(bloom = true, distanceBlurEnabled = false))
        voice.play(0, 6_000)
        for (word in voice.pose!!.wordStates) if (word.letterStates.isEmpty()) assertTrue("${word.yOffset}", word.yOffset < -0.03f)
        assertFalse(voice.moving)
    }
}
