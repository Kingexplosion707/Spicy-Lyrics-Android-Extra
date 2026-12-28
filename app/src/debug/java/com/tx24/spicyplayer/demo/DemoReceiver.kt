package com.tx24.spicyplayer.demo

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.tx24.spicyplayer.haptics.heard.AudioDecoder
import com.tx24.spicyplayer.lyrics.LocalLyricsStore
import com.tx24.spicyplayer.nativecore.SpicyNative
import com.tx24.spicyplayer.nearby.*
import kotlinx.coroutines.delay
import java.io.File

/** Emulator only: music for the microphone's stand-in, songs known beforehand, and what the app makes of it. */
class DemoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("ui", Context.MODE_PRIVATE)
        fun s(k: String) = intent.getStringExtra(k).orEmpty()
        when (s("do")) {
            "set" -> prefs.edit().apply {
                intent.extras?.keySet()?.filter { it != "do" }?.forEach { k ->
                    when (val v = intent.extras!!.get(k)) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is String -> putString(k, v) }
                }
            }.apply()
            "fakeear" -> NearbyService.ear = Stand
            "start" -> app.startActivity(NearbyStartActivity.intent(app, showLyrics = true))
            "stop" -> NearbyService.stop(app)
            "play" -> Stand.play(File(app.filesDir, s("file")), intent.getIntExtra("at", 0))
            "truth" -> { Stand.truthAt = SystemClock.elapsedRealtime().toDouble() - intent.getIntExtra("at", 0) }
            "silence" -> Stand.silence()
            "watch" -> watch()
            "page" -> com.tx24.spicyplayer.ui.settings.SettingsRequest.page.value = com.tx24.spicyplayer.ui.settings.SettingsPage.Nearby
            "seek" -> { val t = intent.getIntExtra("to", 0); controller(app)?.transportControls?.seekTo(t.toLong()) }
            "pause" -> controller(app)?.transportControls?.pause()
            "resume" -> controller(app)?.transportControls?.play()
            "next" -> controller(app)?.transportControls?.skipToNext()
            "own" -> own(app, true)
            "ownstop" -> own(app, false)
            "seed" -> Thread {
                val t0 = SystemClock.elapsedRealtime()
                val pcm = AudioDecoder.decode(File(app.filesDir, s("file")))
                val t1 = SystemClock.elapsedRealtime()
                val peaks = pcm?.let { SpicyNative.nearbyPeaks(it.samples, it.sampleRate) }
                Log.i("Demo", "seed ${s("title")}: pcm=${pcm?.samples?.size}@${pcm?.sampleRate} in ${t1 - t0} ms, peaks=${peaks?.size} in ${SystemClock.elapsedRealtime() - t1} ms")
                if (peaks != null) KnownSongs(app).put(KnownSong(SongName(s("title"), s("artist")), "", pcm.samples.size * 1000L / pcm.sampleRate, peaks))
            }.start()
            "youtube" -> Thread {
                val t0 = SystemClock.elapsedRealtime()
                val name = SongName(s("title"), s("artist"))
                val record = SongAudio(app).record(name)
                Log.i("Demo", "record: album=${record?.album} ${record?.durationMs} cover=${record?.coverUrl}")
                val song = SongAudio(app).measure(name)
                Log.i("Demo", "measure ${name.title}: length=${song?.durationMs} peaks=${song?.peaks?.size} in ${SystemClock.elapsedRealtime() - t0} ms")
            }.start()
            "lyrics" -> lyrics(app, s("title"), s("artist"), intent.getIntExtra("len", 60_000))
            "mic" -> Thread { kotlinx.coroutines.runBlocking {
                val ok = Microphone.listen(2000) { h -> Log.i("Demo", "mic level=${h.level} from=${h.fromMs} late=${SystemClock.elapsedRealtime() - h.toMs}"); h.fromMs < 0 }
                Log.i("Demo", "mic opened=$ok")
            } }.start()
        }
    }

    private fun controller(c: Context) = NearbySong.token?.let { android.media.session.MediaController(c, it) }

    private fun watch() {
        val main = Handler(Looper.getMainLooper())
        var last = ""
        main.post(object : Runnable {
            var n = 0
            override fun run() {
                val st = NearbyService.status.value
                val line = "${st.title} | ${st.text}"
                if (line != last) { last = line; Log.i("Demo", "says: $line") }
                val truth = if (NearbyService.ear === Stand && Stand.file == null && Stand.truthAt == null) null else Stand.truthAt?.let { SystemClock.elapsedRealtime() - it }
                if (n++ % 4 == 0) Log.i("Demo", "at ${SystemClock.elapsedRealtime()}: ${NearbySong.name?.title} playing=${NearbySong.playing} pos=${NearbySong.positionMs.toLong()} truth=${truth?.toLong()} off=${truth?.let { (NearbySong.positionMs - it).toLong() }}")
                main.postDelayed(this, 500)
            }
        })
    }

    private fun own(c: Context, on: Boolean) {
        session?.release(); session = null
        if (!on) return
        session = MediaSession(c, "demo").apply {
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Paper Lanterns").putString(MediaMetadata.METADATA_KEY_ARTIST, "Velvet Harbour").putLong(MediaMetadata.METADATA_KEY_DURATION, 214_000).build())
            setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 5_000, 1f, SystemClock.elapsedRealtime()).setActions(PlaybackState.ACTION_PAUSE).build())
            isActive = true
        }
    }

    private fun lyrics(c: Context, title: String, artist: String, len: Int) {
        val lines = listOf("Every light along the water", "Carries someone home", "And I am waiting for the tide", "To bring you up the road", "Paper lanterns, paper stars", "Folding in the rain", "Tell me when the harbour sleeps", "And I will start again")
        fun t(ms: Int) = "%02d:%02d.%03d".format(ms / 60000, ms / 1000 % 60, ms % 1000)
        val body = (0 until (len - 5000) / 4200).joinToString("") { i ->
            val at = 1000 + i * 4200; val words = "${lines[i % lines.size]} ${at / 1000}s".split(' '); val step = 3600 / words.size
            "<p begin=\"${t(at)}\" end=\"${t(at + 3900)}\">" + words.mapIndexed { w, word -> "<span begin=\"${t(at + w * step)}\" end=\"${t(at + (w + 1) * step)}\">$word</span>" }.joinToString(" ") + "</p>"
        }
        LocalLyricsStore(File(c.filesDir, "local-lyrics")).put(title, artist, title, artist, "",
            "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" itunes:timing=\"Word\"><body dur=\"${t(len)}\"><div>$body</div></body></tt>")
    }

    /** Plays 16 kHz raw files to the listener in real time, as a microphone would hear them. */
    private object Stand : Ear {
        @Volatile var file: ShortArray? = null
        /** The song's first moment on the elapsed clock. */
        @Volatile var truthAt: Double? = null
        fun play(f: File, atMs: Int) {
            val b = f.readBytes()
            val a = ShortArray(b.size / 2) { ((b[2 * it + 1].toInt() shl 8) or (b[2 * it].toInt() and 255)).toShort() }
            truthAt = SystemClock.elapsedRealtime().toDouble() - atMs
            file = a
        }
        fun silence() { file = null; truthAt = null }
        override suspend fun listen(stretchMs: Int, take: suspend (Heard) -> Boolean): Boolean {
            val random = java.util.Random()
            var from = SystemClock.elapsedRealtime().toDouble() + 200
            Log.i("Demo", "ear opens")
            try {
                while (true) {
                    val to = from + stretchMs
                    delay((to - SystemClock.elapsedRealtime()).toLong().coerceAtLeast(0) + 30)
                    val f = file; val at = truthAt
                    val out = FloatArray(16 * stretchMs) { i ->
                        val hiss = (random.nextGaussian() * 0.0002).toFloat()
                        val n = if (f != null && at != null) ((from - at) * 16).toLong() + i else -1
                        if (f != null && n in f.indices) f[n.toInt()] / 32768f + hiss else hiss
                    }
                    if (!take(Heard(out, 16_000, from))) return true
                    from = to
                }
            } finally { Log.i("Demo", "ear closes") }
        }
    }

    private companion object { var session: MediaSession? = null }
}
