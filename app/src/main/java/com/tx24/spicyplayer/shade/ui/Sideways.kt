package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import kotlin.math.abs

/**
 * A finger going sideways over this: [onStart], then [onMove] by so many px, then [onEnd] with its speed
 * in px a second. Compose's own `draggable` leaves out how far the finger came between the last move it
 * heard of and the lift, and calls a finger it hasn't heard from for 40 ms a still one. On a phone that is
 * busy for a moment that can be most of a quick swipe, so here the lift counts as a move too.
 */
internal fun Modifier.sideways(onStart: () -> Unit, onMove: (Float) -> Unit, onEnd: (Float) -> Unit): Modifier = pointerInput(Unit) {
    val tracker = VelocityTracker()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        tracker.resetTracking()
        tracker.addPointerInputChange(down)
        var over = 0f
        val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, past ->
            tracker.addPointerInputChange(change)
            change.consume()
            over = past
        } ?: return@awaitEachGesture
        onStart()
        onMove(over)
        var heard = first.uptimeMillis
        val lifted = horizontalDrag(first.id) { change ->
            tracker.addPointerInputChange(change)
            heard = change.uptimeMillis
            onMove(change.positionChange().x)
            change.consume()
        }
        val lift = currentEvent.changes.firstOrNull { it.id == first.id }
        if (!lifted || lift == null) return@awaitEachGesture onEnd(0f)
        tracker.addPointerInputChange(lift)
        val last = lift.positionChangeIgnoreConsumed().x
        if (last != 0f) onMove(last)
        val told = tracker.calculateVelocity().x
        val seen = last * 1000f / (lift.uptimeMillis - heard).coerceAtLeast(8)
        onEnd(if (abs(seen) > abs(told)) seen else told)
    }
}
