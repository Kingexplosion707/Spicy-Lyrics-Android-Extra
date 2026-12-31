package com.tx24.spicyplayer.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BarGapsTest {
    private fun line(startMs: Long, endMs: Long) = BarLine(startMs, endMs, LineText("la", listOf(Span(0, 2, startMs, endMs))), null, null)
    private val lines = listOf(line(8_000, 10_000), line(20_000, 22_000))
    private val song = "Title — Artist"

    private fun gaps(what: BarGap, lines: List<BarLine> = this.lines, song: String? = this.song, intro: Boolean = false, settled: Boolean = true) =
        BarGaps(lines, what, song, intro, 60_000L, settled)

    private fun BarLine.times() = main.words.first().startMs to main.words.last().endMs

    @Test
    fun `a note stays the same one, and never fills`() {
        val gaps = gaps(BarGap.Note)
        for (now in listOf(0L, 12_000L, 30_000L)) assertSame(BarGaps.NOTE, gaps.at(now))
        assertEquals("♪", BarGaps.NOTE.main.text)
        assertTrue(BarGaps.NOTE.main.words.isEmpty())
    }

    @Test
    fun `dots fill from the last line's end to the next one's start`() {
        val gaps = gaps(BarGap.Dots)
        assertEquals(0L to 8_000L, gaps.at(100).times())
        assertEquals(10_000L to 20_000L, gaps.at(15_000).times())
        // After the last line, to the end of the song.
        assertEquals(22_000L to 60_000L, gaps.at(40_000).times())
        assertEquals(3, gaps.at(100).main.words.size)
        assertSame(gaps.at(12_000), gaps.at(19_999))
        assertSame(gaps.before(1), gaps.at(12_000))
        assertNotSame(gaps.at(12_000), gaps.at(40_000))
    }

    @Test
    fun `the song's name fills the same way, and a song without one gets the note`() {
        assertEquals(song, gaps(BarGap.Song).at(15_000).main.text)
        assertEquals(10_000L to 20_000L, gaps(BarGap.Song).at(15_000).times())
        assertSame(BarGaps.NOTE, gaps(BarGap.Song, song = null).at(15_000))
    }

    @Test
    fun `nothing shows nothing`() = assertEquals("", gaps(BarGap.Nothing).at(15_000).main.text)

    @Test
    fun `while the lyrics are looked for it waits unfilled, and without any it lasts the song`() {
        val (from, to) = gaps(BarGap.Dots, lines = emptyList(), settled = false).at(5_000).times()
        assertTrue(from > 3_600_000L && to >= from)
        assertEquals(0L to 60_000L, gaps(BarGap.Dots, lines = emptyList()).at(5_000).times())
    }

    @Test
    fun `a song starts with its name for six seconds, then what's between lines`() {
        val gaps = gaps(BarGap.Dots, intro = true)
        assertEquals(song, gaps.at(0).main.text)
        assertEquals(0L to 6_000L, gaps.at(5_999).times())
        assertEquals(2_000L, gaps.restMs(4_000))
        assertEquals(6_000L to 8_000L, gaps.at(6_000).times())
        assertEquals(Long.MAX_VALUE, gaps.restMs(6_000))
        assertEquals("• • •", gaps.at(15_000).main.text)
    }

    @Test
    fun `the name is cut short by the first line, and left out where it couldn't be read`() {
        assertEquals(0L to 3_000L, gaps(BarGap.Note, listOf(line(3_000, 4_000)), intro = true).at(100).times())
        assertSame(BarGaps.NOTE, gaps(BarGap.Note, listOf(line(1_000, 4_000)), intro = true).at(100))
        // Between lines it's the song's name already.
        assertEquals(0L to 8_000L, gaps(BarGap.Song, intro = true).at(100).times())
        assertSame(BarGaps.NOTE, gaps(BarGap.Note, song = null, intro = true).at(100))
    }
}
