package com.tx24.spicyplayer.nearby

import android.app.Notification
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import com.tx24.spicyplayer.playback.SessionAccessService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * What the Pixel's Now Playing says is playing around the phone, read from its notifications as
 * the app's notification access hears of them. Only while [NearbyService] listens ([on]).
 */
internal object NowPlayingFeed {
    class Said(val song: SongName, val atMs: Long)

    private val mutable = MutableStateFlow<Said?>(null)
    val said: StateFlow<Said?> = mutable
    @Volatile var on = false
        private set

    /** Starts listening to it, with what it last said if that's still up. */
    fun start() {
        on = true
        mutable.value = null
        SessionAccessService.running?.let { service ->
            runCatching { service.activeNotifications }.getOrNull()?.sortedBy { it.postTime }?.forEach(::posted)
        }
    }

    fun stop() {
        on = false
        mutable.value = null
    }

    fun posted(sbn: StatusBarNotification?) {
        if (!on || sbn == null) return
        val note = sbn.notification ?: return
        val channel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) note.channelId else null
        if (!NowPlayingNote.isFrom(sbn.packageName, channel)) return
        val song = NowPlayingNote.read(
            note.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            note.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        ) ?: return
        val age = (System.currentTimeMillis() - sbn.postTime).coerceAtLeast(0L)
        mutable.value = Said(song, SystemClock.elapsedRealtime() - age)
    }
}
