package com.tx24.spicyplayer.shade

/**
 * When the phone's own panel is kept shut. Only while a pull would be ours: a finger is on the
 * strip, a tap is being handed on through it, or an app hides the status bar and the strip with it.
 * Not all the time, as another way of opening it (a launcher's swipe down, a shortcut) is the cue to
 * open ours. Plain Kotlin, so it's tested without a phone.
 */
data class Latch(
    /** The control centre takes the phone's panel's place, and may open now: not locked, pinned or covered. */
    val ours: Boolean = false,
    val touched: Boolean = false,
    val passing: Boolean = false,
    val barHidden: Boolean = false,
    /** The phone's own panel was asked for. */
    val letThrough: Boolean = false,
    /** The screen is on. */
    val awake: Boolean = true,
) {
    /** The phone's own panel has its place back at once, not a moment after the last touch. */
    val theirs: Boolean get() = !ours || letThrough || !awake
    val held: Boolean get() = !theirs && (touched || passing || barHidden)
    /** Let go after a touch, coming from [was]: the phone's own panel stays shut a moment longer. */
    fun rests(was: Latch): Boolean = !held && !theirs && (was.touched || was.passing)
}
