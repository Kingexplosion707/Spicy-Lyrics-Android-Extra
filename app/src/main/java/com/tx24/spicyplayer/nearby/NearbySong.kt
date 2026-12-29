package com.tx24.spicyplayer.nearby

import android.app.PendingIntent
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import com.tx24.spicyplayer.playback.AudioOutputProfiles

/**
 * The song recognized nearby, published as a media session of the app's own (as a searched song
 * is, [com.tx24.spicyplayer.playback.SearchedSong]), so the lyrics screen, the wallpaper, the
 * overlay, the always-on display, the widget and the control centre follow it like any player.
 * Nothing plays; its clock runs where [NearbyService] puts it. Main thread only, apart from [token].
 */
internal object NearbySong {
    /** What the controls on every surface do to it. */
    interface Controls {
        /** The lyrics were sent to [positionMs]: a tap on a line, or the timeline. */
        fun onMoved(positionMs: Double)
        fun onPaused()
        fun onResumed()
        /** Next: this isn't the song, or it's over. */
        fun onNotThis()
    }

    /** Its session while it's up; every session picker prefers it to an app's paused one. */
    @Volatile var token: MediaSession.Token? = null
        private set
    /** The song that's up, so what counts listening can leave it out. */
    @Volatile var name: SongName? = null
        private set

    private var session: MediaSession? = null
    private var outputs: AudioOutputProfiles? = null
    private var album = ""
    private var durationMs = 0L
    private var cover: Bitmap? = null
    /** When the song's first moment was (elapsed clock) while [playing], else null. */
    private var startedAt: Double? = null
    private var heldAt = 0.0

    val playing: Boolean get() = startedAt != null
    val positionMs: Double get() = startedAt?.let { SystemClock.elapsedRealtime() - it } ?: heldAt

    /** Puts [song] up, waiting at its start until [play]. */
    fun show(context: Context, song: SongName, controls: Controls) {
        retire()
        val app = context.applicationContext
        name = song
        album = ""
        durationMs = 0L
        cover = null
        startedAt = null
        heldAt = 0.0
        outputs = AudioOutputProfiles(app)
        val media = MediaSession(app, "SpicyLyricsNearby")
        media.setCallback(object : MediaSession.Callback() {
            override fun onSeekTo(pos: Long) = controls.onMoved((pos - outputDelay()).toDouble().coerceAtLeast(0.0))
            override fun onSkipToPrevious() = controls.onMoved(0.0)
            override fun onPause() = controls.onPaused()
            override fun onPlay() = controls.onResumed()
            override fun onSkipToNext() = controls.onNotThis()
        })
        app.packageManager.getLaunchIntentForPackage(app.packageName)?.let { launch ->
            media.setSessionActivity(
                PendingIntent.getActivity(app, 0, launch, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
        }
        session = media
        describe()
        publish()
        token = media.sessionToken
        // Active last: the pickers look again as it appears, and find it ready.
        media.isActive = true
    }

    /** What's learned of the song after it's up: its record, length and cover. */
    fun learn(album: String? = null, durationMs: Long? = null, cover: Bitmap? = null) {
        album?.takeIf { it.isNotBlank() }?.let { this.album = it }
        durationMs?.takeIf { it > 0 }?.let { this.durationMs = it }
        cover?.let { this.cover = it }
        describe()
    }

    /** Runs with the song's first moment at [startedAt] on the elapsed clock (ahead of now, before the song starts). */
    fun play(startedAt: Double) {
        this.startedAt = startedAt
        publish()
    }

    /** Stops where it is. */
    fun hold() {
        heldAt = positionMs.coerceAtLeast(0.0)
        startedAt = null
        publish()
    }

    /** Takes it down: whatever else plays, or nothing, is followed again. */
    fun retire() {
        val media = session ?: return
        session = null
        token = null
        name = null
        cover = null
        startedAt = null
        runCatching {
            media.isActive = false
            media.release()
        }
    }

    private fun describe() {
        val song = name ?: return
        session?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "spicy:nearby:${song.key}")
                .putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, song.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, song.artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, album)
                // Left out while it isn't known: Android holds a position to the length it's told, 0 included.
                .apply { if (durationMs > 0) putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs) }
                .apply { cover?.let { putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) } }
                .build(),
        )
    }

    /**
     * The delay set for what the phone's own sound plays on (Bluetooth headphones, say), which
     * every surface takes off a player's position: this music isn't played by the phone, so it's
     * added first.
     */
    private fun outputDelay(): Int = runCatching { outputs?.let { it.delayMs(it.currentRoute()) } }.getOrNull() ?: 0

    fun publish() {
        val media = session ?: return
        val now = SystemClock.elapsedRealtime()
        media.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT,
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    (positionMs.toLong() + outputDelay()).coerceAtLeast(0L),
                    if (playing) 1f else 0f,
                    now,
                )
                .build(),
        )
    }
}
