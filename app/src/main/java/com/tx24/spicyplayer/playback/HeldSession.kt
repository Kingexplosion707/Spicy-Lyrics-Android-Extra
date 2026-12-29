package com.tx24.spicyplayer.playback

import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState

/**
 * What the followed player last told its callbacks. Reading it back from the player is a call to
 * another process each time (the song with its cover, the queue with every item), and Spotify sends
 * dozens of updates within a fifth of a second at every song change and seek: read back each time,
 * they held up the frames being drawn. So each is asked for only until the player has said it
 * once; [clear] with every new player to follow. Main thread.
 */
internal class HeldSession {
    private var metadata: MediaMetadata? = null
    private var hasMetadata = false
    private var playback: PlaybackState? = null
    private var hasPlayback = false
    private var remote: Boolean? = null
    /** The queue's item IDs, while they're known. */
    var queueIds: LongArray? = null
    /** Goes up with everything the player says about playing: an answer asked for before is old. */
    var said = 0
        private set

    fun take(metadata: MediaMetadata?) {
        this.metadata = metadata
        hasMetadata = true
    }

    fun take(playback: PlaybackState?) {
        this.playback = playback
        hasPlayback = true
        said++
    }

    fun take(info: MediaController.PlaybackInfo) {
        remote = info.isRemote
    }

    /** The song. */
    fun metadata(player: MediaController): MediaMetadata? {
        if (!hasMetadata) take(player.metadata)
        return metadata
    }

    /** What's playing where in the song. */
    fun playback(player: MediaController): PlaybackState? {
        if (!hasPlayback) take(player.playbackState)
        return playback
    }

    /** Whether the music sounds on another device, this one only showing it (Spotify Connect, casting). */
    fun remote(player: MediaController): Boolean = remote ?: player.playbackInfo.isRemote.also { remote = it }

    fun clear() {
        metadata = null
        hasMetadata = false
        playback = null
        hasPlayback = false
        remote = null
        queueIds = null
        said++
    }

    private val MediaController.PlaybackInfo?.isRemote: Boolean
        get() = this?.playbackType == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE
}
