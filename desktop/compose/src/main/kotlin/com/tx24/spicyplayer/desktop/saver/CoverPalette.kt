package com.tx24.spicyplayer.desktop.saver

import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import kotlin.math.abs

/** The bars' colours: the cover's own strongest few, light enough to glow on black. */
internal object CoverPalette {
    private const val SIDE = 48
    private const val MOST = 3
    private val plain = listOf(Color(0xFFEDEDED), Color(0xFFB8B8B8))

    fun of(cover: Bitmap?): List<Color> {
        cover ?: return plain
        val small = Bitmap.createScaledBitmap(cover, SIDE, SIDE, true)
        val pixels = IntArray(SIDE * SIDE)
        small.getPixels(pixels, 0, SIDE, 0, 0, SIDE, SIDE)
        return of(pixels)
    }

    /** From ARGB pixels: at least two colours, left to right. */
    fun of(pixels: IntArray): List<Color> {
        // Pooled by hue, each pixel counting for how colourful and bright it is.
        val weight = FloatArray(24); val sat = FloatArray(24); val hues = FloatArray(24)
        val hsv = FloatArray(3)
        for (p in pixels) {
            java.awt.Color.RGBtoHSB((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF, hsv)
            val w = hsv[1] * hsv[2]
            if (hsv[1] < 0.18f || hsv[2] < 0.15f) continue
            val pool = (hsv[0] * 24).toInt().coerceIn(0, 23)
            weight[pool] += w; sat[pool] += hsv[1] * w; hues[pool] += hsv[0] * w
        }
        val total = weight.sum()
        // Next to no colour in it: a black and white cover gets white bars.
        if (total < pixels.size * 0.02f) return plain
        val picked = mutableListOf<Pair<Float, Float>>()
        for (pool in weight.indices.sortedByDescending { weight[it] }) {
            if (picked.size == MOST || weight[pool] < total * 0.06f) break
            val hue = hues[pool] / weight[pool]
            if (picked.none { apart(it.first, hue) < 0.07f }) picked += hue to sat[pool] / weight[pool]
        }
        val colors = picked.map { (hue, s) -> Color(java.awt.Color.HSBtoRGB(hue, s.coerceIn(0.35f, 0.82f), 1f)) }
        // One colour alone runs to a paler shade of itself.
        return if (colors.size > 1) colors else colors + picked.first().let { (hue, s) -> Color(java.awt.Color.HSBtoRGB(hue, (s * 0.45f).coerceAtMost(0.4f), 1f)) }
    }

    private fun apart(a: Float, b: Float): Float = abs(a - b).let { minOf(it, 1f - it) }
}
