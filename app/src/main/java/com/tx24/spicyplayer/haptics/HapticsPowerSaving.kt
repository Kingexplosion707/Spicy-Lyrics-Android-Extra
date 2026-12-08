package com.tx24.spicyplayer.haptics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.wallpaper.PowerSaving

/**
 * Whether power saving stops the music haptics now: Stop the haptics is chosen under Power saving
 * (Settings → Device → Live wallpaper), and power saving is on (always, or with the phone's
 * battery saver). [prefs] is the `ui` store.
 */
internal fun hapticsStoppedBySaving(context: Context, prefs: SharedPreferences): Boolean =
    prefs.getBoolean(PowerSaving.PREF_NO_HAPTICS, false) && PowerSaving.from(prefs).active(batterySaverOn(context))

/** [hapticsStoppedBySaving] for the lyrics screen, following the settings and the battery saver as they change. */
@Composable
internal fun rememberHapticsStoppedBySaving(settings: AppSettings): Boolean {
    val batterySaver = com.tx24.spicyplayer.power.rememberBatterySaverOn()
    return settings.wallpaperSaveNoHaptics && settings.wallpaperPowerSaving.active(batterySaver)
}

/**
 * Whether the app saves battery now: the phone's battery saver is on, or Settings → Device →
 * Battery saver says to always save ([PREF_SAVER_ALWAYS]) or below a battery level while not
 * charging ([PREF_SAVER_BELOW]). Everything the battery saver rests follows this.
 */
internal fun batterySaverOn(context: Context): Boolean {
    if (context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true) return true
    val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    if (prefs.getBoolean(PREF_SAVER_ALWAYS, false)) return true
    val below = prefs.getInt(PREF_SAVER_BELOW, 0)
    if (below <= 0) return false
    val battery = context.getSystemService(BatteryManager::class.java) ?: return false
    if (battery.isCharging) return false
    val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
    return level in 0..below
}

/** Always save battery, as if the phone's battery saver were on. */
internal const val PREF_SAVER_ALWAYS = "saverAlways"
/** Save battery below this battery level (%) while not charging; 0 for never. */
internal const val PREF_SAVER_BELOW = "saverBelowPercent"

/**
 * Calls [onChange] whenever [batterySaverOn] changes: the phone's battery saver turning on or
 * off, the charger going in or out, the battery level crossing the chosen one, or those settings
 * changing.
 */
internal class BatterySaverReceiver(private val onChange: () -> Unit) : BroadcastReceiver() {
    private var last: Boolean? = null
    private var prefs: SharedPreferences? = null
    private var appContext: Context? = null
    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PREF_SAVER_ALWAYS || key == PREF_SAVER_BELOW) appContext?.let(::check)
    }

    override fun onReceive(context: Context, intent: Intent) {
        // Power save mode changes always count; battery updates only when they flip the result.
        if (intent.action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
            last = batterySaverOn(context)
            onChange()
        } else check(context)
    }

    private fun check(context: Context) {
        val now = batterySaverOn(context)
        if (now != last) {
            last = now
            onChange()
        }
    }

    fun register(context: Context) {
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        last = batterySaverOn(context)
        appContext = context.applicationContext
        ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE).also {
            it.registerOnSharedPreferenceChangeListener(settingsListener)
        }
    }

    fun unregister(context: Context) {
        runCatching { context.unregisterReceiver(this) }
        prefs?.unregisterOnSharedPreferenceChangeListener(settingsListener)
        prefs = null
    }
}
