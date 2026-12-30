package com.tx24.spicyplayer

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.tx24.spicyplayer.playback.CrashLog
import com.tx24.spicyplayer.update.UpdateNotification

/**
 * Process start, whatever started it: the lyrics screen, the widget, the notification listener or
 * the updater's receiver. Crashes are recorded from here so those without the screen count too.
 */
class SpicyLyricsApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        com.tx24.spicyplayer.playback.PlayerFilter.init(this)
        com.tx24.spicyplayer.haptics.heard.HeardAudioStore.init(this)
        // Lying on its screen quiets the music haptics (Settings → Device → Haptics).
        val app = this
        com.tx24.spicyplayer.haptics.HapticGate.quiet = { com.tx24.spicyplayer.power.Posture.quietsHaptics(app) }
        com.tx24.spicyplayer.haptics.HapticGate.watch = { com.tx24.spicyplayer.power.Posture.acquire(app) }
        com.tx24.spicyplayer.haptics.HapticGate.unwatch = { com.tx24.spicyplayer.power.Posture.release() }
        com.tx24.spicyplayer.power.FlipToPause.init(this)
        com.tx24.spicyplayer.power.PhoneHeatWatch.start(this)
        runCatching { kr.ivlis.ivlyricsandroid.SpicyBridge.init(this) }
        com.tx24.spicyplayer.musicassistant.SpicyMusicAssistant.install(this)
        // Android's status bar stays hidden only while this process says so, so it's said each time it starts.
        com.tx24.spicyplayer.overlay.PhoneBar.start(this)
        UpdateNotification.cancelStale(this)
        runCatching { com.tx24.spicyplayer.stats.ListeningTracker.sync(this) }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                startedActivities++
                com.tx24.spicyplayer.spotify.SpotifyConnectSession.sync(activity)
            }

            override fun onActivityStopped(activity: Activity) {
                startedActivities = (startedActivities - 1).coerceAtLeast(0)
                com.tx24.spicyplayer.spotify.SpotifyConnectSession.sync(activity)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    companion object {
        @Volatile private var startedActivities = 0

        /** One of the app's screens is on view, so Android lets it open another (the installer's prompt). */
        val visible: Boolean get() = startedActivities > 0
    }
}
