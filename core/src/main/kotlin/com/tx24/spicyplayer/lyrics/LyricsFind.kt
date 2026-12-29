package com.tx24.spicyplayer.lyrics

import java.text.Normalizer
import java.util.Locale

/**
 * Finding words in the lyrics the way people type them: capitals, accents and punctuation don't
 * matter ("dont" finds "Don't", "cafe" finds "Café").
 */
object LyricsFind {
    /** Where [query] is in [text], as ranges of its characters; empty if it isn't, or is blank. */
    fun ranges(text: String, query: String): List<IntRange> {
        val wanted = fold(query.trim()).text
        if (wanted.isEmpty()) return emptyList()
        val folded = fold(text)
        val found = ArrayList<IntRange>()
        var from = folded.text.indexOf(wanted)
        while (from >= 0) {
            found += folded.places[from]..folded.places[from + wanted.length - 1]
            from = folded.text.indexOf(wanted, from + wanted.length)
        }
        return found
    }

    /** Whether every word of [query] is somewhere in [texts]; true for a query without any. */
    fun matches(texts: List<String>, query: String): Boolean {
        val words = fold(query).text.split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        // Lines apart, so a word isn't found across two of them.
        val folded = texts.map { fold(it).text }
        return words.all { word -> folded.any { word in it } }
    }

    /** The text as it's compared, with where each of its characters was in the original. */
    private class Folded(val text: String, val places: IntArray)

    private fun fold(text: String): Folded {
        val out = StringBuilder(text.length)
        val places = ArrayList<Int>(text.length)
        text.forEachIndexed { index, char ->
            val folded = if (char.code < 128) char.lowercaseChar().toString() else {
                Normalizer.normalize(char.toString(), Normalizer.Form.NFKD).lowercase(Locale.ROOT)
            }
            for (c in folded) {
                val kept = when {
                    c.isWhitespace() -> if (out.isEmpty() || out.last() == ' ') null else ' '
                    // Kana's voicing marks tell words apart; other accents don't have to be typed.
                    c == '\u3099' || c == '\u309A' -> c
                    Character.getType(c) == Character.NON_SPACING_MARK.toInt() -> null
                    // Half of a pair (an emoji, a rare character) is neither a letter nor punctuation.
                    c.isLetterOrDigit() || c.isSurrogate() || Character.getType(c) == Character.COMBINING_SPACING_MARK.toInt() -> c
                    else -> null
                } ?: continue
                out.append(kept)
                places += index
            }
        }
        return Folded(out.toString(), places.toIntArray())
    }
}
