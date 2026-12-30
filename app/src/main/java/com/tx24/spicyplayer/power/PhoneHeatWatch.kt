package com.tx24.spicyplayer.power

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.tx24.spicyplayer.platform.QuietWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Tells [PhoneHeat] what Android says of the phone's heat, and the setting for it. Main thread. */
internal object PhoneHeatWatch {
    private val main = Handler(Looper.getMainLooper())
    private val rule = HeatRule()
    private var measured = false
    private val look = Runnable { look() }
    private val onSetting = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == PhoneHeat.PREF) PhoneHeat.on = prefs.getBoolean(PhoneHeat.PREF, true)
    }

    /** From the application, once. */
    fun start(context: Context) {
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        PhoneHeat.on = prefs.getBoolean(PhoneHeat.PREF, true)
        prefs.registerOnSharedPreferenceChangeListener(onSetting)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        // Asks another process: not while the app starts. Android answers at once, then with each change, on the main thread.
        CoroutineScope(QuietWork).launch {
            runCatching {
                context.getSystemService(PowerManager::class.java).addThermalStatusListener { status ->
                    measured = status >= PhoneHeat.SLOWED_DOWN
                    look()
                }
            }
        }
    }

    private fun look() {
        main.removeCallbacks(look)
        rule.at(measured, SystemClock.elapsedRealtime())?.let { main.postDelayed(look, it) }
        PhoneHeat.hot = rule.hot
    }
}
