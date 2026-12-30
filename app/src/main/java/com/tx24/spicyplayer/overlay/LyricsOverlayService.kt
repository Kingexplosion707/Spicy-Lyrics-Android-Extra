package com.tx24.spicyplayer.overlay

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.R
import com.tx24.spicyplayer.aod.AlwaysOnActivity
import com.tx24.spicyplayer.haptics.BatterySaverReceiver
import com.tx24.spicyplayer.power.SaverRule
import com.tx24.spicyplayer.playback.LiveLyrics
import com.tx24.spicyplayer.shade.ShadeCover
import com.tx24.spicyplayer.shade.lock.LockCovering
import com.tx24.spicyplayer.wallpaper.WallpaperPresence

/**
 * Keeps the lyrics overlay ([LyricsOverlayWindow]) floating over other apps while music plays:
 * the song and lyrics come from [LiveLyrics], the same sources and timing as the lyrics screen.
 *
 * It steps aside while the lyrics screen is up, and (by default) while the music is paused or
 * the song has no lyrics. Its notification hides or shows it, locks it in place, and stops it.
 * Settings → Device → Lyrics overlay turns it on. While the phone's battery saver is on it
 * rests (Settings → Device → Battery saver): hidden, and not following the player or looking up lyrics.
 * Where nobody can see it (the screen off, the lock panel, an always-on display or the control
 * centre over it) it stays as it is and only stops moving: Android would go on giving it frames.
 */
class LyricsOverlayService : Service() {
    private lateinit var prefs: SharedPreferences
    private lateinit var live: LiveLyrics
    private lateinit var window: LyricsOverlayWindow
    private val main = Handler(Looper.getMainLooper())
    private var lyricsResumed = false
    /** Hidden from the notification: stays hidden until shown again or the song changes. */
    private var userHidden = false
    private var hiddenFor: String? = null
    private var pausedLongEnough = false
    /** What the notification says: shown, waiting, or resting for the battery saver. */
    private var notificationState: Int? = null
    /** Resting for the battery saver: the window is hidden and [live] stopped. */
    private var resting = false

    /** A status bar setting was just changed: it shows even over the lyrics screen, paused or not. */
    private var previewing = false
    private val previewDone = Runnable {
        previewing = false
        update()
    }

    private val batterySaver = BatterySaverReceiver { update() }

    private val wallpaperListener: (Boolean) -> Unit = { update() }

    private var screenOff = false
    /** The screen is off, or the lock panel over everything. Compose state, for what draws inside. */
    private var unseen by mutableStateOf(false)
    private val onScreen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOff = intent.action == Intent.ACTION_SCREEN_OFF
            onCovering()
        }
    }
    private val onCovering: () -> Unit = { unseen = screenOff || LockCovering.on }

    private val pauseTimeout = Runnable {
        pausedLongEnough = true
        update()
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == SaverRule.Overlay.pref) update()
        else if (key != null && key.startsWith("overlay")) {
            if (!enabled(this)) stopSelf() else {
                // Moving or resizing it from the settings: shown over them for a moment, to see where it lands.
                if (key.startsWith(BAR_KEYS) && !resting) {
                    previewing = true
                    main.removeCallbacks(previewDone)
                    main.postDelayed(previewDone, PREVIEW_MS)
                }
                window.applyBehaviour()
                update()
            }
        }
    }

    private val activityCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) {
            if (activity is LyricsActivity) { lyricsResumed = true; update() }
        }
        override fun onActivityPaused(activity: Activity) {
            if (activity is LyricsActivity) { lyricsResumed = false; update() }
        }
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ui", MODE_PRIVATE)
        createChannel()
        live = LiveLyrics(this).apply { onChange = { update() } }
        window = LyricsOverlayWindow(this, ::act) {
            OverlayContent(
                live, prefs,
                visible = { window.isShown && !unseen && !ShadeCover.covers && !AlwaysOnActivity.showing },
                barSegments = { window.barSegments },
            )
        }
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        (application as Application).registerActivityLifecycleCallbacks(activityCallbacks)
        WallpaperPresence.addListener(wallpaperListener)
        screenOff = getSystemService(PowerManager::class.java)?.isInteractive == false
        val screen = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        ContextCompat.registerReceiver(this, onScreen, screen, ContextCompat.RECEIVER_NOT_EXPORTED)
        LockCovering.addListener(onCovering)
        onCovering()
        batterySaver.register(this)
        resting = SaverRule.Overlay.stopsNow(this, prefs)
        // Without the battery and signal in the bar, the lyrics have their room too.
        PhoneBar.onBare = { window.applyBehaviour() }
        if (!resting) live.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification())
        when (intent?.action) {
            ACTION_STOP -> {
                prefs.edit().putBoolean(PREF_ENABLED, false).apply()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE -> {
                userHidden = !userHidden && window.isShown
                hiddenFor = live.track?.key
                if (!userHidden) { pausedLongEnough = false }
            }
            ACTION_LOCK -> prefs.edit().putBoolean(LyricsOverlayWindow.PREF_LOCKED, !prefs.getBoolean(LyricsOverlayWindow.PREF_LOCKED, false)).apply()
        }
        if (!enabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        update()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        window.applyBehaviour()
        update()
    }

    override fun onDestroy() {
        main.removeCallbacks(pauseTimeout)
        main.removeCallbacks(previewDone)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        (application as Application).unregisterActivityLifecycleCallbacks(activityCallbacks)
        WallpaperPresence.removeListener(wallpaperListener)
        unregisterReceiver(onScreen)
        LockCovering.removeListener(onCovering)
        batterySaver.unregister(this)
        window.destroy()
        StatusBarClock.restore(this)
        PhoneBar.onBare = null
        PhoneBar.lyricsShown(false)
        if (!resting) live.stop()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** A tap or a swipe on the overlay. */
    private fun act(what: OverlayTap) {
        when (what) {
            OverlayTap.Nothing -> Unit
            OverlayTap.Lyrics -> runCatching { startActivity(lyricsScreen()) }
            OverlayTap.PlayPause -> live.playPause()
            OverlayTap.Next -> live.skipNext()
            OverlayTap.Previous -> live.skipPrevious()
            OverlayTap.Size -> OverlaySize.from(prefs).let { size ->
                prefs.edit().putString(OverlaySize.PREF, OverlaySize.entries[(size.ordinal + 1) % OverlaySize.entries.size].name).apply()
            }
            OverlayTap.Hide -> {
                userHidden = true
                hiddenFor = live.track?.key
                update()
                Toast.makeText(this, "Lyrics hidden until the next song", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun lyricsScreen() =
        Intent(this, LyricsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** Shows or hides the window for what plays now, and keeps the notification's buttons true. */
    private fun update() {
        // The battery saver: the player's follower and the lookups stop with the window.
        val rest = SaverRule.Overlay.stopsNow(this, prefs)
        if (rest != resting) {
            resting = rest
            if (rest) {
                main.removeCallbacks(pauseTimeout)
                live.stop()
            } else {
                live.start()
            }
        }
        val track = live.track
        if (userHidden && hiddenFor != track?.key) userHidden = false
        // Paused for a moment (a skip, a seek) it stays; paused for longer, it goes.
        if (live.playing) {
            main.removeCallbacks(pauseTimeout)
            pausedLongEnough = false
        } else if (!pausedLongEnough && !resting) {
            main.removeCallbacks(pauseTimeout)
            main.postDelayed(pauseTimeout, PAUSE_HIDE_MS)
        }
        val hideWhenPaused = prefs.getBoolean(PREF_HIDE_WHEN_PAUSED, true)
        val noLyrics = live.settled && live.lyrics?.lines.isNullOrEmpty()
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        // On the home screen the live wallpaper shows the lyrics already.
        val onWallpaper = WallpaperPresence.visible && prefs.getBoolean(PREF_HIDE_ON_WALLPAPER, true)
        val show = previewing && lyricsResumed && !resting && OverlayStyle.from(prefs) == OverlayStyle.StatusBar ||
            !resting && track != null && !lyricsResumed && !userHidden && !noLyrics && !onWallpaper &&
            !(hideWhenPaused && !live.playing && pausedLongEnough) &&
            !(landscape && prefs.getBoolean(PREF_HIDE_IN_LANDSCAPE, false))
        if (show) {
            if (!window.show() && !Settings.canDrawOverlays(this)) {
                // The permission was taken back: off until it's given again.
                prefs.edit().putBoolean(PREF_ENABLED, false).apply()
                stopSelf()
                return
            }
        } else {
            window.hide()
        }
        val shown = window.isShown
        // The status bar lyrics in the clock's place: hidden while they show, back after.
        if (shown && OverlayStyle.from(prefs) == OverlayStyle.StatusBar && prefs.getBoolean(StatusBarClock.PREF_HIDE, false)) {
            StatusBarClock.hide(this)
        } else {
            StatusBarClock.restore(this)
        }
        PhoneBar.lyricsShown(shown && OverlayStyle.from(prefs) == OverlayStyle.StatusBar)
        val state = when {
            resting -> 2
            shown -> 1
            else -> 0
        }
        if (notificationState != state) {
            notificationState = state
            runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification()) }
        }
    }

    private fun notification() = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.app_glyph)
        .setContentTitle(getString(R.string.lyrics_overlay_title))
        .setContentText(
            getString(
                when {
                    resting -> R.string.battery_saver_resting
                    window.isShown -> R.string.lyrics_overlay_showing
                    else -> R.string.lyrics_overlay_waiting
                },
            ),
        )
        .setContentIntent(
            PendingIntent.getActivity(this, 0, lyricsScreen(), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
        )
        .addAction(R.drawable.app_glyph, getString(if (window.isShown) R.string.lyrics_overlay_hide else R.string.lyrics_overlay_show), action(ACTION_TOGGLE, 1))
        .addAction(
            R.drawable.app_glyph,
            getString(if (prefs.getBoolean(LyricsOverlayWindow.PREF_LOCKED, false)) R.string.lyrics_overlay_unlock else R.string.lyrics_overlay_lock),
            action(ACTION_LOCK, 2),
        )
        .addAction(R.drawable.app_glyph, getString(R.string.background_haptics_stop), action(ACTION_STOP, 3))
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    private fun action(name: String, code: Int) = PendingIntent.getService(
        this, code, Intent(this, LyricsOverlayService::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.lyrics_overlay_title), NotificationManager.IMPORTANCE_MIN).apply {
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    companion object {
        const val PREF_ENABLED = "overlayLyrics"
        const val PREF_HIDE_WHEN_PAUSED = "overlayHideWhenPaused"
        const val PREF_HIDE_IN_LANDSCAPE = "overlayHideInLandscape"
        const val PREF_HIDE_ON_WALLPAPER = "overlayHideOnWallpaper"
        private const val CHANNEL_ID = "lyrics_overlay"
        private const val NOTIFICATION_ID = 4203
        private const val ACTION_STOP = "com.tx24.spicyplayer.overlay.STOP"
        private const val ACTION_TOGGLE = "com.tx24.spicyplayer.overlay.TOGGLE"
        private const val ACTION_LOCK = "com.tx24.spicyplayer.overlay.LOCK"
        /** What the status bar style's own settings are stored under. */
        private const val BAR_KEYS = "overlayBar"
        /** How long the status bar lyrics stay up over the settings after one of theirs changes. */
        private const val PREVIEW_MS = 5_000L
        /** Paused this long, the overlay hides (when Hide when paused is on). */
        private const val PAUSE_HIDE_MS = 2_500L

        fun enabled(context: Context): Boolean =
            context.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean(PREF_ENABLED, false)

        /**
         * Starts it while it's on and allowed to draw over other apps, stops it otherwise; false
         * when it should run but couldn't start.
         */
        fun sync(context: Context): Boolean {
            val intent = Intent(context, LyricsOverlayService::class.java)
            return if (enabled(context) && Settings.canDrawOverlays(context)) {
                runCatching { ContextCompat.startForegroundService(context, intent) }.isSuccess
            } else {
                context.stopService(intent)
                true
            }
        }
    }
}
