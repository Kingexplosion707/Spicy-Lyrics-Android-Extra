package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Velocity
import com.tx24.spicyplayer.shade.Heading
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Pages one under the other, turned by a finger going up or down. They're all put together from the
 * start, so turning one draws nothing anew, and the finger's lift counts, as in [upright]: Compose's own
 * pager can let a quick flick on a busy phone fall back to where it was.
 */
@Stable
internal class DuoPager(private val scope: CoroutineScope, private val count: () -> Int, private val pull: () -> ShadePull, slop: Float) {
    /** Which page is up, with how far it's on its way to the next. */
    var at by mutableFloatStateOf(0f)
        private set
    /** The page it stands on or is going to. */
    var page by mutableIntStateOf(0)
        private set
    var height = 1f
    private val heading = Heading(slop)
    private var way = 0f
    private var from = 0
    private var motion: Job? = null
    /** The finger is taking the whole panel up, not turning a page. */
    private var pushing = false

    fun grab() {
        motion?.cancel()
        // Still coming down, it goes back up; all but open, it's a page that's meant.
        pushing = pull().progress < 0.8f
        from = at.roundToInt()
        way = 0f
        heading.start(0f)
    }

    /** The finger went [px], down being positive. What it goes past the last page closes the panel. */
    fun by(px: Float) {
        way += px
        heading.to(way)
        if (pushing) {
            pull().drag(-px)
            if (px > 0f && pull().progress >= 1f) pushing = false
            return
        }
        val next = at - px / height
        val last = (count() - 1).toFloat()
        if (next > last) {
            at = last
            pushing = true
            pull().drag((next - last) * height)
        } else at = if (next < 0f) next * 0.35f else next
    }

    fun letGo(reported: Float, flick: Float) {
        if (pushing) { pushing = false; pull().release(reported); return }
        val speed = heading.speed(reported)
        val to = when {
            speed < -flick -> from + 1
            speed > flick -> from - 1
            at - from > 0.28f -> from + 1
            from - at > 0.28f -> from - 1
            else -> from
        }
        turnTo(to, -speed / height)
    }

    fun turnTo(to: Int, speed: Float = 0f) {
        page = to.coerceIn(0, count() - 1)
        motion?.cancel()
        motion = scope.launch { animate(at, page.toFloat(), speed, spring(dampingRatio = 0.9f, stiffness = 320f, visibilityThreshold = 0.001f)) { value, _ -> at = value } }
    }

    fun reset() {
        motion?.cancel()
        page = 0
        at = 0f
    }

    /** For a page that scrolls by itself: what's left once it's at its end turns the page. */
    val nested = object : NestedScrollConnection {
        private var turning = false

        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != Dragged || !turning) return Offset.Zero
            by(available.y)
            if (abs(at - from) < 0.0005f && !pushing) turning = false
            return available
        }

        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (source != Dragged || available.y == 0f) return Offset.Zero
            if (!turning) { grab(); turning = true }
            by(available.y)
            return available
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!turning) return Velocity.Zero
            turning = false
            letGo(available.y, height * 0.35f)
            return available
        }
    }
}

@Composable
internal fun rememberDuoPager(pull: ShadePull, slop: Float, count: () -> Int): DuoPager {
    val scope = rememberCoroutineScope()
    val now by rememberUpdatedState(pull)
    val many by rememberUpdatedState(count)
    return remember { DuoPager(scope, { many() }, { now }, slop) }
}

/** Draws [pages] of [pager]; [turns] whether a finger turns them. */
@Composable
internal fun DuoPages(pager: DuoPager, pages: Int, turns: Boolean, flick: Float, modifier: Modifier = Modifier, content: @Composable (Int) -> Unit) {
    Box(
        modifier.fillMaxSize().onSizeChanged { pager.height = it.height.toFloat().coerceAtLeast(1f) }
            .then(if (turns) Modifier.nestedScroll(pager.nested).upright(pager::grab, pager::by) { pager.letGo(it, flick) } else Modifier),
    ) {
        for (i in 0 until pages) {
            val near by remember(i) { derivedStateOf { abs(pager.at - i) < 0.995f } }
            CompositionLocalProvider(LocalShowing provides (LocalShowing.current && near)) {
                Box(
                    Modifier.fillMaxSize().layout { measurable, constraints ->
                        val placed = measurable.measure(constraints)
                        layout(placed.width, placed.height) {
                            if (near) placed.placeWithLayer(0, 0) {
                                translationY = (i - pager.at) * placed.height
                                alpha = (1f - abs(i - pager.at) * 1.3f).coerceIn(0f, 1f)
                            }
                        }
                    },
                ) { content(i) }
            }
        }
    }
}
