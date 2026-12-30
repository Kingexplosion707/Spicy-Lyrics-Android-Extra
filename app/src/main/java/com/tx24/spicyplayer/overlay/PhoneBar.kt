package com.tx24.spicyplayer.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import com.tx24.spicyplayer.shade.system.ShadeHelper
import com.tx24.spicyplayer.shade.system.ShadeShell
import kotlinx.coroutines.runBlocking
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import timber.log.Timber

/**
 * Android's own switches for its status bar, which its shell may use, so they go through Shizuku:
 * keeping its panel shut while a pull is the control centre's, and hiding what's in the bar so the
 * lyrics have it to themselves ([HideBar]). Without Shizuku nothing here does anything.
 *
 * They hang on [token], which lives in this process: when that ends, however it ends (a crash, an
 * update, the app being removed), Android puts everything back by itself. So they're set again each
 * time the process starts, or Shizuku does. Live updates need more than that: [LiveUpdates].
 */
// The context kept is the app's own.
@SuppressLint("StaticFieldLeak")
internal object PhoneBar {
    private var app: Context? = null
    private val handler by lazy { Handler(HandlerThread("Phone status bar", Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper) }
    /**
     * For live updates. Switching them takes programs of Android's shell for every app that has
     * them, and a pull waits for [handler] to keep the phone's own panel shut: not behind those.
     */
    private val liveHandler by lazy { Handler(HandlerThread("Live updates", Process.THREAD_PRIORITY_BACKGROUND).apply { start() }.looper) }
    private val main = Handler(Looper.getMainLooper())
    private val token: IBinder = Binder()

    @Volatile private var panelHeld = false
    @Volatile private var lyrics = false
    @Volatile private var hide = HideBar.Off
    @Volatile private var hideLive = true

    /** What Android was last told, and the number of the call that tells it: 0 before it's known, -1 where there's none. */
    @Volatile private var told = 0
    @Volatile private var code = 0
    @Volatile private var askedAt = 0L

    /** The numbers of the calls for live updates, as [code]. */
    @Volatile private var setLive = 0
    @Volatile private var mayLive = 0
    /** From here on, all but [liveHidden] is [liveHandler]'s only. */
    private var live: LiveUpdates? = null
    /** What [live] was last asked for; null when that has to be looked at again. */
    @Volatile private var liveHidden: Boolean? = null
    /** When Android last wouldn't, so it isn't asked again at every touch. */
    private var liveRefusedAt = 0L

    /** Android still has something switched off that isn't wanted any more, and can't be told: Shizuku has stopped. */
    val stuck: Boolean get() = told != 0 && told and wanted().inv() != 0 && !ShadeShell.ready

    /** What's in the bar is hidden right now. */
    val bare: Boolean get() = told and HIDDEN != 0
    /** Told when [bare] changes; main thread. */
    var onBare: (() -> Unit)? = null

    private val tell = Runnable { tellAndroid(); liveHandler.post(follow) }
    private val follow = Runnable { followLive() }
    private val liveBack = Runnable { if (!wantsLiveHidden()) showLive() }
    // One of an app before this one may still have been switching them on.
    private val liveAgain = Runnable { if (liveHidden == true) live?.hide() }
    // Shizuku is there, or back: whatever couldn't be said while it was away is said now.
    private val back = Shizuku.OnBinderReceivedListener {
        liveHandler.post { liveRefusedAt = 0; liveHidden = null }
        handler.post { askedAt = 0; tell.run() }
    }
    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key -> if (key == null || key == HideBar.PREF || key == HideBar.LIVE_PREF) read(prefs) }

    /** Follows the setting from now on, and sets it again. Main thread. */
    fun start(context: Context) {
        val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        if (app == null) {
            // Nothing to do for most people: not even a thread for it.
            if (HideBar.PREF !in prefs && !prefs.getBoolean("shadeOn", false)) return
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            app = context.applicationContext
            prefs.registerOnSharedPreferenceChangeListener(changed)
            runCatching { Shizuku.addBinderReceivedListenerSticky(back) }
        }
        askedAt = 0
        read(prefs)
    }

    private fun read(prefs: SharedPreferences) {
        hide = HideBar.entries.firstOrNull { it.name == prefs.getString(HideBar.PREF, null) } ?: HideBar.Off
        hideLive = prefs.getBoolean(HideBar.LIVE_PREF, true)
        liveHandler.post { liveRefusedAt = 0 }
        handler.post(tell)
    }

    /** The lyrics came up in the status bar, or went. */
    fun lyricsShown(shown: Boolean) {
        if (shown == lyrics) return
        lyrics = shown
        if (hide == HideBar.Lyrics) handler.post(tell)
    }

    /** An app posted a notification: one that Android shows as a live update is from an app that wasn't known to ask for them. Any thread. */
    fun posted(note: StatusBarNotification?) {
        if (liveHidden != true || note == null || Build.VERSION.SDK_INT < 36 || note.notification.flags and LiveUpdates.FLAG == 0) return
        val app = note.packageName to note.uid
        liveHandler.post { if (liveHidden == true) live?.hide(app) }
    }

    /** Keeps the phone's own panel shut from now on, or frees it in [after] ms. Any thread; it returns at once. */
    fun holdPanel(want: Boolean, after: Long = 0) {
        if (!HOLDS || app == null || want == panelHeld && want) return
        panelHeld = want
        handler.removeCallbacks(tell)
        if (after > 0) handler.postDelayed(tell, after) else handler.post(tell)
    }

    /** Frees the phone's own panel, then does [then] on this one's own thread; [stuck] in its place if Android couldn't be told. */
    fun freePanel(stuck: (() -> Unit)? = null, then: () -> Unit = {}) {
        if (app == null) return then()
        panelHeld = false
        handler.removeCallbacks(tell)
        handler.post {
            tellAndroid()
            if (stuck != null && told and DISABLE_EXPAND != 0) stuck() else then()
        }
    }

    private fun wanted(): Int = (if (panelHeld) DISABLE_EXPAND else 0) or (if (hide.hides(lyrics)) HIDDEN else 0)

    private fun tellAndroid() {
        val want = wanted()
        // Known before it's first needed, so the first pull is no different.
        if (code == 0 && (HOLDS || want != 0)) learn()
        if (want == told) return
        if (code <= 0 || !ShadeShell.ready) return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(ShadeHelper.STATUS_BAR)
            data.writeInt(want)
            data.writeStrongBinder(token)
            data.writeString(SHELL)
            ShizukuBinderWrapper(SystemServiceHelper.getSystemService("statusbar")).transact(code, data, reply, 0)
            reply.readException()
            val was = bare
            told = want
            if (bare != was) main.post { onBare?.invoke() }
        } catch (e: Exception) {
            Timber.tag("Shade").w(e, "Android's status bar didn't take %x", want)
            // Turned down for good, so it isn't asked at every touch.
            if (told == 0 && e is SecurityException) code = -1
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * What this Android numbers the call: only the shell's helper may look it up, so it's asked once
     * for every version of Android and remembered.
     */
    @Synchronized
    private fun learn() {
        val context = app ?: return
        if (!ShadeShell.ready || askedAt > 0 && SystemClock.uptimeMillis() - askedAt < ASK_AGAIN_MS) return
        askedAt = SystemClock.uptimeMillis()
        val prefs = context.getSharedPreferences("phoneBar", Context.MODE_PRIVATE)
        val known = prefs.getString("for", "") == Build.FINGERPRINT && CODES.all(prefs::contains)
        val numbers = if (known) IntArray(3) { prefs.getInt(CODES[it], 0) } else runBlocking { ShadeShell.codes(context) } ?: return
        if (!known) prefs.edit().putString("for", Build.FINGERPRINT).apply { CODES.forEachIndexed { i, name -> putInt(name, numbers[i]) } }.apply()
        code = numbers[0]
        setLive = numbers[1]
        mayLive = numbers[2]
    }

    private fun wantsLiveHidden() = hideLive && hide.hides(lyrics)

    /** Live updates go with what's in the bar, if that's wanted. Between songs they stay away a little longer, since every app is told each time. */
    private fun followLive() {
        val want = wantsLiveHidden()
        if (liveRefusedAt > 0 && SystemClock.uptimeMillis() - liveRefusedAt < ASK_AGAIN_MS) return
        if (want == liveHidden) { liveHandler.removeCallbacks(liveBack); return }
        if (want) hideThem()
        else if (hideLive && hide == HideBar.Lyrics && liveHidden == true) {
            liveHandler.removeCallbacks(liveBack)
            liveHandler.postDelayed(liveBack, LIVE_BACK_MS)
        } else showLive()
    }

    private fun hideThem() {
        liveHandler.removeCallbacks(liveBack)
        val live = reachLive() ?: return
        if (!live.hide()) { liveRefusedAt = SystemClock.uptimeMillis(); return }
        liveHidden = true
        for (wait in LIVE_AGAIN_MS) liveHandler.postDelayed(liveAgain, wait)
    }

    private fun showLive() {
        liveHandler.removeCallbacks(liveBack)
        liveHandler.removeCallbacks(liveAgain)
        // Nothing written down: nothing to ask of anyone.
        if (live?.any ?: LiveUpdates.leftOff(app ?: return)) {
            val live = reachLive() ?: return
            if (!live.back()) { liveRefusedAt = SystemClock.uptimeMillis(); return }
        }
        liveHidden = false
    }

    /** Null where Shizuku isn't there to ask, or this Android has no such switch. */
    private fun reachLive(): LiveUpdates? {
        if (setLive == 0) learn()
        if (setLive <= 0 || mayLive <= 0 || !ShadeShell.ready) return null
        return live ?: LiveUpdates(app ?: return null, setLive, mayLive).also { live = it }
    }

    // StatusBarManager's own numbers. The camera and microphone dot is no part of this: Android
    // draws it elsewhere and lets nothing hide it.
    private const val DISABLE_EXPAND = 0x00010000
    private const val DISABLE_NOTIFICATION_ICONS = 0x00020000
    private const val DISABLE_SYSTEM_INFO = 0x00100000
    private const val DISABLE_CLOCK = 0x00800000
    /** A call's timer, and the other things under way that Android shows there. Android 17 shows them whatever is asked: [LiveUpdates] is for those. */
    private const val DISABLE_ONGOING_CHIP = 0x04000000
    private const val HIDDEN = DISABLE_NOTIFICATION_ICONS or DISABLE_SYSTEM_INFO or DISABLE_CLOCK or DISABLE_ONGOING_CHIP
    /** Who Android sees asking: Shizuku passes the call on as its shell. */
    private const val SHELL = "com.android.shell"
    /**
     * Before Android 17 the phone's own panel, pulled at while it's held shut, may not answer for a
     * while after it's freed (seen on Android 16): there it's only closed when it comes.
     */
    private val HOLDS = Build.VERSION.SDK_INT >= 37
    private const val ASK_AGAIN_MS = 60_000L
    private const val LIVE_BACK_MS = 10_000L
    private val LIVE_AGAIN_MS = longArrayOf(4_000, 20_000)
    private val CODES = listOf("code", "setLive", "mayLive")
}
