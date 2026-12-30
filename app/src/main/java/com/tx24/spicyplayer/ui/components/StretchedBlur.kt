package com.tx24.spicyplayer.ui.components

import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import kotlin.math.ceil

/**
 * Blurs what fills this box by [radiusPx], as `Modifier.blur` does (its edges kept), for a
 * fraction of the GPU's work: the content is laid out [blurShrink] times smaller, blurred at that
 * size and stretched back over the box. A blur leaves nothing as fine as the pixels that saves, so
 * it looks the same; for a video it's that much less to blur every frame. Android 12 and later, as
 * the blur itself. For content that fills whatever room it's given.
 */
internal fun Modifier.stretchedBlur(radiusPx: Float): Modifier {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || radiusPx <= 0f) return this
    val by = blurShrink(radiusPx)
    return stretched(by).graphicsLayer {
        renderEffect = BlurEffect(radiusPx / by, radiusPx / by, TileMode.Clamp)
        clip = true
    }
}

/**
 * Draws what fills this box [SOFT_SHRINK] times smaller and stretches the picture over it: for a
 * background that's soft all over and moves, whose layers would each be a screenful of work for the
 * graphics chip in every frame. For content that fills whatever room it's given.
 */
internal fun Modifier.drawnSoft(): Modifier = stretched(SOFT_SHRINK).graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }

private const val SOFT_SHRINK = 4

/** Lays the content out [by] times smaller than this box and scales it up to fill it. */
private fun Modifier.stretched(by: Int): Modifier = layout { measurable, constraints ->
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    val small = measurable.measure(Constraints.fixed(ceil(width / by.toFloat()).toInt(), ceil(height / by.toFloat()).toInt()))
    layout(width, height) {
        small.placeWithLayer(0, 0) {
            transformOrigin = TransformOrigin(0f, 0f)
            scaleX = by.toFloat()
            scaleY = by.toFloat()
        }
    }
}

/** How many times smaller a picture can be blurred by [radiusPx] and still look the same: what's left of the blur stays over the stretch's own softness. */
internal fun blurShrink(radiusPx: Float): Int = when {
    radiusPx >= 16f -> 4
    radiusPx >= 8f -> 2
    else -> 1
}
