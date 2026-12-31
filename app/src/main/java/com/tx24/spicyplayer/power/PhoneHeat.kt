package com.tx24.spicyplayer.power

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tx24.spicyplayer.ui.settings.FrameLimit

/**
 * Whether to count the phone as hot: from the moment Android slows it down, until it has been cool
 * for [COOL_MS], or the pace would go up and down with a phone that sits between the two.
 */
internal class HeatRule {
    var hot = false
        private set
    private var coolSince: Long? = null

    /** It's [measured] hot or not at [now]. Returns in how long to say so again, or null when nothing waits for that. */
    fun at(measured: Boolean, now: Long): Long? {
        if (hot && !measured) {
            val left = (coolSince ?: now.also { coolSince = it }) + COOL_MS - now
            if (left > 0L) return left
        }
        hot = measured
        coolSince = null
        return null
    }

    private companion object {
        const val COOL_MS = 60_000L
    }
}

/**
 * Eases off while the phone is hot (Settings → Device → Battery saver). Android slows a hot phone
 * down, every app on it with it, and what draws all the time is what keeps it hot: so that draws
 * fewer frames until it has cooled down. Main thread only.
 */
internal object PhoneHeat {
    const val PREF = "easeOffWhenHot"
    /** The thermal status from which on Android slows the phone down, of its 0 (none) to 6 (about to switch off). */
    const val SLOWED_DOWN = 2

    /** Null where Android doesn't say (before Android 10). */
    var hot by mutableStateOf<Boolean?>(null)
    /** Whether to ease off at all. */
    var on = true

    /** The least time between two frames of the lyrics someone is reading, given their own [stepNs]. */
    fun front(stepNs: Long): Long = step(stepNs, FrameLimit.Usual)

    /** The same for what moves behind other things or round them: the wallpaper, the edge light. */
    fun behind(stepNs: Long): Long = step(stepNs, FrameLimit.Saver)

    private fun step(stepNs: Long, limit: FrameLimit): Long = if (on && hot == true) maxOf(stepNs, limit.stepNs) else stepNs
}
