package com.tx24.spicyplayer.ui.lyrics

import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.TimedWord
import com.tx24.spicyplayer.lyrics.spicy.canvas.HeldLine
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsToolsTest {
    private fun line(startMs: Long, text: String, role: LineRole = LineRole.LEAD, translation: String? = null, romanized: String? = null) = TimedLine(
        startMs - 200, startMs + 2_000,
        text.split(' ').mapIndexed { i, word -> TimedWord(word, startMs + i * 100, startMs + (i + 1) * 100, attached = false, romanized = romanized?.split(' ')?.get(i)) },
        role = role, translation = translation,
    )

    private val lines = listOf(
        line(1_000, "Paper boats", translation = "Barcos de papel"),
        line(1_000, "ooh", role = LineRole.BACKGROUND),
        line(4_000, "愛 してる", romanized = "ai shiteru"),
        line(8_000, "Paper boats"),
    )
    private val found = foundLines(LyricsState.Ready(lines, source = "Test", maker = null, uploader = null, songwriters = emptyList()))

    @Test
    fun `lines to find are the lead ones, from their first sung word`() {
        assertEquals(listOf(1_000L to "Paper boats", 4_000L to "愛 してる", 8_000L to "Paper boats"), found.map { it.startMs to it.text })
        assertEquals(listOf(0, 1, 2), found.map { it.lead })
    }

    @Test
    fun `a line is found by its romanization and its translation too`() {
        assertTrue(found[1].matches("shiteru"))
        assertTrue(found[0].matches("papel"))
        assertFalse(found[2].matches("papel"))
    }

    @Test
    fun `the line playing is the last that started`() {
        assertNull(playingLine(found, 900))
        assertEquals(0, playingLine(found, 3_999)?.lead)
        assertEquals(1, playingLine(found, 4_000)?.lead)
    }

    @Test
    fun `a held line's translation is the one on screen, or the source's own`() {
        val held = HeldLine("Paper boats", 1_000L..3_000L)
        assertEquals("Barcos de papel", translationOf(held, lines, null))
        assertEquals("Papierboote", translationOf(held, lines, listOf("Papierboote", null, null, "Papierschiffe")))
        // The same words sung again: told apart by when.
        assertEquals("Papierschiffe", translationOf(HeldLine("Paper boats", 8_000L..10_000L), lines, listOf("Papierboote", null, null, "Papierschiffe")))
        assertNull(translationOf(HeldLine("Paper boats", 8_000L..10_000L), lines, null))
        assertNull(translationOf(HeldLine("ooh", 1_000L..3_000L), lines, null))
    }

    @Test
    fun `a translation that says the same isn't one`() {
        assertNull(translationOf(HeldLine("Paper boats", 1_000L..3_000L), lines, listOf("Paper boats", null, null, null)))
    }

    @Test
    fun `lyrics with no timing match by their words`() {
        assertEquals("Barcos de papel", translationOf(HeldLine("Paper boats", null), lines, null))
    }
}
