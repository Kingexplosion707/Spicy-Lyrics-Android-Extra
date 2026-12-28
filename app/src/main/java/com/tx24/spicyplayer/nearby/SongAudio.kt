package com.tx24.spicyplayer.nearby

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.gson.JsonParser
import com.tx24.spicyplayer.haptics.heard.AudioDecoder
import com.tx24.spicyplayer.haptics.heard.HeardAudioStore
import com.tx24.spicyplayer.haptics.heard.OfficialAudio
import com.tx24.spicyplayer.haptics.heard.YouTubeRefused
import com.tx24.spicyplayer.nativecore.SpicyNative
import com.tx24.spicyplayer.network.data.TrackNameCleaner
import com.tx24.spicyplayer.network.motion.MotionCoverFinder
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * What a recognized song's name leads to: its official audio's peaks, to line the music up with
 * (found as the haptics heard from a song's own audio are, [OfficialAudio]; the audio is deleted
 * once measured), and its record and cover from the iTunes store. Blocking: never on the main thread.
 */
internal class SongAudio(private val context: Context) {
    private val client by lazy {
        OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    /** [name]'s audio, measured; null when it can't be had. */
    fun measure(name: SongName): KnownSong? {
        // One rest for both of them: a refusal the haptics met counts here too.
        if (HeardAudioStore.refusedLately()) return null
        val finder = OfficialAudio(client)
        val file = runCatching { File.createTempFile("nearby", ".audio", context.cacheDir) }.getOrNull() ?: return null
        try {
            val found = finder.find(name.title, name.artist, 0L) ?: return null
            if (found.durationMs > MAX_SONG_MS || !finder.download(found, file)) return null
            val pcm = AudioDecoder.decode(file) ?: return null
            val peaks = SpicyNative.nearbyPeaks(pcm.samples, pcm.sampleRate) ?: return null
            val length = if (found.durationMs > 0) found.durationMs else pcm.samples.size * 1_000L / pcm.sampleRate
            return KnownSong(name, "", length, peaks)
        } catch (e: YouTubeRefused) {
            HeardAudioStore.refused()
            return null
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "couldn't measure the song's audio")
            return null
        } finally {
            file.delete()
        }
    }

    class Record(val album: String, val durationMs: Long, val coverUrl: String?)

    /** [name]'s record in the iTunes store, for its length and cover; null when it isn't there. */
    fun record(name: SongName): Record? = runCatching {
        val clean = TrackNameCleaner.clean(name.title, name.artist)
        val term = URLEncoder.encode("${clean.artist} ${clean.title}", "UTF-8")
        val body = get("https://itunes.apple.com/search?entity=song&limit=10&term=$term")?.decodeToString() ?: return null
        val songs = JsonParser.parseString(body).asJsonObject.getAsJsonArray("results").map { it.asJsonObject }
        val song = songs.firstOrNull {
            MotionCoverFinder.loose(MotionCoverFinder.plain(clean.title), MotionCoverFinder.plain(it.get("trackName")?.asString.orEmpty())) &&
                MotionCoverFinder.loose(clean.artist, it.get("artistName")?.asString.orEmpty())
        } ?: return null
        Record(
            album = song.get("collectionName")?.asString.orEmpty(),
            durationMs = song.get("trackTimeMillis")?.asLong ?: 0L,
            coverUrl = song.get("artworkUrl100")?.asString?.replace("100x100", "600x600"),
        )
    }.getOrNull()

    fun cover(url: String): Bitmap? = runCatching { get(url)?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()

    private fun get(url: String): ByteArray? =
        client.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body.bytes() else null }

    private companion object {
        const val TAG = "Nearby"
        /** Longer is a mix. */
        const val MAX_SONG_MS = 12 * 60_000L
    }
}
