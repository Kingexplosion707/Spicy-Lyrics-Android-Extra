package com.tx24.spicyplayer.shade.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.database.ContentObserver
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.Settings
import android.text.format.DateFormat
import android.view.HapticFeedbackConstants
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityManager
import android.widget.Toast
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.aod.AodWeather
import com.tx24.spicyplayer.haptics.batterySaverOn
import com.tx24.spicyplayer.platform.Newest
import com.tx24.spicyplayer.playback.BackgroundCanvas
import com.tx24.spicyplayer.playback.LiveLyrics
import com.tx24.spicyplayer.playback.SleepTimerService
import com.tx24.spicyplayer.shade.BarSwipe
import com.tx24.spicyplayer.shade.BarTap
import com.tx24.spicyplayer.shade.BrightnessCurve
import com.tx24.spicyplayer.shade.ClockHours
import com.tx24.spicyplayer.shade.HapticStrength
import com.tx24.spicyplayer.shade.Heading
import com.tx24.spicyplayer.shade.PlayerSize
import com.tx24.spicyplayer.shade.ShadeBackdrop
import com.tx24.spicyplayer.shade.ShadeLayout
import com.tx24.spicyplayer.shade.ShadeCover
import com.tx24.spicyplayer.shade.ShadePart
import com.tx24.spicyplayer.shade.ShadeParts
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.shade.notes.NoteAction
import com.tx24.spicyplayer.shade.notes.NoteSorter
import com.tx24.spicyplayer.shade.notes.ShadeNote
import com.tx24.spicyplayer.shade.tiles.DuoLayout
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.TileLayout
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.ui.HeaderFace
import com.tx24.spicyplayer.shade.ui.PlayerButton
import com.tx24.spicyplayer.shade.ui.PlayerFace
import com.tx24.spicyplayer.shade.ui.QueueSong
import com.tx24.spicyplayer.shade.ui.ShadeActions
import com.tx24.spicyplayer.shade.ui.ShadeHaptic
import com.tx24.spicyplayer.shade.ui.ShadeInsets
import com.tx24.spicyplayer.shade.ui.ShadeModel
import com.tx24.spicyplayer.shade.ui.ShadePage
import com.tx24.spicyplayer.shade.ui.ShadePull
import com.tx24.spicyplayer.shade.ui.VolumeFace
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.SettingsPage
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Opens and closes the control centre and keeps what it shows up to date while it's on screen.
 * Closed, nothing here listens, polls or draws: a pull reads everything afresh. The player alone
 * is followed for [PLAYER_REST_MS] after closing, so opening again soon finds the lyrics ready.
 * Main thread only.
 */
internal class ShadeController(private val service: ShadeService, private val settings: AppSettings) : ShadeActions, ShadePull, TileBoard.Host {
    val model = ShadeModel()
    private val main = Handler(Looper.getMainLooper())
    private val prefs = service.getSharedPreferences("ui", Context.MODE_PRIVATE)
    /** Compose's own dispatcher, for its frame clock. */
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private val audio = service.getSystemService(AudioManager::class.java)
    private val windows = service.getSystemService(WindowManager::class.java)
    val backdrop = ShadeBackdropPicture(service)
    val live = LiveLyrics(service)
    private var liveOn = false
    private val board = TileBoard(service, settings, model, scope, this)
    private val slots = ShadeStage(this, settings)
    private val window = ShadeWindow(service, onBack = ::back, onLeave = ::close) { slots.Panel(this) }

    private val pulled = mutableFloatStateOf(0f)
    override var progress: Float
        get() = pulled.floatValue
        private set(value) {
            pulled.floatValue = value
            // Only a panel that's really there is over anything: what's behind it rests for as long as it says so.
            ShadeCover.at(if (window.shown) value else 0f)
        }
    override var from by mutableFloatStateOf(0.5f)
        private set
    var insets by androidx.compose.runtime.mutableStateOf(ShadeInsets())
        private set

    /** Where the phone is asked things: each is a call to another process, too slow for a frame. */
    private val reader = Dispatchers.IO.limitedParallelism(1)
    /** The same, in order and to the end, even once the service has stopped. */
    private val asker = reader.asExecutor()
    /** Where what a finger sets is handed over, ahead of all that's being read. */
    private val setting = Dispatchers.IO.limitedParallelism(1)
    private val setter = setting.asExecutor()

    private var motion: Job? = null
    private var ticker: Job? = null
    private var closing = false
    /** A finger is on the strip. */
    private var touching = false
    /** Everything the panel shows has been read, or is being, for this opening; and when that began ([getReady]). */
    private var ready = false
    private var readyAt = 0L
    /** When the panel last closed. */
    private var goneAt = -PLAYER_REST_MS

    val isOpen: Boolean get() = window.shown && !closing
    val replaces: Boolean get() = settings.shadeReplace

    val screenWidth: Int get() = bounds().first
    private val density: Float get() = service.resources.displayMetrics.density
    /** How far a finger goes to pull it all the way, px. */
    val travelPx: Float
        get() {
            val tall = bounds().second
            // The notification sheet's lower edge stays by the finger, so it goes nearly the screen's height.
            return (if (model.duo && model.page == ShadePage.Notes) tall * 0.86f else (tall * 0.40f).coerceAtMost(360f * density)) * settings.shadePull / 100f
        }

    private val settingsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || !key.startsWith("shade")) return@OnSharedPreferenceChangeListener
        settings.reload()
        applySettings()
        if (!window.shown) { main.removeCallbacks(rewarm); main.postDelayed(rewarm, REWARM_MS) }
    }
    private val rewarm = Runnable { window.compose() }

    init {
        prefs.registerOnSharedPreferenceChangeListener(settingsChanged)
        applySettings()
    }

    @Suppress("DEPRECATION")
    private fun bounds(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windows.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        else android.graphics.Point().also { windows.defaultDisplay.getRealSize(it) }.let { it.x to it.y }

    /** The status bar's height, px, whether or not it shows right now. */
    fun barHeight(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bar = windows.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            if (bar > 0) return bar
        }
        val id = service.resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id != 0) service.resources.getDimensionPixelSize(id) else (28 * density).roundToInt()
    }

    private fun readInsets() {
        val bottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windows.maximumWindowMetrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom else 0
        insets = ShadeInsets(top = (barHeight() / density).dp, bottom = (bottom / density).dp)
    }

    // ---- Settings and colours --------------------------------------------------------------------

    private fun applySettings() {
        model.layout = settings.shadeLayout
        model.duo = settings.shadeDuo
        val pieces = DuoLayout.parse(settings.shadeDuoTiles)
        if (model.duoTiles != pieces) model.duoTiles = pieces
        model.motion = settings.shadeMotion
        model.parts = ShadeParts.parse(settings.shadeParts)
        model.columns = settings.shadeColumns
        model.tileLabels = settings.shadeTileLabels
        model.bigClock = settings.shadeBigClock
        model.slidersSideBySide = settings.shadeSlidersBeside
        model.playerSize = settings.shadePlayerSize
        model.playerCanvas = settings.shadeCanvas
        val tune = ShadeColors.layout(settings)
        if (model.tune != tune) model.tune = tune
        backdrop.strength = settings.shadeBlur
        val tiles = TileLayout.parse(settings.shadeTiles)
        if (model.tiles != tiles) model.tiles = tiles
        ShadeNoteFeed.keepHistory = settings.shadeHistory
        if (!settings.shadeHistory) ShadeNoteFeed.forgetHistory()
        readInsets()
        restyle()
        if (window.shown) { board.refresh(); readNotes(); songChanged(); readPhone(); stirred() }
    }

    fun configurationChanged() {
        readInsets()
        restyle()
        if (window.shown) board.refresh()
    }

    private var coverAccent: Color? = null

    private fun restyle() {
        val music = model.duo && backdropKind() == ShadeBackdrop.Canvas
        if (model.musicBehind != music) model.musicBehind = music
        val look = ShadeColors.look(service, settings, coverAccent, overMusic = music)
        if (model.look != look) model.look = look
    }

    private val pickedBackdrop: ShadeBackdrop
        get() = if (model.duo) (if (if (model.page == ShadePage.Notes) model.tune.duo.notesMusic else model.tune.duo.controlsMusic) ShadeBackdrop.Canvas else ShadeBackdrop.Blur)
        else settings.shadeBackdrop.takeIf { it != ShadeBackdrop.Auto } ?: when (settings.shadeStyle) {
            ShadeStyle.Spicy -> ShadeBackdrop.Song
            ShadeStyle.Midnight -> ShadeBackdrop.Plain
            else -> ShadeBackdrop.Blur
        }

    /** The song shows behind everything, so it has to be there from the first frame. */
    private val wantsSong: Boolean get() = pickedBackdrop.let { it == ShadeBackdrop.Song || it == ShadeBackdrop.Canvas }

    /** What shows behind the cards, with "By style" and a missing song worked out. */
    fun backdropKind(): ShadeBackdrop = if (wantsSong && live.track?.cover == null) ShadeBackdrop.Blur else pickedBackdrop

    // ---- Pulling, opening, closing ---------------------------------------------------------------

    /** Puts the panel together out of sight, with all it has to show, so the first pull is as quick as the rest. */
    fun warmUp() {
        if (window.exists) return
        board.warmUp()
        readPhone()
        readNotes()
        askWhoListens()
        window.prepare()
    }

    /** A finger landed on the strip, [across] of the way: whatever it turns out to be, all that a pull shows is got ready now, out of sight. */
    fun fingerDown(across: Float) {
        touching = true
        if (model.duo) {
            val page = if ((across < settings.shadeDuoSplit / 100f) != settings.shadeSwapped) ShadePage.Notes else ShadePage.Controls
            // The other one is still on its way out: this one doesn't wait for it.
            if (page != model.page && closing) closeNow()
            if (!window.shown) turnTo(page)
        }
        if (window.shown) return
        getReady()
        window.ready()
        afterFrame(follow)
    }

    /** Has the picture behind the cards made and everything on them read; the main thread only sets it going. */
    private fun getReady() {
        ready = true
        readyAt = SystemClock.uptimeMillis()
        if (wantsSong) { main.removeCallbacks(restPlayer); startPlayer() }
        when (backdropKind()) {
            ShadeBackdrop.Blur -> backdrop.takeScreen()
            ShadeBackdrop.Plain -> backdrop.clear()
            else -> backdrop.useCover(live.track?.cover)
        }
        readPhone()
        board.refresh()
        ShadeNoteFeed.onChanged = { main.post(notesSoon) }
        readNotes()
        askWhoListens()
        restyle()
    }

    /** The player takes the main thread a moment, so it waits its turn behind the first frame. */
    private val follow = Runnable { if (touching && ready) { main.removeCallbacks(restPlayer); startPlayer() } }

    private fun afterFrame(then: Runnable) { window.view?.postOnAnimation { main.post(then) } ?: main.post(then) }

    /** Which of the two panels comes: each has its own look and picture behind it. */
    private fun turnTo(page: ShadePage) {
        if (model.page == page) return
        model.page = page
        ready = false
        restyle()
    }

    /**
     * Whether an accessibility service besides this one is on: a screen reader, or anything else
     * that may want to know what the panel says. This one counts as such for Android, so Compose
     * would keep describing the whole panel, at every step of a scroll, to a service that never asks.
     */
    var heard by androidx.compose.runtime.mutableStateOf(true)
        private set

    private fun askWhoListens() {
        scope.launch {
            heard = withContext(reader) {
                runCatching {
                    service.getSystemService(AccessibilityManager::class.java).getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
                        .any { it.resolveInfo?.serviceInfo?.packageName != service.packageName }
                }.getOrDefault(true)
            }
        }
    }

    fun fingerLeft() {
        touching = false
        if (window.shown) return
        window.rest()
        ready = false
        ShadeNoteFeed.onChanged = null
        backdrop.clear()
        // Only a tap on the bar, long after the panel was last open, is no reason to keep following the player.
        val again = SystemClock.uptimeMillis() - goneAt < PLAYER_REST_MS
        if (liveOn) { main.removeCallbacks(restPlayer); main.postDelayed(restPlayer, if (again) PLAYER_REST_MS else TAP_REST_MS) }
    }

    fun pullStart(across: Float) {
        from = across
        if (!model.duo && model.layout == ShadeLayout.Split) model.page = if ((across < 0.5f) != settings.shadeSwapped) ShadePage.Notes else ShadePage.Controls
        motion?.cancel()
        appear()
    }

    /** The finger may still be pulling at a panel that closed under it, as the screen went off. */
    fun pullTo(value: Float) { if (window.shown) progress = value }

    fun pullEnd(opens: Boolean, speed: Float) {
        touching = false
        // The screen went off, or something came up over it, mid-pull.
        if (!window.shown) return
        if (opens) { haptic(ShadeHaptic.Edge); settleOpen(speed / travelPx) } else settleClosed(speed / travelPx)
    }

    /** Opens it without a finger: in place of the phone's own shade, or from the app's settings. With two panels, or two pages, [page] says which. */
    fun open(page: ShadePage = ShadePage.Notes) {
        if (isOpen) return
        if (!window.shown && (model.duo || model.layout == ShadeLayout.Split)) turnTo(page)
        appear()
        settleOpen(0f)
    }

    private fun appear() {
        closing = false
        if (window.shown) return
        if (!ready) getReady()
        main.removeCallbacks(restPlayer)
        model.open = true
        window.show()
        // The rest waits its turn behind the first frame, so the panel is under the finger at once.
        afterFrame(arrive)
    }

    private val arrive = Runnable { if (window.shown) arrived() }

    /** What it shows is followed for as long as it's on screen. */
    private fun arrived() {
        startPlayer()
        // The finger may have rested on the strip a while.
        if (SystemClock.uptimeMillis() - readyAt > FRESH_MS) readPhone()
        board.opened()
        watchPhone(true)
        findCanvas()
        ticker = scope.launch {
            launch {
                while (true) {
                    // The clock turns as each minute, or each second, begins.
                    val beat = if (settings.shadeSeconds) 1_000L else 60_000L
                    delay(beat - System.currentTimeMillis() % beat)
                    model.header = model.header.copy(time = timeNow())
                }
            }
            if (AodWeather.enabled(service)) runCatching { AodWeather.refreshIfStale(service) }
            while (true) {
                // The phone announces nearly all of this; what it doesn't (the minutes left of a timer) waits no longer than this.
                delay(TICK_MS)
                readHeader()
                board.refresh()
            }
        }
    }

    /** A spring's stiffness goes with the square of its speed. */
    private val quickness: Float get() = (settings.shadeSpeed / 100f).let { it * it }

    private fun settleOpen(velocity: Float) {
        closing = false
        stirred()
        motion?.cancel()
        motion = scope.launch {
            // Touches count as soon as it's let go, not once it has stopped moving.
            window.settle()
            animate(progress, 1f, velocity, spring(dampingRatio = (1f - 0.18f * settings.shadeBounce / 100f).coerceAtLeast(0.5f), stiffness = 360f * quickness)) { value, _ -> progress = value }
        }
    }

    private fun settleClosed(velocity: Float, then: () -> Unit = {}) {
        closing = true
        motion?.cancel()
        window.letGo()
        motion = scope.launch {
            animate(progress, 0f, velocity.coerceAtMost(0f), spring(dampingRatio = 1f, stiffness = 520f * quickness, visibilityThreshold = 0.004f)) { value, _ -> progress = value.coerceAtLeast(0f) }
            gone()
            then()
        }
    }

    override fun close() { if (window.shown && !closing) settleClosed(0f) }

    override fun closeThen(then: () -> Unit) {
        if (!window.shown) then() else settleClosed(0f) { main.postDelayed(then, SCREEN_CLEAR_MS) }
    }

    /** At once, with nothing to see: the screen went off, or something came up that it mustn't cover. */
    fun closeNow() {
        if (!window.shown) return
        motion?.cancel()
        gone()
    }

    private fun gone() {
        progress = 0f
        held = false
        typing = false
        main.removeCallbacks(alone)
        closing = false
        ready = false
        goneAt = SystemClock.uptimeMillis()
        main.removeCallbacks(arrive)
        ticker?.cancel()
        ShadeNoteFeed.onChanged = null
        watchPhone(false)
        flushDismissed()
        board.closed()
        model.closed()
        model.open = false
        window.hide()
        backdrop.clear()
        live.unpinPlayer()
        main.postDelayed(restPlayer, PLAYER_REST_MS)
    }

    /** Left alone this long, it closes by itself, where that's set. */
    private val alone = Runnable { if (window.shown && !model.editing && !typing) close() }
    private var typing = false

    private fun stirred() {
        main.removeCallbacks(alone)
        if (settings.shadeAutoClose > 0 && window.shown) main.postDelayed(alone, settings.shadeAutoClose * 1_000L)
    }

    override fun touched() { if (settings.shadeAutoClose > 0) stirred() }

    private fun back() {
        when {
            model.sheet != null -> model.sheet = null
            model.editing -> model.editing = false
            else -> close()
        }
    }

    /** The finger on the panel has it part of the way up. */
    private var held = false

    override fun drag(px: Float): Boolean {
        if (!window.shown || closing) return false
        if (!held) { pushed = 0f; push.start(0f) }
        held = true
        motion?.cancel()
        pushed -= px
        push.to(pushed)
        progress = (progress - px / (travelPx * 1.25f)).coerceIn(0f, 1f)
        return true
    }

    // A touch Android takes away never says how fast it was going; the panel still goes one way or the other.
    private val letGo = Runnable { if (held) release(0f) }

    override fun fingersLeft() {
        if (!held) return
        main.removeCallbacks(letGo)
        main.postDelayed(letGo, 80)
    }

    override fun release(velocity: Float): Boolean {
        held = false
        if (!window.shown || closing) return false
        return released(push.speed(velocity))
    }

    /** How far the finger on the open panel has gone, down being positive, and which way it's going. */
    private var pushed = 0f
    private val push = Heading(6f * density)

    private fun released(velocity: Float): Boolean {
        val speed = velocity / travelPx
        if (velocity < -500f * density || (progress < 0.80f && velocity < 300f * density)) settleClosed(speed) else settleOpen(speed)
        return true
    }

    fun destroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(settingsChanged)
        if (window.shown) gone()
        main.removeCallbacksAndMessages(null)
        scope.cancel()
        stopPlayer()
        window.destroy()
        backdrop.destroy()
        ShadeNoteFeed.keepHistory = false
        ShadeNoteFeed.forgetHistory()
    }

    // ---- The status bar's own gestures -----------------------------------------------------------

    private var swipeFrom = 0f

    /** A sideways swipe along the bar, [by] of the screen's width so far. */
    fun barSwipe(by: Float, start: Boolean, done: Boolean) {
        when (settings.shadeBarSwipe) {
            BarSwipe.Off -> Unit
            BarSwipe.Brightness -> {
                if (start) swipeFrom = readBrightness()
                brightness((swipeFrom + by * 1.2f * settings.shadeBarSwipeSpeed / 100f).coerceIn(0f, 1f), done)
            }
            BarSwipe.Volume -> {
                val a = audio ?: return
                if (start) swipeFrom = a.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / a.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                setVolume(AudioManager.STREAM_MUSIC, (swipeFrom + by * 1.2f * settings.shadeBarSwipeSpeed / 100f).coerceIn(0f, 1f), AudioManager.FLAG_SHOW_UI)
            }
            BarSwipe.Song -> if (done && kotlin.math.abs(by) > 0.16f) {
                haptic(ShadeHaptic.Tap)
                withPlayer { if (by < 0) live.skipNext() else live.skipPrevious() }
            }
        }
    }

    fun barTap(what: BarTap) {
        if (what == BarTap.Off) return
        haptic(ShadeHaptic.Long)
        when (what) {
            BarTap.Off -> Unit
            BarTap.Lock -> lock()
            BarTap.Lyrics -> openLyrics()
            BarTap.PlayPause -> withPlayer { live.playPause() }
            BarTap.NextSong -> withPlayer { live.skipNext() }
            BarTap.PreviousSong -> withPlayer { live.skipPrevious() }
            BarTap.Mute -> runCatching { audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI) }
            BarTap.Nearby -> board.press(TileId.Nearby)
            BarTap.Sound -> board.press(TileId.Sound)
            BarTap.DoNotDisturb -> board.press(TileId.DoNotDisturb)
            BarTap.Rotation -> board.press(TileId.AutoRotate)
            BarTap.DarkTheme -> board.press(TileId.DarkTheme)
            BarTap.ControlCentre -> open(ShadePage.Controls)
            BarTap.Notifications -> open(ShadePage.Notes)
            BarTap.PhonePanel -> service.openPhoneShade()
            BarTap.PowerMenu -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            BarTap.Flashlight -> board.toggleFlashlight()
            BarTap.Screenshot -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
        }
    }

    // ---- The player ------------------------------------------------------------------------------

    private val restPlayer = Runnable { stopPlayer() }

    private fun startPlayer() {
        // Mostly read a moment ago, as the finger landed.
        if (liveOn) { if (SystemClock.uptimeMillis() - songReadAt > FRESH_MS) songChanged(); return }
        liveOn = true
        live.onChange = ::songChanged
        live.start()
        songChanged()
    }

    private fun stopPlayer() {
        if (!liveOn) return
        liveOn = false
        live.onChange = {}
        live.stop()
        canvasKey = null
        canvasUrl = null
    }

    /** For a gesture on the bar with the panel closed: follows the player just for that. */
    private fun withPlayer(act: () -> Unit) {
        main.removeCallbacks(restPlayer)
        startPlayer()
        main.postDelayed({ act() }, if (live.track == null) 250 else 0)
        if (!window.shown) main.postDelayed(restPlayer, PLAYER_REST_MS)
    }

    private var songReadAt = 0L
    private var songKey: String? = null
    private var coverOf: android.graphics.Bitmap? = null

    private fun songChanged() {
        songReadAt = SystemClock.uptimeMillis()
        // One that's only paused can stay out of the way, but never goes from under a finger.
        val track = live.track?.takeIf { live.playing || settings.shadePaused || (window.shown && model.player != null) }
        if (track == null) {
            model.player = null
            model.canvasShowing = false
        } else {
            val actions = live.actions
            val like = actions.firstOrNull { it.says(LIKE) }
            val mode = actions.firstOrNull { it.says(SHUFFLE) } ?: actions.firstOrNull { it.says(REPEAT) }
            model.player = PlayerFace(
                title = track.title, artist = track.artist, app = live.playerPackage?.let { ShadeNoteFeed.appName(service, it) }.orEmpty(),
                playing = live.playing, durationMs = track.durationMs,
                hasLyrics = live.lyrics != null,
                like = like?.let { PlayerButton(it.action, it.name.toString(), icon(it.icon)) },
                mode = mode?.let { PlayerButton(it.action, it.name.toString(), icon(it.icon)) },
                output = output, players = players, player = playerAt,
            )
            askAround()
        }
        if (track?.cover !== coverOf) {
            coverOf = track?.cover
            coverAccent = track?.cover?.let(ShadeColors::ofCover)
            model.songColour = coverAccent
            restyle()
            if ((window.shown || ready) && backdropKind().let { it == ShadeBackdrop.Song || it == ShadeBackdrop.Canvas }) backdrop.useCover(track?.cover)
        }
        if (track?.key != songKey) {
            songKey = track?.key
            model.canvasShowing = false
        }
        if (window.shown) findCanvas()
    }

    private fun android.media.session.PlaybackState.CustomAction.says(words: List<String>): Boolean {
        val said = "$action $name".lowercase(Locale.ROOT)
        return words.any { it in said }
    }

    // Around the song, as last read: how many players there are and which one it is, and where the sound goes.
    private var players = 1
    private var playerAt = 0
    private var output: String? = null
    private val aroundReads = Newest(asker)

    /** Reads those, and what the player has next: each asks other apps, so it's done behind what's shown, once for a burst of changes. */
    private fun askAround() {
        val ask = live.around()
        aroundReads.send {
            val around = ask()
            val queue = around.queue.asSequence().map { QueueSong(it.queueId, it.description.title?.toString().orEmpty(), it.description.subtitle?.toString().orEmpty()) }
                .take(QUEUE).filter { it.title.isNotBlank() }.toList()
            val out = SoundOutput.name(audio)
            main.post {
                players = around.players.coerceAtLeast(1)
                playerAt = around.player.coerceAtLeast(0)
                output = out
                model.player = model.player?.copy(players = players, player = playerAt, output = out)
                if (model.player != null) model.queue = queue
            }
        }
    }

    /** The players' own pictures for their buttons, by app and id; one that isn't there yet, or can't be had, is null. */
    private val buttonIcons = HashMap<Pair<String, Int>, androidx.compose.ui.graphics.ImageBitmap?>()

    private fun icon(id: Int): androidx.compose.ui.graphics.ImageBitmap? {
        val which = (live.playerPackage ?: return null) to id
        if (which !in buttonIcons) {
            buttonIcons[which] = null
            // Opening another app's resources takes a while the first time.
            asker.execute {
                val icon = runCatching {
                    val res = service.packageManager.getResourcesForApplication(which.first)
                    androidx.core.content.res.ResourcesCompat.getDrawable(res, id, null)?.toBitmap(72, 72)?.asImageBitmap()
                }.getOrNull() ?: return@execute
                main.post { buttonIcons[which] = icon; if (model.player != null) songChanged() }
            }
        }
        return buttonIcons[which]
    }

    /** The song's Canvas, once found; what draws it reads this. */
    var canvasUrl by androidx.compose.runtime.mutableStateOf<String?>(null)
        private set
    private var canvasKey: String? = null
    private var canvasJob: Job? = null
    val movingPictures: Boolean get() = !settings.lowPerformance && !batterySaverOn(service)

    private fun findCanvas() {
        val track = live.track
        if (track == null || (!settings.shadeCanvas && settings.shadeBackdrop != ShadeBackdrop.Canvas && !model.musicBehind) || !movingPictures) {
            canvasJob?.cancel()
            canvasUrl = null
            canvasKey = null
            return
        }
        if (track.key == canvasKey) return
        canvasKey = track.key
        canvasUrl = null
        canvasJob?.cancel()
        canvasJob = scope.launch {
            repeat(BackgroundCanvas.MAX_TRIES) {
                val found = BackgroundCanvas.find(service, track)
                if (found.url != null) canvasUrl = found.url
                if (!found.worthAnotherTry) return@launch
                delay(BackgroundCanvas.RETRY_MS)
            }
        }
    }

    fun canvasFailed() { canvasUrl = null; model.canvasShowing = false }

    override fun playPause() = live.playPause()
    override fun next() = live.skipNext()
    override fun previous() = live.skipPrevious()
    override fun seek(positionMs: Long) = live.seekTo(positionMs)
    override fun playerButton(button: PlayerButton) { live.sendCustomAction(button.action); main.postDelayed(::songChanged, 500); main.postDelayed(::songChanged, 1_300) }
    override fun switchPlayer(by: Int) { haptic(ShadeHaptic.Tick); live.switchPlayer(by); main.postDelayed(::songChanged, 80) }
    override fun playFromQueue(song: QueueSong) = live.playQueueItem(song.id)
    override fun resizePlayer(size: PlayerSize) { settings.shadePlayerSize = size }
    override fun openPlayer() {
        val screen = live.sessionActivity
        val player = live.playerPackage
        val opened = screen != null && runCatching { screen.send(service, 0, null, null, null, null, launchOptions()) }.isSuccess
        if (opened) close() else board.open(player?.let { service.packageManager.getLaunchIntentForPackage(it) })
    }
    override fun openLyrics() = board.open(Intent(service, LyricsActivity::class.java))

    private fun launchOptions(): android.os.Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        @Suppress("DEPRECATION")
        return android.app.ActivityOptions.makeBasic()
            .setPendingIntentBackgroundActivityStartMode(android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle()
    }

    override fun outputs() {
        val shown = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && runCatching { MediaRouter2.getInstance(service).showSystemOutputSwitcher() }.getOrDefault(false)
        if (shown) close()
        else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) board.open(Intent(Settings.Panel.ACTION_VOLUME), Intent(Settings.ACTION_SOUND_SETTINGS))
    }

    private val outputReads = Newest(asker)

    /** Headphones put on or taken off while it's open. */
    private val outputsChanged = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = readOutput()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = readOutput()
    }

    private fun readOutput() = outputReads.send {
        val now = SoundOutput.name(audio)
        main.post {
            if (now == output) return@post
            output = now
            model.player = model.player?.copy(output = now)
            // The Bluetooth tile says its name too.
            board.changed()
        }
    }

    // ---- Header, brightness, sound ---------------------------------------------------------------

    /** The clock, battery, sliders and volumes, asked of the phone off the main thread. */
    private fun readPhone() {
        scope.launch {
            readHeader()
            val turn = volumeTurn
            // Read behind whatever a finger has just set, so it's in there.
            val sound = withContext(setting) { soundNow() }
            if (SystemClock.uptimeMillis() > brightnessHeldUntil) model.brightness = sound.brightness
            model.autoBrightness = sound.auto
            // Set again meanwhile: what was read is already old.
            if (sound.volumes.isNotEmpty() && turn == volumeTurn) { model.volumes = sound.volumes; model.volume = sound.volumes.first().level }
        }
    }

    /** The clock is read again at the end: it may have turned meanwhile. */
    private suspend fun readHeader() { model.header = withContext(reader) { headerNow() }.copy(time = timeNow()) }

    private fun headerNow(): HeaderFace {
        val now = Date()
        val battery = service.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.let { it.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / it.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1) } ?: 100
        val charging = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        val locale = Locale.getDefault()
        val alarm = service.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.triggerTime?.takeIf { it - now.time < DAY_MS }
        val weather = if (AodWeather.enabled(service)) AodWeather.load(service)?.let {
            val degrees = if (AodWeather.fahrenheit(service)) it.temperatureC * 9 / 5 + 32 else it.temperatureC
            "${degrees.roundToInt()}°"
        } else null
        return HeaderFace(
            date = DateFormat.format(DateFormat.getBestDateTimePattern(locale, "EEEMMMd"), now).toString(),
            alarm = alarm?.let { DateFormat.getTimeFormat(service).format(Date(it)) },
            weather = weather,
            battery = level, charging = charging, batteryNote = batteryNote(charging, level),
        )
    }

    /** Without AM or PM: it's large, and the day says the rest. */
    private fun timeNow(): String {
        val whole = when (settings.shadeClockHours) { ClockHours.Phone -> DateFormat.is24HourFormat(service); ClockHours.H12 -> false; ClockHours.H24 -> true }
        return DateFormat.format((if (whole) "HH:mm" else "h:mm") + if (settings.shadeSeconds) ":ss" else "", Date()).toString()
    }

    private fun batteryNote(charging: Boolean, level: Int): String? {
        if (charging) {
            if (level >= 100) return "Full"
            val left = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) service.getSystemService(BatteryManager::class.java)?.computeChargeTimeRemaining() ?: -1 else -1
            return if (left > 0) "Full in ${span(left)}" else "Charging"
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return service.getSystemService(PowerManager::class.java)?.batteryDischargePrediction?.toMillis()?.takeIf { it > 0 }?.let { "${span(it)} left" }
    }

    private fun span(ms: Long): String {
        val minutes = ms / 60_000
        return if (minutes < 60) "$minutes min" else if (minutes < 36 * 60) "${(minutes + 30) / 60} h" else "${(minutes + 720) / 1440} days"
    }

    private fun readBrightness(): Float = BrightnessCurve.slider(Settings.System.getInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128))

    private var brightnessHeldUntil = 0L

    private class Sound(val brightness: Float, val auto: Boolean, val volumes: List<VolumeFace>)

    private fun soundNow() = Sound(
        readBrightness(),
        Settings.System.getInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == 1,
        audio?.let { a ->
            STREAMS.map { (stream, label) ->
                val most = a.getStreamMaxVolume(stream)
                VolumeFace(stream, label, if (most > 0) a.getStreamVolume(stream).toFloat() / most else 0f)
            }
        }.orEmpty(),
    )

    private var lastLevel = -1

    override fun brightness(level: Float, done: Boolean) {
        brightnessHeldUntil = SystemClock.uptimeMillis() + 700
        model.brightness = level
        val stored = BrightnessCurve.level(level)
        if (stored == lastLevel && !done) return
        lastLevel = stored
        brightnessTo.send {
            if (board.canWriteSystem()) runCatching { Settings.System.putInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS, stored) }
            // A command for each step would trail the finger; the last one is what counts.
            else if (done) {
                if (ShadeShell.ready) scope.launch { ShadeShell.run("settings", "put", "system", Settings.System.SCREEN_BRIGHTNESS, "$stored") }
                else main.post { board.askWriteSystem() }
            }
        }
    }

    private val brightnessTo = Newest(setter)
    private val volumeTo = HashMap<Int, Newest>()
    /** Goes up with every volume a finger sets. */
    private var volumeTurn = 0

    override fun toggleAutoBrightness() {
        val on = !model.autoBrightness
        haptic(if (on) ShadeHaptic.On else ShadeHaptic.Off)
        if (board.canWriteSystem()) runCatching { Settings.System.putInt(service.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, if (on) 1 else 0) }
        else if (ShadeShell.ready) scope.launch { ShadeShell.run("settings", "put", "system", Settings.System.SCREEN_BRIGHTNESS_MODE, if (on) "1" else "0") }
        else return board.askWriteSystem()
        model.autoBrightness = on
    }

    override fun volume(level: Float, done: Boolean) { model.volume = level; setVolume(AudioManager.STREAM_MUSIC, level) }

    override fun volumeOf(id: Int, level: Float) {
        model.volumes = model.volumes.map { if (it.id == id) it.copy(level = level) else it }
        if (id == AudioManager.STREAM_MUSIC) model.volume = level
        setVolume(id, level)
    }

    private fun setVolume(stream: Int, level: Float, flags: Int = 0) {
        val a = audio ?: return
        volumeTurn++
        volumeTo.getOrPut(stream) { Newest(setter) }.send {
            val next = (level * a.getStreamMaxVolume(stream)).roundToInt()
            if (next != a.getStreamVolume(stream)) runCatching { a.setStreamVolume(stream, next, flags) }
        }
    }

    private val phoneChanged = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            main.removeCallbacks(rereadPhone)
            main.postDelayed(rereadPhone, 60)
            if (uri?.pathSegments?.firstOrNull() != "secure") return
            // A switch kept among Android's secure settings: some of those only the shell may read.
            board.changed()
            if (uri.lastPathSegment == Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) askWhoListens()
        }
    }
    private val rereadPhone = Runnable { if (window.shown) { if (SystemClock.uptimeMillis() > brightnessHeldUntil) readPhone(); board.refresh() } }

    /** Settings changing while it's open (the volume keys, another app) show at once. */
    private fun watchPhone(on: Boolean) = asker.execute {
        val resolver = service.contentResolver
        if (on) {
            resolver.registerContentObserver(Settings.System.CONTENT_URI, true, phoneChanged)
            resolver.registerContentObserver(Settings.Secure.CONTENT_URI, true, phoneChanged)
            resolver.registerContentObserver(Settings.Global.CONTENT_URI, true, phoneChanged)
            audio?.registerAudioDeviceCallback(outputsChanged, main)
            val said = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply { addAction(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED) }
            ContextCompat.registerReceiver(service, phoneSays, said, ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            resolver.unregisterContentObserver(phoneChanged)
            audio?.unregisterAudioDeviceCallback(outputsChanged)
            runCatching { service.unregisterReceiver(phoneSays) }
        }
    }

    /** The battery and the next alarm, for the top row. */
    private val phoneSays = object : BroadcastReceiver() {
        // The battery's last word comes along as the listening begins, and has been read already.
        override fun onReceive(context: Context?, intent: Intent?) { if (!isInitialStickyBroadcast) scope.launch { readHeader() } }
    }

    // ---- Notifications ---------------------------------------------------------------------------

    /** Swiped away here but still able to come back, until [flushDismissed]; with when each was posted. */
    private val leaving = LinkedHashMap<String, Long>()
    /** Cleared for good a moment ago: kept out of the list while Android catches up. */
    private val cleared = HashMap<String, Long>()
    private var notesJob: Job? = null
    private val notesSoon = Runnable { if (window.shown || ready) readNotes() }
    var art: Map<String, ShadeNoteFeed.Art> = emptyMap()
        private set

    private fun readNotes() {
        notesJob?.cancel()
        notesJob = scope.launch {
            val withMedia = !model.shown(ShadePart.Player)
            val before = art
            val read = withContext(Dispatchers.IO) {
                ShadeNoteFeed.read(service, withMedia, before)?.also { (notes, _) ->
                    notes.forEach { ShadeNoteFeed.appIcon(service, it.pkg); if (settings.shadeNoteTint) ShadeNoteFeed.appColour(service, it.pkg) }
                }
            }
            model.notesAllowed = read != null
            val (notes, pictures) = read ?: (emptyList<ShadeNote>() to emptyMap())
            art = pictures
            allNotes = notes
            // One gone from the phone by itself needs no undoing, and one its app has sent again since is news.
            val posted = notes.associate { it.key to it.postedAtMs }
            leaving.entries.removeAll { (key, at) -> (posted[key] ?: Long.MAX_VALUE) > at }
            cleared.entries.removeAll { (key, at) -> (posted[key] ?: Long.MAX_VALUE) > at }
            sortNotes()
            model.history = ShadeNoteFeed.history()
        }
    }

    private var allNotes: List<ShadeNote> = emptyList()

    private fun rules() = NoteSorter.Rules(names(settings.shadePinned), names(settings.shadeQuiet))
    private fun names(stored: String) = stored.split(',').filter { it.isNotBlank() }.toSet()

    private fun sortNotes() {
        val rules = rules()
        model.pinned = rules.pinned
        model.quieted = rules.quiet
        val sections = NoteSorter.sort(NoteSorter.without(allNotes, leaving.keys + cleared.keys), settings.shadeNoteOrder, rules)
        model.sections = sections
        // The last of that kind has gone: the next one doesn't come up alone.
        if (model.only != null && sections.none { it.kind == model.only }) model.only = null
    }

    override fun openNote(note: ShadeNote) { if (ShadeNoteFeed.open(service, note.key)) close() else say("This one doesn't open anything") }

    override fun noteAction(note: ShadeNote, action: NoteAction, reply: String?) {
        val opens = ShadeNoteFeed.act(service, note.key, action.index, reply)
        if (opens == true) close()
        if (opens == null) say("${note.app} didn't take that")
        else if (reply != null) say("Sent")
        main.postDelayed(notesSoon, 400)
    }

    override fun dismiss(notes: List<ShadeNote>) {
        val going = notes.filter { it.clearable }
        if (going.isEmpty()) return
        going.forEach { leaving[it.key] = it.postedAtMs }
        sortNotes()
        model.undo = if (leaving.size == 1) "Cleared" else "Cleared ${leaving.size}"
        main.removeCallbacks(flush)
        main.postDelayed(flush, UNDO_MS)
    }

    override fun clearAll() = dismiss(model.clearable())

    override fun undoDismiss() {
        main.removeCallbacks(flush)
        leaving.clear()
        model.undo = null
        sortNotes()
    }

    private val flush = Runnable { flushDismissed() }

    /** Really clears what was swiped away: after the undo has run out, or as the panel closes. */
    private fun flushDismissed() {
        main.removeCallbacks(flush)
        model.undo = null
        if (leaving.isEmpty()) return
        cleared += leaving
        ShadeNoteFeed.cancel(leaving.toMap())
        leaving.clear()
        main.removeCallbacks(settled)
        main.postDelayed(settled, CLEARED_MS)
    }

    /** Whatever Android wouldn't clear comes back into the list, instead of being hidden while it's still there. */
    private val settled = Runnable { cleared.clear(); if (window.shown) readNotes() }

    override fun snooze(note: ShadeNote, minutes: Int) {
        ShadeNoteFeed.snooze(note.key, minutes)
        say(if (minutes < 60) "Back in $minutes minutes" else if (minutes < 120) "Back in an hour" else if (minutes < 24 * 60) "Back in ${minutes / 60} hours" else "Back tomorrow")
    }

    override fun pinApp(pkg: String) {
        val now = names(settings.shadePinned)
        val on = pkg !in now
        settings.shadePinned = (if (on) now + pkg else now - pkg).joinToString(",")
        say("${ShadeNoteFeed.appName(service, pkg)} ${if (on) "stays on top" else "is back in its place"}")
        sortNotes()
    }

    override fun quietApp(pkg: String) {
        val now = names(settings.shadeQuiet)
        val on = pkg !in now
        settings.shadeQuiet = (if (on) now + pkg else now - pkg).joinToString(",")
        say("${ShadeNoteFeed.appName(service, pkg)} ${if (on) "goes with the quiet ones here" else "is back with the rest"}")
        sortNotes()
    }

    override fun noteSettings(note: ShadeNote) = board.open(ShadeNoteFeed.settings(service, note), Intent(Settings.ACTION_SETTINGS))
    override fun allowNotes() = board.open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))

    override fun copy(text: String) {
        val clip = ClipData.newPlainText("Code", text)
        // Keeps the keyboard's clipboard preview from showing it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        service.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
        say("Code copied")
    }

    private var messagePress: (() -> Unit)? = null
    private val hush = Runnable { model.message = null; model.messageButton = null; messagePress = null }

    override fun say(line: String, button: String?, press: (() -> Unit)?) {
        // A gesture on the status bar, or an answer that came once it had closed: there's no panel to say it in.
        if (!window.shown) return Toast.makeText(service, line, Toast.LENGTH_LONG).show()
        model.message = line
        model.messageButton = button.takeIf { press != null }
        messagePress = press
        main.removeCallbacks(hush)
        main.postDelayed(hush, if (button != null || line.length > 60) SAY_LONG_MS else SAY_MS)
    }

    override fun pressMessage() {
        val press = messagePress
        main.removeCallbacks(hush)
        hush.run()
        press?.invoke()
    }

    override fun typing(on: Boolean) { typing = on; window.typing(on) }

    // ---- Everything else -------------------------------------------------------------------------

    override fun tapTile(place: TilePlace) {
        main.removeCallbacks(hush)
        hush.run()
        board.tap(place)
        // Long enough to see it switch; not from under a sheet it opened, or a line it has to say.
        if (settings.shadeCloseTile) main.postDelayed({ if (model.sheet == null && model.message == null) close() }, CLOSE_AFTER_TILE_MS)
    }
    override fun holdTile(place: TilePlace) = board.hold(place)
    override fun saveTiles(tiles: List<TilePlace>) {
        model.tiles = tiles
        settings.shadeTiles = TileLayout.store(tiles)
        board.refresh()
    }
    override fun saveDuo(tiles: List<TilePlace>) {
        model.duoTiles = tiles
        settings.shadeDuoTiles = TileLayout.store(tiles)
        board.refresh()
    }
    override fun loadStore() { scope.launch { board.loadForeign() } }
    override fun loadApps() { scope.launch { board.loadApps() } }
    override suspend fun appIcon(pkg: String) = board.appIcon(pkg)
    override fun flashlightStrength(level: Float) = board.flashlightStrength(level)
    override fun startTimer(minutes: Int) = board.startTimer(minutes)
    override fun sleepTimer(minutes: Int) { SleepTimerService.start(service, minutes); main.postDelayed({ board.refresh() }, 300); say(if (minutes == 0) "The music stops when this song ends" else "The music stops in $minutes min") }

    private var awakeUntil: Long? = null
    override val keepingAwake: Boolean get() = awakeUntil != null
    override val keepAwakeLeft: String?
        get() = awakeUntil?.let { if (it == Long.MAX_VALUE) "Until you stop it" else "${((it - SystemClock.elapsedRealtime()) / 60_000 + 1).coerceAtLeast(1)} min left" }
    private val sleepAgain = Runnable { keepAwake(null) }

    override fun keepAwake(minutes: Int) { keepAwake(minutes as Int?); board.refresh() }

    /** Keeps the screen on for [minutes] (0 until it's stopped), or stops doing so with null. */
    override fun keepAwake(minutes: Int?) {
        main.removeCallbacks(sleepAgain)
        awakeUntil = when (minutes) {
            null -> null
            0 -> Long.MAX_VALUE
            else -> SystemClock.elapsedRealtime() + minutes * 60_000L
        }
        if (minutes != null && minutes > 0) main.postDelayed(sleepAgain, minutes * 60_000L)
        service.awakeChanged()
    }

    override fun openClock() = board.open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
    override fun openCalendar() = board.open(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath("${System.currentTimeMillis()}").build()))
    override fun openBattery() = board.open(Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
    override fun openSettings() = board.open(Intent(Settings.ACTION_SETTINGS))
    override fun openOwnSettings() = board.page(SettingsPage.Shade)
    override fun openSystemPanel() = service.openPhoneShade()
    override fun power() = closeThen { service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG) }
    override fun lock() = closeThen { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN) }

    override fun haptic(kind: ShadeHaptic) {
        if (!settings.shadeHaptics) return
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        val feel = when (kind) {
            ShadeHaptic.Tick -> if (modern) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
            ShadeHaptic.Tap -> HapticFeedbackConstants.VIRTUAL_KEY
            ShadeHaptic.On -> if (modern) HapticFeedbackConstants.TOGGLE_ON else HapticFeedbackConstants.VIRTUAL_KEY
            ShadeHaptic.Off -> if (modern) HapticFeedbackConstants.TOGGLE_OFF else HapticFeedbackConstants.VIRTUAL_KEY
            ShadeHaptic.Long -> HapticFeedbackConstants.LONG_PRESS
            ShadeHaptic.Edge -> if (modern) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.CLOCK_TICK
        }
        when (settings.shadeHapticStrength) {
            HapticStrength.Normal -> window.view?.performHapticFeedback(feel)
            HapticStrength.Light -> window.view?.performHapticFeedback(if (modern) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK)
            HapticStrength.Strong -> strong(kind)
        }
    }

    /** Stronger than a view's own feedback goes. */
    private fun strong(kind: ShadeHaptic) {
        val motor = service.getSystemService(Vibrator::class.java) ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        motor.vibrate(VibrationEffect.createPredefined(if (kind == ShadeHaptic.Tick) VibrationEffect.EFFECT_CLICK else VibrationEffect.EFFECT_HEAVY_CLICK))
    }

    private companion object {
        const val TICK_MS = 15_000L
        /** What was read this lately needs no reading again. */
        const val FRESH_MS = 600L
        /** Its settings have been left alone this long before the closed panel follows them. */
        const val REWARM_MS = 800L
        const val PLAYER_REST_MS = 120_000L
        const val TAP_REST_MS = 10_000L
        const val UNDO_MS = 4_000L
        const val SAY_MS = 3_200L
        const val CLOSE_AFTER_TILE_MS = 700L
        const val SAY_LONG_MS = 7_000L
        /** Android has taken a cleared notification off its own list by then, or won't. */
        const val CLEARED_MS = 2_500L
        /** The last frame of the panel is off the screen this long after it's hidden. */
        const val SCREEN_CLEAR_MS = 160L
        const val DAY_MS = 24 * 60 * 60_000L
        const val QUEUE = 30
        val LIKE = listOf("like", "heart", "favorite", "favourite", "save", "thumb")
        val SHUFFLE = listOf("shuffle")
        val REPEAT = listOf("repeat")
        val STREAMS = listOf(
            AudioManager.STREAM_MUSIC to "Media", AudioManager.STREAM_RING to "Ring", AudioManager.STREAM_NOTIFICATION to "Notifications",
            AudioManager.STREAM_ALARM to "Alarm", AudioManager.STREAM_VOICE_CALL to "Call",
        )
    }
}
