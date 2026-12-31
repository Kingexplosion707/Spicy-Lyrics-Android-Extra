package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.translation.TranslationKey
import com.tx24.spicyplayer.translation.TranslationProvider
import com.tx24.spicyplayer.translation.TranslationResult
import com.tx24.spicyplayer.ui.settings.StoredPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SongWordingTest {
    private val wording = SongWording(StoredPrefs(mapOf(PREF_LETTER_CASE to LetterCase.Lower.name))) {}
    private val soFar = song("Bonjour")

    private fun song(word: String) = LyricsState.Ready(
        listOf(TimedLine(0L, 1_000L, listOf(TimedWord(word, 0L, 1_000L, attached = false)))),
        null, null, null, emptyList(), lyricsType = LyricsType.Line,
    )

    private fun translated(text: String) = TranslationResult(TranslationKey("hash", "en", TranslationProvider.Google, null), listOf(text), "fr")

    @Test
    fun `lyrics it has already stay as they are, with their translation`() {
        assertTrue(wording.take(soFar))
        wording.take(translated("Hello"), of = soFar)
        val written = wording.lyrics
        assertEquals("bonjour", written!!.lines.single().words.single().text)

        assertFalse(wording.take(soFar))
        assertSame(written, wording.lyrics)
        assertEquals(listOf("hello"), wording.translation?.texts)
    }

    @Test
    fun `better lyrics take their place, and the translation goes`() {
        wording.take(soFar)
        wording.take(translated("Hello"), of = soFar)

        assertTrue(wording.take(song("Salut")))
        assertEquals("salut", wording.lyrics!!.lines.single().words.single().text)
        assertNull(wording.translation)
        // Its translation came too late.
        wording.take(translated("Hello"), of = soFar)
        assertNull(wording.translation)
    }

    @Test
    fun `none is taken every time`() {
        assertTrue(wording.take(null))
        assertTrue(wording.take(null))
        assertNull(wording.lyrics)
    }
}
