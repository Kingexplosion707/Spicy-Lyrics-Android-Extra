package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.translation.TranslationResult
import java.util.Locale

enum class LetterCase(val label: String) { AsWritten("As written"), Lower("lowercase"), Upper("UPPERCASE") }

enum class StrongWords(val label: String) {
    Shown("Shown"),
    /** "f•••" */
    FirstLetter("First letter only"),
    /** "••••" */
    Hidden("Hidden"),
}

/**
 * How the words are written wherever lyrics show (Settings → Lyrics). The lyrics themselves are kept as
 * they came: translations are asked for with the original words, and a file saved from them has those too.
 */
data class LyricsWording(
    val case: LetterCase = LetterCase.AsWritten,
    val strong: StrongWords = StrongWords.Shown,
    /** More words to hide, as the reader wrote them ([StrongLanguage.Own.of]). */
    val ownWords: String = "",
    /** Commas and full stops at the ends of lines are left out. */
    val tidyEnds: Boolean = false,
) {
    /** Everything as it came. */
    val plain: Boolean get() = case == LetterCase.AsWritten && strong == StrongWords.Shown && !tidyEnds

    fun write(lyrics: LyricsState.Ready): LyricsState.Ready {
        if (plain) return lyrics
        val words = Writer(lyrics.lines.asSequence().flatMap { line -> line.words.asSequence().map(TimedWord::text) })
        val translations = Writer(lyrics.lines.asSequence().mapNotNull(TimedLine::translation))
        return lyrics.copy(lines = lyrics.lines.map { line ->
            line.copy(words = words.line(line.words), translation = line.translation?.let(translations::text))
        })
    }

    fun write(translation: TranslationResult): TranslationResult {
        if (plain) return translation
        val writer = Writer(translation.texts.asSequence().filterNotNull())
        return translation.copy(texts = translation.texts.map { it?.let(writer::text) })
    }

    /** Writes the words of one song, whose language it goes by. */
    private inner class Writer(all: Sequence<String>) {
        private val own = if (strong == StrongWords.Shown) null else StrongLanguage.Own.of(ownWords)
        private val ordinary = if (own == null) emptySet() else StrongLanguage.ordinaryIn(all)
        // Turkish pairs i with İ and ı with I.
        private val locale = if (case != LetterCase.AsWritten && all.any { text -> text.any { it in "ığİĞ" } }) Locale("tr") else Locale.ROOT

        fun text(text: String): String = end(cased(marks(text)?.let { hide(text, it, 0) } ?: text), last = true)

        /** One line's words; a word sung in syllables is looked up whole. */
        fun line(words: List<TimedWord>): List<TimedWord> {
            if (words.isEmpty()) return words
            val whole = StringBuilder()
            val starts = IntArray(words.size)
            words.forEachIndexed { i, word ->
                if (i > 0 && !word.attached) whole.append(' ')
                starts[i] = whole.length
                whole.append(word.text)
            }
            val marks = marks(whole.toString())
            val lastText = words.indexOfLast { it.text.isNotBlank() }
            val lastRomanized = words.indexOfLast { !it.romanized.isNullOrBlank() }
            return words.mapIndexed { i, word ->
                val hidden = marks?.let { hide(word.text, it, starts[i]) } ?: word.text
                word.copy(
                    text = end(cased(hidden), last = i == lastText),
                    // Written out in another script, a hidden word would still be readable.
                    romanized = word.romanized?.let { romanized ->
                        val shown = if (hidden == word.text) romanized else hideWhole(romanized, startsWord = hidden.firstOrNull() == word.text.firstOrNull())
                        end(cased(shown), last = i == lastRomanized)
                    },
                )
            }
        }

        /** Which of [text]'s characters to hide; null for none. */
        private fun marks(text: String): BooleanArray? {
            val found = StrongLanguage.find(text, ordinary, own ?: return null)
            if (found.isEmpty()) return null
            val marks = BooleanArray(text.length)
            for (range in found) for (i in range) {
                if (i == range.first && strong == StrongWords.FirstLetter) continue
                if (!text[i].isWhitespace()) marks[i] = true
            }
            return marks
        }

        private fun hide(text: String, marks: BooleanArray, from: Int): String {
            if (text.indices.none { marks[from + it] }) return text
            return buildString(text.length) { text.forEachIndexed { i, c -> append(if (marks[from + i]) DOT else c) } }
        }

        private fun hideWhole(text: String, startsWord: Boolean): String {
            val kept = if (startsWord && strong == StrongWords.FirstLetter) text.indexOfFirst { it.isLetterOrDigit() } else -1
            return buildString(text.length) { text.forEachIndexed { i, c -> append(if (i != kept && c.isLetterOrDigit()) DOT else c) } }
        }

        private fun cased(text: String): String = when (case) {
            LetterCase.AsWritten -> text
            LetterCase.Lower -> text.lowercase(locale)
            LetterCase.Upper -> text.uppercase(locale)
        }

        private fun end(text: String, last: Boolean): String {
            if (!tidyEnds || !last) return text
            val body = text.trimEnd()
            val cut = body.trimEnd(*ENDS)
            // An ellipsis and an abbreviation ("U.S.A.") keep their dots.
            val dots = body.substring(cut.length).count { it == '.' }
            val spelled = dots == 1 && '.' in cut.substringAfterLast(' ')
            return if (cut.length == body.length || dots > 1 || spelled) text else cut
        }
    }

    private companion object {
        /** In the lyrics' font at their size, a row of dots reads as one hidden word; stars sit up high. */
        const val DOT = '•'
        val ENDS = charArrayOf(',', '.', ';', '、', '。', '，', '；', '،', '؛')
    }
}
