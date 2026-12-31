package com.tx24.spicyplayer.shade.lock

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Region
import android.os.Build
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.tx24.spicyplayer.smooth.SmoothCheck
import com.tx24.spicyplayer.smooth.SmoothWindow
import com.tx24.spicyplayer.ui.ComposeWindowOwner
import kotlin.math.abs

/**
 * The lock panel's own window, over Android's lock screen, which stays up and locked under it. It
 * never takes the focus, so keys, the screen's timeout and Android's own fingerprint and face go on
 * as they would without it, and touches on the fingerprint sensor go through a hole in it. Main thread only.
 */
internal class LockWindow(
    private val context: Context,
    /** A touch went through to Android's lock screen. */
    private val onOutside: () -> Unit,
    /** Pulled down from the top edge. */
    private val onTopPull: () -> Unit,
    private val content: @Composable () -> Unit,
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var root: Root? = null
    private var owner: ComposeWindowOwner? = null
    private var params: WindowManager.LayoutParams? = null
    var stance = LockStance.Gone
        private set
    val view: View? get() = root
    /** The fingerprint sensor, in this window's px, where the phone has one under the screen. */
    var hole: Rect? = null
        set(value) { if (field != value) { field = value; root?.cut() } }
    /** From how high up a pull counts as one from the top edge, px. */
    var topEdge = 0

    /** Puts it together without showing it. False when Android won't have the window. */
    fun prepare(): Boolean {
        if (root != null) return true
        val windowOwner = ComposeWindowOwner()
        val frame = Root(context).apply {
            setBackgroundColor(Color.BLACK)
            addView(ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent(content)
            })
        }
        windowOwner.attach(frame)
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, UNTOUCHED, PixelFormat.TRANSLUCENT,
        ).apply {
            alpha = 0f
            gravity = Gravity.TOP
            title = "Spicy Lyrics lock screen"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        return runCatching {
            root = frame
            owner = windowOwner
            params = p
            SmoothCheck.watch(SmoothWindow.Lock, frame)
            windows.addView(frame, p)
            true
        }.getOrElse { destroy(); false }
    }

    /**
     * Goes over to [next] at once; what's drawn in it fades by itself. Not to be seen, it isn't
     * hidden but clear, with black drawn in it: a hidden window has its surface taken away, and may
     * not get to draw again before the screen is off, or while the always-on display is being put
     * together, which is just when it has to be there. Clear, it's left out of what's put on screen.
     *
     * [softly]: black fades away to nothing and isn't cut off. Only with the screen on, since
     * nothing moves on one that's off.
     */
    fun take(next: LockStance, softly: Boolean = false) {
        if (next == stance) return
        if (next != LockStance.Gone && !prepare()) return
        val before = stance
        stance = next
        val frame = root ?: return
        frame.animate().cancel()
        frame.alpha = 1f
        if (softly && before == LockStance.Dark && next == LockStance.Clear) {
            frame.animate().alpha(0f).setDuration(SOFTLY_MS).withEndAction {
                if (stance != next) return@withEndAction
                settle(frame, next)
                // Black again in what's drawn, for the next time, once the window itself is surely clear.
                frame.postDelayed({ if (stance == next) frame.alpha = 1f }, SOFTLY_MS * 2)
            }
            return
        }
        settle(frame, next)
    }

    private fun settle(frame: Root, next: LockStance) {
        if (next != LockStance.Shown) frame.stayOn(false)
        val p = params ?: return
        owner?.setActive(next == LockStance.Shown)
        // Black in every stance but the one where the panel draws its own.
        frame.setBackgroundColor(if (next == LockStance.Shown) Color.TRANSPARENT else Color.BLACK)
        val alpha = if (next == LockStance.Clear || next == LockStance.Gone) 0f else 1f
        val flags = if (next == LockStance.Shown) TOUCHED else UNTOUCHED
        if (p.alpha != alpha || p.flags != flags) {
            p.alpha = alpha
            p.flags = flags
            runCatching { windows.updateViewLayout(frame, p) }
        }
    }

    /** Still to be seen, but no longer in the way of a finger: on its way out. */
    fun letGo() {
        val p = params ?: return
        if (p.flags == UNTOUCHED) return
        p.flags = UNTOUCHED
        root?.let { runCatching { windows.updateViewLayout(it, p) } }
    }

    fun destroy() {
        val frame = root
        root = null
        params = null
        stance = LockStance.Gone
        owner?.destroy()
        owner = null
        if (frame != null) runCatching { windows.removeView(frame) }
    }

    private inner class Root(context: Context) : FrameLayout(context) {
        private var fromTop = false
        private var pulled = false
        private var downX = 0f
        private var downY = 0f

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            if (changed) cut()
        }

        /** Leaves the fingerprint sensor out of what this window takes touches on. */
        fun cut() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || width == 0) return
            val surface = rootSurfaceControl ?: return
            surface.setTouchableRegion(hole?.let { Region(0, 0, width, height).apply { op(it, Region.Op.DIFFERENCE) } })
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            post(::cut)
        }

        private val settled = Runnable { stayOn(false) }

        /**
         * Android's lock screen has touches not count for the screen's timeout, and counts its own by
         * itself; ones on this window it isn't told of. So the screen is kept on while a finger is
         * at it, and the usual time starts again after that.
         */
        fun stayOn(on: Boolean) {
            removeCallbacks(settled)
            if (keepScreenOn != on) keepScreenOn = on
        }

        /** A pull from the top edge is Android's; everything else is the panel's. */
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_OUTSIDE -> { onOutside(); return true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { removeCallbacks(settled); postDelayed(settled, SETTLED_MS) }
                MotionEvent.ACTION_DOWN -> {
                    stayOn(true)
                    downX = event.x
                    downY = event.y
                    fromTop = event.y <= topEdge
                    pulled = false
                }
                MotionEvent.ACTION_MOVE -> if (fromTop && !pulled) {
                    val down = event.y - downY
                    val far = 24 * resources.displayMetrics.density
                    if (down > far && down > abs(event.x - downX)) {
                        pulled = true
                        val cancel = MotionEvent.obtain(event).apply { action = MotionEvent.ACTION_CANCEL }
                        super.dispatchTouchEvent(cancel)
                        cancel.recycle()
                        onTopPull()
                    }
                }
            }
            return if (pulled) true else super.dispatchTouchEvent(event)
        }
    }

    private companion object {
        const val SOFTLY_MS = 180L
        /** One touch often follows another. */
        const val SETTLED_MS = 1_500L
        const val ALWAYS = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        const val TOUCHED = ALWAYS or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        /** Nor told of touches elsewhere: it's there, clear, while the phone is in use. */
        const val UNTOUCHED = ALWAYS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
    }
}
