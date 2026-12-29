package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsLoopTest {
    private fun line(start: Long, end: Long, role: LineRole = LineRole.LEAD) =
        TimedLine(startMs = start, endMs = end, words = listOf(TimedWord("la", start, end, attached = false)), role = role)

    private val lines = listOf(line(10_000, 14_000), line(14_100, 18_000), line(18_000, 25_000, LineRole.INTERLUDE), line(25_000, 25_300))

    @Test
    fun `a line repeats to just past its last word, and not into the next line`() {
        assertEquals(LyricsLoop(10_000, 14_100), LyricsLoop.of(10_000L..14_000L, lines, 0))
        // The dots after it aren't sung, so they don't cut it short.
        assertEquals(LyricsLoop(14_100, 18_250), LyricsLoop.of(14_100L..18_000L, lines, 0))
    }

    @Test
    fun `a very short line still gives the player time between seeks`() {
        assertEquals(LyricsLoop(25_000, 26_500), LyricsLoop.of(25_000L..25_300L, lines, 0))
    }

    @Test
    fun `the last line turns back before the song ends`() {
        assertEquals(LyricsLoop(14_100, 17_400), LyricsLoop.of(14_100L..18_000L, lines, 18_000))
        val tooLate = LyricsLoop.of(25_000L..25_300L, lines, 25_100)
        assertTrue(tooLate.endMs > tooLate.startMs)
    }

    @Test
    fun `it plays on inside, turns back at the end and ends when the song is moved`() {
        val loop = LyricsLoop(10_000, 14_000)
        assertEquals(LyricsLoop.Step.Wait(500), loop.next(10_000))
        assertEquals(LyricsLoop.Step.Wait(200), loop.next(13_800))
        assertEquals(LyricsLoop.Step.Wait(15), loop.next(13_999))
        assertEquals(LyricsLoop.Step.Repeat, loop.next(14_000))
        assertEquals(LyricsLoop.Step.Repeat, loop.next(15_000))
        assertEquals(LyricsLoop.Step.Left, loop.next(40_000))
        assertEquals(LyricsLoop.Step.Left, loop.next(2_000))
        // Each round starts a moment before the first word.
        assertEquals(LyricsLoop.Step.Wait(500), loop.next(loop.entryMs))
        assertTrue(loop.covers(loop.entryMs))
        assertEquals(0L, LyricsLoop(100, 2_000).entryMs)
    }

    /** Runs a loop on a song that is at each of [places] in turn and stays at the last; returns where it was sent. */
    private fun sentTo(vararg places: Long): List<Long> = runBlocking {
        val sent = mutableListOf<Long>()
        var look = 0
        LyricsLoop(10_000, 14_000).run(
            playing = {},
            at = { places[minOf(look++, places.lastIndex)] },
            goTo = { sent += it; check(sent.size < 10) { "Sent back over and over" } },
        )
        sent
    }

    @Test
    fun `it sends the song back each time round, until it's moved`() {
        assertEquals(listOf(9_700L, 9_700L), sentTo(13_990, 13_990, 14_005, 13_990, 14_005, 13_990, 40_000))
        // From elsewhere, it begins by going there.
        assertEquals(listOf(9_700L), sentTo(90_000, 13_990, 40_000))
    }

    @Test
    fun `it ends when the song can't be sent back, instead of asking forever`() {
        // The player has stopped seeking.
        assertEquals(listOf(9_700L), sentTo(13_990, 13_990, 14_005))
        // The part is over before the song begins, with the lyrics set to run ahead.
        assertEquals(listOf(9_700L), sentTo(14_800))
    }

    @Test
    fun `going to one of its lines keeps it, going to the next line doesn't`() {
        val loop = LyricsLoop(10_000, 14_100)
        assertTrue(loop.takes(loop.entryMs))
        assertTrue(loop.takes(12_000))
        // A tap on the line that starts as this one ends lands just inside it.
        assertFalse(loop.takes(14_100 - 300))
        assertFalse(loop.takes(9_000))
    }

    @Test
    fun `without a finger on a line, it's the one being sung, or the last before a break`() {
        assertEquals(null, LyricsLoop.sungAt(lines, 9_000))
        assertEquals(10_000L..14_000L, LyricsLoop.sungAt(lines, 12_000))
        assertEquals("the dots aren't a line", 14_100L..18_000L, LyricsLoop.sungAt(lines, 20_000))
        assertEquals(25_000L..25_300L, LyricsLoop.sungAt(lines, 90_000))
        assertEquals(null, LyricsLoop.sungAt(listOf(line(0, 0).copy(untimed = true)), 1_000))
    }

    @Test
    fun `it grows to another line, either way`() {
        val second = LyricsLoop(14_100, 18_250)
        val both = second.through(LyricsLoop(10_000, 14_100))
        assertEquals(LyricsLoop(10_000, 18_250), both)
        assertEquals(both, LyricsLoop(10_000, 14_100).through(second))
        assertTrue(both.holds(14_100L..18_000L))
        assertFalse(second.holds(10_000L..14_000L))
    }
}
