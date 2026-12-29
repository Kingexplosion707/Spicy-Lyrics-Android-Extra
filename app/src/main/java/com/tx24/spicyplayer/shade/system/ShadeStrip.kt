package com.tx24.spicyplayer.shade.system

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import com.tx24.spicyplayer.shade.BarSwipe
import com.tx24.spicyplayer.shade.BarTap
import com.tx24.spicyplayer.shade.DoubleTap
import com.tx24.spicyplayer.shade.PullGesture
import com.tx24.spicyplayer.ui.settings.AppSettings
import kotlin.math.abs

/**
 * An invisible strip over the status bar that takes the pull: the panel follows the finger from
 * the first few pixels. It also reads the bar's own gestures (a sideways swipe, a double tap, a
 * hold), and hands a plain tap on to what's under it, so the call and Live Update chips there
 * keep working. While the bar is hidden (a video, a game) it lets every touch through.
 */
internal class ShadeStrip(
    private val service: ShadeService,
    private val settings: AppSettings,
    private val controller: ShadeController,
) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var view: StripView? = null
    private var params: WindowManager.LayoutParams? = null
    private var barShown = true
    private var passing = false
    /** The window that has the focus while a finger is on the strip ([hold]). */
    private var holder: View? = null

    fun show() {
        if (view != null) return
        val strip = StripView()
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, barHeight(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags(), PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            title = "Spicy Lyrics status bar"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        runCatching {
            windows.addView(strip, p)
            view = strip
            params = p
        }
    }

    fun hide() {
        main.removeCallbacksAndMessages(null)
        passing = false
        hold(false)
        view?.let { runCatching { windows.removeView(it) } }
        view = null
        params = null
    }

    /** The phone's status bar came or went ([ShadeService] sees its window; a window over the bar is told nothing about it). */
    fun barShown(shown: Boolean) {
        if (shown == barShown) return
        barShown = shown
        update()
    }

    /** The screen turned or changed size. */
    fun place() {
        val p = params ?: return
        p.height = barHeight()
        update()
    }

    /** Whether the screen is kept on ([ShadeController.keepAwake]): a flag on this window, which needs no permission. */
    fun update() {
        val v = view ?: return
        val p = params ?: return
        val flags = flags()
        android.util.Log.i("ShadeLog", "strip flags touchable=${flags and 16 == 0}")
        p.flags = flags
        runCatching { windows.updateViewLayout(v, p) }
    }

    private fun flags(): Int {
        var f = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (!barShown || passing) f = f or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        if (controller.keepingAwake) f = f or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        return f
    }

    /**
     * Keeps the touch while a finger is on the strip. Android takes a swipe down from the top away
     * from any window but its status bar once it has gone 24 dp, unless the window with the focus
     * asks for bars that only peek in. So one such window, a pixel nobody sees, has the focus
     * meanwhile, and leaves the keyboard be. A window of its own rather than a change to the strip:
     * adding one takes effect before this returns, and a flick is past 24 dp a frame later.
     */
    private fun hold(on: Boolean) {
        if (on == (holder != null)) return
        holder?.let { runCatching { windows.removeViewImmediate(it) } }
        holder = null
        if (!on) return
        val pixel = View(service)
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
        runCatching { windows.addView(pixel, p); holder = pixel }
    }

    private fun barHeight(): Int = controller.barHeight()

    /** Taps where the finger did, with the strip out of the way for that moment. */
    private fun passTap(x: Float, y: Float) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        passing = true
        update()
        main.postDelayed({
            val tap = GestureDescription.StrokeDescription(Path().apply { moveTo(x.coerceAtLeast(0f), y.coerceAtLeast(0f)) }, 0, TAP_MS)
            service.dispatchGesture(GestureDescription.Builder().addStroke(tap).build(), object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) = back()
                override fun onCancelled(gestureDescription: GestureDescription?) = back()
            }, main)
            main.postDelayed(::back, PASS_MS)
        }, SETTLE_MS)
    }

    private fun back() {
        if (!passing) return
        passing = false
        update()
    }

    @SuppressLint("ViewConstructor")
    private inner class StripView : View(service) {
        private val density = resources.displayMetrics.density
        private val gesture = PullGesture(ViewConfiguration.get(context).scaledTouchSlop.toFloat(), { controller.travelPx }, 700f * density)
        private val double = DoubleTap(ViewConfiguration.getDoubleTapTimeout().toLong(), 60f * density)
        private var velocity: VelocityTracker? = null
        private var allowed = false
        private var longPressed = false
        private var startX = 0f
        private var downAt = 0L
        private val longPress = Runnable {
            longPressed = true
            controller.barTap(settings.shadeBarHold)
        }
        private var pendingTap: Runnable? = null

        init { importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            android.util.Log.i("ShadeLog", "touch ${event.actionMasked} ${event.rawX.toInt()},${event.rawY.toInt()} ${gesture.kind}")
            val x = event.rawX
            val y = event.rawY
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    allowed = service.mayOpen()
                    longPressed = false
                    if (allowed) hold(true)
                    startX = x
                    downAt = SystemClock.uptimeMillis()
                    velocity?.recycle()
                    velocity = VelocityTracker.obtain()
                    // First: which panel it is says how far the pull goes.
                    if (allowed) controller.fingerDown(gesture.across(x, controller.screenWidth.toFloat()))
                    gesture.down(x, y)
                    if (settings.shadeBarHold != BarTap.Off) postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> moved(x, y)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPress)
                    val up = event.actionMasked == MotionEvent.ACTION_UP
                    // A quick flick can be over, or taken away, before a single move has been told.
                    moved(x, y)
                    velocity?.addMovement(event)
                    velocity?.computeCurrentVelocity(1000)
                    val speed = gesture.speed(velocity?.yVelocity ?: 0f)
                    velocity?.recycle()
                    velocity = null
                    when (gesture.kind) {
                        PullGesture.Kind.Pull -> if (allowed && !longPressed) {
                            // Taken away while still going down, Android has given it to its own shade after
                            // all: the pull was meant, so it opens (and closes that one under it).
                            controller.pullEnd(if (up) gesture.opens(gesture.progress(y), speed) else speed >= 0f && service.mayOpen(), if (up) speed else 0f)
                        }
                        PullGesture.Kind.Sideways -> if (allowed && !longPressed) controller.barSwipe((x - startX) / controller.screenWidth, start = false, done = true)
                        PullGesture.Kind.Waiting -> if (up && !longPressed && abs(x - startX) < 24f * density) tapped(x, y)
                        PullGesture.Kind.Ignored -> Unit
                    }
                    if (gesture.kind != PullGesture.Kind.Pull) controller.fingerLeft()
                    hold(false)
                    return true
                }
            }
            velocity?.addMovement(event)
            return true
        }

        private fun moved(x: Float, y: Float) {
            val was = gesture.kind
            val now = gesture.move(x, y, settings.shadeBarSwipe != BarSwipe.Off)
            if (now != PullGesture.Kind.Waiting) removeCallbacks(longPress)
            if (longPressed || !allowed) return
            when (now) {
                PullGesture.Kind.Pull -> {
                    if (was == PullGesture.Kind.Waiting) controller.pullStart(gesture.across(x, controller.screenWidth.toFloat()))
                    controller.pullTo(gesture.progress(y))
                }
                PullGesture.Kind.Sideways -> controller.barSwipe((x - startX) / controller.screenWidth, start = was == PullGesture.Kind.Waiting, done = false)
                else -> Unit
            }
        }

        private fun tapped(x: Float, y: Float) {
            if (settings.shadeBarDouble == BarTap.Off) return passTap(x, y)
            pendingTap?.let(::removeCallbacks)
            if (double.tap(SystemClock.uptimeMillis(), x)) {
                pendingTap = null
                controller.barTap(settings.shadeBarDouble)
            } else {
                // Only one tap after all: it's for what's under the strip.
                pendingTap = Runnable { passTap(x, y) }.also { postDelayed(it, ViewConfiguration.getDoubleTapTimeout().toLong()) }
            }
        }
    }

    private companion object {
        const val TAP_MS = 40L
        /** Android needs a moment to route touches past a window that just stopped taking them. */
        const val SETTLE_MS = 40L
        const val PASS_MS = 400L
    }
}
