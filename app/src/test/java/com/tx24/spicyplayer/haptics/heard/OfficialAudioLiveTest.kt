package com.tx24.spicyplayer.haptics.heard

import com.tx24.spicyplayer.haptics.AudioOnsetAnalyzer
import com.tx24.spicyplayer.haptics.MusicHapticScore
import com.tx24.spicyplayer.network.data.spotify.LocalTrackMetadata
import com.tx24.spicyplayer.network.data.spotify.SharedSpotify
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files

/**
 * Finds, downloads and hears a few songs' official audio, and lines it up with their Spotify
 * analysis. Live: runs only with RUN_HEARD_AUDIO_TEST=1, and needs ffmpeg to decode on the JVM.
 */
class OfficialAudioLiveTest {
    private fun decode(file: File): FloatArray {
        val raw = File(file.path + ".f32")
        val p = ProcessBuilder("ffmpeg", "-v", "error", "-y", "-i", file.path, "-ac", "1", "-ar", "22050", "-f", "f32le", raw.path)
            .redirectErrorStream(true).start()
        p.inputStream.readBytes()
        check(p.waitFor() == 0)
        val bytes = raw.readBytes()
        raw.delete()
        val fb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(fb.remaining()).also { fb.get(it) }
    }

    @Test fun findsHearsAndLinesUpOfficialAudio() = runBlocking {
        assumeTrue(System.getenv("RUN_HEARD_AUDIO_TEST") == "1")
        val songs = listOf(
            LocalTrackMetadata("Aria Math", "C418", "", 309_000),
            LocalTrackMetadata("Blinding Lights", "The Weeknd", "", 200_040),
            LocalTrackMetadata("Billie Jean", "Michael Jackson", "", 293_826),
        )
        val audio = OfficialAudio(OkHttpClient())
        val cache = Files.createTempDirectory("heard").toFile()
        val extras = SharedSpotify.extras(cache)
        for (song in songs) {
            val found = audio.find(song.title, song.artist, song.durationMs)
            println("${song.title}: ${found?.pageUrl} ${found?.bitrate} bps ${found?.durationMs} ms")
            assertNotNull(found)
            val file = File(cache, "a.audio")
            assertTrue(audio.download(found!!, file))
            println("  ${file.length()} bytes")
            val pcm = decode(file)
            val started = System.nanoTime()
            val heard = AudioOnsetAnalyzer.hear(pcm, 22_050)
            println("  heard ${heard.onsets.size} sounds in ${(System.nanoTime() - started) / 1_000_000} ms: " +
                heard.onsets.groupingBy { it.kind }.eachCount())
            val id = extras.trackIds(song, null).firstOrNull()
            val analysis = id?.let { extras.audioAnalysis(it) }
            if (analysis == null) { println("  no Spotify analysis here"); continue }
            val offset = AudioOnsetAnalyzer.align(heard, MusicHapticScore.loudnessCurve(analysis, song.durationMs))
            println("  offset $offset ms")
            assertNotNull(offset)
            Thread.sleep(3_000)
        }
    }
}
