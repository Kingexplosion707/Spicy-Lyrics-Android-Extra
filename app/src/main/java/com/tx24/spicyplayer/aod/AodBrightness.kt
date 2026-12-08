package com.tx24.spicyplayer.aod

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max

/**
 * How bright the always-on display is, as one level from 0 (darkest) to 100. The lower part goes
 * below the screen's own lowest brightness by dimming what's drawn (black stays black, so it
 * costs nothing); the upper part raises the screen's brightness. Settings → Device → Always-on
 * display: by the light sensor (dimmer in the dark, brighter in daylight, nudged by a bias) or a
 * level of your own.
 */
internal object AodBrightness {
    const val PREF_AUTO = "aodAutoBrightness"
    const val PREF_LEVEL = "aodLevel"
    const val PREF_BIAS = "aodBrightnessBias"
    const val DEFAULT_LEVEL = 15

    /** Up to here the screen sits at its lowest and only what's drawn dims. */
    private const val CONTENT_SPAN = 35f
    /** What's drawn at level 0: dim, but still readable in the dark. */
    private const val MIN_CONTENT_ALPHA = 0.28f
    /** The screen's own lowest (about 1/255) and the most it's raised to at 100. */
    private const val MIN_WINDOW = 0.004f
    private const val MAX_WINDOW = 0.6f

    /** The screen brightness for a level, for the window. */
    fun windowBrightness(level: Float): Float {
        if (level <= CONTENT_SPAN) return MIN_WINDOW
        val f = ((level - CONTENT_SPAN) / (100f - CONTENT_SPAN)).coerceIn(0f, 1f)
        // Squared, as the eye sees brightness: small steps at the dim end.
        return MIN_WINDOW + (MAX_WINDOW - MIN_WINDOW) * f * f
    }

    /** How much of what's drawn shows at a level (1 from [CONTENT_SPAN] up). */
    fun contentAlpha(level: Float): Float {
        if (level >= CONTENT_SPAN) return 1f
        val f = (level / CONTENT_SPAN).coerceIn(0f, 1f)
        return MIN_CONTENT_ALPHA + (1f - MIN_CONTENT_ALPHA) * f
    }

    /**
     * The level for the light around the phone, in lux, on a log scale: about 8 in a dark room,
     * 30 under a lamp, 50 in an office, 85 and up in daylight. [bias] (−40 to 40) shifts it.
     */
    fun levelForLux(lux: Float, bias: Int = 0): Float {
        val points = LUX_LEVELS
        val l = max(lux, 0f)
        val base = when {
            l <= points.first().first -> points.first().second
            l >= points.last().first -> points.last().second
            else -> {
                val i = points.indexOfLast { it.first <= l }
                val (x0, y0) = points[i]
                val (x1, y1) = points[i + 1]
                val f = ((ln(l + 1f) - ln(x0 + 1f)) / (ln(x1 + 1f) - ln(x0 + 1f))).coerceIn(0f, 1f)
                y0 + (y1 - y0) * f
            }
        }
        return (base + bias).coerceIn(0f, 100f)
    }

    private val LUX_LEVELS = listOf(
        0f to 4f,
        3f to 10f,
        15f to 22f,
        60f to 36f,
        250f to 50f,
        1_000f to 66f,
        5_000f to 84f,
        20_000f to 100f,
    )

    /** The light last settled on, kept so the next always-on screen starts there. */
    const val PREF_LAST_LUX = "aodLastLux"
    /** Lower than this many lux counts as darkness for [Adaptive]'s darkening wait. */
    const val DARK_LUX = 5f

    /**
     * Auto brightness that settles like the phone's own: the light is smoothed on a log scale,
     * quickly when it gets brighter (about [BRIGHTEN_TAU_MS]) and slowly when it gets darker
     * ([DARKEN_TAU_MS]), and the screen only moves once the smoothed light has left the one it
     * settled on by a quarter brighter, or stayed more than a third darker for [DARKEN_WAIT_MS]. A hand passing over the
     * sensor, or a shadow, doesn't dim it; walking outside brightens it within a second or two.
     */
    class Adaptive(startLux: Float) {
        private var filtered = ln(max(startLux, 0f) + 1f)
        private var settled = filtered
        private var lastMs = -1L
        private var seeded = false
        private var darkerSince = -1L

        /** The light the screen is set for now, in lux. */
        val lux: Float get() = kotlin.math.exp(settled) - 1f

        /**
         * Takes the sensor's latest [rawLux] at [nowMs]; the light to set the screen for when it
         * should move, or null to stay. The first reading is taken as it is.
         */
        fun step(rawLux: Float, nowMs: Long): Float? {
            val x = ln(max(rawLux, 0f) + 1f)
            if (!seeded) {
                seeded = true
                lastMs = nowMs
                filtered = x
                if (abs(x - settled) < SAME) return null
                settled = x
                return lux
            }
            val dt = (nowMs - lastMs).coerceIn(0L, 5_000L)
            lastMs = nowMs
            val tau = if (x > filtered) BRIGHTEN_TAU_MS else DARKEN_TAU_MS
            filtered += (x - filtered) * (1f - kotlin.math.exp(-dt / tau))
            val moved = filtered - settled
            if (moved > BRIGHTER) {
                darkerSince = -1L
                settled = filtered
                return lux
            }
            // Darker only once it has stayed darker a while: not for a hand or a passing shadow.
            if (moved < -DARKER) {
                if (darkerSince < 0) darkerSince = nowMs
                if (nowMs - darkerSince >= DARKEN_WAIT_MS) {
                    darkerSince = -1L
                    settled = filtered
                    return lux
                }
            } else darkerSince = -1L
            return null
        }

        private companion object {
            const val BRIGHTEN_TAU_MS = 700f
            const val DARKEN_TAU_MS = 4_000f
            const val DARKEN_WAIT_MS = 2_500L
            /** ln(1.25): a quarter brighter. */
            const val BRIGHTER = 0.223f
            /** ln(1.6): more than a third darker. */
            const val DARKER = 0.47f
            const val SAME = 0.05f
        }
    }

    /**
     * Follows the light sensor while started, telling [onLux] each reading (batched up to a
     * second) and keeping the [latest]; [Adaptive] decides when the screen moves.
     */
    class LightFollower(context: Context, private val onLux: (Float) -> Unit) : SensorEventListener {
        private val sensors = context.getSystemService(SensorManager::class.java)
        private val light: Sensor? = sensors?.getDefaultSensor(Sensor.TYPE_LIGHT)

        /** The sensor's latest reading, or a negative number before the first. */
        @Volatile var latest = -1f
            private set

        val available: Boolean get() = light != null

        fun start() {
            val sensor = light ?: return
            latest = -1f
            sensors?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US)
        }

        fun stop() {
            sensors?.unregisterListener(this)
        }

        override fun onSensorChanged(event: SensorEvent) {
            val lux = event.values.firstOrNull() ?: return
            latest = lux
            onLux(lux)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

        private companion object {
            const val BATCH_US = 1_000_000
        }
    }
}
