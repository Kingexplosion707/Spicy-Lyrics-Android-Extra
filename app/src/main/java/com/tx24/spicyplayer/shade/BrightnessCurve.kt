package com.tx24.spicyplayer.shade

import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Between where the brightness slider is and what Android stores (1 to 255). Eyes tell dim levels
 * apart far better than bright ones, so Android's own slider follows the hybrid log-gamma curve;
 * the same one here puts this slider where the phone's would be.
 */
object BrightnessCurve {
    private const val R = 0.5f
    private const val A = 0.17883277f
    private const val B = 0.28466892f
    private const val C = 0.55991073f
    private const val LOW = 1
    private const val HIGH = 255

    /** The slider (0 to 1) for a stored [level]. */
    fun slider(level: Int): Float {
        val part = ((level - LOW).toFloat() / (HIGH - LOW)).coerceIn(0f, 1f) * 12f
        return (if (part <= 1f) sqrt(part) * R else A * ln(part - B) + C).coerceIn(0f, 1f)
    }

    /** What to store for the slider at [slider]. */
    fun level(slider: Float): Int {
        val s = slider.coerceIn(0f, 1f)
        val part = if (s <= R) (s / R) * (s / R) else exp((s - C) / A) + B
        return (LOW + (part / 12f).coerceIn(0f, 1f) * (HIGH - LOW)).roundToInt().coerceIn(LOW, HIGH)
    }
}
