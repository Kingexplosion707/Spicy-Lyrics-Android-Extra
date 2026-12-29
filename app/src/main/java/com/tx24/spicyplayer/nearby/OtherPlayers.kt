package com.tx24.spicyplayer.nearby

import android.content.ComponentName
import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import com.tx24.spicyplayer.playback.PlayerFilter
import com.tx24.spicyplayer.playback.SessionAccessService

/**
 * Tells [onChange] whether any player the lyrics follow is playing, the song nearby aside: a
 * player says exactly where it is, so its lyrics come first. Main thread.
 */
internal class OtherPlayers(context: Context, private val onChange: (Boolean) -> Unit) {
    private val app = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val access = ComponentName(app, SessionAccessService::class.java)
    private var manager: MediaSessionManager? = null
    private val watched = HashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()
    private val changed = MediaSessionManager.OnActiveSessionsChangedListener { watch(it.orEmpty()) }

    fun start() {
        val sessions = app.getSystemService(MediaSessionManager::class.java) ?: return
        // Without notification access there are no players to see, nor lyrics screens following any.
        runCatching {
            sessions.addOnActiveSessionsChangedListener(changed, access, main)
            manager = sessions
            watch(sessions.getActiveSessions(access))
        }
    }

    fun stop() {
        manager?.let { runCatching { it.removeOnActiveSessionsChangedListener(changed) } }
        manager = null
        watched.values.forEach { (controller, callback) -> runCatching { controller.unregisterCallback(callback) } }
        watched.clear()
    }

    private fun watch(sessions: List<MediaController>) {
        val players = sessions.filter { it.sessionToken != NearbySong.token }
        val tokens = players.mapTo(HashSet()) { it.sessionToken }
        (watched.keys - tokens).forEach { gone ->
            watched.remove(gone)?.let { (controller, callback) -> runCatching { controller.unregisterCallback(callback) } }
        }
        players.forEach { controller ->
            if (controller.sessionToken in watched) return@forEach
            val callback = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = tell()
            }
            runCatching { controller.registerCallback(callback, main) }
            watched[controller.sessionToken] = controller to callback
        }
        tell()
    }

    private fun tell() = onChange(
        watched.values.any { (controller, _) ->
            controller.sessionToken != NearbySong.token && PlayerFilter.allows(controller.packageName) &&
                controller.playbackState?.state == PlaybackState.STATE_PLAYING
        },
    )
}
