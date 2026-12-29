package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsExportTest {
    private fun word(text: String, start: Long, end: Long, attached: Boolean = false) = TimedWord(text, start, end, attached)

    private val lines = listOf(
        TimedLine(1_000, 3_000, listOf(word("Hel", 1_000, 1_400), word("lo", 1_400, 1_900, attached = true), word("there", 2_000, 3_000))),
        TimedLine(3_100, 4_000, listOf(word("ooh", 3_100, 4_000)), role = LineRole.BACKGROUND),
        TimedLine(4_000, 9_000, emptyList(), role = LineRole.INTERLUDE),
        TimedLine(61_230, 63_000, listOf(word("Again", 61_230, 63_000))),
    )

    @Test fun plainTextKeepsWordsWhole() {
        assertEquals("Hello there\n(ooh)\n\nAgain", LyricsExport.plainText(lines))
    }

    @Test fun wordTimedLinesCarryEachWordsTime() {
        val lrc = LyricsExport.lrc(lines, LyricsType.Syllable, "Song", "Artist", "", 125_000)
        assertEquals(
            "[ti:Song]\n[ar:Artist]\n[length:2:05]\n" +
                "[00:01.00]<00:01.00>Hel<00:01.40>lo <00:02.00>there<00:03.00>\n" +
                "[00:03.10](ooh)\n" +
                "[01:01.23]Again\n",
            lrc,
        )
    }

    @Test fun lineTimedLyricsCarryOnlyLineTimes() {
        val lrc = LyricsExport.lrc(lines, LyricsType.Line, "", "", "", 0)
        assertEquals("[00:01.00]Hello there\n[00:03.10](ooh)\n[01:01.23]Again\n", lrc)
    }

    @Test fun wordTimedBackgroundVocalsKeepTheirBrackets() {
        val vocals = listOf(TimedLine(1_000, 2_000, listOf(word("ooh", 1_000, 1_500), word("yeah", 1_500, 2_000)), role = LineRole.BACKGROUND))
        assertEquals("[00:01.00]<00:01.00>(ooh <00:01.50>yeah)<00:02.00>\n", LyricsExport.lrc(vocals, LyricsType.Syllable, "", "", "", 0))
    }

    @Test fun subtitlesAreNumberedWithTheirTimes() {
        assertEquals(
            "1\n00:00:01,000 --> 00:00:03,000\nHello there\n\n" +
                "2\n00:00:03,100 --> 00:00:04,000\n(ooh)\n\n" +
                "3\n00:01:01,230 --> 00:01:03,000\nAgain\n",
            LyricsExport.srt(lines),
        )
    }

    @Test fun timesUsePlainDigitsWhateverThePhonesLanguage() {
        val before = Locale.getDefault()
        try {
            // Persian writes its own digits.
            Locale.setDefault(Locale.forLanguageTag("fa-IR-u-nu-arabext"))
            assertEquals("[length:2:05]\n[00:01.00]Hello there\n[00:03.10](ooh)\n[01:01.23]Again\n", LyricsExport.lrc(lines, LyricsType.Line, "", "", "", 125_000))
            assertTrue(LyricsExport.srt(lines).startsWith("1\n00:00:01,000 --> 00:00:03,000\n"))
        } finally {
            Locale.setDefault(before)
        }
    }

    private fun ready(type: LyricsType) = LyricsState.Ready(lines, null, null, null, emptyList(), lyricsType = type)
    private fun file(format: LyricsExport.Format, type: LyricsType = LyricsType.Syllable, ttml: String? = null) =
        LyricsExport.file(ready(type), format, "Song", "Artist", "", 0, ttml)

    @Test fun eachFormatIsWhatItSays() {
        assertTrue(file(LyricsExport.Format.Words)!!.contains("<00:01.40>lo"))
        assertTrue(file(LyricsExport.Format.Lines)!!.contains("[00:01.00]Hello there\n"))
        assertTrue(file(LyricsExport.Format.Subtitles)!!.contains(" --> "))
        assertEquals("Hello there\n(ooh)\n\nAgain\n", file(LyricsExport.Format.Text))
    }

    @Test fun ttmlIsTheSourcesOwnWhereThereIsOne() {
        assertEquals("<tt>its own</tt>", file(LyricsExport.Format.Ttml, ttml = "<tt>its own</tt>"))
        val made = file(LyricsExport.Format.Ttml)!!
        assertTrue(made.startsWith("<tt ") && made.contains("Hel</span>"))
    }

    @Test fun lyricsWithoutTimingAreOnlyText() {
        for (format in LyricsExport.Format.entries) {
            assertEquals(format.name, format == LyricsExport.Format.Text, file(format, LyricsType.Static) != null)
        }
    }

    @Test fun fileNameIsSafe() {
        assertEquals("AC_DC - What_.lrc", LyricsExport.fileName("What?", "AC/DC"))
        assertEquals("AC_DC - What_.srt", LyricsExport.fileName("What?", "AC/DC", "srt"))
        assertEquals("lyrics.lrc", LyricsExport.fileName("", ""))
    }
}
