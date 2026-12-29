package com.tx24.spicyplayer.lyrics

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricsFindTest {
    private fun found(text: String, query: String) = LyricsFind.ranges(text, query).map { text.substring(it) }

    @Test
    fun `capitals, accents and punctuation don't matter`() {
        assertEquals(listOf("Don't"), found("Don't stop", "dont"))
        assertEquals(listOf("Don’t"), found("Oh, Don’t stop", "DON'T"))
        assertEquals(listOf("Café"), found("Café del mar", "cafe"))
        assertEquals(listOf("morning, sun"), found("Good morning, sunshine", "morning sun"))
        assertEquals(listOf("Straße"), found("Straße", "straße"))
    }

    @Test
    fun `every place it's in is given`() {
        assertEquals(listOf(0..3, 8..11), LyricsFind.ranges("Hold on hold on", "hold"))
    }

    @Test
    fun `nothing for a blank or missing one`() {
        assertEquals(emptyList<IntRange>(), LyricsFind.ranges("Hold on", "  "))
        assertEquals(emptyList<IntRange>(), LyricsFind.ranges("Hold on", "…"))
        assertEquals(emptyList<IntRange>(), LyricsFind.ranges("Hold on", "let go"))
        assertEquals(emptyList<IntRange>(), LyricsFind.ranges("", "hold"))
    }

    @Test
    fun `other scripts are found as they're written`() {
        assertEquals(listOf("사랑"), found("너를 사랑해", "사랑"))
        assertEquals(listOf("がく"), found("おんがくが", "がく"))
        assertEquals(emptyList<String>(), found("おんがく", "かく"))
        assertEquals(listOf("ＬＯＶＥ"), found("ＬＯＶＥ me", "love"))
        assertEquals(listOf("🌙"), found("under the 🌙 again", "🌙"))
    }
}
