package com.tx24.spicyplayer

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/** Plays a beat, or silence, with a player of its own, and sets settings: for looking at the edge visualizer on an emulator. */
@SuppressLint("NewApi", "ApplySharedPref")
class EdgeProbe : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        intent.extras?.let { extras ->
            val edit = prefs.edit()
            for (key in extras.keySet()) when (val v = @Suppress("DEPRECATION") extras.get(key)) {
                is Boolean -> edit.putBoolean(key, v)
                is Int -> edit.putInt(key, v)
                is String -> if (key != "do") edit.putString(key, v)
            }
            edit.commit()
        }
        com.tx24.spicyplayer.lyrics.LocalLyricsStore(java.io.File(context.filesDir, "local-lyrics"))
            .put("Probe", "Probe", "Probe", "Probe", "", SONG)
        when (intent.getStringExtra("do")) {
            "bar" -> com.tx24.spicyplayer.overlay.LyricsOverlayService.sync(context)
            "sync" -> com.tx24.spicyplayer.edge.EdgeEverywhere.sync(context)
            "play" -> play(context.applicationContext, loud = true)
            "silent" -> play(context.applicationContext, loud = false)
            "pause" -> { track?.pause(); state(false) }
        }
    }

    private fun play(context: Context, loud: Boolean) {
        track?.release()
        val rate = 44_100
        val pcm = ShortArray(rate * 2) { i ->
            val t = (i % (rate / 2)) / rate.toFloat()
            val kick = sin(2 * PI * 60 * t) * exp(-t * 9f) * 0.6
            val tune = sin(2 * PI * 440 * i / rate) * 0.1 + sin(2 * PI * 3_000 * i / rate) * 0.08 * exp(-t * 14f)
            if (loud) ((kick + tune) * 32_000).toInt().toShort() else 0
        }
        track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build().apply {
                write(pcm, 0, pcm.size)
                setLoopPoints(0, pcm.size, -1)
                play()
            }
        if (session == null) session = MediaSession(context, "probe").apply {
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Probe").putString(MediaMetadata.METADATA_KEY_ARTIST, "Probe").putLong(MediaMetadata.METADATA_KEY_DURATION, 200_000).build())
            isActive = true
        }
        state(true)
    }

    private fun state(playing: Boolean) {
        session?.setPlaybackState(
            PlaybackState.Builder().setActions(PlaybackState.ACTION_PLAY_PAUSE)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, 1_000, if (playing) 1f else 0f).build(),
        )
    }

    private companion object {
        /** Made up: eight-second verses, each word timed, with held words and backing vocals. */
        val SONG: String = buildString {
            append("""<tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata" xmlns:itunes="http://music.apple.com/lyric-ttml-internal" itunes:timing="Word"><body><div>""")
            fun s(ms: Int) = "%d.%03d".format(java.util.Locale.ROOT, ms / 1000, ms % 1000)
            fun words(text: String, from: Int, each: IntArray): Pair<String, Int> {
                var t = from
                return text.split(' ').mapIndexed { i, w ->
                    val d = each[i % each.size]
                    "<span begin=\"${s(t)}\" end=\"${s(t + d)}\">$w</span>".also { t += d }
                }.joinToString(" ") to t
            }
            for (v in 0 until 20) {
                val at = 2_000 + v * 8_000
                val (a, aEnd) = words("Purple rockets over silver bay", at, intArrayOf(400, 500, 350, 450, 1_600))
                val (b, bEnd) = words("glow on", at + 2_000, intArrayOf(500, 700))
                append("<p begin=\"${s(at)}\" end=\"${s(maxOf(aEnd, bEnd))}\">$a<span ttm:role=\"x-bg\">$b</span></p>")
                val (c, cEnd) = words("Dancing pixels never fade away", at + 4_000, intArrayOf(450, 450, 400, 500, 1_500))
                append("<p begin=\"${s(at + 4_000)}\" end=\"${s(cEnd)}\">$c</p>")
            }
            append("</div></body></tt>")
        }
        var track: AudioTrack? = null
        var session: MediaSession? = null
    }
}
