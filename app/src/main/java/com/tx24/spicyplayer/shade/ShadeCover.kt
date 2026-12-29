package com.tx24.spicyplayer.shade

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.tx24.spicyplayer.ui.settings.FrameLimit

/**
 * How much of the screen the control centre has, for what goes on behind it. One thread draws all
 * of the app's windows, so the panel's own frames wait for whatever the wallpaper, the light round
 * the edge or the lyrics draw back there: they draw less while it [moves] and stop while it
 * [covers] everything, when nobody could see them. Compose state, with [listen] for the rest.
 * Main thread only.
 */
internal object ShadeCover {
    /** It's over the whole screen. */
    var covers by mutableStateOf(false)
        private set
    /** It's on its way over the screen or off it. */
    var moves by mutableStateOf(false)
        private set
    private val listeners = LinkedHashSet<() -> Unit>()

    /** The panel is [progress] of the way down: 0 away, 1 all the way, and a little past it in a bounce. */
    fun at(progress: Float) {
        // A bounce that dips under 1 again doesn't uncover anything worth waking the rest for.
        val covering = progress >= if (covers) LETS_GO else 1f
        val moving = !covering && progress > 0f
        if (covering == covers && moving == moves) return
        covers = covering
        moves = moving
        listeners.toList().forEach { it() }
    }

    /** The least time between two frames of what's behind it, given its own [stepNs]. */
    fun step(stepNs: Long): Long = when {
        covers -> maxOf(stepNs, BEHIND_STEP_NS)
        moves -> maxOf(stepNs, FrameLimit.Saver.stepNs)
        else -> stepNs
    }

    /** Has [listener] told of each change, until it's [forget]ten. */
    fun listen(listener: () -> Unit) { listeners += listener }
    fun forget(listener: () -> Unit) { listeners -= listener }

    private const val LETS_GO = 0.96f
    /** Twice a second: enough to have a song change behind it done with before it goes up again. */
    private const val BEHIND_STEP_NS = 500_000_000L
}

/** On a screen of the app's own, which stays up while the control centre is over it. */
internal val LocalBehindShade = staticCompositionLocalOf { false }

/** Whether the control centre covers what this is part of. */
@Composable
internal fun underShade(): Boolean = LocalBehindShade.current && ShadeCover.covers
