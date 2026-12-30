package com.tx24.spicyplayer.shade.lock

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.HapticFeedbackConstants
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.os.HandlerCompat
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.aod.AlwaysOnActivity
import com.tx24.spicyplayer.aod.AodFingerprint
import com.tx24.spicyplayer.aod.AodWeather
import com.tx24.spicyplayer.haptics.batterySaverOn
import com.tx24.spicyplayer.playback.BackgroundCanvas
import com.tx24.spicyplayer.playback.LiveLyrics
import com.tx24.spicyplayer.shade.Heading
import com.tx24.spicyplayer.shade.QuietNotes
import com.tx24.spicyplayer.shade.notes.NoteAction
import com.tx24.spicyplayer.shade.notes.NoteKind
import com.tx24.spicyplayer.shade.notes.NoteSorter
import com.tx24.spicyplayer.shade.notes.ShadeNote
import com.tx24.spicyplayer.shade.system.PhoneHeader
import com.tx24.spicyplayer.shade.system.ShadeBackdropPicture
import com.tx24.spicyplayer.shade.system.ShadeColors
import com.tx24.spicyplayer.shade.system.ShadeNoteFeed
import com.tx24.spicyplayer.shade.system.ShadeService
import com.tx24.spicyplayer.shade.tiles.TileFace
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.ui.PlayerButton
import com.tx24.spicyplayer.shade.ui.PlayerFace
import com.tx24.spicyplayer.shade.ui.ShadeActions
import com.tx24.spicyplayer.shade.ui.ShadeHaptic
import com.tx24.spicyplayer.shade.ui.ShadeInsets
import com.tx24.spicyplayer.shade.ui.ShadeModel
import com.tx24.spicyplayer.shade.ui.ShadePage
import com.tx24.spicyplayer.shade.ui.ShadePull
import com.tx24.spicyplayer.ui.settings.AppSettings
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
 * The notifications of the two-panel control centre as the phone's lock screen: a window over
 * Android's own ([LockWindow]), which stays up, and locked, under it. Android asks for the PIN and
 * reads the finger and the face as ever; this only shows, and gets out of the way: for anything
 * else that comes up over the lock screen, for the app's always-on display, and the moment the
 * phone is unlocked. What decides that is [LockRules].
 *
 * With the screen off nothing here runs or draws. Main thread only, but for [look].
 */
internal class LockStand(private val service: ShadeService, private val settings: AppSettings) : ShadeActions, ShadePull {
    val model = ShadeModel().apply { duo = true; page = ShadePage.Notes; musicBehind = true }
    val live = LiveLyrics(service)
    val backdrop = ShadeBackdropPicture(service)
    /** Not held back by frames waiting to be drawn: with the phone busy drawing, it would hear of the screen, a call or the Emergency dialer seconds late. */
    private val main: Handler = HandlerCompat.createAsync(Looper.getMainLooper())
    private val prefs = service.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + AndroidUiDispatcher.Main)
    private val keyguard = service.getSystemService(KeyguardManager::class.java)
    private val displays = service.getSystemService(DisplayManager::class.java)
    private val windows = service.getSystemService(WindowManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val audio = service.getSystemService(AudioManager::class.java)
    private val header = PhoneHeader(service, settings)
    private val stage = LockStage(this, settings)
    private val window = LockWindow(service, onOutside = ::touchedThrough, onTopPull = ::pulledFromTop) { stage.Panel() }
    private val guard = LockGuard(service) { ShadeService.noteCrash(service) }
    /** Where Android is asked things: each is a call to another process. */
    private val asker = Dispatchers.IO.limitedParallelism(1)
    private val asks = asker.asExecutor()
    /** Whether the phone is still locked, which mustn't wait for a slow look at what's over the lock screen. */
    private val locks = Dispatchers.IO.limitedParallelism(1).asExecutor()

    private var facts = LockFacts(on = true)
        set(value) { if (field != value) { field = value; settle() } }

    /** What's on the panel is there: 0 black, 1 all of it. Read while drawing. */
    var shown by mutableFloatStateOf(0f)
        private set
    /** Everything of it, going as the phone unlocks. */
    var there by mutableFloatStateOf(1f)
        private set
    /** How far a finger has pushed it up, in parts of what unlocks. */
    var lift by mutableFloatStateOf(0f)
        private set
    var insets by mutableStateOf(ShadeInsets())
        private set
    /** The fingerprint sensor, px, where touches go through to Android's lock screen. */
    var sensor by mutableStateOf<AodFingerprint.Area?>(null)
        private set
    /** Unlocked already, by a face say, with Android's lock screen still up. */
    var open by mutableStateOf(false)
        private set
    private var motion: Job? = null
    private var ticker: Job? = null

    override val progress: Float get() = 1f

    // ---- When it's up ------------------------------------------------------------------------------

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> wentOff()
                Intent.ACTION_SCREEN_ON -> cameOn()
                Intent.ACTION_USER_PRESENT -> lookSoon(0)
                Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED -> readHeader()
                VOLUME_CHANGED -> volumeChanged(intent)
            }
        }
    }

    private val display = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY) return
            val now = light()
            if (now == facts.light) return
            if (now == ScreenLight.On) cameOn() else facts = facts.copy(light = now)
        }
    }

    private val settingsChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || !(key.startsWith("shade") || key.startsWith("lockPanel") || key.startsWith("aodFingerprint"))) return@OnSharedPreferenceChangeListener
        main.removeCallbacks(resettle)
        main.postDelayed(resettle, 200)
    }
    private val resettle = Runnable { settings.reload(); applySettings() }

    fun start() {
        facts = facts.copy(light = light())
        applySettings()
        prefs.registerOnSharedPreferenceChangeListener(settingsChanged)
        displays?.registerDisplayListener(display, main)
        ContextCompat.registerReceiver(
            service, screen,
            IntentFilter().apply {
                listOf(
                    Intent.ACTION_SCREEN_OFF, Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT,
                    Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED, VOLUME_CHANGED,
                ).forEach(::addAction)
            },
            null, main, ContextCompat.RECEIVER_EXPORTED,
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ringing = AudioManager.OnModeChangedListener { lookSoon(0) }.also { audio?.addOnModeChangedListener({ task -> main.post(task) }, it) }
        main.postDelayed({ if (!ended) { readHeader(); window.prepare(); place() } }, WARM_UP_MS)
        lookSoon(0)
        running = this
    }

    private var ended = false
    /** A call starts to ring before its screen is up. */
    private var ringing: AudioManager.OnModeChangedListener? = null

    fun end() {
        ended = true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) ringing?.let { audio?.removeOnModeChangedListener(it) }
        ringing = null
        if (running === this) running = null
        prefs.unregisterOnSharedPreferenceChangeListener(settingsChanged)
        displays?.unregisterDisplayListener(display)
        runCatching { service.unregisterReceiver(screen) }
        stopTorch()
        main.removeCallbacksAndMessages(null)
        LockCovering.on = false
        rest()
        scope.cancel()
        stopPlayer()
        window.destroy()
        backdrop.destroy()
        guard.end()
    }

    /**
     * On only counts while the phone is awake: asleep, Android lights the screen for its own
     * always-on display and for a notification coming in there, and on the way off for a moment.
     */
    private fun light(): ScreenLight = when (displays?.getDisplay(Display.DEFAULT_DISPLAY)?.state) {
        Display.STATE_OFF, Display.STATE_UNKNOWN, null -> ScreenLight.Off
        Display.STATE_ON, Display.STATE_VR ->
            if (power?.isInteractive != false) ScreenLight.On
            else if (turnedOff && SystemClock.uptimeMillis() - offAt >= GOING_OFF_MS) ScreenLight.Dozing else ScreenLight.Off
        else -> ScreenLight.Dozing
    }

    private val relight = Runnable { val now = light(); if (now != ScreenLight.On) facts = facts.copy(light = now) }
    private var offAt = 0L

    /**
     * The screen is going off: what's on the panel goes at once, and black stays until it's off, so
     * Android's lock screen isn't seen on the way. The phone may lock now, or in a few seconds.
     * Not [told] of it yet, it's still on its way off, however long that takes.
     */
    private fun wentOff(told: Boolean = true) {
        // Told late: it's back on already.
        if (power?.isInteractive == true) {
            if (model.open) { hideNotes(); readNotes() }
            return lookSoon(0)
        }
        since = SystemClock.uptimeMillis()
        rest()
        motion?.cancel()
        shown = 0f
        lift = 0f
        there = 1f
        turnedOff = told
        offAt = since
        unlockedAt = 0L
        open = false
        main.removeCallbacks(relight)
        main.postDelayed(relight, GOING_OFF_MS + 20)
        // Android's PIN screen, and its own panel, go with the screen.
        facts = facts.copy(light = light().takeIf { it != ScreenLight.On } ?: ScreenLight.Off, aside = false)
        for (ms in LOCKS_BY) main.postDelayed(relook, ms)
    }

    /** Off as far as the phone is concerned, though the display may still say it's on for a moment. */
    private var turnedOff = false
    private val relook = Runnable { look() }

    /** The screen came on: black first, and what's on the panel once it's known that nothing else is over the lock screen. */
    private fun cameOn() {
        if (!turnedOff && facts.light == ScreenLight.On) return
        if (light() != ScreenLight.On) return
        turnedOff = false
        since = SystemClock.uptimeMillis()
        main.removeCallbacks(relook)
        // It may have locked a while after it went off.
        facts = facts.copy(light = ScreenLight.On, locked = keyguard?.isKeyguardLocked == true)
        look()
        pollLock()
    }

    /** When the screen last came on or went off, or a finger went to the sensor: the lock is asked after more often just then. */
    @Volatile private var since = 0L

    /** Nothing tells an app that the phone has been unlocked before the lock screen has gone; so it's asked. */
    private val poll = Runnable { pollLock() }

    private fun pollLock() {
        main.removeCallbacks(poll)
        if (facts.light != ScreenLight.On || window.stance != LockStance.Shown) return
        locks.execute {
            val locked = keyguard?.isKeyguardLocked == true
            val opened = locked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1 && !keyguard.isDeviceLocked
            main.post {
                if (ended) return@post
                if (opened != open) { open = opened; hideNotes(); readNotes() }
                // By the finger: Android is on its way out, and tells of that only once it has gone.
                if (opened && !facts.aside && SystemClock.uptimeMillis() - throughAt < FINGER_MS) { throughAt = 0L; stepAside() }
                if (!locked) { wentThrough(); facts = facts.copy(locked = false) }
                else main.postDelayed(poll, if (SystemClock.uptimeMillis() - since < SOON_MS) OFTEN_MS else SELDOM_MS)
            }
        }
    }

    private fun lookSoon(ms: Long = LOOK_MS) {
        main.removeCallbacks(relook)
        main.postDelayed(relook, ms)
    }

    private var lookWaits = false
    private val changedLook = Runnable { lookWaits = false; look() }

    private var emergencyAt = Long.MIN_VALUE / 2

    /** A window came or went. */
    fun windowsChanged(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.packageName?.toString() == service.packageName) return
        if (!facts.locked && facts.light != ScreenLight.On) return
        // An emergency call waits for nothing, not even a look.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && facts.locked && event.className?.contains("Emergency") == true) {
            emergencyAt = SystemClock.uptimeMillis()
            facts = facts.copy(covered = true)
            main.postDelayed(relook, EMERGENCY_MS + 50)
        }
        // A screen of an app's: looked at now. Of the rest there can be many a second, and one look soon does for all.
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) look()
        if (lookWaits) return
        lookWaits = true
        main.postDelayed(changedLook, (lookedAt + LOOK_EVERY_MS - SystemClock.uptimeMillis()).coerceAtLeast(LOOK_MS))
    }

    /** What the last look found over the lock screen, for the log: never whose or what's on it. */
    @Volatile private var coveredBy: String? = null
    private var looking = false
    private var lookAgain = false
    private var lookedAt = 0L
    /**
     * When it was unlocked. Android goes on calling itself locked while its lock screen is on its
     * way out, and a look begun before doesn't know of it at all.
     */
    private var unlockedAt = 0L

    private fun wentThrough() {
        unlockedAt = SystemClock.uptimeMillis()
        main.postDelayed(relook, GOING_AWAY_MS + 50)
    }

    private val goingAway: Boolean get() = unlockedAt != 0L && SystemClock.uptimeMillis() - unlockedAt < GOING_AWAY_MS

    /** What's over the lock screen, asked behind the main thread. One at a time: looks asked for meanwhile come down to one more after it. */
    private fun look() {
        if (looking) { lookAgain = true; return }
        looking = true
        val began = SystemClock.uptimeMillis()
        // The PIN screen and Android's own panel come up only after a touch on the sensor, or once this is out of the way.
        val may = facts.aside || began - since < SOON_MS
        asks.execute {
            val found = runCatching {
                val locked = keyguard?.isKeyguardLocked == true
                val seen = if (locked) runCatching { service.windows }.getOrDefault(emptyList()) else emptyList()
                if (locked && prefs.getBoolean("probe", false)) probe(seen)
                val told = seen.map(::seen)
                val covered = locked && (LockRules.covered(told) || seen.isEmpty() && service.keptOut || audio?.mode == AudioManager.MODE_RINGTONE)
                coveredBy = if (covered) LockRules.coveredBy(told)?.name ?: "a call or another app's cover" else null
                Triple(locked, covered, locked && lockScreenBusy(seen, may))
            }
            main.post {
                looking = false
                lookedAt = SystemClock.uptimeMillis()
                if (lookedAt - began > 80) android.util.Log.i("LockLog", "a look took ${lookedAt - began} ms")
                if (ended) return@post
                // Android's list of windows can be a moment behind the emergency call it told of.
                val emergency = SystemClock.uptimeMillis() - emergencyAt < EMERGENCY_MS
                found.onSuccess { (locked, covered, asking) -> looked(locked && !goingAway && unlockedAt < began, covered || emergency, asking) }
                if (lookAgain) { lookAgain = false; look() }
            }
        }
    }

    private fun looked(locked: Boolean, covered: Boolean, busy: Boolean) {
        // The power button locks the phone a moment before Android tells that the screen is going off: nothing comes up on it then, only to be seen again as it comes on.
        if (facts.light == ScreenLight.On && power?.isInteractive == false) wentOff(told = false)
        // Never black on a screen that's on, should Android not have told of that.
        if (facts.light != ScreenLight.On && light() == ScreenLight.On) { turnedOff = false; facts = facts.copy(light = ScreenLight.On, locked = locked) }
        // With the screen off nothing is over the lock screen to be seen: an app still listed is the one there before it locked.
        var next = facts.copy(locked = locked, covered = covered && facts.light == ScreenLight.On)
        // Android's own panel or PIN screen, which a touch on the sensor's place can bring up too.
        if (busy) { sawBusy = true; next = next.copy(aside = true) }
        else if (next.aside && !unlocking && (sawBusy || SystemClock.uptimeMillis() - asideAt > ASIDE_MS)) next = next.copy(aside = false)
        if (!locked) next = next.copy(aside = false)
        facts = next
        // Black until now: nothing else is there, so it comes up.
        if (window.stance == LockStance.Shown && !model.open) arrive()
        if (next.aside) main.postDelayed(relook, ASIDE_LOOK_MS)
    }

    private val size = Rect()

    private fun seen(w: AccessibilityWindowInfo): LockRules.Seen {
        val app = w.type == AccessibilityWindowInfo.TYPE_APPLICATION
        w.getBoundsInScreen(size)
        val large = size.height() > service.resources.displayMetrics.heightPixels * 0.4f
        return LockRules.Seen(
            kind = when (w.type) {
                AccessibilityWindowInfo.TYPE_APPLICATION -> LockRules.Kind.App
                AccessibilityWindowInfo.TYPE_INPUT_METHOD -> LockRules.Kind.Keyboard
                AccessibilityWindowInfo.TYPE_SYSTEM -> LockRules.Kind.System
                else -> LockRules.Kind.Other
            },
            own = app && LockRules.ours(title(w), ourTitles) { runCatching { w.root?.packageName == service.packageName }.getOrDefault(false) },
            focused = w.isFocused, large = large,
            lockScreen = !app && w.isFocused && large && isLockScreen(w),
        )
    }

    private var probed = ""
    private fun probe(all: List<AccessibilityWindowInfo>) {
        val r = Rect()
        val said = all.joinToString("\n") { w ->
            w.getBoundsInScreen(r)
            val root = runCatching { w.root }.getOrNull()
            val ids = mutableListOf<String>()
            if (w.type == AccessibilityWindowInfo.TYPE_SYSTEM && root != null) {
                val queue = ArrayDeque(listOf(root)); var n = 0
                while (queue.isNotEmpty() && n++ < 60) { val it = queue.removeFirst(); it.viewIdResourceName?.let { id -> ids += id.substringAfter('/') + if (it.isVisibleToUser) "" else "-" }; for (i in 0 until it.childCount) it.getChild(i)?.let(queue::add) }
            }
            "  win id=${w.id} type=${w.type} layer=${w.layer} focus=${w.isFocused} active=${w.isActive} $r title=${w.title} root=${root?.packageName} lock=${lockScreen.id} has=${root?.let { q -> LOCK_VIEWS.filter { id -> q.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/$id").isNotEmpty() } }} ids=$ids"
        }
        if (said != probed) { probed = said; said.lines().forEach { android.util.Log.i("LockLog", it) } }
    }

    /** Android's lock screen among its windows. [asker]'s only. */
    private val lockScreen = LockScreenWindow()

    private var oldLock = -1
    private fun isLockScreen(w: AccessibilityWindowInfo): Boolean {
        val root by lazy(LazyThreadSafetyMode.NONE) { rootOf(w) }
        // What build 293 did, to see it fail.
        if (prefs.getBoolean("oldLock", false)) {
            if (w.id == oldLock) return true
            val top = root ?: return oldLock == -1
            val it = top.packageName == SYSTEM_UI && LOCK_VIEWS.any { id -> top.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/$id").isNotEmpty() }
            if (it) oldLock = w.id
            return it
        }
        return lockScreen.isIt(
            window = w.id,
            title = title(w),
            root = { root?.takeIf { it.packageName == SYSTEM_UI }?.let(::name) },
            marks = { root?.let { it.packageName == SYSTEM_UI && LOCK_VIEWS.any { id -> it.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/$id").isNotEmpty() } } == true },
            justOn = SystemClock.uptimeMillis() - since < JUST_ON_MS,
        )
    }

    private fun title(w: AccessibilityWindowInfo): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) w.title?.toString() else null

    /** What this app's own screens are called. */
    private val ourTitles: Set<String> by lazy {
        val all = service.packageManager
        runCatching {
            val info = all.getPackageInfo(service.packageName, PackageManager.GET_ACTIVITIES)
            info.activities.orEmpty().mapTo(mutableSetOf(service.applicationInfo.loadLabel(all).toString())) { it.loadLabel(all).toString() }
        }.getOrDefault(emptySet())
    }

    /** What's in a window, with a good deal of what's below asked for in the same go. */
    private fun rootOf(w: AccessibilityWindowInfo): AccessibilityNodeInfo? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) w.getRoot(AccessibilityNodeInfo.FLAG_PREFETCH_DESCENDANTS_BREADTH_FIRST) else w.root
    }.getOrNull()

    private fun name(node: AccessibilityNodeInfo): String? = node.viewIdResourceName?.substringAfterLast('/')

    /** Whether Android's lock screen is asking for the PIN, or has its own panel down. Looked into only when it [may]: that takes a while. */
    private fun lockScreenBusy(all: List<AccessibilityWindowInfo>, may: Boolean): Boolean {
        val w = all.firstOrNull { it.id == lockScreen.id } ?: return false
        if (w.id == sceneId && !may) return false
        val root = rootOf(w) ?: return false
        if (name(root) == SCENE_ROOT) { sceneId = w.id; return may && sceneBusy(root) }
        return BUSY_VIEWS.any { id -> root.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/$id").any { it.isVisibleToUser } }
    }

    /** The lock screen's window, once it's known that Android draws all of it itself. */
    @Volatile private var sceneId = LockScreenWindow.NONE

    private fun sceneBusy(root: AccessibilityNodeInfo): Boolean {
        val next = ArrayDeque(listOf(root))
        var asked = 0
        while (next.isNotEmpty() && asked++ < SCENE_MOST) {
            val node = next.removeFirst()
            if (node !== root && !node.isVisibleToUser) continue
            val name = name(node)
            if (LockRules.busy(name)) return true
            if (!LockRules.usual(name)) for (i in 0 until node.childCount) runCatching { node.getChild(i) }.getOrNull()?.let(next::add)
        }
        return false
    }

    private fun settle() {
        val before = window.stance
        val next = LockRules.stance(facts)
        android.util.Log.i("LockLog", "$before -> $next $facts")
        if (next != before) Log.i(TAG, "$before -> $next: locked=${facts.locked} light=${facts.light} covered=${facts.covered}${if (facts.covered) " by $coveredBy" else ""} aside=${facts.aside} coming=${facts.coming} alwaysOn=${facts.alwaysOn}")
        guard.up = next == LockStance.Shown || next == LockStance.Dark
        LockCovering.on = next != LockStance.Gone && next != LockStance.Clear
        if (next == before && !leaving) return
        if (next == LockStance.Gone) return leave()
        if (leaving) { leaving = false; motion?.cancel(); shown = if (model.open) 1f else 0f; lift = 0f }
        there = 1f
        if (before == LockStance.Gone) place()
        if (before != LockStance.Shown && !model.open) { shown = 0f; lift = 0f }
        window.take(next, softly = facts.alwaysOn && facts.light == ScreenLight.On)
        if (next == LockStance.Shown) pollLock() else rest()
    }

    /** What's on the panel comes in, out of the black. */
    private fun arrive() {
        if (model.open || leaving) return
        model.open = true
        lift = 0f
        ShadeNoteFeed.onChanged = notesTold
        startPlayer()
        readHeader()
        hideNotes()
        readNotes()
        startTorch()
        backdropNow()
        ticker = scope.launch {
            if (AodWeather.enabled(service)) runCatching { AodWeather.refreshIfStale(service) }
            while (true) {
                // On the minute, and in between now and then for the battery.
                delay(minOf(if (settings.shadeSeconds) 1_000 - System.currentTimeMillis() % 1_000 else 60_000 - System.currentTimeMillis() % 60_000 + 20, HEADER_MS))
                model.header = withContext(asker) { header.now() }
            }
        }
        motion?.cancel()
        motion = scope.launch { animate(shown, 1f, animationSpec = tween(ARRIVE_MS)) { value, _ -> shown = value } }
    }

    /** Everything that ticks, plays or listens stops; the song is followed a while longer, so coming back finds it. */
    private fun rest() {
        if (!model.open) return
        model.open = false
        ticker?.cancel()
        flushDismissed()
        if (ShadeNoteFeed.onChanged === notesTold) ShadeNoteFeed.onChanged = null
        model.closed()
        stopTorch()
        main.removeCallbacks(restPlayer)
        main.postDelayed(restPlayer, PLAYER_REST_MS)
    }

    private var leaving = false

    /** Out of the way: with a short fade where it was to be seen, so what's under it doesn't jump out. */
    private fun leave() {
        if (leaving) return
        // Nothing but black, or not even that: there's nothing to fade.
        if (window.stance != LockStance.Shown || !model.open) { motion?.cancel(); gone(); return }
        leaving = true
        window.letGo()
        val quick = facts.covered || facts.alwaysOn
        motion?.cancel()
        motion = scope.launch {
            animate(there, 0f, animationSpec = tween(if (quick) 90 else LEAVE_MS)) { value, _ -> there = value }
            if (!leaving) return@launch
            leaving = false
            gone()
        }
    }

    /** Clear, and black again in what's drawn there: that's what comes up first the next time. */
    private fun gone() {
        rest()
        window.take(LockStance.Gone)
        there = 1f
        shown = 0f
        lift = 0f
    }

    // ---- The app's always-on display ---------------------------------------------------------------

    /**
     * The always-on display is coming up ([up]), is there ([drawn]), or has gone; that's told in the
     * frame in which it goes, so nothing shows between them.
     */
    fun alwaysOn(up: Boolean, drawn: Boolean = false) {
        if (up) {
            if (facts.alwaysOn) return
            if (!drawn) facts = facts.copy(coming = true)
            // The lock screen Android draws itself is still fading out then: black until it has.
            else if (sceneId != LockScreenWindow.NONE && facts.coming) { main.removeCallbacks(uncover); main.postDelayed(uncover, SCENE_FADES_MS) }
            else uncover.run()
            return
        }
        main.removeCallbacks(uncover)
        if (!facts.alwaysOn && !facts.coming) return
        if (facts.light == ScreenLight.On) since = SystemClock.uptimeMillis()
        val next = facts.copy(coming = false, alwaysOn = false)
        // It was over the lock screen itself until now, so nothing else was.
        facts = next.copy(light = light(), locked = keyguard?.isKeyguardLocked == true, covered = false)
        if (window.stance == LockStance.Shown) arrive()
    }

    private val uncover = Runnable { if (!facts.alwaysOn) facts = facts.copy(coming = false, alwaysOn = true) }

    /** Something came up over the always-on display, or it's going anyway: what it was is looked at before the panel is back. */
    fun alwaysOnCovered() {
        if (!facts.alwaysOn && !facts.coming) return
        main.removeCallbacks(uncover)
        facts = facts.copy(coming = false, alwaysOn = false, covered = true)
        lookSoon()
    }

    // ---- Unlocking ---------------------------------------------------------------------------------

    private var unlocking = false
    private var then: ((Context) -> Unit)? = null
    private var asideAt = 0L
    private var sawBusy = false

    /** Has Android ask for the PIN, finger or face, and does [act] once it's unlocked. */
    private fun unlock(act: ((Context) -> Unit)? = null) {
        if (unlocking) return
        then = act
        unlocking = true
        val opened = runCatching {
            service.startActivity(Intent(service, UnlockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS))
        }.isSuccess
        motion?.cancel()
        motion = scope.launch { animate(lift, 1f, animationSpec = spring(stiffness = 900f)) { value, _ -> lift = value } }
        // Should Android not have it: its own lock screen, which a swipe unlocks.
        main.postDelayed(gaveUp, if (opened) UNLOCK_WAIT_MS else 0)
    }

    private val gaveUp = Runnable { if (unlocking) stepAside(); unlocking = false }

    private fun stepAside() {
        asideAt = SystemClock.uptimeMillis()
        sawBusy = false
        facts = facts.copy(aside = true)
        main.postDelayed(relook, ASIDE_LOOK_MS)
    }

    /** [UnlockActivity] is on screen, with Android's question over it. */
    fun asking() {
        main.removeCallbacks(gaveUp)
        stepAside()
    }

    /** What to do now that it's unlocked, or null when it isn't, with the panel back up first. */
    fun answered(unlocked: Boolean): ((Context) -> Unit)? {
        main.removeCallbacks(gaveUp)
        unlocking = false
        if (unlocked) wentThrough()
        val act = then.takeIf { unlocked }
        then = null
        facts = if (unlocked) facts.copy(locked = false, aside = false) else facts.copy(aside = false, locked = keyguard?.isKeyguardLocked == true, light = light())
        if (!unlocked && window.stance == LockStance.Shown) { arrive(); if (lift > 0f) settleBack() }
        return act
    }

    private var throughAt = 0L

    /** The finger is on the sensor, or on something of Android's under the hole there. */
    private fun touchedThrough() {
        since = SystemClock.uptimeMillis()
        throughAt = since
        pollLock()
        for (ms in THROUGH_LOOKS) main.postDelayed(relook, ms)
    }

    /** Android's quick settings, as a pull does on its own lock screen, and under the same rules. */
    private fun pulledFromTop() {
        haptic(ShadeHaptic.Edge)
        stepAside()
        main.postDelayed({ service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS) }, LEAVE_MS.toLong())
    }

    private val push = Heading(6f * density)
    private var pushed = 0f
    private var held = false
    private val density: Float get() = service.resources.displayMetrics.density

    override fun drag(px: Float): Boolean {
        if (unlocking || !model.open) return false
        if (!held) { held = true; pushed = 0f; push.start(0f) }
        motion?.cancel()
        shown = 1f
        pushed += px
        push.to(-pushed)
        lift = (pushed / (UNLOCK_DP * density)).coerceIn(0f, 1f)
        return lift > 0f
    }

    override fun release(velocity: Float): Boolean {
        if (!held) return false
        held = false
        val speed = push.speed(velocity)
        if (lift >= 0.6f && speed < 300f * density || lift > 0.1f && speed < -500f * density) { haptic(ShadeHaptic.Edge); unlock() } else settleBack()
        return true
    }

    override fun fingersLeft() { if (held) main.postDelayed({ if (held) release(0f) }, 80) }

    private fun settleBack() {
        motion?.cancel()
        motion = scope.launch { animate(lift, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 420f)) { value, _ -> lift = value.coerceAtLeast(0f) } }
    }

    // ---- Settings, sizes, what's behind ------------------------------------------------------------

    private var accent: Color? = null

    private fun applySettings() {
        val tune = ShadeColors.layout(settings)
        // What was cleared doesn't show on a locked phone, and nothing there leads to it.
        val calm = tune.copy(foot = false, closeOnTap = false, duo = tune.duo.copy(corners = settings.lockPanelCorners))
        if (model.tune != calm) model.tune = calm
        model.motion = settings.shadeMotion
        backdrop.strength = settings.shadeBlur
        restyle()
        place()
        if (model.open) { readNotes(); songChanged(); backdropNow(); findCanvas() }
    }

    private fun restyle() {
        // White words, whatever the phone's theme: there's always a picture or black behind them.
        val look = ShadeColors.look(service, settings, accent, overMusic = true, glass = true)
        if (model.look != look) model.look = look
    }

    /** The screen's edges, and the fingerprint sensor's place. */
    private fun place() {
        val bounds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windows.maximumWindowMetrics.bounds
        else @Suppress("DEPRECATION") Rect().also { r -> android.graphics.Point().also { windows.defaultDisplay.getRealSize(it) }.let { r.set(0, 0, it.x, it.y) } }
        var top = 0
        var bottom = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windows.maximumWindowMetrics.windowInsets.let {
            top = it.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            bottom = it.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars()).bottom
        }
        if (top == 0) top = (28 * density).roundToInt()
        window.topEdge = top * 3 / 2
        insets = ShadeInsets(top = (top / density).dp, bottom = (bottom / density).dp)
        // Without a way to let touches through, the sensor is a swipe up away, on Android's own screen.
        val under = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && bounds.height() > bounds.width() && AodFingerprint.usable(service)
        sensor = if (!under) null else AodFingerprint.area(service, displays?.getDisplay(Display.DEFAULT_DISPLAY), bounds.width(), bounds.height())
        window.hole = sensor?.let { Rect((it.x - it.radius).toInt(), (it.y - it.radius).toInt(), (it.x + it.radius).toInt(), (it.y + it.radius).toInt()) }
    }

    fun configurationChanged() { place(); restyle(); if (model.open) backdropNow() }

    /** The picture kept whole, for behind everything; the song's is only ever drawn blurred. */
    var picture by mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null)
        private set
    /** The song is behind it now. */
    var songBehind by mutableStateOf(false)
        private set
    private var pictureOf: Any? = null

    private fun backdropNow() {
        val back = settings.lockPanelBack
        val cover = live.track?.cover?.takeIf { back == LockBack.Auto && model.player != null }
        songBehind = cover != null
        if (cover != null) {
            if (pictureOf === cover) return
            pictureOf = cover
            backdrop.useCover(cover)
            return
        }
        val wanted: Any = if (back == LockBack.Black) LockBack.Black else "picture ${prefs.getLong(LockPicture.STAMP, 0L)} $back"
        if (pictureOf == wanted) return
        pictureOf = wanted
        if (back == LockBack.Black) { picture = null; backdrop.clear(); return }
        scope.launch {
            val found = withContext(asker) { LockPicture.load(service, whole = back != LockBack.Colours) }
            if (pictureOf != wanted) return@launch
            picture = found?.first
            backdrop.useCover(found?.second)
        }
    }

    // ---- The clock, the song, the notifications ----------------------------------------------------

    private fun readHeader() { scope.launch { model.header = withContext(asker) { header.now() } } }

    private var liveOn = false
    private val restPlayer = Runnable { stopPlayer() }

    private fun startPlayer() {
        main.removeCallbacks(restPlayer)
        if (!liveOn) {
            liveOn = true
            live.onChange = ::songChanged
            live.start()
        }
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

    private var coverOf: android.graphics.Bitmap? = null

    private fun songChanged() {
        val track = live.track?.takeIf { live.playing || settings.shadePaused }
        model.player = track?.let {
            val actions = live.actions
            fun button(words: List<String>) = actions.firstOrNull { a -> "${a.action} ${a.name}".lowercase(Locale.ROOT).let { said -> words.any { w -> w in said } } }?.let { a -> PlayerButton(a.action, a.name.toString()) }
            PlayerFace(
                title = it.title, artist = it.artist, app = live.playerPackage?.let { p -> ShadeNoteFeed.appName(service, p) }.orEmpty(),
                playing = live.playing, durationMs = it.durationMs, hasLyrics = live.lyrics != null,
                like = button(LIKE), mode = button(SHUFFLE) ?: button(REPEAT),
            )
        }
        if (track?.cover !== coverOf) {
            coverOf = track?.cover
            accent = track?.cover?.let(ShadeColors::ofCover)
            model.songColour = accent
            restyle()
        }
        if (model.open) { backdropNow(); findCanvas() }
    }

    /** The song's Canvas, once found, where it's to move behind the panel. */
    var canvasUrl by mutableStateOf<String?>(null)
        private set
    private var canvasKey: String? = null
    private var canvasJob: Job? = null
    val movingPictures: Boolean get() = settings.shadeDuoNotesMusic && !settings.lowPerformance && !batterySaverOn(service)

    private fun findCanvas() {
        val track = live.track
        if (track == null || !songBehind || !movingPictures) {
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

    fun canvasFailed() { canvasUrl = null }

    override fun playPause() = live.playPause()
    override fun next() = live.skipNext()
    override fun previous() = live.skipPrevious()
    override fun seek(positionMs: Long) = live.seekTo(positionMs)
    override fun playerButton(button: PlayerButton) { live.sendCustomAction(button.action); main.postDelayed(::songChanged, 500); main.postDelayed(::songChanged, 1_300) }

    var art: Map<String, ShadeNoteFeed.Art> = emptyMap()
        private set
    private var notes: List<ShadeNote> = emptyList()
    private var notesJob: Job? = null
    private val notesTold: () -> Unit = { main.post { if (!ended && model.open) { main.removeCallbacks(notesSoon); main.postDelayed(notesSoon, 60) } } }
    private val notesSoon = Runnable { if (model.open) readNotes() }

    private var readAgain = false
    /** What [notes] were allowed to say when they were read. */
    private var notesUnder: LockPrivacy? = null

    /** One read at a time, and another after it where something changed meanwhile: started over each time, a busy phone would never finish one. */
    private fun readNotes() {
        if (notesJob?.isActive == true) { readAgain = true; return }
        notesJob = scope.launch {
            do {
                readAgain = false
                if (!settings.lockPanelNotes) { notes = emptyList(); model.notesAllowed = true; sort(); continue }
                val before = art
                val opened = open
                val withMedia = model.player == null
                var under: LockPrivacy? = null
                val read = withContext(Dispatchers.IO) {
                    under = privacy(opened)
                    ShadeNoteFeed.read(service, withMedia, before)?.let { (all, pictures) ->
                        all.forEach { ShadeNoteFeed.appIcon(service, it.pkg); if (settings.shadeNoteTint) ShadeNoteFeed.appColour(service, it.pkg) }
                        LockNotes.of(all, under!!, HIDDEN) to pictures
                    }
                }
                // Locked, or told to say less, while it was being read.
                if (under != privacy(open)) readAgain = true
                if (under?.saysMoreThan(privacy(open)) == true) { hideNotes(); continue }
                model.notesAllowed = read != null
                notes = read?.first.orEmpty()
                art = read?.second.orEmpty()
                notesUnder = under
                sort()
            } while (readAgain)
        }
    }

    /** What was read when more could be said isn't shown for even a moment. */
    private fun hideNotes() {
        if (notesUnder?.saysMoreThan(privacy(open)) != true) return
        notesUnder = null
        if (notes.isEmpty()) return
        notes = emptyList()
        sort()
    }

    /** What Android's own lock screen is set to show; what can't be read counts as no. */
    private fun privacy(opened: Boolean): LockPrivacy {
        fun set(key: String, usual: Int) = runCatching { Settings.Secure.getInt(service.contentResolver, key, usual) != 0 }.getOrDefault(false)
        return LockPrivacy(
            shows = runCatching { Settings.Secure.getInt(service.contentResolver, "lock_screen_show_notifications", 1) != 0 }.getOrDefault(true),
            says = set("lock_screen_allow_private_notifications", 0),
            silent = runCatching { Settings.Secure.getInt(service.contentResolver, "lock_screen_show_silent_notifications", 1) != 0 }.getOrDefault(true),
            open = opened,
        )
    }

    private val going = LinkedHashMap<String, Long>()

    private fun sort() {
        val rules = NoteSorter.Rules(settings.shadePinned.split(',').filter { it.isNotBlank() }.toSet(), settings.shadeQuiet.split(',').filter { it.isNotBlank() }.toSet())
        model.sections = NoteSorter.sort(NoteSorter.without(notes, going.keys), settings.shadeNoteOrder, rules)
    }

    override fun dismiss(notes: List<ShadeNote>) {
        val clear = notes.filter { it.clearable }
        if (clear.isEmpty()) return
        clear.forEach { going[it.key] = it.postedAtMs }
        sort()
        model.undo = if (going.size == 1) "Cleared" else "Cleared ${going.size}"
        main.removeCallbacks(flush)
        main.postDelayed(flush, UNDO_MS)
    }

    override fun clearAll(quietOnly: Boolean) =
        dismiss(model.sections.filter { it.kind != NoteKind.Quiet || settings.shadeQuietNotes != QuietNotes.Hidden }.flatMap { s -> s.stacks.flatMap { it.notes } })

    override fun undoDismiss() {
        main.removeCallbacks(flush)
        going.clear()
        model.undo = null
        sort()
    }

    private val flush = Runnable { flushDismissed() }

    private fun flushDismissed() {
        main.removeCallbacks(flush)
        model.undo = null
        if (going.isEmpty()) return
        ShadeNoteFeed.cancel(going.toMap())
        // Kept out of the list while Android catches up; whatever it wouldn't clear comes back.
        main.postDelayed({ going.clear(); if (model.open) readNotes() }, CLEARED_MS)
    }

    override fun snooze(note: ShadeNote, minutes: Int) { ShadeNoteFeed.snooze(note.key, minutes); say(if (minutes < 60) "Back in $minutes minutes" else "Back in ${minutes / 60} hour") }

    // ---- What needs the phone unlocked -------------------------------------------------------------

    override fun openNote(note: ShadeNote) = unlock { ShadeNoteFeed.open(it, note.key) }
    override fun noteAction(note: ShadeNote, action: NoteAction, reply: String?) = unlock { ShadeNoteFeed.act(it, note.key, action.index, reply) }
    override fun openLyrics() = unlock { it.startActivity(Intent(it, LyricsActivity::class.java)) }
    override fun openPlayer() = unlock { c -> live.playerPackage?.let { c.packageManager.getLaunchIntentForPackage(it) }?.let(c::startActivity) }
    override fun openClock() = unlock { it.startActivity(Intent(AlarmClock.ACTION_SHOW_ALARMS)) }
    override fun openCalendar() = unlock { it.startActivity(Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath("${System.currentTimeMillis()}").build())) }
    override fun noteSettings(note: ShadeNote) = unlock { it.startActivity(ShadeNoteFeed.settings(it, note)) }
    override fun allowNotes() = unlock { it.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

    // ---- The two corners ---------------------------------------------------------------------------

    private val cameras = service.getSystemService(CameraManager::class.java)
    private var torchId: String? = null
    private var torchOn = false
    private var watchingTorch = false
    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == torchId) { torchOn = enabled; corners() } }
    }

    private fun corners() {
        model.faces[TileId.Flashlight.name] = TileFace(torchOn, missing = torchId == null)
        model.faces[TileId.Camera.name] = TileFace()
    }

    private fun startTorch() {
        corners()
        if (watchingTorch || !settings.lockPanelCorners) return
        watchingTorch = true
        asks.execute {
            val id = torchId ?: runCatching { cameras?.cameraIdList?.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } }.getOrNull()
            main.post { torchId = id; corners(); if (watchingTorch && !ended) runCatching { cameras?.registerTorchCallback(torch, main) } }
        }
    }

    private fun stopTorch() {
        if (!watchingTorch) return
        watchingTorch = false
        runCatching { cameras?.unregisterTorchCallback(torch) }
    }

    override fun tapTile(place: TilePlace) {
        haptic(ShadeHaptic.Tap)
        when (place.own) {
            TileId.Flashlight -> { val on = !torchOn; torchId?.let { id -> asks.execute { runCatching { cameras?.setTorchMode(id, on) } } } }
            // The camera Android lets run over a locked phone: it takes pictures and shows none of the others.
            TileId.Camera -> {
                val secure = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA_SECURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { service.startActivity(secure) }.isFailure) unlock { it.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)) }
            }
            else -> Unit
        }
    }

    // ---- Small things ------------------------------------------------------------------------------

    /** The phone's own volume panel comes up under this one. */
    private fun volumeChanged(intent: Intent) {
        if (!model.open || intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1) != AudioManager.STREAM_MUSIC) return
        val now = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)
        if (now < 0 || now == intent.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1)) return
        val most = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: return
        say("Volume ${now * 100 / most}%")
    }

    private val hush = Runnable { model.message = null }

    private fun say(line: String) {
        model.message = line
        main.removeCallbacks(hush)
        main.postDelayed(hush, SAY_MS)
    }

    override fun haptic(kind: ShadeHaptic) {
        if (!settings.shadeHaptics) return
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        window.view?.performHapticFeedback(
            when (kind) {
                ShadeHaptic.Tick -> if (modern) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
                ShadeHaptic.Edge -> if (modern) HapticFeedbackConstants.GESTURE_THRESHOLD_ACTIVATE else HapticFeedbackConstants.CLOCK_TICK
                ShadeHaptic.Long -> HapticFeedbackConstants.LONG_PRESS
                else -> HapticFeedbackConstants.VIRTUAL_KEY
            },
        )
    }

    companion object {
        /** The lock panel while it's switched on and Android has the service running. Main thread. */
        @android.annotation.SuppressLint("StaticFieldLeak")
        var running: LockStand? = null
            private set

        /** The app's always-on display says it's on its way ([up]), on screen ([drawn]), or gone. */
        fun alwaysOnDisplay(up: Boolean, drawn: Boolean = false) { running?.alwaysOn(up, drawn) }

        /** It's no longer in front, without having gone by itself. */
        fun alwaysOnCovered() { running?.alwaysOnCovered() }

        private const val SYSTEM_UI = "com.android.systemui"
        /** Views only Android's lock screen and shade hold, by its layouts in Android 12 to 17. */
        private val LOCK_VIEWS = listOf("legacy_window_root", "keyguard_root_view", "keyguard_clock_container", "notification_stack_scroller", "shared_notification_container", "quick_settings_panel", "lock_icon_view", "scene_container_root_composable")
        /** What the lock screen holds only while it asks for the PIN, or with its own panel down. */
        private val BUSY_VIEWS = listOf("keyguard_security_container", "keyguard_bouncer_container", "bouncer_root", "pinEntry", "lockPatternView", "quick_settings_panel")
        /** All of a lock screen that Android draws with Compose is in this. */
        private const val SCENE_ROOT = "scene_window_root"
        /** How long such a lock screen takes to fade out under the always-on display, once that's said to be up. */
        private const val SCENE_FADES_MS = 350L
        /** The PIN screen and quick settings are a few steps in. */
        private const val SCENE_MOST = 60
        /** This soon after the screen came on, what has the focus is the lock screen. */
        private const val JUST_ON_MS = 1_500L
        private const val TAG = "LockPanel"
        private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val HIDDEN = "Unlock to see it"
        private const val WARM_UP_MS = 3_000L
        /** When the phone may have locked, after the screen went off: at once, or by its "lock after" of a few seconds. */
        private val LOCKS_BY = longArrayOf(60, 250, 700, 1_600, 5_300)
        /** Android's own always-on display has taken over, or the screen is off, by this long after. */
        private const val GOING_OFF_MS = 900L
        private const val LOOK_MS = 30L
        private const val EMERGENCY_MS = 2_500L
        /** While things keep changing over the lock screen, as a notification's progress does. */
        private const val LOOK_EVERY_MS = 250L
        /** After the screen comes on or the sensor is touched, the lock is asked after every [OFTEN_MS] for [SOON_MS], then every [SELDOM_MS]. */
        private const val SOON_MS = 4_000L
        private const val OFTEN_MS = 60L
        private const val SELDOM_MS = 350L
        private val THROUGH_LOOKS = longArrayOf(250, 600, 1_200)
        /** From the finger on the sensor to the phone unlocked by it. */
        private const val FINGER_MS = 2_000L
        /** Android's lock screen fading out, once unlocked. */
        private const val GOING_AWAY_MS = 2_500L
        private const val ASIDE_LOOK_MS = 400L
        /** Out of the way for something of Android's that never showed: back after this long. */
        private const val ASIDE_MS = 2_500L
        private const val UNLOCK_WAIT_MS = 2_000L
        private const val HEADER_MS = 20_000L
        private const val ARRIVE_MS = 240
        private const val LEAVE_MS = 170
        private const val UNLOCK_DP = 150f
        private const val PLAYER_REST_MS = 90_000L
        private const val UNDO_MS = 4_000L
        private const val CLEARED_MS = 2_500L
        private const val SAY_MS = 1_800L
        private val LIKE = listOf("like", "heart", "favorite", "favourite", "save", "thumb")
        private val SHUFFLE = listOf("shuffle")
        private val REPEAT = listOf("repeat")
    }
}
