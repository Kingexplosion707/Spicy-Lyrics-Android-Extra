package com.tx24.spicyplayer.overlay

/** What the status bar lyrics show while nothing is sung. */
internal enum class BarGap(val label: String, val description: String) {
    Note("A note", "A ♪ until the next line."),
    Dots("Dots", "Three dots that fill up until the next line."),
    Song("The song's name", "The title and artist, filling up until the next line."),
    Nothing("Nothing", "The bar stays empty until the next line."),
}

/** Where a status bar line sits when all of it is on one side of the camera, or below it: [before] is the share of the spare room on its left. */
internal enum class BarAlign(val label: String, val before: Float) {
    Left("Left", 0f),
    Middle("Middle", 0.5f),
    Right("Right", 1f),
}

/**
 * What the status bar shows between [lines]: what [what] says, and with [intro] the [song]'s name
 * for the first seconds of one that isn't sung from the start. What fills up is timed as a line is,
 * its words shared out over the gap. A gap's line is the same one each time it's asked for. Until
 * the song's lyrics are [settled] (found, or known not to exist) no [lines] means nobody knows how
 * long the wait is; after that, it's all of the song.
 */
internal class BarGaps(
    private val lines: List<BarLine>, private val what: BarGap, private val song: String?, intro: Boolean,
    private val durationMs: Long, private val settled: Boolean = true,
) {
    /** How long the name stays up at the start of the song. */
    private val introMs: Long = when {
        !intro || song == null || what == BarGap.Song -> 0L
        lines.isEmpty() -> INTRO_MS
        else -> minOf(INTRO_MS, lines.first().startMs).let { if (it < LEAST_INTRO_MS) 0L else it }
    }
    private val name: BarLine? = song?.takeIf { introMs > 0L }?.let { gapLine(it, 0L, introMs) }
    private val made = arrayOfNulls<BarLine>(lines.size + 1)

    /** What shows at [now], in the song, with no line up. */
    fun at(now: Long): BarLine {
        if (name != null && now < introMs) return name
        var started = 0
        var end = lines.size
        while (started < end) {
            val mid = (started + end) ushr 1
            if (lines[mid].startMs <= now) started = mid + 1 else end = mid
        }
        return before(started)
    }

    /** What shows before line [index], or after the last of them. */
    fun before(index: Int): BarLine = when {
        what == BarGap.Nothing -> EMPTY
        what == BarGap.Note || (what == BarGap.Song && song == null) -> NOTE
        else -> made[index] ?: make(index).also { made[index] = it }
    }

    private fun make(index: Int): BarLine {
        val from = if (index == 0) introMs else lines[index - 1].endMs
        val to = if (lines.isEmpty() && !settled) from else lines.getOrNull(index)?.startMs ?: durationMs
        return gapLine(if (what == BarGap.Dots) DOTS else song.orEmpty(), from, to)
    }

    /** How long until something else shows, from [now]. */
    fun restMs(now: Long): Long = if (now in 0 until introMs) introMs - now else Long.MAX_VALUE

    companion object {
        val NOTE = BarLine(NEVER, NEVER, LineText("♪", emptyList()), null, null, gap = true)
        val EMPTY = BarLine(NEVER, NEVER, LineText("", emptyList()), null, null, gap = true)
        private const val DOTS = "• • •"
        private const val INTRO_MS = 6_000L
        /** A name gone sooner than this can't be read. */
        private const val LEAST_INTRO_MS = 1_500L

        /** [text] filling from [from] to [to]; with no time in between it waits, unfilled. */
        private fun gapLine(text: String, from: Long, to: Long): BarLine =
            if (to > from) BarLine(from, to, spreadText(text, from, to), null, null, gap = true)
            else BarLine(NEVER, NEVER, spreadText(text, NEVER, NEVER), null, null, gap = true)
    }
}

/** Past the end of any song, with room to add to it. */
private const val NEVER = Long.MAX_VALUE / 4
