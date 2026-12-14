package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import java.text.Normalizer
import java.util.Locale

/**
 * Finds a song's chorus in its synced lyrics: the run of lines sung most, counting each time it
 * comes back. Lines match when their words do, whatever the case, punctuation or accents, and a
 * line that differs by a word or two ("I'm" for "I am", an ad-lib) still matches. A run counts
 * when at least [MIN_LINES] lines come back together at least twice; the one covering the most of
 * the song is the chorus. Nothing is found in unsynced lyrics or a song that never repeats.
 */
object ChorusFinder {
    /** A chorus is at least this many lines... */
    private const val MIN_LINES = 2
    /** ...and sung at least this many times. */
    private const val MIN_TIMES = 2
    /** Two lines match when this much of their letters is the same (one less edit per five letters). */
    private const val SAME_LETTERS = 0.8
    /** Lines shorter than this many letters must match exactly: a word of difference is too much. */
    private const val FUZZY_LETTERS = 12

    /**
     * Each time the chorus is sung, in order, from its first line's start to its last line's
     * end, in ms; empty when there's none to find.
     */
    fun find(lines: List<TimedLine>): List<LongRange> {
        // The lead vocal's timed lines: background vocals echo it, and untimed lines have nowhere to jump to.
        val sung = lines.filter { it.role == LineRole.LEAD && !it.untimed && it.endMs > it.startMs }
            .map { it to words(it) }
            .filter { (_, words) -> words.isNotEmpty() }
        val n = sung.size
        if (n < MIN_LINES * MIN_TIMES) return emptyList()
        val ids = matchIds(sung.map { it.second })

        // run[i][j]: how many lines from i match those from j (i < j), stopping before j.
        val run = Array(n + 1) { IntArray(n + 1) }
        for (i in n - 1 downTo 0) {
            for (j in n - 1 downTo i + 1) {
                if (ids[i] == ids[j]) run[i][j] = minOf(run[i + 1][j + 1] + 1, j - i)
            }
        }

        var best: List<Int> = emptyList()
        var bestLength = 0
        var bestCover = 0L
        for (i in 0 until n) {
            val longest = (i + 1 until n).maxOfOrNull { run[i][it] } ?: 0
            for (length in MIN_LINES..longest) {
                // Every place these lines come back, earliest first, none overlapping.
                val starts = mutableListOf(i)
                var j = i + length
                while (j < n) {
                    if (run[i][j] >= length) {
                        starts += j
                        j += length
                    } else {
                        j++
                    }
                }
                if (starts.size < MIN_TIMES) continue
                val cover = starts.sumOf { s -> sung[s + length - 1].first.endMs - sung[s].first.startMs }
                // The most of the song covered; between equals, the longer run (a whole chorus,
                // not its first lines), then the earlier.
                if (cover > bestCover || (cover == bestCover && length > bestLength)) {
                    best = starts
                    bestLength = length
                    bestCover = cover
                }
            }
        }
        return best.map { s -> sung[s].first.startMs..sung[s + bestLength - 1].first.endMs }
    }

    /** Where to jump from [positionMs]: the next chorus to start (a moment after it), else the first. */
    fun next(choruses: List<LongRange>, positionMs: Long): LongRange? {
        if (choruses.isEmpty()) return null
        return choruses.firstOrNull { it.first > positionMs + AHEAD_MS } ?: choruses.first()
    }

    /** A chorus starting within this of the position counts as already reached. */
    private const val AHEAD_MS = 1_500L

    /** A line's words, lower-case, without accents or punctuation. */
    private fun words(line: TimedLine): List<String> {
        val text = buildString {
            for (word in line.words) {
                if (isNotEmpty() && !word.attached) append(' ')
                append(word.text)
            }
        }
        return Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}\\s]+"), "")
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
    }

    /** An ID per line, the same for lines that match: the same words, or nearly ("we're" for "we are"). */
    private fun matchIds(lines: List<List<String>>): IntArray {
        val ids = IntArray(lines.size) { -1 }
        val letters = lines.map { it.joinToString("") }
        var next = 0
        for (i in lines.indices) {
            if (ids[i] >= 0) continue
            ids[i] = next
            for (j in i + 1 until lines.size) {
                if (ids[j] < 0 && same(letters[i], letters[j])) ids[j] = next
            }
            next++
        }
        return ids
    }

    private fun same(a: String, b: String): Boolean {
        if (a == b) return true
        val longer = maxOf(a.length, b.length)
        if (minOf(a.length, b.length) < FUZZY_LETTERS) return false
        // Too different in length to be within the edits allowed, without counting them.
        val allowed = ((1 - SAME_LETTERS) * longer).toInt()
        if (kotlin.math.abs(a.length - b.length) > allowed) return false
        return editsWithin(a, b, allowed)
    }

    /** Whether [a] becomes [b] in at most [limit] single-letter edits (Levenshtein, stopping early). */
    private fun editsWithin(a: String, b: String, limit: Int): Boolean {
        var prev = IntArray(b.length + 1) { it }
        var cur = IntArray(b.length + 1)
        for (i in 1..a.length) {
            cur[0] = i
            var rowBest = cur[0]
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                if (cur[j] < rowBest) rowBest = cur[j]
            }
            if (rowBest > limit) return false
            val t = prev; prev = cur; cur = t
        }
        return prev[b.length] <= limit
    }
}
