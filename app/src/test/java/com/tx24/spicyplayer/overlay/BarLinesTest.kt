package com.tx24.spicyplayer.overlay

import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.translation.TranslationKey
import com.tx24.spicyplayer.translation.TranslationProvider
import com.tx24.spicyplayer.translation.TranslationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BarLinesTest {
    private fun line(startMs: Long, vararg words: String, role: LineRole = LineRole.LEAD, group: Int? = null) = TimedLine(
        startMs, startMs + words.size * 500L,
        words.mapIndexed { i, w -> TimedWord(w, startMs + i * 500L, startMs + (i + 1) * 500L, attached = false) },
        role = role, groupId = group,
    )

    private fun ready(vararg lines: TimedLine, type: LyricsType = LyricsType.Syllable) =
        LyricsState.Ready(lines.toList(), null, null, null, emptyList(), lyricsType = type)

    private fun translated(vararg texts: String?) = TranslationResult(
        TranslationKey("hash", "en", TranslationProvider.entries.first(), null), texts.toList(), "es",
    )

    @Test
    fun `backing vocals go under the line of their group`() {
        val lines = barLines(
            ready(
                line(0, "first", "line", group = 1),
                line(400, "(ooh", "ooh)", role = LineRole.BACKGROUND, group = 1),
                line(2_000, "second", group = 2),
            ),
            null,
        )
        assertEquals(listOf("first line", "second"), lines.map { it.main.text })
        assertEquals("(ooh ooh)", lines[0].backing?.text)
        assertNull(lines[1].backing)
        // Still sung while its backing vocals are.
        assertEquals(1_400L, lines[0].endMs)
    }

    @Test
    fun `each line keeps its own translation past the backing vocals between them`() {
        val lines = barLines(
            ready(line(0, "uno", group = 1), line(100, "ah", role = LineRole.BACKGROUND, group = 1), line(1_000, "dos", "tres", group = 2)),
            translated("one", "ah", "two three"),
        )
        assertEquals(listOf("one", "two three"), lines.map { it.translation?.text })
        val words = lines[1].translation!!.words
        assertEquals(1_000L, words.first().startMs)
        assertEquals(lines[1].endMs, words.last().endMs)
    }

    @Test
    fun `a translation that says the same, or for other lyrics, is left out`() {
        val song = ready(line(0, "Hello"))
        assertNull(barLines(song, translated("hello")).single().translation)
        assertNull(barLines(song, translated("a", "b")).single().translation)
    }

    @Test
    fun `the line being sung, and none in a long gap`() {
        val lines = barLines(ready(line(1_000, "a"), line(10_000, "b")), null)
        assertEquals(-1, currentLine(lines, 0))
        assertEquals(0, currentLine(lines, 1_200))
        assertEquals(-1, currentLine(lines, 5_000))
        assertEquals(1, currentLine(lines, 10_100))
    }

    @Test
    fun `unsynced lyrics give no lines`() {
        assertTrue(barLines(ready(line(0, "a"), type = LyricsType.Static), null).isEmpty())
    }
}
