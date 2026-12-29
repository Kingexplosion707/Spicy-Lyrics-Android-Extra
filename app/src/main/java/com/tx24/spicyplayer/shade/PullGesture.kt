package com.tx24.spicyplayer.shade

import kotlin.math.abs

/**
 * Reads a touch that starts on the status bar: pulling the control centre down, swiping sideways,
 * a double tap or a hold. Plain numbers in and out, so it's tested without a phone; [ShadeStrip]
 * feeds it the touches and does what it says.
 */
class PullGesture(
    /** How far a finger moves before it means something, px. */
    private val slop: Float,
    /** How far down opens it all the way, px; asked again for every touch. */
    private val travelNow: () -> Float,
    /** Faster than this (px a second) a flick decides whatever the distance. */
    private val flick: Float,
) {
    enum class Kind { Waiting, Pull, Sideways, Ignored }

    var kind = Kind.Waiting
        private set
    private var startX = 0f
    private var startY = 0f
    private var travel = 1f
    private val heading = Heading(slop)

    fun down(x: Float, y: Float) {
        kind = Kind.Waiting
        startX = x
        startY = y
        travel = travelNow().coerceAtLeast(1f)
        heading.start(y)
    }

    /** The finger moved to [x], [y]; [sideways] whether a sideways swipe does anything here. */
    fun move(x: Float, y: Float, sideways: Boolean): Kind {
        if (kind == Kind.Waiting) {
            val dx = abs(x - startX)
            val dy = y - startY
            kind = when {
                dy > slop && dy >= dx * 0.8f -> Kind.Pull
                dx > slop * SIDEWAYS_SLOP && dx > abs(dy) * 1.8f -> if (sideways) Kind.Sideways else Kind.Ignored
                // Up, off the top of the screen: nothing.
                -dy > slop -> Kind.Ignored
                else -> Kind.Waiting
            }
        }
        return kind
    }

    /** How open the panel is with the finger at [y]: past fully open it gives a little ([RUBBER]). */
    fun progress(y: Float): Float {
        heading.to(y)
        val raw = (y - startY - slop).coerceAtLeast(0f) / travel
        return if (raw <= 1f) raw else 1f + (raw - 1f) * RUBBER
    }

    /** Where along the screen's [width] the finger is, for a sideways swipe: 0 to 1. */
    fun across(x: Float, width: Float): Float = if (width <= 0f) 0f else (x / width).coerceIn(0f, 1f)

    /** The speed it was let go at (down is positive), where the one reported is the finger's own way. */
    fun speed(reported: Float): Float = heading.speed(reported)

    /** Let go at [progress] going [velocity] px a second (down is positive): whether it opens. */
    fun opens(progress: Float, velocity: Float): Boolean = when {
        velocity > flick -> true
        velocity < -flick -> false
        else -> progress > OPEN_FROM
    }

    companion object {
        /** A sideways swipe needs this much more than a pull, so a slanted pull stays a pull. */
        const val SIDEWAYS_SLOP = 1.6f
        const val RUBBER = 0.12f
        const val OPEN_FROM = 0.34f
    }
}

/** Two taps close enough in time and place to be a double tap. */
class DoubleTap(private val withinMs: Long, private val withinPx: Float) {
    private var atMs = Long.MIN_VALUE / 2
    private var x = 0f

    fun tap(nowMs: Long, tapX: Float): Boolean {
        val double = nowMs - atMs <= withinMs && abs(tapX - x) <= withinPx
        // A third tap starts over instead of making a second double tap.
        atMs = if (double) Long.MIN_VALUE / 2 else nowMs
        x = tapX
        return double
    }
}
