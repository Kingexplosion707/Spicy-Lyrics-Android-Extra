package com.tx24.spicyplayer.edge

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** A rectangle in pixels, for [EdgeOutline]. */
data class EdgeRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    /** Whether ([x], [y]) is inside, or within [by] of it. */
    fun near(x: Float, y: Float, by: Float): Boolean = x > left - by && x < right + by && y > top - by && y < bottom + by
}

/**
 * The screen's edge as points: a rectangle with the phone's rounded corners, from the middle of the
 * bottom, up the left side, over the top and back down the right side. Each point has its inward
 * direction and how far in the visualizer may reach there before it meets the camera ([cutout]).
 */
class EdgeOutline(
    width: Float,
    height: Float,
    inset: Float,
    /** Corner radii: top left, top right, bottom right, bottom left. */
    radii: FloatArray,
    /** How many points, evenly spaced; with [turns] about that many. */
    points: Int,
    cutout: EdgeRect? = null,
    clearance: Float = 0f,
    /** With this many steps round each corner at least, however tight, and a point at both its ends. */
    turns: Int = 0,
    /** Where the rectangle's own top left is. */
    left: Float = 0f,
    top: Float = 0f,
) {
    val count: Int
    val x: FloatArray
    val y: FloatArray
    /** The direction into the screen. */
    val inX: FloatArray
    val inY: FloatArray
    /** Where each point is on the way round, 0 to 1. */
    val at: FloatArray
    /** The furthest in it may reach, in pixels. */
    val room: FloatArray
    /** The way round, in pixels. */
    val length: Float

    private val l = left + inset
    private val t = top + inset
    private val r = (left + width - inset).coerceAtLeast(l + 1f)
    private val b = (top + height - inset).coerceAtLeast(t + 1f)
    /** The rectangle it follows, and how far in its middle is. */
    val bounds = EdgeRect(l, t, r, b)
    val most = minOf(r - l, b - t) / 2f
    // Drawn further in, a corner is that much tighter, so it stays even with the screen's.
    private val tl = (radii[0] - inset).coerceIn(0f, most)
    private val tr = (radii[1] - inset).coerceIn(0f, most)
    private val br = (radii[2] - inset).coerceIn(0f, most)
    private val bl = (radii[3] - inset).coerceIn(0f, most)
    private val mid = (l + r) / 2f

    init {
        // The way round, piece by piece: every second one is a corner.
        val runs = floatArrayOf(
            mid - (l + bl), bl * QUARTER, (b - bl) - (t + tl), tl * QUARTER,
            (r - tr) - (l + tl), tr * QUARTER, (b - br) - (t + tr), br * QUARTER, (r - br) - mid,
        )
        length = runs.sum()
        val steps = IntArray(runs.size) { run ->
            if (turns == 0) 0 else maxOf(if (run % 2 == 1) turns else 1, ceil(runs[run] * points / length).toInt())
        }
        count = if (turns == 0) points else steps.sum()
        x = FloatArray(count)
        y = FloatArray(count)
        inX = FloatArray(count)
        inY = FloatArray(count)
        at = FloatArray(count)
        room = FloatArray(count) { Float.MAX_VALUE }
        if (turns == 0) {
            for (i in 0 until count) {
                var d = length * i / count
                var run = 0
                while (run < runs.lastIndex && d > runs[run]) {
                    d -= runs[run]
                    run++
                }
                at[i] = i.toFloat() / count
                put(i, run, if (runs[run] > 0f) d / runs[run] else 0f, runs[run])
            }
        } else {
            var i = 0
            var before = 0f
            for (run in runs.indices) {
                for (k in 0 until steps[run]) {
                    val share = k.toFloat() / steps[run]
                    at[i] = (before + runs[run] * share) / length
                    put(i++, run, share, runs[run])
                }
                before += runs[run]
            }
        }
        if (cutout != null) for (i in 0 until count) room[i] = roomBefore(cutout, clearance, i)
    }

    /** Point [i], [share] (0 to 1) of the way along piece [run], which is [long] pixels long. */
    private fun put(i: Int, run: Int, share: Float, long: Float) {
        val d = share * long
        when (run) {
            0 -> set(i, mid - d, b, 0f, -1f)
            1 -> corner(i, l + bl, b - bl, bl, 1 + share)
            2 -> set(i, l, b - bl - d, 1f, 0f)
            3 -> corner(i, l + tl, t + tl, tl, 2 + share)
            4 -> set(i, l + tl + d, t, 0f, 1f)
            5 -> corner(i, r - tr, t + tr, tr, 3 + share)
            6 -> set(i, r, t + tr + d, -1f, 0f)
            7 -> corner(i, r - br, b - br, br, share)
            else -> set(i, r - br - d, b, 0f, -1f)
        }
    }

    private fun set(i: Int, px: Float, py: Float, nx: Float, ny: Float) {
        x[i] = px
        y[i] = py
        inX[i] = nx
        inY[i] = ny
    }

    /** [quarters] of a turn round from three o'clock. */
    private fun corner(i: Int, cx: Float, cy: Float, radius: Float, quarters: Float) {
        val c = cos(quarters * QUARTER)
        val s = sin(quarters * QUARTER)
        set(i, cx + radius * c, cy + radius * s, -c, -s)
    }

    /** How far point [i] can go straight in before it is within [clearance] of [rect]. */
    private fun roomBefore(rect: EdgeRect, clearance: Float, i: Int): Float {
        var enter = 0f
        var leave = Float.MAX_VALUE
        fun slab(from: Float, dir: Float, low: Float, high: Float): Boolean {
            if (kotlin.math.abs(dir) < 1e-4f) return from in low..high
            val a = (low - from) / dir
            val b = (high - from) / dir
            enter = maxOf(enter, minOf(a, b))
            leave = minOf(leave, maxOf(a, b))
            return enter <= leave
        }
        val hits = slab(x[i], inX[i], rect.left - clearance, rect.right + clearance) &&
            slab(y[i], inY[i], rect.top - clearance, rect.bottom + clearance)
        return if (hits) enter else Float.MAX_VALUE
    }

    companion object {
        private const val QUARTER = (PI / 2).toFloat()

        /** Which part of the sound a place shows, [at] (0 to 1) of the way round: 0 (bass) at the bottom to 1 at the top, the same on both sides. */
        fun climb(at: Float): Float = if (at <= 0.5f) at * 2f else (1f - at) * 2f
    }
}

/**
 * The parts of a [width] by [height] screen the light draws in, as strips along the top, bottom,
 * left and right that don't overlap: [depth] deep, deeper where a corner of [corner] radius curves
 * away from the edge, and down over [ring] (the camera with its ring) on the side it's nearest.
 * Never over a third of the way in, so the middle stays free. Only the [sides] that are lit have
 * one, and the ring its own where it's on none of them.
 */
fun edgeStrips(
    width: Int, height: Int, depth: Float, corner: Float, ring: EdgeRect? = null, sides: EdgeSides = EdgeSides.All,
): List<EdgeRect> {
    val w = width.toFloat()
    val h = height.toFloat()
    val most = minOf(w, h) / 3f
    // Halfway round a corner the line is 0.29 of its radius in from both sides, and points at 45 degrees.
    val deep = maxOf(depth, 0.3f * corner + 0.71f * depth)
    var top = deep
    var bottom = deep
    var left = deep
    var right = deep
    if (ring != null) {
        val near = listOf(ring.top, h - ring.bottom, ring.left, w - ring.right)
        when (near.indexOf(near.min())) {
            0 -> top = maxOf(top, ring.bottom)
            1 -> bottom = maxOf(bottom, h - ring.top)
            2 -> left = maxOf(left, ring.right)
            else -> right = maxOf(right, w - ring.left)
        }
    }
    fun whole(v: Float) = ceil(v.coerceIn(1f, most))
    val t = if (sides.top) whole(top) else 0f
    val b = if (sides.bottom) h - whole(bottom) else h
    val l = if (sides.flanks) whole(left) else 0f
    val r = if (sides.flanks) w - whole(right) else w
    val strips = ArrayList<EdgeRect>(5)
    if (sides.top) strips += EdgeRect(0f, 0f, w, t)
    if (sides.bottom) strips += EdgeRect(0f, b, w, h)
    if (sides.flanks) {
        strips += EdgeRect(0f, t, l, b)
        strips += EdgeRect(r, t, w, b)
    }
    if (ring != null && sides != EdgeSides.All) {
        // What of the ring none of them holds, on a side that isn't lit.
        val rest = EdgeRect(maxOf(l, floor(ring.left)), maxOf(t, floor(ring.top)), minOf(r, ceil(ring.right)), minOf(b, ceil(ring.bottom)))
        if (rest.right > rest.left && rest.bottom > rest.top) strips += rest
    }
    return strips
}
