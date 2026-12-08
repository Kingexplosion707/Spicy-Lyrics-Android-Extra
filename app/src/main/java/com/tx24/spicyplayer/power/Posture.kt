package com.tx24.spicyplayer.power

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * How the phone lies, from its gravity and proximity sensors, while anyone needs to know
 * ([acquire]/[release]; the sensors are off otherwise): face down on its screen, flat on its back
 * (on its camera), or covered close up (a pocket or a bag). Each holds for a moment before it
 * counts, so picking the phone up or a hand passing over it doesn't flip it.
 */
internal object Posture {
    data class State(
        /** Nothing known yet: the sensors are off, or haven't answered. */
        val known: Boolean = false,
        val faceDown: Boolean = false,
        val onBack: Boolean = false,
        val covered: Boolean = false,
    )

    const val PREF_AOD_POCKET = "aodHideInPocket"
    const val PREF_AOD_FACE_DOWN = "aodHideFaceDown"
    const val PREF_AOD_ON_BACK = "aodHideOnBack"
    const val PREF_HAPTICS_FACE_DOWN = "hapticsQuietFaceDown"

    /** Gravity along the screen's axis (m/s²) past which it lies flat: about 25° from level. */
    private const val FLAT_Z = 8.8f
    /** How long a posture must hold before it counts, and before it stops counting. */
    private const val SETTLE_MS = 700L
    private const val COVER_MS = 1_200L
    private const val UNCOVER_MS = 400L

    private val stateFlow = MutableStateFlow(State())
    val state: StateFlow<State> = stateFlow

    private val main = Handler(Looper.getMainLooper())
    private var holders = 0
    private var sensors: SensorManager? = null

    // What the sensors say now, and since when, before it settles into [state].
    private var rawFaceDown = false
    private var rawOnBack = false
    private var rawCovered = false
    private var faceDownSince = 0L
    private var onBackSince = 0L
    private var coveredSince = 0L
    private var gravityKnown = false
    private var proximityKnown = false
    private var proximityNear = 1f

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val now = SystemClock.elapsedRealtime()
            when (event.sensor.type) {
                Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER -> {
                    val x = event.values[0]
                    val y = event.values[1]
                    val z = event.values[2]
                    val level = abs(x) < 4f && abs(y) < 4f
                    val down = level && z < -FLAT_Z
                    val back = level && z > FLAT_Z
                    if (down != rawFaceDown) { rawFaceDown = down; faceDownSince = now }
                    if (back != rawOnBack) { rawOnBack = back; onBackSince = now }
                    gravityKnown = true
                }
                Sensor.TYPE_PROXIMITY -> {
                    val near = event.values[0] < proximityNear
                    if (near != rawCovered) { rawCovered = near; coveredSince = now }
                    proximityKnown = true
                }
            }
            settle()
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val settleLater = Runnable { settle() }

    /** Starts following how the phone lies, for one more holder. */
    fun acquire(context: Context) {
        main.post {
            if (holders++ > 0) return@post
            val manager = context.applicationContext.getSystemService(SensorManager::class.java) ?: return@post
            sensors = manager
            gravityKnown = false
            proximityKnown = false
            val gravity = manager.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            gravity?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL, BATCH_US) }
            val proximity = manager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
            proximity?.let {
                // Most proximity sensors only say near or far: anything under their range is near.
                proximityNear = minOf(it.maximumRange, 5f).coerceAtLeast(0.5f)
                manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_NORMAL)
            }
            // A phone with neither can't tell: known at once, as lying any way at all.
            if (gravity == null && proximity == null) stateFlow.value = State(known = true)
        }
    }

    /** One holder less; the sensors go off with the last. */
    fun release() {
        main.post {
            if (holders == 0 || --holders > 0) return@post
            sensors?.unregisterListener(listener)
            sensors = null
            main.removeCallbacks(settleLater)
            stateFlow.value = State()
        }
    }

    private fun settle() {
        val now = SystemClock.elapsedRealtime()
        val old = stateFlow.value
        fun held(raw: Boolean, since: Long, was: Boolean, on: Long, off: Long): Boolean =
            if (raw == was) was else if (now - since >= (if (raw) on else off)) raw else was
        val next = State(
            known = gravityKnown || proximityKnown,
            faceDown = held(rawFaceDown, faceDownSince, old.faceDown, SETTLE_MS, SETTLE_MS),
            onBack = held(rawOnBack, onBackSince, old.onBack, SETTLE_MS, SETTLE_MS),
            covered = held(rawCovered, coveredSince, old.covered, COVER_MS, UNCOVER_MS),
        )
        if (next != old) stateFlow.value = next
        // Something still waiting to count: look again when it would.
        main.removeCallbacks(settleLater)
        if (next.faceDown != rawFaceDown || next.onBack != rawOnBack || next.covered != rawCovered) {
            main.postDelayed(settleLater, 150L)
        }
    }

    /** Whether the always-on display should stay off now, by the choices in its settings. */
    fun hidesAlwaysOn(context: Context, s: State = state.value): Boolean {
        if (!s.known) return false
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        // Covered and face down together is a phone on its screen, not a pocket.
        val pocket = s.covered && !s.faceDown && prefs.getBoolean(PREF_AOD_POCKET, true)
        return pocket ||
            (s.faceDown && prefs.getBoolean(PREF_AOD_FACE_DOWN, true)) ||
            (s.onBack && prefs.getBoolean(PREF_AOD_ON_BACK, false))
    }

    /** Whether the always-on display uses any of these, so its sensors are worth turning on. */
    fun wantedByAlwaysOn(context: Context): Boolean {
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_AOD_POCKET, true) || prefs.getBoolean(PREF_AOD_FACE_DOWN, true) ||
            prefs.getBoolean(PREF_AOD_ON_BACK, false)
    }

    /** Whether the music haptics are quiet now: lying on its screen, with that chosen. */
    fun quietsHaptics(context: Context): Boolean =
        state.value.faceDown && context.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean(PREF_HAPTICS_FACE_DOWN, true)

    private const val BATCH_US = 500_000
}
