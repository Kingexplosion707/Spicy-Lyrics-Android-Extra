package com.tx24.spicyplayer.overlay

import kotlin.math.abs

/** Which side of the camera cutout the status bar lyrics take. */
internal enum class BarSide(val label: String) {
    Both("Both sides"),
    Left("Left"),
    Right("Right");

    companion object {
        const val PREF = "overlayBarSide"
    }
}

/** When Android's own status bar (its clock, notification icons, signal and battery) is hidden, through Shizuku. */
internal enum class HideBar(val label: String) {
    Off("Never"),
    Lyrics("While lyrics show"),
    Always("Always");

    fun hides(lyricsShown: Boolean): Boolean = this == Always || this == Lyrics && lyricsShown

    companion object {
        const val PREF = "overlayHideBar"
        /** Live updates go with it. */
        const val LIVE_PREF = "overlayHideLive"
        /** The room the lyrics leave on the right as it comes, dp: for the battery and signal, and without them. */
        const val END = 88
        const val BARE_END = 20
    }
}

/** A stretch of the status bar the lyrics may draw in, px from the window's left edge. */
internal data class BarSegment(val left: Int, val right: Int) {
    val width: Int get() = right - left
}

/** Where the status bar lyrics' window sits across the screen, and the [segments] of it they draw in. */
internal data class BarRoom(val x: Int, val width: Int, val segments: List<BarSegment>)

/**
 * The room for the status bar lyrics on a screen [screen] px wide: from [start] to [endRoom] short
 * of the right edge, never within [gap] of the camera cutout (from [cutoutLeft] to [cutoutRight],
 * when one is in the way). [side] picks the left of the cutout, the right of it, or both. A side
 * squeezed under [least] gives way to the other, and with neither wide enough the chosen side
 * takes [least], over the margins rather than under the camera.
 */
internal fun barRoom(
    screen: Int, start: Int, endRoom: Int,
    cutoutLeft: Int?, cutoutRight: Int?, gap: Int, side: BarSide, least: Int,
): BarRoom {
    val from = start.coerceIn(0, (screen - least).coerceAtLeast(0))
    val to = (screen - endRoom).coerceIn((from + least).coerceAtMost(screen), screen)
    if (cutoutLeft == null || cutoutRight == null) return room(listOf(from to to))
    val before = (cutoutLeft - gap).coerceAtLeast(0)
    val after = (cutoutRight + gap).coerceAtMost(screen)
    val left = (from to minOf(to, before)).takeIf { it.second - it.first >= least }
    val right = (maxOf(from, after) to to).takeIf { it.second - it.first >= least }
    val picked = when (side) {
        BarSide.Both -> listOfNotNull(left, right)
        BarSide.Left -> listOfNotNull(left ?: right)
        BarSide.Right -> listOfNotNull(right ?: left)
    }
    if (picked.isNotEmpty()) return room(picked)
    val leftFits = before >= least
    val rightFits = screen - after >= least
    return room(
        listOf(
            if (leftFits && (side != BarSide.Right || !rightFits)) (before - least) to before
            else after to minOf(screen, after + least),
        ),
    )
}

private fun room(parts: List<Pair<Int, Int>>): BarRoom {
    val x = parts.first().first
    return BarRoom(x, (parts.last().second - x).coerceAtLeast(1), parts.map { (l, r) -> BarSegment(l - x, r - x) })
}

/** [segments] with [by] px less at the outer ends, for what's drawn around the text there. */
internal fun inset(segments: List<BarSegment>, by: Int): List<BarSegment> = if (by <= 0) segments else segments.mapIndexed { i, s ->
    val left = if (i == 0) (s.left + by).coerceAtMost(s.right - 1) else s.left
    BarSegment(left, if (i == segments.lastIndex) (s.right - by).coerceAtLeast(left + 1) else s.right)
}

/** Words [first] to [last] of a line, drawn in segment [segment]. */
internal data class BarPiece(val segment: Int, val first: Int, val last: Int)

/**
 * A line's words shared out over the status bar's segments, a page at a time: each page fills the
 * segments left to right, and the next takes over once its words are sung. [starts] and [ends] are
 * the words' edges on the line laid out in one row; a word whose [breaks] is false belongs to the
 * one before it and is never parted from it. What fits on one page is split evenly round the
 * camera, so a short line hugs it. A word too wide for its segment gets the segment to itself.
 */
internal fun barPages(starts: FloatArray, ends: FloatArray, breaks: BooleanArray, widths: List<Float>): List<List<BarPiece>> {
    val n = starts.size
    if (n == 0 || widths.isEmpty()) return emptyList()
    // The words where a piece may start.
    val cuts = (0 until n).filter { it == 0 || breaks[it] }
    fun width(first: Int, last: Int): Float = abs(ends[last] - starts[first])
    /** The last word of the longest run from [first] that fits [room]; at least one whole word. */
    fun fill(first: Int, room: Float): Int {
        var last = (cuts.firstOrNull { it > first } ?: n) - 1
        for (cut in cuts) {
            if (cut <= last + 1) continue
            if (width(first, cut - 1) > room) return last
            last = cut - 1
        }
        if (last < n - 1 && width(first, n - 1) <= room) last = n - 1
        return last
    }
    val pages = ArrayList<List<BarPiece>>()
    var at = 0
    while (at < n) {
        if (widths.size == 2) {
            // The rest on one page: the split that weighs most alike on either side.
            val even = cuts.filter { it > at && width(at, it - 1) <= widths[0] && width(it, n - 1) <= widths[1] }
                .minByOrNull { abs(width(at, it - 1) - width(it, n - 1)) }
            if (even != null) {
                pages += listOf(BarPiece(0, at, even - 1), BarPiece(1, even, n - 1))
                return pages
            }
        }
        val page = ArrayList<BarPiece>()
        for (segment in widths.indices) {
            if (at >= n) break
            val last = fill(at, widths[segment])
            page += BarPiece(segment, at, last)
            at = last + 1
        }
        pages += page
    }
    return pages
}

/**
 * How big the smaller rows under the line are, in px of font: one entry for each row that fits, of
 * the [wanted] asked for. The line itself, [mainHeight] tall in [mainFont], always keeps its size;
 * a row is a bit over half of that, smaller when the [bar] leaves less, and left out when it would
 * fall under [leastFont], too small to read.
 */
internal fun barRowFonts(bar: Float, mainHeight: Float, mainFont: Float, wanted: Int, leastFont: Float): List<Float> {
    if (mainFont <= 0f || mainHeight <= 0f) return emptyList()
    val ratio = mainHeight / mainFont
    val left = bar - mainHeight
    for (rows in wanted downTo 1) {
        val room = left / rows / ratio
        if (room >= leastFont) return List(rows) { minOf(room, maxOf(mainFont * ROW_SHARE, leastFont)) }
    }
    return emptyList()
}

/** A smaller row's size against the line's. */
private const val ROW_SHARE = 0.55f
