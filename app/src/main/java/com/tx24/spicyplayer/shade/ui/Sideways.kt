package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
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
internal fun Modifier.sideways(onStart: () -> Unit, onMove: (Float) -> Unit, onEnd: (Float) -> Unit): Modifier = along(true, onStart, onMove, onEnd)

/** The same for a finger going up or down; down is positive. */
internal fun Modifier.upright(onStart: () -> Unit, onMove: (Float) -> Unit, onEnd: (Float) -> Unit): Modifier = along(false, onStart, onMove, onEnd)

private fun Modifier.along(across: Boolean, onStart: () -> Unit, onMove: (Float) -> Unit, onEnd: (Float) -> Unit): Modifier = pointerInput(Unit) {
    val tracker = VelocityTracker()
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        tracker.resetTracking()
        tracker.addPointerInputChange(down)
        var over = 0f
        val slop = { change: PointerInputChange, past: Float ->
            tracker.addPointerInputChange(change)
            change.consume()
            over = past
        }
        val first = (if (across) awaitHorizontalTouchSlopOrCancellation(down.id, slop) else awaitVerticalTouchSlopOrCancellation(down.id, slop))
        if (first == null) {
            val up = unheard(down, across) ?: return@awaitEachGesture
            val far = (up.position - down.position).let { if (across) it.x else it.y }
            onStart()
            onMove(far)
            return@awaitEachGesture onEnd(far * 1000f / (up.uptimeMillis - down.uptimeMillis).coerceAtLeast(16))
        }
        onStart()
        onMove(over)
        var heard = first.uptimeMillis
        val step = { change: PointerInputChange ->
            tracker.addPointerInputChange(change)
            heard = change.uptimeMillis
            onMove(change.positionChange().let { if (across) it.x else it.y })
            change.consume()
        }
        val lifted = if (across) horizontalDrag(first.id, step) else verticalDrag(first.id, step)
        val lift = currentEvent.changes.firstOrNull { it.id == first.id }
        if (!lifted || lift == null) return@awaitEachGesture onEnd(0f)
        tracker.addPointerInputChange(lift)
        val last = lift.positionChangeIgnoreConsumed().let { if (across) it.x else it.y }
        if (last != 0f) onMove(last)
        val told = tracker.calculateVelocity().let { if (across) it.x else it.y }
        val seen = last * 1000f / (lift.uptimeMillis - heard).coerceAtLeast(8)
        onEnd(if (abs(seen) > abs(told)) seen else told)
    }
}

/**
 * Down and up again with nothing heard in between, yet far apart that way: a swipe all the same, and its
 * lift. It's taken here, or whatever lies under it would call it a tap.
 */
internal fun AwaitPointerEventScope.unheard(down: PointerInputChange, across: Boolean): PointerInputChange? {
    val up = currentEvent.changes.firstOrNull { it.id == down.id }?.takeIf { it.changedToUpIgnoreConsumed() } ?: return null
    val gone = up.position - down.position
    val far = abs(if (across) gone.x else gone.y)
    if (far < FAR * viewConfiguration.touchSlop || far < abs(if (across) gone.y else gone.x)) return null
    // A tap further in has used the lift already and thrown it away as too far; another swipe further in keeps it.
    val lift = up.id.value to up.uptimeMillis
    if (lastUnheard == lift) return null
    lastUnheard = lift
    up.consume()
    return up
}

/** The finger and the moment of the last such lift: each layer is handed its own copy of it. */
private var lastUnheard: Pair<Long, Long>? = null

/** A lift this many times the usual slop from where the finger came down was no tap. */
internal const val FAR = 3f
