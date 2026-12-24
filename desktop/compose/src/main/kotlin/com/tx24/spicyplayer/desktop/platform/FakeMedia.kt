package com.tx24.spicyplayer.desktop.platform

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import java.io.File

/**
 * A pretend player for trying the app where Windows' media controls aren't (SPICY_FAKE_MEDIA set to
 * "Title|Artist|Album|durationMs|startMs"). While the file SPICY_FAKE_STATE names exists, it's paused,
 * or gone if the file says "none".
 */
internal object FakeMedia {
    fun start(spec: String, apply: (JsonObject) -> Unit) {
        val p = spec.split('|')
        val started = System.currentTimeMillis() - (p.getOrNull(4)?.toLongOrNull() ?: 0L)
        Thread({
            var first = true
            while (true) {
                val state = System.getenv("SPICY_FAKE_STATE")?.let(::File)?.takeIf { it.exists() }?.readText()?.trim()
                val o = JsonObject()
                val s = JsonObject().apply {
                    addProperty("id", "Spotify.exe"); addProperty("title", p.getOrElse(0) { "Song" }); addProperty("artist", p.getOrElse(1) { "Artist" })
                    addProperty("album", p.getOrElse(2) { "" }); addProperty("durationMs", p.getOrNull(3)?.toLongOrNull() ?: 200_000L)
                    addProperty("positionMs", 0L); addProperty("anchorMs", started); addProperty("isPlaying", state == null); addProperty("status", if (state == null) "Playing" else "Paused")
                    System.getenv("SPICY_FAKE_COVER")?.let { if (first) addProperty("cover", java.util.Base64.getEncoder().encodeToString(File(it).readBytes())) }
                }
                if (state != "none") first = false
                o.add("sessions", JsonArray().apply { if (state != "none") add(s) }); o.addProperty("current", "Spotify.exe")
                apply(o)
                Thread.sleep(2000)
            }
        }, "fake-media").apply { isDaemon = true }.start()
    }
}
