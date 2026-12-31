package com.tx24.spicyplayer.shade.system

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.text.format.DateFormat
import com.tx24.spicyplayer.aod.AodWeather
import com.tx24.spicyplayer.shade.ClockHours
import com.tx24.spicyplayer.shade.ui.HeaderFace
import com.tx24.spicyplayer.ui.settings.AppSettings
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** The clock, date, alarm, weather and battery as the control centre and the lock panel show them. */
internal class PhoneHeader(private val context: Context, private val settings: AppSettings) {
    /** Asks Android for each of them: off the main thread. */
    fun now(): HeaderFace {
        val now = Date()
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 100
        val charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val locale = Locale.getDefault()
        val alarm = context.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime?.takeIf { it - now.time < DAY_MS }
        val weather = if (AodWeather.enabled(context)) AodWeather.load(context)?.let {
            val degrees = if (AodWeather.fahrenheit(context)) it.temperatureC * 9 / 5 + 32 else it.temperatureC
            "${degrees.roundToInt()}°"
        } else null
        return HeaderFace(
            time = time(),
            date = DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), now).toString(),
            alarm = alarm?.let { DateFormat.getTimeFormat(context).format(Date(it)) },
            weather = weather,
            battery = level, charging = charging, batteryNote = batteryNote(charging, level),
        )
    }

    /** Without AM or PM: it's large, and the day says the rest. */
    fun time(): String {
        val whole = when (settings.shadeClockHours) { ClockHours.Phone -> DateFormat.is24HourFormat(context); ClockHours.H12 -> false; ClockHours.H24 -> true }
        return DateFormat.format((if (whole) "HH:mm" else "h:mm") + if (settings.shadeSeconds) ":ss" else "", Date()).toString()
    }

    private fun batteryNote(charging: Boolean, level: Int): String? {
        if (charging) {
            if (level >= 100) return "Full"
            val left = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) context.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1 else -1
            return if (left > 0) "Full in ${span(left)}" else "Charging"
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return context.getSystemService(PowerManager::class.java)?.batteryDischargePrediction?.toMillis()?.takeIf { it > 0 }?.let { "${span(it)} left" }
    }

    private fun span(ms: Long): String {
        val minutes = ms / 60_000
        return if (minutes < 60) "$minutes min" else if (minutes < 36 * 60) "${(minutes + 30) / 60} h" else "${(minutes + 720) / 1440} days"
    }

    private companion object { const val DAY_MS = 24 * 60 * 60_000L }
}
