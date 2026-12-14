package com.tx24.spicyplayer.power

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.tx24.spicyplayer.playback.BackgroundSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Flip to pause (Settings → Device): laying the phone on its screen pauses the music, and turning
 * it back over plays it again, if it was this that paused it and not too long ago. Off by default.
 *
 * While it's on it follows the playing song ([BackgroundSession], shared with the app's other
 * followers), and only while music plays, or it waits to play it again, does it hold the gravity
 * and proximity sensors ([Posture]). Main thread.
 */
internal object FlipToPause {
    const val PREF = "flipToPause"
    /** After this long face down, turning the phone over no longer plays the music again. */
    private const val RESUME_WITHIN_MS = 30 * 60_000L

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var app: Context? = null
    private var session: BackgroundSession? = null
    private var watching: Job? = null
    /** It paused the music, at this time ([android.os.SystemClock.elapsedRealtime]); 0 when not. */
    private var pausedAt = 0L

    private val giveUp = Runnable { pausedAt = 0L; sensors() }

    // The setting, followed wherever it's changed (Settings, a restored backup).
    private val settingListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PREF) app?.let(::sync)
    }

    /** Starts following the setting; from the application, once. */
    fun init(context: Context) {
        val ctx = context.applicationContext
        app = ctx
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).registerOnSharedPreferenceChangeListener(settingListener)
        sync(ctx)
    }

    /** Follows the setting: starts or stops. Also when the app's access to the players comes on. */
    fun sync(context: Context) {
        main.post {
            val ctx = context.applicationContext
            app = ctx
            val on = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean(PREF, false)
            if (on && session == null) {
                session = BackgroundSession(ctx).also { s ->
                    s.onPlayingChanged = { playing ->
                        // Playing again, by hand or by the player: nothing of ours left to resume.
                        if (playing) { pausedAt = 0L; main.removeCallbacks(giveUp) }
                        sensors()
                    }
                    s.start()
                }
                sensors()
            } else if (!on && session != null) {
                session?.stop()
                session = null
                pausedAt = 0L
                main.removeCallbacks(giveUp)
                sensors()
            }
        }
    }

    /** The sensors on while music plays or it may play it again, off otherwise. */
    private fun sensors() {
        val s = session
        val wanted = s != null && (s.isPlaying || pausedAt != 0L)
        if (wanted && watching == null) {
            val ctx = app ?: return
            Posture.acquire(ctx)
            watching = scope.launch {
                // Only a flip counts: music started with the phone already face down plays on.
                var wasDown: Boolean? = null
                Posture.state.collect { state ->
                    if (!state.known) return@collect
                    val down = state.faceDown
                    val before = wasDown
                    wasDown = down
                    if (before == null || down == before) return@collect
                    val current = session ?: return@collect
                    if (down && current.isPlaying) {
                        // Marked first: the pause's own callback must find the sensors still wanted.
                        pausedAt = android.os.SystemClock.elapsedRealtime()
                        main.removeCallbacks(giveUp)
                        main.postDelayed(giveUp, RESUME_WITHIN_MS)
                        current.pause()
                    } else if (!down && pausedAt != 0L) {
                        pausedAt = 0L
                        main.removeCallbacks(giveUp)
                        if (!current.isPlaying) current.playPause()
                    }
                }
            }
        } else if (!wanted && watching != null) {
            watching?.cancel()
            watching = null
            Posture.release()
        }
    }
}
