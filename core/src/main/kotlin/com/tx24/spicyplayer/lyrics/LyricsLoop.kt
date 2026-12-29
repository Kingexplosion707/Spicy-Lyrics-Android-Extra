package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import kotlinx.coroutines.delay

/**
 * A stretch of the song that repeats, in the lyrics' own time: one line, or from one line to
 * another. The player only knows how to seek, so [run] watches where the song is and sends it back.
 */
data class LyricsLoop(val startMs: Long, val endMs: Long) {
    /** Where each round begins: a moment before the first word, so a player's fade-in doesn't clip it. */
    val entryMs: Long get() = (startMs - LEAD_MS).coerceAtLeast(0L)

    /** Whether a line sung over [line] is part of it. */
    fun holds(line: LongRange): Boolean = line.first >= startMs && line.first < endMs

    /** Whether the song at [atMs] is inside it. */
    fun covers(atMs: Long): Boolean = atMs in entryMs until endMs

    /** Whether going to [toMs] stays in it. A tap on a line goes there a moment early, like [entryMs]. */
    fun takes(toMs: Long): Boolean = toMs + LEAD_MS in startMs until endMs

    /** This loop grown to take in [other] too. */
    fun through(other: LyricsLoop) = LyricsLoop(minOf(startMs, other.startMs), maxOf(endMs, other.endMs))

    /** What to do with the song at [atMs]. */
    fun next(atMs: Long): Step = when {
        // Carried past the end by a late look is still the loop; further off, someone moved the song.
        atMs < entryMs - SLACK_MS || atMs > endMs + SLACK_MS -> Step.Left
        atMs >= endMs -> Step.Repeat
        else -> Step.Wait((endMs - atMs).coerceIn(MIN_WAIT_MS, MAX_WAIT_MS))
    }

    /**
     * Repeats it until the song is moved somewhere else: [at] tells where the song is, [goTo] sends
     * it to a place, and [playing] returns once it plays. It also ends when the song is past its end
     * right after being sent back, as asking again would do nothing: the player has stopped seeking,
     * or with the lyrics set to run ahead, the part is over before the song begins.
     */
    suspend fun run(playing: suspend () -> Unit, at: () -> Long, goTo: (Long) -> Unit) {
        var sentBack = !covers(at())
        if (sentBack) goTo(entryMs)
        while (true) {
            playing()
            when (val step = next(at())) {
                is Step.Wait -> {
                    sentBack = false
                    delay(step.ms)
                }
                Step.Repeat -> {
                    if (sentBack) return
                    sentBack = true
                    goTo(entryMs)
                }
                Step.Left -> return
            }
        }
    }

    sealed interface Step {
        /** Play on, and look again after [ms]. */
        data class Wait(val ms: Long) : Step

        /** The end: back to [entryMs]. */
        data object Repeat : Step

        /** The song was moved somewhere else: the loop is over. */
        data object Left : Step
    }

    companion object {
        /**
         * The loop for the line sung over [line], among [lines]: a little past its last word where
         * nothing else begins, and never so short that the player would be seeking all the time.
         * [songMs] is the song's length, 0 if it isn't known: the loop turns back before it, or the
         * player would move on to the next song.
         */
        fun of(line: LongRange, lines: List<TimedLine>, songMs: Long): LyricsLoop {
            val nextStart = lines.asSequence()
                .filter { it.role != LineRole.INTERLUDE && it.startMs >= line.last }
                .minOfOrNull { it.startMs } ?: Long.MAX_VALUE
            var end = minOf(line.last + TAIL_MS, nextStart).coerceAtLeast(line.first + MIN_MS)
            if (songMs > 0L) end = end.coerceAtMost(songMs - SONG_END_MS)
            return LyricsLoop(line.first, end.coerceAtLeast(line.first + 1L))
        }

        /** When the line being sung at [atMs] is sung, or the last one before it; null before the first. */
        fun sungAt(lines: List<TimedLine>, atMs: Long): LongRange? = lines
            .lastOrNull { it.role == LineRole.LEAD && !it.untimed && it.words.isNotEmpty() && it.words.first().startMs <= atMs }
            ?.let { it.words.first().startMs..maxOf(it.endMs, it.words.last().endMs) }

        private const val LEAD_MS = 300L
        private const val TAIL_MS = 250L
        private const val MIN_MS = 1_500L
        private const val SONG_END_MS = 600L
        private const val SLACK_MS = 1_500L
        private const val MIN_WAIT_MS = 15L
        private const val MAX_WAIT_MS = 500L
    }
}
