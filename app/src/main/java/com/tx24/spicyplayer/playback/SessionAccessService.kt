package com.tx24.spicyplayer.playback

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.content.ComponentName
import android.os.Build
import com.tx24.spicyplayer.aod.AodNotifications
import com.tx24.spicyplayer.widget.NowPlayingHolder

/**
 * Exists for its grant: `MediaSessionManager` lets a notification listener read other apps'
 * sessions. While access is on, the system keeps it bound and the app's process alive, so the
 * home screen widget starts following the music here.
 */
class SessionAccessService : NotificationListenerService() {
    override fun onListenerConnected() {
        running = this
        NowPlayingHolder.start(this)
        // The wallpaper or overlay may have come up before this (after a restart, or an update, or
        // before access was granted), with no way to see the players.
        BackgroundSession.accessGranted()
        com.tx24.spicyplayer.spotify.SpotifyConnectSession.accessConnected = true
        com.tx24.spicyplayer.spotify.SpotifyConnectSession.sync(this)
        // Access is (back) on: the listening stats, when they're on, follow the players from here.
        runCatching { com.tx24.spicyplayer.stats.ListeningTracker.sync(this, reconnect = true) }
        AodNotifications.refresher = ::lookForAod
        lookForAod()
        com.tx24.spicyplayer.power.FlipToPause.sync(this)
        com.tx24.spicyplayer.shade.system.ShadeNoteFeed.connected(this)
    }

    // For the always-on display's notification icons and the open control centre; nothing is
    // gathered while neither shows them.
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Its own running services' (the line being sung, say) show in neither.
        if (sbn != null && sbn.packageName == packageName && sbn.notification.flags and Notification.FLAG_FOREGROUND_SERVICE != 0) return
        lookForAod()
        com.tx24.spicyplayer.nearby.NowPlayingFeed.posted(sbn)
        com.tx24.spicyplayer.overlay.PhoneBar.posted(sbn)
        com.tx24.spicyplayer.shade.system.ShadeNoteFeed.changed()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        lookForAod()
        com.tx24.spicyplayer.shade.system.ShadeNoteFeed.removed(this, sbn)
    }

    private fun lookForAod() = AodNotifications.look(this, { activeNotifications }, ::isSilent)

    /** Whether Android shows [sbn] without a sound or a pop-up (its channel is set to Silent). */
    private fun isSilent(sbn: StatusBarNotification): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && runCatching {
        val ranking = Ranking()
        currentRanking.getRanking(sbn.key, ranking) && ranking.importance < android.app.NotificationManager.IMPORTANCE_DEFAULT
    }.getOrDefault(false)

    override fun onListenerDisconnected() {
        running = null
        AodNotifications.refresher = null
        com.tx24.spicyplayer.shade.system.ShadeNoteFeed.disconnected()
        com.tx24.spicyplayer.spotify.SpotifyConnectSession.accessConnected = false
        com.tx24.spicyplayer.spotify.SpotifyConnectSession.sync(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            requestRebind(ComponentName(this, SessionAccessService::class.java))
        }
    }

    companion object {
        /** The service while Android has it connected, for reading what's posted already. */
        @android.annotation.SuppressLint("StaticFieldLeak")
        @Volatile internal var running: SessionAccessService? = null
            private set
    }
}
