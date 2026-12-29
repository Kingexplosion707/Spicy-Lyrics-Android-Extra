package com.tx24.spicyplayer.wallpaper

import android.content.SharedPreferences
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.tx24.spicyplayer.edge.EdgeEverywhere
import com.tx24.spicyplayer.edge.EdgeVisualizer
import com.tx24.spicyplayer.edge.rememberWordTimes
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.FrameLimit

/**
 * The screen edge visualizer over the wallpaper, when it's on (Settings → Device → Screen edge
 * visualizer) and power saving hasn't stopped it. It steps aside while the one over every app
 * ([EdgeEverywhere]) has the sound, and stays put while the unlock animation moves the rest.
 */
@Composable
internal fun WallpaperEdge(ui: WallpaperUi, prefs: SharedPreferences, positionMs: () -> Long) {
    var settingsVersion by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (changesLook(key)) settingsVersion++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val settings = remember(settingsVersion) { AppSettings(prefs) }
    val saving = remember(settingsVersion) { PowerSaving.from(prefs) }.cuts(prefs, ui.batterySaver)
    if (!settings.wallpaperEdge || saving.noEdge || saving.stopAll || EdgeEverywhere.covering.value) return
    EdgeVisualizer(
        look = settings.edgeLook(),
        playing = ui.playing || ui.laptopSounding,
        cover = ui.cover,
        wordTimes = rememberWordTimes(ui.lyrics),
        positionMs = positionMs,
        maxFrameRate = if (settings.wallpaperFrames == FrameLimit.Screen) FASTEST_SCREEN else 60f,
        stoppedAtMs = { ui.stoppedAtMs },
    )
}

/** No screen shows more frames a second than this. */
private const val FASTEST_SCREEN = 240f
