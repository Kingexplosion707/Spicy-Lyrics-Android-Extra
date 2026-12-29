package com.tx24.spicyplayer.shade

import kotlin.math.abs

/**
 * Which way a finger is really going. Android and Compose work a finger's speed out from its last few
 * points by drawing a curve through them, and for one that is braking hard on a busy phone the curve can
 * bend round and say it is going back. A speed that disagrees with where the finger went is no speed.
 */
class Heading(
    /** How far back it has to go to have turned, px. */
    private val slop: Float,
) {
    private var way = 0
    private var edge = 0f

    fun start(at: Float) {
        way = 0
        edge = at
    }

    fun to(at: Float) {
        when {
            way >= 0 && at > edge || way <= 0 && at < edge -> {
                if (way != 0 || abs(at - edge) > slop) {
                    way = if (at > edge) 1 else -1
                    edge = at
                }
            }
            way != 0 && abs(at - edge) > slop -> {
                way = -way
                edge = at
            }
        }
    }

    /** [velocity] as reported, or none when it's the other way from the finger's. */
    fun speed(velocity: Float): Float = if (velocity * way < 0f) 0f else velocity
}
