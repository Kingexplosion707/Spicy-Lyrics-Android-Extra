package com.tx24.spicyplayer.lyrics.spicy.animation

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How a spring feels: its frequency in Hz (converted to rad/s, ×2π, for every step) and its
 * damping. Springs sharing a tuning share the costly part of a step, which depends only on the
 * tuning and the time that passed: a frame steps dozens of springs by the same time, so it is
 * worked out once and kept until that time changes. Not thread safe: springs stepped on different
 * threads need tunings of their own.
 */
class SpringTuning(private val frequency: Float, private val damping: Float) {
    private var preparedFor = Float.NaN
    private var fromOffset = 0f
    private var fromVelocity = 0f
    private var velocityKept = 0f
    private var velocityFromOffset = 0f
    private var decay = 0f

    /** Position and velocity, after a step. */
    internal var p = 0f
        private set
    internal var v = 0f
        private set

    private fun prepare(dt: Float) {
        if (dt == preparedFor) return
        preparedFor = dt
        val d = damping
        val f = frequency * (2f * PI.toFloat())  // Hz -> rad/s
        if (d == 1f) { // critically damped
            val q = exp(-f * dt)
            val w = dt * q
            fromOffset = q + w * f
            fromVelocity = w
            velocityKept = q - w * f
            velocityFromOffset = w * f * f
        } else { // underdamped
            val q = exp(-d * f * dt)
            val c = sqrt(1f - d * d)

            val i = cos(dt * f * c)
            val j = sin(dt * f * c)

            // Sinc-like terms with Taylor fallbacks near zero (reference-exact).
            val z: Float = if (c > EPS) {
                j / c
            } else {
                val a = dt * f
                a + ((a * a) * (c * c) * (c * c) / 20f - c * c) * (a * a * a) / 6f
            }

            val y: Float = if (f * c > EPS) {
                j / (f * c)
            } else {
                val b = f * c
                dt + ((dt * dt) * (b * b) * (b * b) / 20f - b * b) * (dt * dt * dt) / 6f
            }

            decay = q
            fromOffset = i + z * d
            fromVelocity = y
            velocityKept = i - z * d
            velocityFromOffset = z * f
        }
    }

    /** Moves a spring at [p0] with velocity [v0] on by [dt] seconds towards [g], into [p] and [v]. */
    internal fun step(p0: Float, v0: Float, g: Float, dt: Float) {
        val o = p0 - g
        if (damping > 1f) { // overdamped
            val d = damping
            val f = frequency * (2f * PI.toFloat())
            val c = sqrt(d * d - 1f)

            val r1 = -f * (d + c)
            val r2 = -f * (d - c)

            val ec1 = exp(r1 * dt)
            val ec2 = exp(r2 * dt)

            val co2 = (v0 - o * r1) / (2f * f * c)
            val co1 = ec1 * (o - co2)

            p = co1 + co2 * ec2 + g
            v = co1 * r1 + co2 * ec2 * r2
            return
        }
        prepare(dt)
        if (damping == 1f) {
            p = o * fromOffset + v0 * fromVelocity + g
            v = v0 * velocityKept - o * velocityFromOffset
        } else {
            p = (o * fromOffset + v0 * fromVelocity) * decay + g
            v = (v0 * velocityKept - o * velocityFromOffset) * decay
        }
    }

    private companion object {
        const val EPS = 1e-5f
    }
}

/**
 * A damped spring, ported from Fractality's spr.lua (MIT). Behavioural contract:
 *
 * - [step] takes **seconds**, has NO deltaTime clamping and NO settle/snap logic — position
 *   and velocity are both advanced with the closed-form solution and always returned as-is.
 * - [settle] is the exception, for a goal that has stopped moving: it does come to rest.
 * - [setGoal] only moves the goal; velocity is preserved (momentum carries across retargets).
 *   Passing `replacePosition = true` snaps position to the goal and zeroes velocity — the
 *   reference uses that only when a spring is first created.
 */
class SpringSimulation(startPosition: Float, private val tuning: SpringTuning) {
    constructor(startPosition: Float, frequency: Float, damping: Float) :
        this(startPosition, SpringTuning(frequency, damping))

    private var g: Float = startPosition   // goal
    private var p: Float = startPosition   // position
    private var v: Float = 0f              // velocity

    fun setGoal(target: Float, replacePosition: Boolean = false) {
        g = target
        if (replacePosition) {
            p = target
            v = 0f
        }
    }

    /** Snaps the spring's position (velocity zeroed) without changing the goal. */
    fun resetTo(currentValue: Float) {
        p = currentValue
        v = 0f
    }

    fun step(dt: Float): Float {
        tuning.step(p, v, g, dt)
        p = tuning.p
        v = tuning.v
        return p
    }

    /**
     * Steps towards a goal that no longer moves, and stops on it once within [distance] of it and
     * slower than [speed] a second. Left to itself a spring creeps on for many seconds by less
     * than anyone could see, and what it moves would never count as still.
     */
    fun settle(dt: Float, distance: Float, speed: Float): Float {
        if (atRest) return p
        step(dt)
        if (abs(p - g) <= distance && abs(v) <= speed) {
            p = g
            v = 0f
        }
        return p
    }

    val atRest: Boolean get() = p == g && v == 0f
    val current: Float get() = p
    val goal: Float get() = g
}
