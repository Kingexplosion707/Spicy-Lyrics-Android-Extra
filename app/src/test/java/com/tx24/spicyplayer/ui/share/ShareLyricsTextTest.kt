package com.tx24.spicyplayer.ui.share

import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareLyricsTextTest {
    private fun word(text: String, attached: Boolean = false) = TimedWord(text, 0L, 0L, attached)

    @Test
    fun `words join with spaces, syllables of one word without`() {
        val line = TimedLine(0L, 1_000L, listOf(word("Hel"), word("lo", attached = true), word("there"), word("friend")))
        assertEquals("Hello there friend", lineText(line))
    }

    @Test
    fun `stray whitespace collapses`() {
        val line = TimedLine(0L, 1_000L, listOf(word("  so "), word(" far  "), word("away")))
        assertEquals("so far away", lineText(line))
    }

    private fun line(text: String, startMs: Long, role: LineRole = LineRole.LEAD, translation: String? = null) =
        TimedLine(startMs, startMs + 1_000L, text.split(' ').map(::word), role = role, translation = translation)

    private fun lyrics(vararg lines: TimedLine) =
        LyricsState.Ready(lines.toList(), source = "Test", maker = null, uploader = null, songwriters = emptyList())

    @Test
    fun `only the lead's lines with words are offered`() {
        val offered = shareableLines(
            lyrics(line("one", 0L), line("ooh", 500L, LineRole.BACKGROUND), line("", 1_000L, LineRole.INTERLUDE), line("two", 2_000L)),
            translated = null,
        )
        assertEquals(listOf("one", "two"), offered.map { it.text })
        assertEquals(listOf(0L, 2_000L), offered.map { it.startMs })
    }

    @Test
    fun `a line comes with the translation on screen, or the source's own`() {
        val lyrics = lyrics(line("uno", 0L, translation = "one"), line("dos", 1_000L, translation = "two"), line("tres", 2_000L), line("ok", 3_000L))
        assertEquals(listOf("one", "two", null, null), shareableLines(lyrics, null).map { it.translation })
        // A translation that says the same as the line isn't one.
        assertEquals(listOf("un", "two", "trois", null), shareableLines(lyrics, listOf("un", null, " trois ", "ok")).map { it.translation })
        // One made for other lyrics isn't used.
        assertEquals(listOf("one", "two", null, null), shareableLines(lyrics, listOf("un")).map { it.translation })
    }

    @Test
    fun `a picture's name leaves out what file systems won't take`() {
        assertEquals("AC DC - T.N.T. lyrics", pictureName("T.N.T.", "AC/DC"))
        assertEquals("Lyrics", "Lyrics".takeIf { pictureName("", "").isNotEmpty() })
        assertEquals("What Is Love - lyrics", pictureName("", "What? Is: Love"))
        assertTrue(pictureName("x".repeat(300), "y").length <= 80)
    }
}
