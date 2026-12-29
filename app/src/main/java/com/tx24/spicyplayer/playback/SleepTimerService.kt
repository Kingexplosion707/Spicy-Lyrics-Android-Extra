package com.tx24.spicyplayer.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.R
import kotlin.math.roundToInt

/**
 * The sleep timer: pauses the player after a set time, or as the song playing now (or a few more)
 * ends. The music fades out first, and the volume goes back to where it was once the player has
 * paused. Its notification counts down, puts the pause off and turns the timer off.
 *
 * It runs as a foreground service, so it keeps time with the app closed, and holds the processor
 * awake while music plays: a phone that hands the sound to its audio chip can sleep through the
 * time otherwise. [SleepCountdown] does the counting; [state] tells the lyrics screen what's set.
 */
class SleepTimerService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var session: BackgroundSession
    private var audio: AudioManager? = null
    private var countdown: SleepCountdown? = null
    private var fading = false
    private var volumeBefore = -1
    private var fadedTo = -1
    private var wakeLock: PowerManager.WakeLock? = null

    private val check = Runnable { step() }
    private val restoreVolume = Runnable { restore() }
    private val end = Runnable { stopSelf() }

    override fun onCreate() {
        super.onCreate()
        audio = getSystemService(AudioManager::class.java)
        createChannel()
        session = BackgroundSession(this).apply {
            onTrack = { step() }
            onPlayingChanged = { step() }
        }
        session.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> {
                restore()
                countdown = null
                state.value = null
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val minutes = intent.getIntExtra(EXTRA_MINUTES, 0)
                val songs = intent.getIntExtra(EXTRA_SONGS, 0)
                main.removeCallbacks(restoreVolume)
                // The last timer has only just run out: this one carries on in its place.
                main.removeCallbacks(end)
                restore()
                val settings = getSharedPreferences("ui", MODE_PRIVATE)
                val finishSong = runCatching { settings.getBoolean(PREF_FINISH_SONG, false) }.getOrDefault(false)
                val fade = runCatching { settings.getInt(PREF_FADE, DEFAULT_FADE_S) }.getOrDefault(DEFAULT_FADE_S)
                countdown = SleepCountdown(
                    if (minutes > 0) SleepTimer(SystemClock.elapsedRealtime() + minutes * 60_000L, finishSong = finishSong)
                    else SleepTimer(endsAtMs = 0L, songs = songs.coerceAtLeast(1)),
                    fadeMs = fade.coerceAtLeast(0) * 1_000L,
                )
            }
            ACTION_EXTEND -> countdown?.extend(intent.getIntExtra(EXTRA_MINUTES, MORE_MINUTES))
        }
        val timer = countdown?.timer ?: run {
            stopSelf()
            return START_NOT_STICKY
        }
        state.value = timer
        startForeground(NOTIFICATION_ID, notification(timer))
        step()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(check)
        main.removeCallbacks(restoreVolume)
        main.removeCallbacks(end)
        countdown = null
        restore()
        holdAwake(false)
        session.stop()
        if (state.value != null) state.value = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** Asks what's next: waits, fades the music some more, or pauses it. */
    private fun step() {
        main.removeCallbacks(check)
        val countdown = countdown ?: return
        val playing = session.isPlaying
        val song = session.track?.let { SleepCountdown.Song(it.key, session.playerPositionMs(), it.durationMs) }
        val next = countdown.look(SystemClock.elapsedRealtime(), song, playing)
        if (next == SleepCountdown.Step.Pause) {
            finish()
            return
        }
        holdAwake(playing)
        if (countdown.timer != state.value) {
            state.value = countdown.timer
            runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification(countdown.timer)) }
        }
        when (next) {
            is SleepCountdown.Step.Fade -> {
                fade(next.share)
                main.postDelayed(check, FADE_STEP_MS)
            }
            is SleepCountdown.Step.Wait -> {
                restore()
                main.postDelayed(check, next.ms.coerceIn(FADE_STEP_MS, CHECK_MS))
            }
            SleepCountdown.Step.Pause -> Unit
        }
    }

    /** Lowers the music to [share] of the volume it had. */
    private fun fade(share: Float) {
        val manager = audio ?: return
        if (!fading) {
            fading = true
            volumeBefore = runCatching { manager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)
            fadedTo = volumeBefore
        }
        if (volumeBefore <= 0) return
        val volume = (volumeBefore * share).roundToInt().coerceAtLeast(1)
        if (volume == fadedTo) return
        fadedTo = volume
        runCatching { manager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0) }
    }

    /** Pauses the player and ends the timer; the volume comes back once the pause has landed. */
    private fun finish() {
        main.removeCallbacks(check)
        session.pause()
        countdown = null
        state.value = null
        main.postDelayed(restoreVolume, RESTORE_AFTER_MS)
        main.postDelayed(end, RESTORE_AFTER_MS + 100L)
        runCatching { androidx.core.app.ServiceCompat.stopForeground(this, androidx.core.app.ServiceCompat.STOP_FOREGROUND_REMOVE) }
    }

    /** Keeps the processor from sleeping while music plays: a little longer than the longest wait, and renewed at each look. */
    private fun holdAwake(on: Boolean) {
        if (!on) {
            runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
            return
        }
        val lock = wakeLock ?: getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SpicyLyrics:SleepTimer")
            ?.apply { setReferenceCounted(false) }
            ?.also { wakeLock = it }
        runCatching { lock?.acquire(CHECK_MS + 10_000L) }
    }

    private fun restore() {
        if (!fading) return
        fading = false
        val manager = audio ?: return
        if (volumeBefore >= 0) runCatching { manager.setStreamVolume(AudioManager.STREAM_MUSIC, volumeBefore, 0) }
        volumeBefore = -1
    }

    private fun notification(timer: SleepTimer): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, LyricsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancel = PendingIntent.getService(
            this, 1,
            Intent(this, SleepTimerService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val more = PendingIntent.getService(
            this, 2,
            Intent(this, SleepTimerService::class.java).setAction(ACTION_EXTEND),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.app_glyph)
            .setContentTitle(getString(R.string.sleep_timer_title))
            .setContentIntent(open)
            .addAction(R.drawable.app_glyph, getString(if (timer.bySongs) R.string.sleep_timer_one_more else R.string.sleep_timer_more), more)
            .addAction(R.drawable.app_glyph, getString(R.string.sleep_timer_cancel), cancel)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (timer.bySongs) {
            builder.setContentText(if (timer.songs == 1) getString(R.string.sleep_timer_end_of_song) else getString(R.string.sleep_timer_songs, timer.songs))
                .setShowWhen(false)
        } else {
            // A countdown the system keeps ticking, with no updates from here.
            val wallEnd = System.currentTimeMillis() + (timer.endsAtMs - SystemClock.elapsedRealtime())
            builder.setContentText(getString(R.string.sleep_timer_counting))
                .setWhen(wallEnd)
                .setShowWhen(true)
            // Counting down needs Android 7; before it, the notification shows when it pauses.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) builder.setUsesChronometer(true).setChronometerCountDown(true)
        }
        return builder.build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.sleep_timer_title), NotificationManager.IMPORTANCE_LOW).apply {
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    companion object {
        /** The music's volume can be turned down before the pause. */
        const val FADES = true
        /** How long the music fades out over, in seconds, as set in the timer's pop-up. */
        const val PREF_FADE = "sleepFade"
        const val DEFAULT_FADE_S = 15
        /** Whether the song playing as the time runs out may still end. */
        const val PREF_FINISH_SONG = "sleepFinishSong"
        /** How much longer the notification's button gives. */
        const val MORE_MINUTES = 10
        private const val CHANNEL_ID = "sleep_timer"
        private const val NOTIFICATION_ID = 4207
        private const val ACTION_START = "com.tx24.spicyplayer.sleep.START"
        private const val ACTION_EXTEND = "com.tx24.spicyplayer.sleep.EXTEND"
        private const val ACTION_CANCEL = "com.tx24.spicyplayer.sleep.CANCEL"
        private const val EXTRA_MINUTES = "minutes"
        private const val EXTRA_SONGS = "songs"
        private const val FADE_STEP_MS = 500L
        /** The longest wait between looks at the time left. */
        private const val CHECK_MS = 30_000L
        /** The volume comes back this long after the pause. */
        private const val RESTORE_AFTER_MS = 1_500L

        /** The timer that's set, or null: Compose state, for the lyrics screen. Main thread. */
        val state = mutableStateOf<SleepTimer?>(null)

        /** Sets the timer to pause in [minutes], or at the end of the song with 0. */
        fun start(context: Context, minutes: Int) =
            send(context, Intent(context, SleepTimerService::class.java).setAction(ACTION_START).putExtra(EXTRA_MINUTES, minutes))

        /** Sets the timer to pause as [songs] have ended, the one playing included. */
        fun startSongs(context: Context, songs: Int) =
            send(context, Intent(context, SleepTimerService::class.java).setAction(ACTION_START).putExtra(EXTRA_SONGS, songs))

        /** Puts the pause off by [minutes], or by one more song when it waits for songs. */
        fun extend(context: Context, minutes: Int) {
            // The service runs already; one that has just ended needn't start for this.
            runCatching { context.startService(Intent(context, SleepTimerService::class.java).setAction(ACTION_EXTEND).putExtra(EXTRA_MINUTES, minutes)) }
        }

        fun cancel(context: Context) {
            state.value = null
            context.stopService(Intent(context, SleepTimerService::class.java))
        }

        private fun send(context: Context, intent: Intent) {
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }
}
