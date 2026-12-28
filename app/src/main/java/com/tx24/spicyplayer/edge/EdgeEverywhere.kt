package com.tx24.spicyplayer.edge

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat

/** The screen edge visualizer over every app, for any sound the phone plays ([EdgeOverlayService]): its switch. */
internal object EdgeEverywhere {
    const val PREF = "edgeEverywhere"

    /** Android 8 says which apps are playing, and lets a window sit over the others. */
    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    /** It has whatever plays now, so the wallpaper's own steps aside. Compose state; main thread. */
    val covering = mutableStateOf(false)

    fun enabled(context: Context): Boolean = context.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean(PREF, false)

    /** Runs it while it's on and allowed to draw over other apps, stops it otherwise. */
    fun sync(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(context, EdgeOverlayService::class.java)
        if (enabled(context) && Settings.canDrawOverlays(context)) {
            runCatching { ContextCompat.startForegroundService(context, intent) }
        } else {
            context.stopService(intent)
        }
    }
}
