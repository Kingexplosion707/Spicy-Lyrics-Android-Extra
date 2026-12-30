package com.tx24.spicyplayer.shade.system

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import com.tx24.spicyplayer.overlay.PhoneBar
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.shade.Latch
import com.tx24.spicyplayer.shade.ShadeGuard
import com.tx24.spicyplayer.shade.lock.LockStand
import com.tx24.spicyplayer.shade.ui.ShadePage
import com.tx24.spicyplayer.ui.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor
import timber.log.Timber

/**
 * The control centre's hold on the phone: an accessibility service, the only kind of app Android
 * lets draw over the status bar and catch the pull there ([ShadeStrip]). It listens for windows
 * coming and going only, to notice the phone's own shade opening another way and to keep off the
 * lock screen, a pinned app, the Emergency screen and Oneiro's cover ([Keepout]).
 *
 * It changes nothing lasting in the phone's own shade: that's kept shut only during a pull
 * ([PhoneBar]), and the moment this is off, or its process has gone, a pull reaches Android's again.
 */
class ShadeService : AccessibilityService() {
    private val main = Handler(Looper.getMainLooper())
    private var controller: ShadeController? = null
    private var strip: ShadeStrip? = null
    private val keepout = Keepout()
    /** What the phone's own panel is kept shut for ([PhoneBar]). */
    private var latched = Latch()

    /** Opening the phone's own shade on request: it's left alone until it has been and gone. */
    private var letThroughSince = 0L
    private var letThroughSeen = false
    /** How often in a row the phone's own panel was seen on its way. */
    private var movingLooks = 0
    /** The last look found the phone locked, and how often in a row it did since something last moved. */
    private var wasLocked = false
    private var lockedLooks = 0
    /** Told to close the phone's shade just now; it takes a moment to go. */
    private var dismissedAt = 0L

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> { controller?.closeNow(); refreshStrip(); latch { it.copy(awake = false) } }
                // Home or the recents gesture, or a call coming up.
                Intent.ACTION_CLOSE_SYSTEM_DIALOGS -> if (intent.getStringExtra("reason") in LEAVING) controller?.close()
                else -> {
                    refreshStrip()
                    latch { it.copy(awake = true) }
                    if (!locked()) unlocked() else checkSoon()
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        if (!wanted(this)) {
            // Left switched on in Android's settings with both features off: hand the access back.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) disableSelf()
            return
        }
        running = this
        prefs.registerOnSharedPreferenceChangeListener(switched)
        ContextCompat.registerReceiver(
            this, screen,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                @Suppress("DEPRECATION") addAction(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)
            },
            ContextCompat.RECEIVER_EXPORTED,
        )
        listening = true
        sync()
    }

    private var listening = false
    /** The notifications as the lock screen, where that's switched on. */
    private var lock: LockStand? = null
    private val switched = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == null || key == "shadeOn" || key == LOCK) main.post(::sync) }

    /** Has the control centre and the lock panel running, each while it's switched on. */
    private fun sync() {
        if (running !== this) return
        val prefs = getSharedPreferences("ui", MODE_PRIVATE)
        val shadeOn = prefs.getBoolean("shadeOn", false)
        if (shadeOn && controller == null) {
            val settings = AppSettings(prefs)
            val panel = ShadeController(this, settings)
            controller = panel
            PhoneBar.start(this)
            strip = ShadeStrip(this, settings, panel)
            refreshStrip()
            // Put together ahead of the first pull, once whatever is going on now has settled.
            main.postDelayed({ controller?.warmUp() }, WARM_UP_MS)
        } else if (!shadeOn && controller != null) stopShade()
        val lockOn = prefs.getBoolean(LOCK, false)
        if (lockOn && lock == null) lock = LockStand(this, AppSettings(prefs)).also { it.start() }
        else if (!lockOn) { lock?.end(); lock = null }
    }

    private fun stopShade() {
        strip?.end()
        strip = null
        // Shizuku stopped while the phone's panel was held shut: this process ending is what frees it. The settings are on disk by then.
        if (controller != null) PhoneBar.freePanel(stuck = { Handler(Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, STUCK_MS) })
        latched = Latch(awake = latched.awake)
        controller?.destroy()
        controller = null
    }

    /** An Emergency screen or Oneiro's cover is up. */
    val keptOut: Boolean get() = keepout.covered

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        lock?.windowsChanged(event)
        if (controller == null && lock == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString() ?: return
                if (pkg == packageName && controller?.isOpen == true) return
                if (keepout.windowCame(pkg, event.className?.toString().orEmpty())) {
                    if (keepout.covered) controller?.closeNow()
                    refreshStrip()
                }
                checkSoon()
            }
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> checkSoon()
        }
    }

    private val check = Runnable { checkWindows() }
    /** Where the windows are looked at: Android is asked about every one of them, too slow for a frame. */
    private val looker = Dispatchers.IO.limitedParallelism(1).asExecutor()

    /** What one look at the phone's windows finds. */
    private class Seen(val locked: Boolean, val pinned: Boolean = false, val statusBar: Boolean = true, val home: Boolean = false, val phoneShade: Boolean = false, val shadeMoving: Boolean = false)

    /** Windows change in bursts; one look after each is enough. */
    private fun checkSoon() {
        lockedLooks = 0
        movingLooks = 0
        if (main.hasCallbacks28(check)) return
        main.postDelayed(check, CHECK_MS)
    }

    private fun checkWindows() {
        val panel = controller ?: return
        looker.execute {
            val seen = look(panel)
            main.post { if (controller === panel) answer(panel, seen) }
        }
    }

    private fun look(panel: ShadeController): Seen {
        if (locked()) return Seen(locked = true)
        val all = runCatching { windows }.getOrDefault(emptyList())
        val bar = statusBarShown(panel, all)
        val shade = phoneShade(all)
        return Seen(locked = false, pinned = pinned(), statusBar = bar, home = !bar && home(all), phoneShade = shade, shadeMoving = !shade && shadeMoving(panel, all))
    }

    /** Whether the home screen is in front: some launchers hide the status bar, and a pull there is still meant for a panel. */
    private fun home(all: List<AccessibilityWindowInfo>): Boolean = runCatching {
        val front = all.filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION }.maxByOrNull { it.layer }?.root?.packageName ?: return false
        val launcher = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        front == launcher?.activityInfo?.packageName
    }.getOrDefault(false)

    private fun answer(panel: ShadeController, seen: Seen) {
        if (seen.locked) {
            if (panel.isOpen) panel.closeNow()
            strip?.hide()
            wasLocked = true
            // Something moved on the lock screen, which may be it going: Android says so late, and a pull before that would be its own.
            if (latched.awake && lockedLooks++ < LOCKED_LOOKS) main.postDelayed(check, LOCKED_MS)
            return
        }
        if (wasLocked) unlocked()
        if (keepout.covered || seen.pinned) strip?.hide() else strip?.show()
        // Ours covers the bar while it's open, and the phone's own does on its way down: that's no app
        // hiding it, and taken for one, that panel would be shut before it could be the cue for ours.
        val again = seen.shadeMoving && movingLooks++ < MOVING_LOOKS
        // One look may come before that panel is all there, and nothing else tells when it is.
        if (again) main.postDelayed(check, MOVING_MS)
        if (seen.statusBar || !panel.onScreen && !again) strip?.barShown(seen.statusBar || seen.home)
        val shade = seen.phoneShade
        val now = SystemClock.uptimeMillis()
        if (letThroughSince > 0) {
            if (shade) letThroughSeen = true
            // Closed again, or it never came.
            else if (letThroughSeen || now - letThroughSince > LET_THROUGH_MS) {
                letThroughSince = 0
                latch { it.copy(letThrough = false) }
            }
            if (letThroughSince > 0 && !letThroughSeen) checkLater()
            return
        }
        if (!shade || !panel.replaces || keepout.covered || seen.pinned) return
        // Told a moment ago: it's likely on its way out, but looked at again in case it isn't.
        if (now - dismissedAt < DISMISS_MS) { main.postDelayed(check, DISMISS_MS); return }
        dismissedAt = now
        closePhoneShade()
        if (!panel.isOpen) panel.open()
    }

    /** System UI's own window over the status bar and on below it, not (yet) the open panel: it's coming or going. */
    private fun shadeMoving(panel: ShadeController, all: List<AccessibilityWindowInfo>): Boolean {
        val tallest = panel.barHeight() * 3 / 2
        val bounds = Rect()
        return runCatching {
            all.any { window ->
                if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM) return@any false
                window.getBoundsInScreen(bounds)
                bounds.top <= 0 && bounds.height() > tallest && bounds.width() >= panel.screenWidth * 0.9f && window.root?.packageName == SYSTEM_UI
            }
        }.getOrDefault(false)
    }

    /** Just unlocked: a pull may have reached the phone's own panel before the strip was back, so it's looked for a few times. */
    private fun unlocked() {
        wasLocked = false
        lockedLooks = 0
        for (wait in UNLOCKED_MS) main.postDelayed(::checkWindows, wait)
    }

    private fun checkLater() { main.postDelayed(check, LET_THROUGH_MS) }

    /** Whether the phone's own shade is down: its full-height window with the focus, holding the notifications or the tiles. */
    private fun phoneShade(all: List<AccessibilityWindowInfo>): Boolean {
        val height = resources.displayMetrics.heightPixels
        val bounds = Rect()
        return runCatching {
            all.any { window ->
                if (window.type != AccessibilityWindowInfo.TYPE_SYSTEM || !window.isFocused) return@any false
                window.getBoundsInScreen(bounds)
                if (bounds.height() < height * 0.6f) return@any false
                val root = window.root ?: return@any false
                root.packageName == SYSTEM_UI && SHADE_VIEWS.any { root.findAccessibilityNodeInfosByViewId("$SYSTEM_UI:id/$it").isNotEmpty() }
            }
        }.getOrDefault(false)
    }

    /**
     * Whether the status bar is on screen: its window, as wide as the screen and no taller than
     * the bar. True where the windows can't be read, so a pull always works.
     */
    private fun statusBarShown(panel: ShadeController, all: List<AccessibilityWindowInfo>): Boolean {
        val bounds = Rect()
        return runCatching {
            val tallest = panel.barHeight() * 3 / 2
            val width = panel.screenWidth
            all.isEmpty() || all.any { window ->
                window.getBoundsInScreen(bounds)
                window.type == AccessibilityWindowInfo.TYPE_SYSTEM && bounds.top <= 0 && bounds.width() >= width * 0.9f && (bounds.height() <= tallest || window.isFocused)
            }
        }.getOrDefault(true)
    }

    /** The phone's own panel, asked for by hand; ours stays out of its way. */
    fun openPhoneShade(tiles: Boolean = true) {
        letThroughSince = SystemClock.uptimeMillis()
        letThroughSeen = false
        latch { it.copy(letThrough = true) }
        controller?.close()
        main.postDelayed({
            // Only once Android has been told that it may open again.
            val open = { main.post { performGlobalAction(if (tiles) GLOBAL_ACTION_QUICK_SETTINGS else GLOBAL_ACTION_NOTIFICATIONS); checkLater() } }
            PhoneBar.freePanel { open() }
        }, AFTER_CLOSE_MS)
    }

    /** Something changed in what the phone's own panel is kept shut for. Main thread. */
    internal fun latch(change: (Latch) -> Latch) {
        val was = latched
        latched = change(was)
        if (latched.held == was.held && latched.theirs == was.theirs) return
        // A touch Android took for itself goes on for a moment, so it's freed a little later; at once where there was none, or ours has no place.
        PhoneBar.holdPanel(latched.held, after = if (latched.rests(was)) LATCH_REST_MS else 0)
    }

    /**
     * Android took a pull away and gave it to its own panel, which is on its way down under ours,
     * where it can't be seen: it's told to close, and again in case it was still coming.
     */
    internal fun takenAway() {
        if (controller?.replaces != true) return
        for (wait in TAKEN_AWAY_MS) main.postDelayed({ if (letThroughSince == 0L && controller?.isOpen == true) closePhoneShade() }, wait)
    }

    private fun closePhoneShade() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun locked(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true

    /** An app is pinned to the screen: Android keeps its own shade shut then, and so does this. */
    private fun pinned(): Boolean =
        getSystemService(ActivityManager::class.java)?.lockTaskModeState.let { it != null && it != ActivityManager.LOCK_TASK_MODE_NONE }

    /** Whether a pull may open the control centre right now; asked as a finger lands on the strip. */
    fun mayOpen(): Boolean = !locked() && !keepout.covered && !pinned()

    /** The strip is there only while a pull would open something; otherwise touches go to Android's status bar. */
    fun refreshStrip() {
        val s = strip ?: return
        if (locked() || keepout.covered || pinned()) s.hide() else s.show()
    }

    /** The screen is to be kept on, or not any more: the strip's window carries it. */
    fun awakeChanged() { strip?.update() }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.configurationChanged()
        strip?.place()
        lock?.configurationChanged()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        stopAll()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopAll()
        super.onDestroy()
    }

    private fun stopAll() {
        if (running === this) running = null
        main.removeCallbacksAndMessages(null)
        if (listening) runCatching { unregisterReceiver(screen) }
        listening = false
        getSharedPreferences("ui", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(switched)
        stopShade()
        lock?.end()
        lock = null
    }

    private fun Handler.hasCallbacks28(r: Runnable): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && hasCallbacks(r)

    companion object {
        /** The service while Android has it running. Main thread. */
        @android.annotation.SuppressLint("StaticFieldLeak")
        var running: ShadeService? = null
            private set

        const val PREF_CRASHES = "shadeCrashes"
        /** The `ui` setting behind Settings → Control centre → Lock screen, and its crashes. */
        const val LOCK = "lockPanel"
        const val LOCK_CRASHES = "lockCrashes"

        /** Either of the two things the service does is switched on. */
        private fun wanted(context: Context): Boolean =
            context.getSharedPreferences("ui", MODE_PRIVATE).let { it.getBoolean("shadeOn", false) || it.getBoolean(LOCK, false) }
        private const val SYSTEM_UI = "com.android.systemui"
        /** Views only the open shade holds, by its layouts in Android 12 to 17. */
        private val SHADE_VIEWS = listOf("quick_settings_panel", "shared_notification_container", "notification_stack_scroller", "qs_frame")
        private val LEAVING = setOf("homekey", "recentapps", "assist")
        private const val CHECK_MS = 40L
        private const val WARM_UP_MS = 2_500L
        private const val DISMISS_MS = 700L
        /** The phone's own panel coming or going: looked at again this soon, this many times. */
        private const val MOVING_MS = 120L
        private const val MOVING_LOOKS = 10
        /** On the lock screen: looked at this often for a moment after something moved there. */
        private const val LOCKED_MS = 100L
        private const val LOCKED_LOOKS = 15
        private val UNLOCKED_MS = longArrayOf(150, 450, 900, 1_500)
        private const val LET_THROUGH_MS = 1_500L
        /** The control centre is out of the way this long after it's told to close. */
        private const val AFTER_CLOSE_MS = 260L
        private const val LATCH_REST_MS = 700L
        private val TAKEN_AWAY_MS = longArrayOf(120, 500)
        private const val STUCK_MS = 1_500L

        fun component(context: Context) = ComponentName(context, ShadeService::class.java)

        /** Android has it switched on. */
        fun allowed(context: Context): Boolean =
            enabledServices(context).any { ComponentName.unflattenFromString(it) == component(context) }

        private fun enabledServices(context: Context): List<String> =
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
                .split(':').filter { it.isNotBlank() }

        /**
         * Switches the feature on, and the service with it where the app may (the permission
         * Shizuku grants once): added to the ones already on, which stay as they are. False when
         * it has to be switched on in Android's accessibility settings by hand.
         */
        fun turnOn(context: Context): Boolean {
            context.getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("shadeOn", true).remove(PREF_CRASHES).apply()
            return allow(context)
        }

        /** The same for the lock panel, by itself or beside the control centre. */
        fun turnLockOn(context: Context): Boolean {
            context.getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean(LOCK, true).remove(LOCK_CRASHES).apply()
            return allow(context)
        }

        fun turnLockOff(context: Context) {
            context.getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean(LOCK, false).apply()
            handBack(context)
        }

        private fun allow(context: Context): Boolean {
            if (allowed(context)) return true
            if (!StatusBarClock.canWrite(context)) return false
            return runCatching {
                val all = enabledServices(context) + component(context).flattenToString()
                Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, all.joinToString(":"))
                Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            }.getOrDefault(false)
        }

        /** Opens the panel (with two of them, the [controls] or the notifications) from the app's settings; false while Android hasn't started the service yet. */
        fun show(controls: Boolean = false): Boolean = running?.controller?.let { it.open(if (controls) ShadePage.Controls else ShadePage.Notes); true } ?: false

        /** Switches the feature off and gives its access back; the phone's own shade answers again at once. */
        fun turnOff(context: Context) {
            context.getSharedPreferences("ui", MODE_PRIVATE).edit().putBoolean("shadeOn", false).apply()
            handBack(context)
        }

        /** Gives the access back once nothing needs it. */
        private fun handBack(context: Context) {
            if (!wanted(context)) running?.let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) it.disableSelf() }
        }

        /** The app is going down with a crash: noted while the control centre is on, and switched off when it keeps happening. */
        fun noteCrash(context: Context) {
            val prefs = context.getSharedPreferences("ui", MODE_PRIVATE)
            val now = System.currentTimeMillis()
            if (prefs.getBoolean(LOCK, false)) {
                // The lock panel goes first: Android's own lock screen matters more than the control centre.
                val crashes = ShadeGuard.record(prefs.getString(LOCK_CRASHES, "").orEmpty(), now)
                prefs.edit().putString(LOCK_CRASHES, crashes).apply { if (ShadeGuard.tripped(crashes, now)) putBoolean(LOCK, false) }.commit()
            }
            if (!prefs.getBoolean("shadeOn", false)) return
            val crashes = ShadeGuard.record(prefs.getString(PREF_CRASHES, "").orEmpty(), now)
            val edit = prefs.edit().putString(PREF_CRASHES, crashes)
            if (ShadeGuard.tripped(crashes, now)) {
                edit.putBoolean("shadeOn", false)
                Timber.tag("Shade").w("switched off after repeated crashes")
            }
            // Written before the process ends.
            edit.commit()
        }

        /** It switched itself off after crashing, and hasn't been switched on since. */
        fun trippedOff(context: Context, on: String = "shadeOn", crashes: String = PREF_CRASHES): Boolean {
            val prefs = context.getSharedPreferences("ui", MODE_PRIVATE)
            return !prefs.getBoolean(on, false) && prefs.getString(crashes, "").orEmpty().split(',').count { it.isNotBlank() } >= ShadeGuard.LIMIT
        }
    }
}
