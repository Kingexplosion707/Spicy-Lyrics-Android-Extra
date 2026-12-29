package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import java.util.Locale

/** The lyrics on screen as a file: plain text, or a format that keeps the timing they have. */
object LyricsExport {
    /** What lyrics can be saved as. All but [Text] need lyrics that are [timed]. */
    enum class Format(val label: String, val extension: String, val description: String, val timed: Boolean = true) {
        Words("LRC, word by word", "lrc", "An .lrc file with each word's time, where the lyrics have it."),
        Lines("LRC, line by line", "lrc", "An .lrc file with each line's time, which every player reads."),
        Subtitles("Subtitles", "srt", "An .srt file, for a video or a video player."),
        Ttml("TTML", "ttml", "The most complete one: word timing, background vocals and duets. The Lyrics Manager takes it back."),
        Text("Plain text", "txt", "Just the words.", timed = false),
    }

    /**
     * [lyrics] as [format], or null when they can't be saved as that (they have no timing).
     * [sourceTtml] is the TTML they came as, if they did, which is saved as it is.
     */
    fun file(lyrics: LyricsState.Ready, format: Format, title: String, artist: String, album: String, durationMs: Long, sourceTtml: String? = null): String? {
        if (format.timed && lyrics.lyricsType == LyricsType.Static) return null
        fun lrc(byWord: Boolean) = lrc(lyrics.lines, if (byWord) lyrics.lyricsType else LyricsType.Line, title, artist, album, durationMs)
        return when (format) {
            Format.Words -> lrc(byWord = true)
            Format.Lines -> lrc(byWord = false)
            Format.Subtitles -> srt(lyrics.lines)
            Format.Ttml -> sourceTtml?.ifBlank { null } ?: LrcConverter.toTtml(lrc(byWord = true))
            Format.Text -> plainText(lyrics.lines) + "\n"
        }
    }

    /** One line per sung line, background vocals in brackets; instrumental breaks leave a blank line. */
    fun plainText(lines: List<TimedLine>): String = buildString {
        for (line in lines) {
            if (line.role == LineRole.INTERLUDE) {
                if (isNotEmpty() && !endsWith("\n\n")) append('\n')
                continue
            }
            val text = text(line)
            if (text.isEmpty()) continue
            append(if (line.role == LineRole.BACKGROUND) "($text)" else text).append('\n')
        }
    }.trim()

    /**
     * LRC: a tag per line, and inside word-timed lines a tag before each word (the enhanced
     * form, which reads back word by word). Background vocals are in brackets, as in [plainText].
     * Lyrics without timing come out as plain text.
     */
    fun lrc(lines: List<TimedLine>, type: LyricsType, title: String, artist: String, album: String, durationMs: Long): String {
        if (type == LyricsType.Static) return plainText(lines)
        return buildString {
            if (title.isNotBlank()) append("[ti:").append(title).append("]\n")
            if (artist.isNotBlank()) append("[ar:").append(artist).append("]\n")
            if (album.isNotBlank()) append("[al:").append(album).append("]\n")
            if (durationMs > 0) append("[length:").append(durationMs / 60_000).append(':').append("%02d".format(Locale.ROOT, durationMs / 1000 % 60)).append("]\n")
            for (line in lines) {
                if (line.role == LineRole.INTERLUDE || line.untimed) continue
                val text = text(line)
                if (text.isEmpty()) continue
                append('[').append(stamp(line.startMs)).append(']')
                val wordTimed = type == LyricsType.Syllable && !line.lineTimed && line.words.size > 1
                val background = line.role == LineRole.BACKGROUND
                if (!wordTimed) {
                    append(if (background) "($text)" else text)
                } else {
                    for ((index, word) in line.words.withIndex()) {
                        if (index > 0 && !word.attached) append(' ')
                        append('<').append(stamp(word.startMs)).append('>')
                        if (background && index == 0) append('(')
                        append(word.text.trim())
                    }
                    if (background) append(')')
                    append('<').append(stamp(line.words.last().endMs)).append('>')
                }
                append('\n')
            }
        }.trimEnd() + "\n"
    }

    /** SubRip subtitles: a numbered entry per timed line, with when it shows and goes. */
    fun srt(lines: List<TimedLine>): String {
        val timed = lines.filter { it.role != LineRole.INTERLUDE && !it.untimed && text(it).isNotEmpty() }.sortedBy { it.startMs }
        return timed.withIndex().joinToString("\n") { (index, line) ->
            val text = text(line).let { if (line.role == LineRole.BACKGROUND) "($it)" else it }
            "${index + 1}\n${srtStamp(line.startMs)} --> ${srtStamp(maxOf(line.endMs, line.startMs + 1))}\n$text\n"
        }
    }

    /** "Artist - Title.lrc", without the characters a file name can't hold. */
    fun fileName(title: String, artist: String, extension: String = "lrc"): String = "${baseName(title, artist)}.$extension"

    internal fun baseName(title: String, artist: String): String =
        listOf(artist, title).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { "lyrics" }.replace(UNSAFE, "_").take(120)

    private val UNSAFE = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")

    private fun text(line: TimedLine): String =
        line.words.joinToString("") { word -> if (word.attached) word.text else " " + word.text }.trim().replace(Regex("\\s+"), " ")

    // Always plain digits: a phone set to Arabic or Persian would write its own, which no player reads.

    /** `mm:ss.xx`, as LRC writes a time. */
    internal fun stamp(ms: Long): String {
        val at = ms.coerceAtLeast(0)
        return "%02d:%02d.%02d".format(Locale.ROOT, at / 60_000, at / 1000 % 60, at % 1000 / 10)
    }

    /** `hh:mm:ss,mmm`, as SubRip writes a time. */
    private fun srtStamp(ms: Long): String {
        val at = ms.coerceAtLeast(0)
        return "%02d:%02d:%02d,%03d".format(Locale.ROOT, at / 3_600_000, at / 60_000 % 60, at / 1000 % 60, at % 1000)
    }
}
