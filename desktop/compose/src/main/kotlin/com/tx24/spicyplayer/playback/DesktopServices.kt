package com.tx24.spicyplayer.playback

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Session access is Windows' media controls here, always on: nothing to grant. */
class SessionAccessService

/** No notification shade on the desktop. */
class LyricsNotificationService {
    companion object { fun sync(context: Context) {} }
}

/** The sleep timer: pauses the player when the time is up, or as this song or a few more end. */
class SleepTimerService {
    companion object {
        /** The desktop app can't turn the computer's volume down, so the music just pauses. */
        const val FADES = false
        const val PREF_FADE = "sleepFade"
        const val DEFAULT_FADE_S = 15
        const val PREF_FINISH_SONG = "sleepFinishSong"

        val state = mutableStateOf<SleepTimer?>(null)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private var job: Job? = null
        private var countdown: SleepCountdown? = null
        /** Pauses the player; set by the desktop app. */
        var pause: () -> Unit = {}
        /** The song playing and whether it plays (null for none); set by the desktop app. */
        var song: () -> Pair<SleepCountdown.Song, Boolean>? = { null }

        fun start(context: Context, minutes: Int) =
            if (minutes <= 0) startSongs(context, 1)
            else run(SleepTimer(SystemClock.elapsedRealtime() + minutes * 60_000L, finishSong = context.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean(PREF_FINISH_SONG, false)))

        fun startSongs(context: Context, songs: Int) = run(SleepTimer(0L, songs = songs.coerceAtLeast(1)))

        fun extend(context: Context, minutes: Int) {
            countdown?.extend(minutes)
            state.value = countdown?.timer
        }

        fun cancel(context: Context) {
            job?.cancel()
            countdown = null
            state.value = null
        }

        private fun run(timer: SleepTimer) {
            job?.cancel()
            val count = SleepCountdown(timer, fadeMs = 0L)
            countdown = count
            state.value = timer
            job = scope.launch {
                while (true) {
                    val now = song()
                    val step = count.look(SystemClock.elapsedRealtime(), now?.first, now?.second == true)
                    if (step == SleepCountdown.Step.Pause) break
                    state.value = count.timer
                    // Looks often: nothing here says when the song changes, or that there's more time.
                    delay((step as? SleepCountdown.Step.Wait)?.ms?.coerceIn(200L, 1_000L) ?: 200L)
                }
                pause()
                countdown = null
                state.value = null
            }
        }
    }
}
