package com.tx24.spicyplayer.ui.background

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix

/** How a background moves and how strong its colours are (Settings → Background); 1 is how each one comes. */
@Immutable
data class BackgroundFeel(
    /** How fast the moving backgrounds flow. */
    val speed: Float = 1f,
    /** The colours' saturation: 0 is grey, 2 twice as strong. */
    val colours: Float = 1f,
    /** How far the moving cover's colours are carried around the page (Default, Android 13 and later). */
    val swirl: Float = 1f,
) {
    /** [colours] as a filter over a picture that's graded already, or null when there's nothing to change. */
    fun filter(): ColorFilter? =
        if (colours == 1f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(colours) })
}

/** This colour with its saturation multiplied by [by], keeping how bright it looks. */
internal fun Color.withSaturation(by: Float): Color {
    if (by == 1f) return this
    val grey = 0.213f * red + 0.715f * green + 0.072f * blue
    fun channel(c: Float) = (grey + (c - grey) * by).coerceIn(0f, 1f)
    return Color(channel(red), channel(green), channel(blue), alpha)
}
