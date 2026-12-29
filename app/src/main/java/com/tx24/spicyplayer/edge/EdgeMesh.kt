package com.tx24.spicyplayer.edge

import kotlin.math.floor

/**
 * A line of light as one sheet: a grid of coloured points, [across] wide, that follows an outline
 * round. It's bright along its middle and fades to nothing at both sides. The graphics chip fills
 * that in by itself, whatever way it bends. Lines and shapes as big as the screen it mostly can't:
 * Android paints each of those on the processor first, and that for every frame.
 */
internal class EdgeMesh(
    /** Whether its line can have a glow round it. */
    glows: Boolean = true,
) {
    /** How many points wide it is. */
    val across = if (glows) 10 else 4

    /** How many points long it is; the last is the first again. */
    var rows = 0
        private set
    /** Every point's place, x then y, row by row, and its colour. */
    var places = FloatArray(0)
        private set
    var colors = IntArray(0)
        private set

    // The line across, from its outer side to its middle: how far from the middle, and how bright.
    private val away = FloatArray(across / 2)
    private val light = IntArray(across / 2)
    private var lastAlpha = -1f
    private var lastWidth = -1f
    private var lastGlow = -1f

    /** Makes room for an outline of [count] points. */
    fun fit(count: Int) {
        if (rows == count + 1) return
        rows = count + 1
        places = FloatArray(rows * across * 2)
        colors = IntArray(rows * across)
    }

    /**
     * The light at point [i] of [o]: a line in [rgb], [width] wide and [alpha] bright, whose middle
     * runs [into] pixels in from the outline, with [glow] (1 as normal) round it.
     */
    fun put(o: EdgeOutline, i: Int, rgb: Int, alpha: Float, width: Float, glow: Float, into: Float = 0f) {
        if (alpha != lastAlpha || width != lastWidth || glow != lastGlow) cut(alpha, width, glow)
        val x = o.x[i]
        val y = o.y[i]
        val inX = o.inX[i]
        val inY = o.inY[i]
        val bounds = o.bounds
        val color = rgb and 0xFFFFFF
        val row = i * across
        for (k in 0 until across) {
            val outer = k < across / 2
            val at = if (outer) k else across - 1 - k
            val cut = if (outer) into - away[at] else into + away[at]
            var px = x + inX * cut
            var py = y + inY * cut
            if (cut > 0f) {
                // Further in than the corner is round, both its sides turn at the same place, so they meet there.
                val far = minOf(cut, o.most)
                px = maxOf(bounds.left + far, minOf(px, bounds.right - far))
                py = maxOf(bounds.top + far, minOf(py, bounds.bottom - far))
            }
            places[(row + k) * 2] = px
            places[(row + k) * 2 + 1] = py
            colors[row + k] = light[at] or color
        }
    }

    /** Works out the line across. */
    private fun cut(alpha: Float, width: Float, glow: Float) {
        lastAlpha = alpha
        lastWidth = width
        lastGlow = glow
        // Thinner than a pixel or so it's as wide as that, and fainter.
        val half = maxOf(width / 2f, SOFT)
        val lit = (alpha * width / 2f / half).coerceIn(0f, 1f)
        if (away.size == 2) {
            set(0, half + SOFT, 0f)
            set(1, half - SOFT, lit)
            return
        }
        // Three glows, each wider and fainter than the last, run together into one that falls off evenly.
        val wide = 1f - (EDGE_GLOW_FAINT[0] * lit * glow).coerceAtMost(1f)
        val middle = wide * (1f - (EDGE_GLOW_FAINT[1] * lit * glow).coerceAtMost(1f))
        val near = middle * (1f - (EDGE_GLOW_FAINT[2] * lit * glow).coerceAtMost(1f))
        val core = 1f - near * (1f - lit)
        val d1 = half + SOFT
        val d2 = maxOf(d1, width / 2f * (1f + EDGE_GLOW_WIDER[2] * glow))
        val d3 = maxOf(d2, width / 2f * (1f + EDGE_GLOW_WIDER[1] * glow))
        val d4 = maxOf(d3, width / 2f * (1f + EDGE_GLOW_WIDER[0] * glow))
        set(0, d4, 0f)
        set(1, d3, 1f - (middle + wide) / 2f)
        set(2, d2, 1f - (near + middle) / 2f)
        set(3, d1, minOf(core, (1f - near) * NEAR_LIFT))
        set(4, half - SOFT, core)
    }

    private fun set(k: Int, far: Float, bright: Float) {
        away[k] = far
        light[k] = (bright.coerceIn(0f, 1f) * 255f + 0.5f).toInt() shl 24
    }

    /** Joins the end to the start. */
    fun close() {
        val end = (rows - 1) * across
        places.copyInto(places, end * 2, 0, across * 2)
        colors.copyInto(colors, end, 0, across)
    }

    /**
     * Gives [draw] each unbroken stretch of it that may be seen in [only] (null for the whole
     * screen): the row it starts at, and how many rows on it goes.
     */
    inline fun stretches(only: EdgeRect?, draw: (row: Int, long: Int) -> Unit) {
        if (only == null) return draw(0, rows - 1)
        var from = -1
        for (row in 0 until rows - 1) {
            if (seen(row, only)) {
                if (from < 0) from = row
            } else if (from >= 0) {
                draw(from, row - from)
                from = -1
            }
        }
        if (from >= 0) draw(from, rows - 1 - from)
    }

    /** Whether what's between [row] and the next one may reach into [only]: by the box round its four corners. */
    fun seen(row: Int, only: EdgeRect): Boolean {
        val a = row * across * 2
        val b = a + (across - 1) * 2
        val c = a + across * 2
        val d = b + across * 2
        fun low(xy: Int) = minOf(minOf(places[a + xy], places[b + xy]), minOf(places[c + xy], places[d + xy]))
        fun high(xy: Int) = maxOf(maxOf(places[a + xy], places[b + xy]), maxOf(places[c + xy], places[d + xy]))
        return high(0) > only.left && low(0) < only.right && high(1) > only.top && low(1) < only.bottom
    }

    companion object {
        /** Half of what an edge takes to go from lit to unlit, in pixels, so it isn't jagged. */
        private const val SOFT = 0.6f
        /** How much brighter the glow is right by the line, for as much light in all as the three of them give. */
        private const val NEAR_LIFT = 1.09f
    }
}

/** The glows: how much wider than the line, and how faint. */
internal val EDGE_GLOW_WIDER = floatArrayOf(EDGE_GLOW_WIDEST, 3.6f, 1.4f)
internal val EDGE_GLOW_FAINT = floatArrayOf(0.07f, 0.13f, 0.26f)

/** The brightest colour of a [hue] (in degrees, any number of turns) as [saturation] has it, 0 to 1, as ARGB. */
internal fun brightHue(hue: Double, saturation: Float): Int {
    val sixths = (hue / 60 - 6 * floor(hue / 360)).toFloat()
    fun part(turn: Float): Int {
        val k = (turn + sixths) % 6f
        return ((1f - saturation * minOf(k, 4f - k).coerceIn(0f, 1f)) * 255f + 0.5f).toInt()
    }
    return (0xFF shl 24) or (part(5f) shl 16) or (part(3f) shl 8) or part(1f)
}
