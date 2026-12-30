package com.tx24.spicyplayer.shade.lock

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.Display
import androidx.core.os.HandlerCompat

/**
 * Sees to it that the lock panel can never keep anyone from their phone: while it's up it asks the
 * main thread for a sign of life, and again each time the screen comes on. Without one, this app
 * ends itself: its windows go with it, and Android's own lock screen is there. It waits on a thread
 * of its own, which rests with the screen off.
 */
internal class LockGuard(context: Context, private val onHang: () -> Unit) {
    private val thread = HandlerThread("lock-guard").apply { start() }
    private val own = Handler(thread.looper)
    private val main = HandlerCompat.createAsync(Looper.getMainLooper())
    private val displays = context.getSystemService(DisplayManager::class.java)
    /** The panel is over the lock screen in some form. */
    @Volatile var up = false
        set(value) { if (field != value) { field = value; if (value) own.post(ask) else own.post { own.removeCallbacks(ask) } } }

    private val on: Boolean get() = displays?.getDisplay(Display.DEFAULT_DISPLAY)?.state == Display.STATE_ON

    /** Asked, and no answer yet. Its own thread only. */
    private var waiting = false

    private val ask: Runnable = object : Runnable {
        override fun run() {
            own.removeCallbacks(this)
            if (!up || !on) return
            // One still unanswered goes on counting from when it was asked.
            if (!waiting) {
                waiting = true
                own.postDelayed(late, PATIENCE_MS)
                main.post { own.post { waiting = false; own.removeCallbacks(late) } }
            }
            own.postDelayed(this, EVERY_MS)
        }
    }

    private val late = Runnable {
        if (!up || !on) return@Runnable
        // Where it was stuck, for the phone's log: names of code, nothing of what was on screen.
        val stuck = Looper.getMainLooper().thread.stackTrace.take(STUCK_LINES).joinToString("\n") { "    at $it" }
        Log.w("LockPanel", "no answer for ${PATIENCE_MS} ms: ending, so Android's lock screen is back\n$stuck")
        runCatching(onHang)
        Process.killProcess(Process.myPid())
    }

    private val screen = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) { if (displayId == Display.DEFAULT_DISPLAY && up) ask.run() }
    }

    init { displays?.registerDisplayListener(screen, own) }

    fun end() {
        up = false
        displays?.unregisterDisplayListener(screen)
        thread.quitSafely()
    }

    private companion object {
        const val STUCK_LINES = 40
        const val EVERY_MS = 2_000L
        const val PATIENCE_MS = 6_000L
    }
}
