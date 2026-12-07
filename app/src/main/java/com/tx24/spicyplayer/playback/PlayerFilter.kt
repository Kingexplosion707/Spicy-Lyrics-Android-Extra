package com.tx24.spicyplayer.playback

import android.content.Context
import android.content.SharedPreferences
import android.media.session.MediaController
import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Which apps' media is followed (Settings → Sources → Media apps). An app switched off is never
 * followed: not by the lyrics screen, the widget, the wallpaper, the overlay or the haptics, so
 * what it plays (a show, a video) gets no lyrics looked up for it. Film and TV apps start off,
 * since what they play has no lyrics; every other app starts on.
 *
 * The apps listed are the ones seen playing, remembered as they're first seen. Read from any
 * thread; the switches' listeners are called on the main thread.
 */
internal object PlayerFilter {
    private const val PREFS = "ui"
    private const val PREF_OFF = "playersOff"
    private const val PREF_ON = "playersOn"
    private const val PREF_SEEN = "playersSeen"

    /** Film and TV apps: off until switched on. */
    val VIDEO_APPS = setOf(
        "com.netflix.mediaclient",
        "com.disney.disneyplus",
        "com.amazon.avod.thirdpartyclient",
        "com.hbo.hbonow",
        "com.wbd.stream",
        "com.hulu.plus",
        "com.plexapp.android",
        "com.bell.cravetv",
        "ca.bellmedia.cravetv",
        "tv.pluto.android",
        "com.tubitv",
        "com.crunchyroll.crunchyroid",
        "com.apple.atve.androidtv.appletv",
        "com.apple.atve.android.appletv",
        "com.cbs.app",
        "com.peacocktv.peacockandroid",
        "com.stremio.one",
        "com.google.android.videos",
        "tv.twitch.android.app",
        "com.mxtech.videoplayer.ad",
        "com.mxtech.videoplayer.pro",
        "is.xyz.mpv",
        "com.brouken.player",
    )

    @Volatile private var off: Set<String> = emptySet()
    @Volatile private var on: Set<String> = emptySet()
    @Volatile private var seen: Set<String> = emptySet()
    private var prefs: SharedPreferences? = null
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<() -> Unit>()
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
        if (key != PREF_OFF && key != PREF_ON) return@OnSharedPreferenceChangeListener
        load(p)
        main.post { listeners.forEach { it() } }
    }

    /** Reads the switches; once, at the app's start. */
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        load(p)
        p.registerOnSharedPreferenceChangeListener(prefListener)
    }

    private fun load(p: SharedPreferences) {
        off = p.getStringSet(PREF_OFF, null)?.toSet().orEmpty()
        on = p.getStringSet(PREF_ON, null)?.toSet().orEmpty()
        seen = p.getStringSet(PREF_SEEN, null)?.toSet().orEmpty()
    }

    /** Whether [packageName]'s media is followed. */
    fun allows(packageName: String?): Boolean {
        if (packageName == null) return true
        if (packageName in off) return false
        if (packageName in on) return true
        return packageName !in VIDEO_APPS
    }

    /** Switches [packageName] on or off. */
    fun set(packageName: String, allowed: Boolean) {
        val p = prefs ?: return
        val newOff = if (allowed) off - packageName else off + packageName
        val newOn = if (allowed) on + packageName else on - packageName
        p.edit().putStringSet(PREF_OFF, newOff).putStringSet(PREF_ON, newOn).apply()
    }

    /** The apps seen playing, for the switches. */
    fun seenApps(): Set<String> = seen

    /**
     * [sessions] without the apps switched off. Each app is remembered as seen (for the list of
     * switches) the first time it shows up.
     */
    fun followable(sessions: List<MediaController>): List<MediaController> {
        val packages = sessions.mapNotNull { it.packageName }
        val unseen = packages.filter { it !in seen }
        if (unseen.isNotEmpty()) {
            val all = seen + unseen
            seen = all
            prefs?.edit()?.putStringSet(PREF_SEEN, all)?.apply()
        }
        return if (sessions.all { allows(it.packageName) }) sessions else sessions.filter { allows(it.packageName) }
    }

    /** Calls [listener] (main thread) whenever a switch changes; the followers look again then. */
    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
}
