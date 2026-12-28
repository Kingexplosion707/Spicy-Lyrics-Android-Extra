package com.tx24.spicyplayer.edge

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A rectangle in pixels, for [EdgeOutline]. */
data class EdgeRect(val left: Float, val top: Float, val right: Float, val bottom: Float)

/**
 * The screen's edge as evenly spaced points: a rectangle with the phone's rounded corners, from
 * the middle of the bottom, up the left side, over the top and back down the right side. Each
 * point has its inward direction and how far in the visualizer may reach there before it meets
 * the camera ([cutout]).
 */
class EdgeOutline(
    width: Float,
    height: Float,
    inset: Float,
    /** Corner radii: top left, top right, bottom right, bottom left. */
    radii: FloatArray,
    val count: Int,
    cutout: EdgeRect? = null,
    clearance: Float = 0f,
) {
    val x = FloatArray(count)
    val y = FloatArray(count)
    /** The direction into the screen. */
    val inX = FloatArray(count)
    val inY = FloatArray(count)
    /** The furthest in it may reach, in pixels. */
    val room = FloatArray(count) { Float.MAX_VALUE }
    /** The way round, in pixels. */
    val length: Float
    /** The rectangle it runs along, and its corners' radius where all four are alike (else null). */
    val bounds: EdgeRect
    val radius: Float?

    init {
        val l = inset
        val t = inset
        val r = (width - inset).coerceAtLeast(l + 1f)
        val b = (height - inset).coerceAtLeast(t + 1f)
        val most = minOf(r - l, b - t) / 2f
        // Drawn further in, a corner is that much tighter, so it stays even with the screen's.
        val (tl, tr, br, bl) = radii.map { (it - inset).coerceIn(0f, most) }
        bounds = EdgeRect(l, t, r, b)
        radius = tl.takeIf { maxOf(tl, tr, br, bl) - minOf(tl, tr, br, bl) < 1f }
        val quarter = (PI / 2).toFloat()
        val mid = (l + r) / 2f
        val runs = floatArrayOf(
            mid - (l + bl), bl * quarter, (b - bl) - (t + tl), tl * quarter,
            (r - tr) - (l + tl), tr * quarter, (b - br) - (t + tr), br * quarter, (r - br) - mid,
        )
        length = runs.sum()
        for (i in 0 until count) {
            var d = length * i / count
            var run = 0
            while (run < runs.lastIndex && d > runs[run]) {
                d -= runs[run]
                run++
            }
            when (run) {
                0 -> put(i, mid - d, b, 0f, -1f)
                1 -> corner(i, l + bl, b - bl, bl, quarter + d / bl)
                2 -> put(i, l, b - bl - d, 1f, 0f)
                3 -> corner(i, l + tl, t + tl, tl, 2 * quarter + d / tl)
                4 -> put(i, l + tl + d, t, 0f, 1f)
                5 -> corner(i, r - tr, t + tr, tr, 3 * quarter + d / tr)
                6 -> put(i, r, t + tr + d, -1f, 0f)
                7 -> corner(i, r - br, b - br, br, d / br)
                else -> put(i, r - br - d, b, 0f, -1f)
            }
        }
        if (cutout != null) for (i in 0 until count) room[i] = roomBefore(cutout, clearance, i)
    }

    private fun put(i: Int, px: Float, py: Float, nx: Float, ny: Float) {
        x[i] = px
        y[i] = py
        inX[i] = nx
        inY[i] = ny
    }

    private fun corner(i: Int, cx: Float, cy: Float, radius: Float, angle: Float) {
        val c = cos(angle)
        val s = sin(angle)
        put(i, cx + radius * c, cy + radius * s, -c, -s)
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
        /** Which part of the sound point [i] of [count] shows: 0 (bass) at the bottom to 1 at the top, the same on both sides. */
        fun climb(i: Int, count: Int): Float {
            val f = i.toFloat() / count
            return if (f <= 0.5f) f * 2f else (1f - f) * 2f
        }
    }
}
