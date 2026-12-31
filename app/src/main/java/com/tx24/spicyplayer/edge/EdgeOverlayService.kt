package com.tx24.spicyplayer.edge

import android.app.KeyguardManager
import android.app.Notification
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
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Choreographer
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.runtime.snapshotFlow
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.R
import com.tx24.spicyplayer.aod.AlwaysOnActivity
import com.tx24.spicyplayer.haptics.BatterySaverReceiver
import com.tx24.spicyplayer.playback.BackgroundSession
import com.tx24.spicyplayer.power.PhoneHeat
import com.tx24.spicyplayer.power.SaverRule
import com.tx24.spicyplayer.shade.ShadeCover
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.FrameLimit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The screen edge visualizer over every app, moving to any sound the phone plays: music, videos,
 * games ([EdgeEverywhere]), or to a paired laptop's ([LaptopSound]).
 *
 * It does nothing at all until Android says some app has started playing ([playback]): no window,
 * no timer, no listening. Then it listens ([EdgeSound]), puts its windows up ([EdgeWindows]) once
 * there's something to hear, and takes them down again when it goes quiet ([EdgeShow]). It rests
 * with the screen off, on the lock screen (the wallpaper and the always-on display have their own)
 * and with the battery saver.
 */
@RequiresApi(Build.VERSION_CODES.O)
class EdgeOverlayService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var prefs: SharedPreferences
    private lateinit var audio: AudioManager
    private lateinit var windows: EdgeWindows
    private lateinit var sound: EdgeSound
    private var look = EdgeLook()
    private var frames = FrameLimit.Usual
    private lateinit var show: EdgeShow
    private val stage = EdgeStage()
    private var session: BackgroundSession? = null
    private var hue: FloatArray? = null
    private var hueJob: Job? = null
    /** The battery saver has it off. */
    private var resting = false
    private var screenOn = true
    private var locked = false
    private var drawing = false
    private var lastFrame = 0L
    /** Rises with each new size or way up, so the outline is worked out again. */
    private var screenKey = 0
    /** Some app on this phone is playing. */
    private var playersOn = false
    /** Android says music is on and the volume is up; looked up now and then. */
    private var aloud = false
    private var aloudAt = 0L

    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) = onPlayers(configs)
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> screenOn = false
                Intent.ACTION_SCREEN_ON -> {
                    screenOn = true
                    locked = keyguardUp()
                }
                // The keyguard can still say it's up for a moment after this.
                Intent.ACTION_USER_PRESENT -> locked = false
            }
            update()
        }
    }

    /** While the lock screen is up: word of the unlock can come before word of the screen, and be undone by it. */
    private val lockCheck = object : Runnable {
        override fun run() {
            if (!locked || !screenOn || !show.sounding) return
            if (keyguardUp()) {
                main.postDelayed(this, LOCK_CHECK_MS)
            } else {
                locked = false
                update()
            }
        }
    }

    // Turned round: the configuration changes before the screen's own size and corners do, and
    // from one side to the other it doesn't change at all.
    private val screenTurned = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY && windows.shown && windows.outgrown()) refit()
        }
    }

    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when {
            key == EdgeEverywhere.PREF -> if (!EdgeEverywhere.enabled(this)) stopSelf()
            key == SaverRule.EdgeEverywhere.pref -> onSaver()
            key != null && key.startsWith("edge") -> readLook()
        }
    }
    private val batterySaver = BatterySaverReceiver { onSaver() }

    private val listen = object : Runnable {
        override fun run() {
            if (drawing || aside() || !show.sounding) return
            val now = SystemClock.uptimeMillis()
            if (hearLaptop() == null) hear()
            if (show.wanted(now, refused(), aloud(now))) startDrawing() else main.postDelayed(this, show.waitMs(now))
        }
    }

    private val frame = Choreographer.FrameCallback(::onFrame)

    /** The control centre lies over these windows: all the way down, nobody sees them, and the light waits where it is. */
    private val onCover: () -> Unit = {
        if (drawing && !ShadeCover.covers) {
            Choreographer.getInstance().removeFrameCallback(frame)
            Choreographer.getInstance().postFrameCallback(frame)
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ui", MODE_PRIVATE)
        audio = getSystemService(AudioManager::class.java)
        show = EdgeShow(prefs.getBoolean(PREF_HEARD, false))
        sound = EdgeSound(this).apply { eager = false }
        windows = EdgeWindows(this) { part ->
            with(stage) {
                drawLight(look, hue, show.presence * look.brightness, density, screenKey, { windows.phone }, only = part)
            }
        }
        createChannel()
        readLook()
        screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        locked = keyguardUp()
        resting = SaverRule.EdgeEverywhere.stopsNow(this, prefs)
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        batterySaver.register(this)
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        getSystemService(DisplayManager::class.java).registerDisplayListener(screenTurned, main)
        audio.registerAudioPlaybackCallback(playback, main)
        onPlayers(audio.activePlaybackConfigurations)
        // The always-on display can close onto the home screen with nothing else said.
        scope.launch { snapshotFlow { AlwaysOnActivity.showing }.collect { update() } }
        scope.launch { LaptopSound.sounding.drop(1).collect { onSounding() } }
        ShadeCover.listen(onCover)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, notification())
        if (intent?.action == ACTION_STOP) prefs.edit().putBoolean(EdgeEverywhere.PREF, false).apply()
        if (intent?.action == ACTION_STOP || !EdgeEverywhere.enabled(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ShadeCover.forget(onCover)
        main.removeCallbacksAndMessages(null)
        audio.unregisterAudioPlaybackCallback(playback)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(screenTurned)
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        batterySaver.unregister(this)
        unregisterReceiver(screenReceiver)
        stopDrawing()
        EdgeEverywhere.covering.value = false
        LaptopSound.hold(this, this, false)
        sound.close()
        session?.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // The display's text and picture size can change alone.
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        refit()
    }

    private fun onPlayers(configs: List<AudioPlaybackConfiguration>) {
        // Taps and key clicks aren't worth lighting up for.
        playersOn = configs.any { it.audioAttributes.usage != AudioAttributes.USAGE_ASSISTANCE_SONIFICATION }
        onSounding()
    }

    private fun onSounding() {
        show.sounding(playersOn || LaptopSound.sounding.value, SystemClock.uptimeMillis())
        update()
    }

    private fun onSaver() {
        resting = SaverRule.EdgeEverywhere.stopsNow(this, prefs)
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification()) }
        update()
    }

    private fun readLook() {
        val settings = AppSettings(prefs)
        look = settings.edgeLook()
        frames = settings.edgeFrames
        // The cover's colour only needs following the player when it's used.
        if (look.color == EdgeColor.Cover && session == null) {
            session = BackgroundSession(this).apply {
                onTrack = { track -> track?.cover?.let(::takeHue) }
                start()
            }
        } else if (look.color != EdgeColor.Cover) {
            session?.stop()
            session = null
        }
        refit()
    }

    private fun takeHue(cover: android.graphics.Bitmap) {
        hueJob?.cancel()
        hueJob = scope.launch { hue = withContext(Dispatchers.Default) { runCatching { hueOf(cover) }.getOrNull() } ?: hue }
    }

    private fun refit() {
        screenKey++
        if (windows.shown && !windows.show(look)) stopDrawing()
    }

    private fun keyguardUp(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** Out of the way: nothing may show, whatever plays. */
    private fun aside(): Boolean = resting || !screenOn || locked || AlwaysOnActivity.showing

    private fun refused(): Boolean = !look.sound || sound.refused

    /** Asked of Android only where it matters: while the sound itself can't be heard. */
    private fun aloud(now: Long): Boolean {
        if (show.everHeard && !refused()) return false
        if (now - aloudAt > ALOUD_CHECK_MS) {
            aloudAt = now
            aloud = audio.isMusicActive && audio.getStreamVolume(AudioManager.STREAM_MUSIC) > 0
        }
        return aloud
    }

    private fun update() {
        main.removeCallbacks(listen)
        main.removeCallbacks(lockCheck)
        if (locked && screenOn && show.sounding) main.postDelayed(lockCheck, LOCK_CHECK_MS)
        EdgeEverywhere.covering.value = show.sounding && !aside()
        LaptopSound.hold(this, this, !aside())
        if (aside()) {
            show.cut()
            stopDrawing()
            return
        }
        if (!drawing && show.sounding) main.post(listen)
    }

    /** The laptop's sound as it is now, when that's what it follows and it's playing. */
    private fun hearLaptop(): LaptopLevels? =
        LaptopSound.latest()?.also { show.heard(SystemClock.uptimeMillis(), elsewhere = true) }

    /** Takes in this phone's sound as it is now, or null when there's nothing new to hear. */
    private fun hear(): EdgeSound.Block? {
        if (!look.sound || !playersOn) return null
        val block = sound.latest() ?: return null
        if (!show.everHeard) prefs.edit().putBoolean(PREF_HEARD, true).apply()
        show.heard(block.atMs)
        return block.takeIf { SystemClock.uptimeMillis() - it.atMs < FRESH_MS }
    }

    private fun startDrawing() {
        if (!windows.show(look)) {
            // The permission was taken back: it starts again once it's given.
            if (!Settings.canDrawOverlays(this)) stopSelf()
            return
        }
        drawing = true
        lastFrame = 0L
        sound.eager = true
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun stopDrawing() {
        if (!drawing) return
        drawing = false
        sound.eager = false
        Choreographer.getInstance().removeFrameCallback(frame)
        windows.remove()
    }

    private fun onFrame(now: Long) {
        if (!drawing || ShadeCover.covers) return
        if (lastFrame != 0L && now - lastFrame < ShadeCover.step(PhoneHeat.behind(frames.stepNs))) {
            Choreographer.getInstance().postFrameCallback(frame)
            return
        }
        val dt = if (lastFrame == 0L) 1f / 60f else ((now - lastFrame) / 1e9f).coerceIn(0.001f, 0.1f)
        lastFrame = now
        val at = SystemClock.uptimeMillis()
        val laptop = hearLaptop()
        val block = if (laptop == null) hear() else null
        when {
            laptop != null -> stage.motion.take(laptop.bands, laptop.beats, dt)
            block != null -> stage.motion.hear(block.samples, block.sampleRate, dt)
            show.deaf(at, refused(), aloud(at)) -> stage.motion.follow(at % PULSE_ROUND_MS, PULSE, dt)
            else -> stage.motion.rest(dt)
        }
        stage.step(dt, look)
        val more = !AlwaysOnActivity.showing && show.step(dt, show.wanted(at, refused(), aloud(at)))
        if (!more) {
            show.cut()
            stopDrawing()
            // Still playing, but nothing to hear: it keeps an ear out.
            main.removeCallbacks(listen)
            if (show.sounding) main.postDelayed(listen, show.waitMs(at))
            return
        }
        windows.redraw()
        Choreographer.getInstance().postFrameCallback(frame)
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.edge_everywhere_title), NotificationManager.IMPORTANCE_MIN)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun notification(): Notification = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.app_glyph)
        .setContentTitle(getString(R.string.edge_everywhere_title))
        .setContentText(getString(if (resting) R.string.battery_saver_resting else R.string.edge_everywhere_text))
        .setContentIntent(
            PendingIntent.getActivity(
                this, 0, Intent(this, LyricsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .addAction(
            R.drawable.app_glyph, getString(R.string.background_haptics_stop),
            PendingIntent.getService(
                this, 1, Intent(this, EdgeOverlayService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setShowWhen(false)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .build()

    private companion object {
        /** Android has let this phone's sound be heard at some time. */
        const val PREF_HEARD = "heardPhoneSound"
        const val LOCK_CHECK_MS = 700L
        const val ALOUD_CHECK_MS = 700L
        const val CHANNEL_ID = "edge_everywhere"
        const val NOTIFICATION_ID = 4219
        const val ACTION_STOP = "com.tx24.spicyplayer.edge.STOP"
        /** A block older than this is over: the light settles instead of holding it. */
        const val FRESH_MS = 160L
        /** The pulse it keeps where the sound can't be heard: twice a second. */
        const val PULSE_ROUND_MS = 8_000L
        val PULSE = LongArray(16) { it * 500L }
    }
}
