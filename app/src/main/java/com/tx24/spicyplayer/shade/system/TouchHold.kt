package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ApplicationInfo
import android.graphics.PixelFormat
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * Keeps the touch while a finger is on the strip. Android takes a swipe down from the top away
 * from any window but its status bar once it has gone 24 dp, unless the window with the focus asks
 * for bars that only peek in. So one such window, a pixel nobody sees, has the focus meanwhile,
 * and leaves the keyboard be. A window of its own rather than a change to the strip: a new one
 * counts from the moment it's added, and a flick is past 24 dp a frame later.
 *
 * It lives on a thread of its own, as putting up a window and taking it down again takes longer
 * than a frame has, right when the panel should start moving and when it's let go.
 */
internal class TouchHold(context: Context) {
    private val thread = HandlerThread("Shade touch", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val handler = Handler(thread.looper)
    private val windows = context.getSystemService(WindowManager::class.java)
    private val plain = Plain(context)
    /** As it was last asked for; main thread. */
    private var on = false
    /** The window while there is one; its own thread. */
    private var pixel: View? = null

    /** Holds the touch, or lets go of it. */
    fun hold(want: Boolean) {
        if (want == on) return
        on = want
        handler.post { if (want) put() else take() }
    }

    fun end() {
        hold(false)
        thread.quitSafely()
    }

    private fun put() {
        val view = View(plain)
        val p = WindowManager.LayoutParams(
            1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "Spicy Lyrics status bar touch"
            @Suppress("DEPRECATION")
            systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
        runCatching { windows.addView(view, p); pixel = view }
    }

    private fun take() {
        pixel?.let { runCatching { windows.removeViewImmediate(it) } }
        pixel = null
    }

    /** Has the pixel drawn by the processor: the graphics chip would need as long to get ready for it as for a whole screen, and the panel is waiting for it. */
    private class Plain(base: Context) : ContextWrapper(base) {
        private val info = ApplicationInfo(base.applicationInfo).apply { flags = flags and ApplicationInfo.FLAG_HARDWARE_ACCELERATED.inv() }
        override fun getApplicationInfo(): ApplicationInfo = info
    }
}
