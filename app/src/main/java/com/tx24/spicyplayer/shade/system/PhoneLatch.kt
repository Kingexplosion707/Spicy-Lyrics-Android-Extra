package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.SystemClock
import com.tx24.spicyplayer.shade.Latch
import kotlinx.coroutines.runBlocking
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import timber.log.Timber

/**
 * Keeps the phone's own panel shut for as long as a pull is ours: Android's own switch for it, which
 * its shell may use, so it goes through Shizuku. Without that nothing here does anything, and the
 * phone's panel is told to close once it's seen, as before ([ShadeService]).
 *
 * The switch hangs on [token], which lives in this process: when that ends, however it ends, Android
 * lets go of it by itself. It's never held on the lock screen, over the Emergency screens or with
 * the control centre off ([Latch] has when).
 */
internal class PhoneLatch(private val context: Context) {
    private val thread = HandlerThread("Shade latch", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val token: IBinder = Binder()
    private val prefs = context.getSharedPreferences("shadeLatch", Context.MODE_PRIVATE)

    /** As it was last asked for, and as Android was last told; its own thread, but for [wanted]. */
    @Volatile private var wanted = false
    private var told = false
    @Volatile private var code = 0
    private var askedAt = 0L
    private val let = Runnable { apply() }

    // It's back: whatever couldn't be said while it was away is said now.
    private val back = Shizuku.OnBinderReceivedListener { handler.post { learn(); apply() } }

    init {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) runCatching { Shizuku.addBinderReceivedListenerSticky(back) }
    }

    /** Shut from now on, or free again in [after] ms. Any thread; it returns at once. */
    fun hold(want: Boolean, after: Long = 0) {
        if (want == wanted && want) return
        wanted = want
        handler.removeCallbacks(let)
        // Allowed in Shizuku since: looked up now, for the next pull.
        if (want && code == 0) handler.post { if (SystemClock.uptimeMillis() - askedAt > ASK_AGAIN_MS) learn() }
        if (after > 0) handler.postDelayed(let, after) else handler.post(let)
    }

    /** Free again, and then [then], on the latch's own thread. */
    fun free(then: () -> Unit) {
        wanted = false
        handler.removeCallbacks(let)
        handler.post { apply(); then() }
    }

    /** For good. [stuck] is called when Android couldn't be told: only the end of this process frees it then. */
    fun end(stuck: () -> Unit) {
        runCatching { Shizuku.removeBinderReceivedListener(back) }
        free { if (told) stuck() }
        thread.quitSafely()
    }

    private fun apply() {
        val want = wanted
        if (want == told || code <= 0 || !ShadeShell.ready) return
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(ShadeHelper.STATUS_BAR)
            data.writeInt(if (want) DISABLE_EXPAND else 0)
            data.writeStrongBinder(token)
            data.writeString(SHELL)
            ShizukuBinderWrapper(SystemServiceHelper.getSystemService("statusbar")).transact(code, data, reply, 0)
            reply.readException()
            told = want
        } catch (e: Exception) {
            Timber.tag("Shade").w(e, "the phone's panel couldn't be %s", if (want) "held" else "freed")
            // Turned down for good, as on a phone that has it another way: not asked at every touch.
            if (want && e is SecurityException) code = -1
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    /**
     * What this Android numbers the call: only the shell's helper may look it up, so it's asked once
     * for every version of Android and remembered.
     */
    private fun learn() {
        if (code != 0 || !ShadeShell.ready) return
        askedAt = SystemClock.uptimeMillis()
        val known = prefs.getString("for", "") == Build.FINGERPRINT
        val number = if (known) prefs.getInt("code", 0) else runBlocking { ShadeShell.statusBarCode(context) } ?: return
        if (!known) prefs.edit().putString("for", Build.FINGERPRINT).putInt("code", number).apply()
        code = number
    }

    private companion object {
        /** StatusBarManager.DISABLE_EXPAND: the panel stays shut, and nothing else changes. */
        const val DISABLE_EXPAND = 0x00010000
        /** Who Android sees asking: Shizuku passes the call on as its shell. */
        const val SHELL = "com.android.shell"
        const val ASK_AGAIN_MS = 60_000L
    }
}
