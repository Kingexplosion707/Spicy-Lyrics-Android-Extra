package com.tx24.spicyplayer.overlay

import kotlin.math.max

/** How one status bar line gives way to the next. */
internal enum class BarMotion(val label: String, val description: String) {
    Cascade("Cascade", "The words drop in one after another while the last line lifts away."),
    Roll("Roll", "The last line rolls up and out, the next rolls in from below."),
    Slide("Slide", "The last line slides out to the left, the next comes in from the right."),
    Zoom("Zoom", "The last line grows and fades, the next pops up from small."),
    Flip("Flip", "The line turns over, like a departure board."),
    Fade("Fade", "One line fades into the next."),
    Off("None", "The next line is just there."),
}

/** Where a row is part of the way through a change: moved by a share of its stretch's width and of the bar's height, scaled about its middle, and see-through. */
internal data class BarPose(
    val dx: Float = 0f, val dy: Float = 0f, val scaleX: Float = 1f, val scaleY: Float = 1f, val alpha: Float = 1f,
) {
    companion object {
        val Still = BarPose()
    }
}

/** The row coming in, at [t] (0 to 1) of the change. [BarMotion.Cascade] moves its words one by one instead ([cascadeDrop]). */
internal fun poseIn(style: BarMotion, t: Float): BarPose = when (style) {
    BarMotion.Roll -> settle(t).let { BarPose(dy = 1f - it, alpha = fadeIn(t)) }
    BarMotion.Slide -> settle(t).let { BarPose(dx = (1f - it) * SLIDE_SHARE, alpha = fadeIn(t)) }
    BarMotion.Zoom -> spring(t).let { s -> (ZOOM_FROM + (1f - ZOOM_FROM) * s).let { BarPose(scaleX = it, scaleY = it, alpha = fadeIn(t)) } }
    // The second half of the turn: the first belongs to the line going.
    BarMotion.Flip -> ((t - 0.5f) * 2f).coerceIn(0f, 1f).let { BarPose(scaleY = spring(it).coerceAtLeast(0f), alpha = if (it > 0f) 1f else 0f) }
    BarMotion.Fade -> BarPose(alpha = settle(t))
    BarMotion.Cascade -> BarPose(alpha = fadeIn(t))
    BarMotion.Off -> BarPose.Still
}

/** The row going, at [t] (0 to 1) of the change. */
internal fun poseOut(style: BarMotion, t: Float): BarPose = when (style) {
    BarMotion.Roll -> BarPose(dy = -settle(t), alpha = 1f - fadeIn(t))
    BarMotion.Slide -> BarPose(dx = -settle(t) * SLIDE_SHARE, alpha = 1f - fadeIn(t))
    BarMotion.Zoom -> (1f + 0.25f * settle(t)).let { BarPose(scaleX = it, scaleY = it, alpha = 1f - fadeIn(t)) }
    BarMotion.Flip -> (t * 2f).coerceIn(0f, 1f).let { BarPose(scaleY = 1f - it * it, alpha = if (it < 1f) 1f else 0f) }
    BarMotion.Fade -> BarPose(alpha = 1f - settle(t))
    BarMotion.Cascade -> BarPose(dy = -0.8f * settle(t), alpha = 1f - fadeIn(t))
    BarMotion.Off -> BarPose(alpha = 0f)
}

/** How far word [index] of [count] still is from its place, as a share of the bar's height (under it at first), at [t] of [BarMotion.Cascade]. */
internal fun cascadeDrop(index: Int, count: Int, t: Float): Float {
    val wait = if (count <= 1) 0f else CASCADE_SPREAD * index / (count - 1)
    return 1f - spring(((t - wait) / (1f - CASCADE_SPREAD)).coerceIn(0f, 1f))
}

/** Where the dark pill behind a line is, px in the bar; [alpha] 0 with no line to be behind. */
internal data class BarPill(val left: Float, val top: Float, val right: Float, val bottom: Float, val alpha: Float = 1f)

/**
 * The pill part of the way ([t], 0 to 1) through a change of line, from where it was ([from]) to
 * round the new one ([to]): it grows and shrinks from one to the next, and comes and goes in place
 * where there's nothing on one side.
 */
internal fun pillAt(from: BarPill?, to: BarPill?, t: Float): BarPill? {
    val end = to ?: from?.copy(alpha = 0f) ?: return null
    val start = from?.takeIf { it.alpha > 0f } ?: end.copy(alpha = 0f)
    val s = settle(t)
    fun mix(a: Float, b: Float) = a + (b - a) * s
    return BarPill(mix(start.left, end.left), mix(start.top, end.top), mix(start.right, end.right), mix(start.bottom, end.bottom), mix(start.alpha, end.alpha))
}

/** Quick off the mark, easing to a stop. */
private fun settle(t: Float): Float = 1f - (1f - t.coerceIn(0f, 1f)).let { it * it * it }

/** The same, a little past its place and back. */
private fun spring(t: Float): Float {
    val u = t.coerceIn(0f, 1f) - 1f
    return 1f + (OVERSHOOT + 1f) * u * u * u + OVERSHOOT * u * u
}

/** All the way in by just over half of the change. */
private fun fadeIn(t: Float): Float = (t / 0.55f).coerceIn(0f, 1f)

private const val SLIDE_SHARE = 0.6f
private const val ZOOM_FROM = 0.55f
private const val OVERSHOOT = 1.3f
/** The share of a cascade's time its words set off over. */
private const val CASCADE_SPREAD = 0.45f

/** A line's text and where each word sits in it, with its times. */
internal class LineText(val text: String, val words: List<Span>)
internal class Span(
    val start: Int, val end: Int, val startMs: Long, val endMs: Long,
    /** Glued to the word before it: a syllable of the same word. */
    val attached: Boolean = false,
)

/** A sung line with what goes under it, or what shows in a [gap] between two ([BarGaps]). */
internal class BarLine(
    val startMs: Long, val endMs: Long, val main: LineText, val backing: LineText?, val translation: LineText?, val gap: Boolean = false,
)

/**
 * The line shown at [now], or -1 before the first or in a long gap. A line comes up to [leadMs]
 * before it's sung, once the one before it is done, so it has arrived by its first word.
 */
internal fun currentLine(lines: List<BarLine>, now: Long, leadMs: Long = 0L): Int {
    // The last line started: they're in time order.
    var low = 0
    var high = lines.size
    while (low < high) {
        val mid = (low + high) ushr 1
        if (lines[mid].startMs <= now) low = mid + 1 else high = mid
    }
    val i = low - 1
    val next = lines.getOrNull(i + 1)
    if (next != null && leadMs > 0L && now >= next.startMs - leadMs && (i < 0 || now >= lines[i].endMs)) return i + 1
    if (i < 0) return -1
    return if (now > lines[i].endMs + GAP_GRACE_MS && gapAfter(lines, i, leadMs)) -1 else i
}

/**
 * When what the bar shows next changes, at or after [now]: [now] itself while a word is being
 * sung, else the next word, page ([pageEnds]) or line. Nothing needs drawing until then.
 * [Long.MAX_VALUE] when nothing more will.
 */
internal fun nextChange(lines: List<BarLine>, index: Int, now: Long, leadMs: Long, pageEnds: LongArray): Long {
    var soonest = Long.MAX_VALUE
    fun at(ms: Long) { if (ms > now && ms < soonest) soonest = ms }
    val line = lines.getOrNull(index)
    if (line != null) {
        for (text in arrayOf(line.main, line.backing)) {
            // The fill follows the last word started.
            var last: Span? = null
            for (word in text?.words ?: continue) {
                if (word.startMs > now) { at(word.startMs); break }
                last = word
            }
            if (last != null && now < last.endMs) return now
        }
        for (end in pageEnds) at(end)
        at(line.endMs + GAP_GRACE_MS + 1L)
    }
    // Shown as a gap, the line to come is the first one not started.
    val coming = if (index >= 0) index + 1 else lines.indexOfFirst { it.startMs > now }
    val next = lines.getOrNull(coming)
    if (next != null) {
        at(next.startMs)
        at(max(next.startMs - leadMs, line?.endMs ?: Long.MIN_VALUE))
    }
    return soonest
}

/**
 * Whether something else shows between line [index] and the next, which comes up to [leadMs] early.
 * Where that would be gone again within [SHORTEST_GAP_MS], the line stays up instead.
 */
internal fun gapAfter(lines: List<BarLine>, index: Int, leadMs: Long): Boolean {
    val line = lines.getOrNull(index) ?: return false
    val next = lines.getOrNull(index + 1) ?: return true
    return next.startMs - leadMs - (line.endMs + GAP_GRACE_MS) >= SHORTEST_GAP_MS
}

/** A line counts as sung this long after its last word, so a held note doesn't flicker to a gap. */
private const val GAP_GRACE_MS = 1_500L
private const val SHORTEST_GAP_MS = 1_000L
