package com.tx24.spicyplayer.lyrics.spicy.canvas

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs

/** What touching the lyrics does besides scrolling them. By default a tap on a line goes there, and that's all. */
data class LyricsGestures(
    val tapToSeek: Boolean = true,
    /** Told of the line a finger is held on; null leaves holding alone. */
    val onHoldLine: ((HeldLine) -> Unit)? = null,
    /**
     * A double tap on the right half (true) or the left. Set, a single tap waits a moment to be
     * told apart from the first of two, so it's only set for those who want it.
     */
    val onDoubleTap: ((forward: Boolean) -> Unit)? = null,
)

/** The line under a held finger: its words as they show, and when it's sung (null for lyrics without timing). */
data class HeldLine(val text: String, val sung: LongRange?)

/**
 * Two fingers moving apart or together: [onPinch] gets how far they've stretched since they
 * touched (1 = not at all) and [onEnd] is told once they lift. One finger goes on scrolling and
 * tapping; with two down, neither does.
 */
@Composable
internal fun Modifier.pinchable(enabled: Boolean, onPinch: (Float) -> Unit, onEnd: () -> Unit): Modifier {
    val pinched by rememberUpdatedState(onPinch)
    val ended by rememberUpdatedState(onEnd)
    return if (!enabled) this else pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var from = 0f
            var pinching = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val down = event.changes.filter { it.pressed }
                if (down.size >= 2) {
                    val span = (down[0].position - down[1].position).getDistance()
                    if (from == 0f) from = span
                    // Two fingers resting don't resize: only once they've clearly moved, counted from there.
                    if (!pinching && abs(span - from) > viewConfiguration.touchSlop) {
                        pinching = true
                        from = span
                    }
                    if (pinching && from > 0f) pinched(span / from)
                } else if (!pinching) {
                    from = 0f
                }
                // Taken before the lyrics see them, so the scroll and the tap under way are dropped.
                if (pinching || down.size >= 2) event.changes.forEach { it.consume() }
                if (down.isEmpty()) break
            }
            if (pinching) ended()
        }
    }
}
