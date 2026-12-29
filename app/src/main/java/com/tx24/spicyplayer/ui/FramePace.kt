package com.tx24.spicyplayer.ui

import android.view.View
import android.view.animation.AnimationUtils
import androidx.compose.runtime.CompositionContext
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.createLifecycleAwareWindowRecomposer
import androidx.lifecycle.Lifecycle

/**
 * Picks the screen's frames a window moves and draws on, so that it does at most once every
 * [stepNs] (asked at each frame, as it can change; 0: on every one). What moves by Compose
 * ([PacedFrameClock]) and what only has a new picture to show (a video, [View.paced]) keep to the
 * same frames, so 60 a second of one and 30 of the other come to 60, not 90. Main thread only.
 */
internal class FramePace(private val stepNs: () -> Long) {
    private var last = 0L
    private var moved = false

    /** Whether things move on the frame that began at [frameNs]: the same answer however often it's asked. */
    fun moves(frameNs: Long): Boolean {
        if (frameNs == last) return true
        if (tooSoon(frameNs)) return false
        last = frameNs
        moved = true
        return true
    }

    /** Whether to draw on it: once things have moved, always; else unless that's too soon as well. */
    fun draws(frameNs: Long): Boolean {
        if (!moved) {
            if (tooSoon(frameNs)) return false
            last = frameNs
        }
        moved = false
        return true
    }

    private fun tooSoon(frameNs: Long): Boolean = last != 0L && frameNs - last in 0 until stepNs()
}

/** The [screen]'s frame clock at [pace]: the frames in between are let go by. */
internal class PacedFrameClock(private val screen: MonotonicFrameClock, private val pace: FramePace) : MonotonicFrameClock {
    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R {
        while (true) {
            var taken = false
            val result = screen.withFrameNanos { now -> if (pace.moves(now)) { taken = true; onFrame(now) } else null }
            @Suppress("UNCHECKED_CAST")
            if (taken) return result as R
        }
    }
}

/** What to compose [this]'s content in for everything on it to keep to [pace], for as long as [lifecycle] lives. */
internal fun View.pacedComposition(pace: FramePace, lifecycle: Lifecycle): CompositionContext {
    val screen = checkNotNull(AndroidUiDispatcher.CurrentThread[MonotonicFrameClock])
    return createLifecycleAwareWindowRecomposer(PacedFrameClock(screen, pace), lifecycle)
}

/** Holds the whole window [this] is in to [pace], whatever asks it to draw: a frame too soon is drawn with the next. */
internal fun View.paced(pace: FramePace) {
    // While a frame is being made, the time it began; its thousandths of a millisecond don't matter here.
    viewTreeObserver.addOnPreDrawListener { pace.draws(AnimationUtils.currentAnimationTimeMillis() * 1_000_000L) }
}
