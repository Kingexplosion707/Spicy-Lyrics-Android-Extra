package com.tx24.spicyplayer.desktop.saver

import android.media.session.PlaybackState
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tx24.spicyplayer.desktop.platform.DesktopPlatform
import com.tx24.spicyplayer.desktop.platform.FramePace
import com.tx24.spicyplayer.desktop.platform.WindowsMedia
import com.tx24.spicyplayer.playback.LiveLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * The screen saver: once nobody has touched the computer for a while, the lyrics of the music
 * playing fill the main screen and a visualizer the others ([SaverWindows]), until a key or the
 * mouse. Without music the visualizer has the main screen too, following any other sound.
 * It only ever watches the music: it never plays, pauses or skips anything.
 * Also keeps the screen on while music plays, or the visualizer hears something. [run] does it
 * all, for as long as the app is open.
 */
internal class ScreenSaver(private val settings: SaverSettings = SaverSettings.shared) {
    /** The song and its lyrics while it shows, else null. */
    var showing by mutableStateOf<LiveLyrics?>(null)
        private set

    /** What the main screen has while it shows. */
    var side by mutableStateOf(SaverRules.Side.LYRICS)
        private set

    private var asked = false
    /** When music was last heard of, showing or not. */
    private var played = Long.MIN_VALUE / 2
    /** When the visualizer last heard anything. */
    private var heard = Long.MIN_VALUE / 2
    /** Whether Windows is being kept awake. */
    private var awake = false

    /** Starts it now whatever the time idle (Settings → Try it). */
    fun startNow() { asked = true }

    suspend fun run() {
        val native = SaverNative.instance ?: return
        var retryAt = 0L
        try {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                if (musicPlays()) played = now
                val battery = native.sl_on_battery() != 0
                stayAwake(native, now, battery)

                val byHand = asked.also { asked = false }
                val due = now >= retryAt && SaverRules.idleLongEnough(settings, played == now, native.sl_idle_ms(), battery) &&
                    withContext(Dispatchers.IO) { native.sl_blocked() == 0 }
                if (byHand || due) {
                    // Settings' button was just clicked: let the hand leave the mouse.
                    if (byHand) delay(BY_HAND_MS)
                    val shown = show(native, byHand)
                    if (!shown) retryAt = SystemClock.elapsedRealtime() + RETRY_MS
                } else delay(1_000)
            }
        } finally {
            native.sl_keep_awake(0)
        }
    }

    /**
     * Shows it until it's touched, going between the lyrics and the visualizer as music starts and
     * stops; false if there was nothing to show (no music, and the visualizer off).
     */
    private suspend fun show(native: SaverNative, byHand: Boolean): Boolean {
        val touch = SaverRules.Touch(native.sl_last_input(), native.sl_mouse())
        val live = LiveLyrics(DesktopPlatform.context)
        live.start()
        try {
            // The player's song comes in a moment.
            var waited = 0
            while ((live.track == null || !live.playing) && (musicPlays() || !settings.visualizer)) {
                if (waited >= SONG_WAIT_MS) break
                if (touch.touched(native.sl_last_input(), native.sl_mouse())) return true
                delay(50); waited += 50
            }
            val song = live.track != null && live.playing
            var sung = if (song) SystemClock.elapsedRealtime() else Long.MIN_VALUE / 2
            side = SaverRules.side(settings, song, SystemClock.elapsedRealtime() - sung) ?: run {
                if (byHand) DesktopPlatform.toast("Play some music first")
                return false
            }
            native.sl_sound_start()
            FramePace.start()
            showing = live
            if (song) played = sung
            val bars = FloatArray(64)
            var look = 0
            while (!touch.touched(native.sl_last_input(), native.sl_mouse())) {
                delay(40)
                if (++look % 25 != 0) continue
                val now = SystemClock.elapsedRealtime()
                if (live.playing && live.track != null) { sung = now; played = now }
                native.sl_sound_bars(bars, bars.size)
                if (SaverRules.heard(bars)) heard = now
                val battery = native.sl_on_battery() != 0
                stayAwake(native, now, battery)
                side = SaverRules.side(settings, live.track != null, now - sung) ?: break
                // Unplugged, or locked, meanwhile.
                if (!byHand && battery && !settings.onBattery) break
                if (withContext(Dispatchers.IO) { native.sl_blocked() == 1 }) break
            }
            return true
        } finally {
            showing = null
            FramePace.stop()
            live.stop()
            native.sl_return_focus()
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) { native.sl_sound_stop() }
        }
    }

    private fun stayAwake(native: SaverNative, now: Long, battery: Boolean) {
        val stay = SaverRules.stayAwake(settings, now - maxOf(played, heard), battery)
        if (stay != awake) awake = native.sl_keep_awake(if (stay) 1 else 0) != 0
    }

    private fun musicPlays(): Boolean = WindowsMedia.controllers().any { it.playbackState?.state == PlaybackState.STATE_PLAYING }

    private companion object {
        const val BY_HAND_MS = 900L
        const val SONG_WAIT_MS = 3_000
        const val RETRY_MS = 15_000L
    }
}
