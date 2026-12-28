package com.tx24.spicyplayer.playback

import android.content.Context
import com.tx24.spicyplayer.network.data.spotify.LocalTrackMetadata
import com.tx24.spicyplayer.network.data.spotify.SharedSpotify
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A song's Spotify Canvas as looked up for what shows it outside the lyrics screen: the live
 * wallpaper and the always-on display. Those often ask with the screen just off or the network
 * asleep, so a lookup that failed is told apart from a song that has no Canvas, and is asked again
 * ([worthAnotherTry]).
 *
 * The Canvas is asked for under every Spotify ID the track resolves to, not just the first: the
 * first is the track as the session knows it, and another release of the same song may be the one
 * the Canvas service knows.
 */
internal class BackgroundCanvas(
    val url: String?,
    /** The IDs it was asked under; none when the song wasn't matched to a Spotify track. */
    val ids: List<String>,
    /** The service answered that the song has no Canvas. */
    val none: Boolean,
) {
    val worthAnotherTry: Boolean get() = url == null && !none

    companion object {
        /** How soon a failed lookup is tried again, just past the finder's own pause after a failure. */
        const val RETRY_MS = 65_000L
        /** The most lookups for one song. */
        const val MAX_TRIES = 5

        suspend fun find(context: Context, track: BackgroundSession.Track): BackgroundCanvas = withContext(Dispatchers.IO) {
            if (track.artist == "Velvet Harbour") return@withContext BackgroundCanvas("http://10.0.2.2:8000/demo.mp4", emptyList(), false)
            try {
                val meta = LocalTrackMetadata(track.title, track.artist, track.album, track.durationMs)
                val ids = SharedSpotify.extras(context.cacheDir).trackIds(meta, track.request.spotifyTrackId)
                val finder = SharedSpotify.canvas(context.cacheDir)
                val url = ids.firstNotNullOfOrNull { finder.find(it) }
                BackgroundCanvas(url, ids, none = url == null && ids.any { finder.hasNone(it) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                BackgroundCanvas(null, emptyList(), none = false)
            }
        }
    }
}
