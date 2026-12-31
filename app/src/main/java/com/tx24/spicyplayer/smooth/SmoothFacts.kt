package com.tx24.spicyplayer.smooth

import android.app.WallpaperManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.view.Display
import com.tx24.spicyplayer.BuildConfig
import com.tx24.spicyplayer.flipper.FlipperService
import com.tx24.spicyplayer.haptics.batterySaverOn
import com.tx24.spicyplayer.nearby.NearbyService
import com.tx24.spicyplayer.overlay.OverlayStyle
import com.tx24.spicyplayer.power.PhoneHeat
import com.tx24.spicyplayer.ui.settings.AppSettings
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** The app, the phone and what's switched on, for a [SmoothReport]: nothing about the music or who listens to it. */
internal fun smoothFacts(context: Context): List<Pair<String, String>> {
    return listOf(
        "App" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}, ${BuildConfig.BUILD_TYPE}), ${compiled()}",
        "Phone" to "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT}), " +
            "${Runtime.getRuntime().availableProcessors()} cores",
        "Screen" to screen(context),
        "Now" to listOfNotNull(
            heat(context)?.let { "heat $it of 6" },
            "battery saver on".takeIf { batterySaverOn(context) },
        ).joinToString(", ").ifEmpty { "nothing special" },
        "Switched on" to switchedOn(context).joinToString("; ").ifEmpty { "nothing beside the lyrics screen" },
    )
}

/** What slowed the app down that none of its own settings change. */
internal fun slowedBy(context: Context): List<String> = buildList {
    if ((heat(context) ?: 0) >= HOT) add("The phone was hot, which slows down everything on it.")
    if (batterySaverOn(context)) add("The battery saver was on, which holds the phone back.")
    if (compiledBytes() == 0L) add("Android hasn't compiled this version yet: it runs faster after a night on the charger.")
}

private fun compiled(): String {
    val bytes = compiledBytes() ?: return "compiled or not is unknown"
    return if (bytes == 0L) "not compiled yet" else "${"%.1f".format(Locale.ENGLISH, bytes / 1e6f)} MB of it compiled"
}

/** How much of the app Android has compiled: what it hasn't runs slowly, the first time most of all. Null where it can't be told. */
private fun compiledBytes(): Long? = runCatching { File("/proc/self/maps").useLines(block = ::compiledCode) }.getOrNull()

/** Android's own word for how hot the phone is, 0 to 6. */
private fun heat(context: Context): Int? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
    return context.getSystemService(PowerManager::class.java)?.currentThermalStatus
}

/** From here on, the phone slows itself down. */
private const val HOT = 2

private fun screen(context: Context): String {
    val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return "unknown"
    val mode = display.mode
    val fastest = display.supportedModes.maxOf { it.refreshRate }
    return "${mode.physicalWidth} × ${mode.physicalHeight}, ${mode.refreshRate.roundToInt()} Hz now, up to ${fastest.roundToInt()}"
}

private fun switchedOn(context: Context): List<String> = buildList {
    val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    val settings = AppSettings(prefs)
    fun say(on: Boolean, what: String) { if (on) add(what) }
    say(settings.shadeOn, "control centre (${if (settings.shadeDuo) "two panels" else "one panel"}, ${settings.shadeStyle.label})")
    say(settings.lockPanel, "lock screen")
    say(settings.lyricsOverlay, if (OverlayStyle.from(prefs) == OverlayStyle.StatusBar) "status bar lyrics" else "floating lyrics")
    val wallpaper = runCatching { WallpaperManager.getInstance(context).wallpaperInfo?.packageName }.getOrNull() == context.packageName
    say(wallpaper, "live wallpaper (${settings.wallpaperFrames.label} frames a second${if (settings.wallpaperEdge) ", ${settings.edgeStyle.label} edge light" else ""})")
    say(settings.edgeEverywhere, "edge light over apps (${settings.edgeStyle.label}, ${settings.edgeFrames.label} frames a second)")
    say(settings.ambientAsAod, "always-on display${if (settings.aodEdge) " with edge light" else ""}")
    say(settings.musicHaptics, "haptics${if (settings.hapticsFromAudio) " from the song's sound" else ""}")
    say(settings.lyricsNotification, "lyrics notification${if (settings.essentialsIsland) " and Essentials island" else ""}")
    say(FlipperService.enabled(context), "Flipper Zero")
    say(settings.listeningSync, "listening to stay in sync")
    say(NearbyService.status.value.on, "music nearby")
    say(settings.animatedCover, "animated covers")
    say(settings.animatedBackground, "moving background")
    say(settings.lowPerformance, "low performance mode")
    say(PhoneHeat.on, "easing off when hot")
}
