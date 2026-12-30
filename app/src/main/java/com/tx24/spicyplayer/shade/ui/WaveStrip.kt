package com.tx24.spicyplayer.shade.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.VertexMode
import androidx.compose.ui.graphics.Vertices
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Whether [Vertices] can be drawn here: on a phone, from Android 10. */
val LocalStrips = staticCompositionLocalOf { false }

/**
 * The seek bar's wave as a strip of points that the graphics chip fills in by itself. A bent line it
 * can't: Android paints one on the processor first, and a wave that runs is a new line at every step.
 * One strip is written over again and again, so a step makes nothing for the garbage collector.
 */
internal class WaveStrip {
    private var strip: Vertices? = null
    private var room = 0
    private var color = 0

    /**
     * The wave from the left edge to [end], about the height [y]: [thick] px thick with round ends,
     * [long] px from crest to crest, [tall] px high, and flat where it reaches [x]. It has a point
     * about every [step] px of [width]; a shorter wave just has them closer together.
     */
    fun lay(width: Float, step: Float, end: Float, x: Float, y: Float, thick: Float, long: Float, tall: Float, phase: Float, color: Color): Vertices {
        val steps = ceil(width / step).toInt().coerceAtLeast(1)
        val strip = strip?.takeIf { room == steps } ?: make(steps).also { strip = it; room = steps; this.color = 0 }
        val ink = color.toArgb()
        if (ink != this.color) {
            this.color = ink
            // Lit along the middle, and nothing at both sides: that's what keeps its edges smooth.
            for (i in strip.colors.indices) strip.colors[i] = if (i % ACROSS == 0 || i % ACROSS == ACROSS - 1) ink and 0xFFFFFF else ink
        }
        val turn = 2f * PI.toFloat() / long
        var row = 0
        for (i in 0..steps) {
            val at = end * i / steps
            // Eases flat toward its end, so it meets the handle.
            val ease = ((x - at) / long).coerceIn(0f, 1f)
            val angle = at * turn - phase
            val high = sin(angle) * tall
            val slope = cos(angle) * tall * turn * ease - (if (ease > 0f && ease < 1f) high / long else 0f)
            val size = sqrt(1f + slope * slope)
            val alongX = 1f / size
            val alongY = slope / size
            val midY = y + high * ease
            if (i == 0) for (k in 0 until ROUND) put(strip, row++, at, midY, alongX, alongY, thick / 2f, -COS[k], SIN[k])
            put(strip, row++, at, midY, alongX, alongY, thick / 2f, 0f, 1f)
            if (i == steps) for (k in ROUND - 1 downTo 0) put(strip, row++, at, midY, alongX, alongY, thick / 2f, COS[k], SIN[k])
        }
        return strip
    }

    /** One row of points across the line at ([x], [y]), which runs along ([alongX], [alongY]): [on] of its half thickness further along, and [out] of it to both sides. */
    private fun put(strip: Vertices, row: Int, x: Float, y: Float, alongX: Float, alongY: Float, half: Float, on: Float, out: Float) {
        var i = row * ACROSS * 2
        for (k in 0 until ACROSS) {
            val far = if (k == 0 || k == ACROSS - 1) half + SOFT else half - SOFT
            val side = if (k < ACROSS / 2) -far * out else far * out
            strip.positions[i++] = x + alongX * on * far - alongY * side
            strip.positions[i++] = y + alongY * on * far + alongX * side
        }
    }

    private fun make(steps: Int): Vertices {
        val rows = steps + 1 + 2 * ROUND
        val indices = ArrayList<Int>((rows - 1) * (ACROSS - 1) * 6)
        for (row in 0 until rows - 1) for (k in 0 until ACROSS - 1) {
            val a = row * ACROSS + k
            val b = a + ACROSS
            indices += a; indices += a + 1; indices += b
            indices += a + 1; indices += b + 1; indices += b
        }
        val none = List(rows * ACROSS) { Offset.Zero }
        return Vertices(VertexMode.Triangles, none, none, List(none.size) { Color.Transparent }, indices)
    }

    internal companion object {
        /** Points across: where it begins, where it's fully lit, and the same on the other side. */
        const val ACROSS = 4
        /** Rows in each round end. */
        const val ROUND = 4
        /** Half of what its edge takes to go from lit to unlit, px. */
        const val SOFT = 0.6f
        private val COS = FloatArray(ROUND) { cos(it * PI / 2 / ROUND).toFloat() }
        private val SIN = FloatArray(ROUND) { sin(it * PI / 2 / ROUND).toFloat() }
    }
}
