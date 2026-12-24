package com.tx24.spicyplayer.desktop.saver

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.tx24.spicyplayer.desktop.platform.FramePace
import kotlinx.coroutines.delay

private const val BANDS = 64
/** Bars lower than this look flat. */
private const val FLAT = 1e-3f

/**
 * Bars that follow the sound the computer plays, [count] of them across the width in [colors].
 * [glow] adds a soft light round each and a cap that hangs a moment at its highest.
 */
@Composable
internal fun SoundBars(count: Int, colors: List<Color>, alpha: Float, glow: Boolean, modifier: Modifier) {
    val bands = remember { FloatArray(BANDS) }
    val shown = remember(count) { FloatArray(count) }
    val caps = remember(count) { FloatArray(count) }
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(count) {
        val native = SaverNative.instance ?: return@LaunchedEffect
        var last = 0L
        while (true) {
            // All flat in a silence, which can last for hours: nothing to draw until there's sound.
            native.sl_sound_bars(bands, BANDS)
            if (bands.all { it < FLAT } && shown.all { it < FLAT } && caps.all { it < FLAT }) {
                last = 0L
                delay(30)
                continue
            }
            FramePace.await()
            withFrameNanos { now ->
                val dt = if (last == 0L) 0f else ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                last = now
                native.sl_sound_bars(bands, BANDS)
                // The sound is measured about 100 times a second: eased over the frames in between.
                val ease = 1f - kotlin.math.exp(-60f * dt)
                for (i in 0 until count) {
                    shown[i] += (bandAt(bands, (i + 0.5f) / count) - shown[i]) * ease
                    caps[i] = maxOf(caps[i] - 0.35f * dt, shown[i])
                }
                frame = now
            }
        }
    }
    Canvas(modifier) {
        frame // Drawn again with each frame's heights.
        val slot = size.width / count
        val width = slot * 0.62f
        val round = CornerRadius(width / 2f)
        val paint = Brush.horizontalGradient(colors)
        for (i in 0 until count) {
            val x = i * slot + (slot - width) / 2f
            val height = (size.height * shown[i]).coerceAtLeast(width).coerceAtMost(size.height)
            val top = size.height - height
            if (glow) {
                val spread = slot * 0.5f
                drawRoundRect(paint, Offset(x - spread / 2f, top - spread / 2f), Size(width + spread, height + spread), CornerRadius((width + spread) / 2f), alpha * 0.16f)
            }
            drawRoundRect(paint, Offset(x, top), Size(width, height), round, alpha)
            if (glow && caps[i] > 0.02f) {
                val y = (size.height * (1f - caps[i]) - width * 0.9f).coerceAtLeast(0f)
                drawRoundRect(paint, Offset(x, y), Size(width, width * 0.28f), CornerRadius(width * 0.14f), alpha * 0.8f)
            }
        }
    }
}

/** The bands read at [at] (0..1) of the way across, between neighbours. */
internal fun bandAt(bands: FloatArray, at: Float): Float {
    val x = (at * bands.size - 0.5f).coerceIn(0f, bands.size - 1f)
    val i = x.toInt()
    return bands[i] + (bands[minOf(i + 1, bands.size - 1)] - bands[i]) * (x - i)
}
