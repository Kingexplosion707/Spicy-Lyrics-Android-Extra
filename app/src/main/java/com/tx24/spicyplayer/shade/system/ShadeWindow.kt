package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.tx24.spicyplayer.smooth.SmoothCheck
import com.tx24.spicyplayer.smooth.SmoothWindow
import com.tx24.spicyplayer.ui.ComposeWindowOwner

/**
 * The panel's own window, over everything the way the phone's shade is. Between openings it stays
 * put together but invisible: laid out, so the next pull has something to show at once, with no
 * picture held for it and its composition at rest. Main thread only.
 */
internal class ShadeWindow(
    private val context: Context,
    private val onBack: () -> Unit,
    private val onLeave: () -> Unit,
    private val content: @Composable () -> Unit,
) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var root: Root? = null
    private var owner: ComposeWindowOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private var typing = false
    /** Drawn with nothing to see, for a pull that may come ([ready]). */
    private var waiting = false
    private val sleep = Runnable { if (!shown && !waiting) owner?.setActive(false) }
    private val giveUp = Runnable { rest() }

    val exists: Boolean get() = root != null
    val view: View? get() = root
    var shown = false
        private set

    /** Puts it together without showing it. False when Android won't have the window. */
    fun prepare(): Boolean {
        if (root != null) return true
        val windowOwner = ComposeWindowOwner()
        val frame = Root(context).apply {
            visibility = View.INVISIBLE
            addView(ComposeView(context).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setContent(content)
            })
        }
        windowOwner.attach(frame)
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, HIDDEN, PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP
            title = "Spicy Lyrics control centre"
            // What's under it may have asked for a slower screen, as the lyrics screen does: that isn't for this.
            preferredDisplayModeId = fastest()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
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
            SmoothCheck.watch(SmoothWindow.Shade, frame)
            windows.addView(frame, p)
            compose()
            true
        }.getOrElse { destroy(); false }
    }

    /** Awake just long enough to put together what changed while nobody was looking, with nothing drawn. */
    fun compose() {
        val frame = root ?: return
        if (shown || waiting) return
        owner?.setActive(true)
        frame.removeCallbacks(sleep)
        frame.postDelayed(sleep, COMPOSE_MS)
    }

    /**
     * Draws it with nothing to see, as a finger lands on the strip: the surface and everything on
     * it are there by the time the finger has gone far enough to pull it down. Until then every
     * touch goes to what's under it.
     */
    fun ready() {
        val frame = root ?: return
        if (shown || waiting) return
        waiting = true
        quicken()
        frame.removeCallbacks(sleep)
        owner?.setActive(true)
        frame.visibility = View.VISIBLE
        // Should nobody say that the finger has gone.
        frame.postDelayed(giveUp, WAIT_MS)
    }

    /** No pull came of it. */
    fun rest() {
        if (!waiting) return
        waiting = false
        val frame = root ?: return
        frame.removeCallbacks(giveUp)
        frame.visibility = View.INVISIBLE
        frame.postDelayed(sleep, REST_MS)
    }

    /**
     * Shows it for a pull, not yet taking touches or keys: the finger is still on the strip, which
     * gets every further one too, so changing the window for them would only cost the first frame.
     */
    fun show() {
        if (!prepare() || shown) return
        if (!waiting) quicken()
        shown = true
        waiting = false
        root?.removeCallbacks(giveUp)
        owner?.setActive(true)
        root?.visibility = View.VISIBLE
    }

    /** Fully open: takes touches, and the back gesture. */
    fun settle() { if (shown) flags(OPEN) }

    /** On its way out: touches go to what's under it again. */
    fun letGo() { if (shown) flags(HIDDEN) }

    fun hide() {
        if (!shown) return
        shown = false
        typing = false
        root?.visibility = View.INVISIBLE
        flags(HIDDEN)
        // A last frame for what the closing changed, then rest.
        root?.postDelayed(sleep, REST_MS)
    }

    /** Lets a reply bring up the keyboard; the window makes room for it, as the keyboard comes up under this one. */
    fun typing(on: Boolean) {
        if (typing == on) return
        typing = on
        if (!on) keyboard(0)
    }

    private fun keyboard(height: Int) {
        val p = params ?: return
        val frame = root ?: return
        val full = WindowManager.LayoutParams.MATCH_PARENT
        val want = if (height <= 0) full else (screenHeight() - height).coerceAtLeast(1)
        if (p.height == want) return
        p.height = want
        runCatching { windows.updateViewLayout(frame, p) }
    }

    /** Again before each opening: the screen may have been set to another size since, which this must leave alone. */
    private fun quicken() {
        val p = params ?: return
        val mode = fastest()
        if (p.preferredDisplayModeId == mode) return
        p.preferredDisplayModeId = mode
        runCatching { windows.updateViewLayout(root ?: return, p) }
    }

    /** The screen's quickest mode at the size it's set to, for as long as this window shows; the phone's own limit still holds. */
    @Suppress("DEPRECATION")
    private fun fastest(): Int {
        val display = windows.defaultDisplay
        val now = display.mode
        return display.supportedModes.filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
            .maxByOrNull { it.refreshRate }?.modeId ?: 0
    }

    @Suppress("DEPRECATION")
    private fun screenHeight(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) windows.maximumWindowMetrics.bounds.height()
        else android.graphics.Point().also { windows.defaultDisplay.getRealSize(it) }.y

    private fun flags(value: Int) {
        val p = params ?: return
        val frame = root ?: return
        if (p.flags == value) return
        p.flags = value
        runCatching { windows.updateViewLayout(frame, p) }
        frame.backTaken(value == OPEN)
    }

    fun destroy() {
        val frame = root
        root = null
        params = null
        shown = false
        waiting = false
        owner?.destroy()
        owner = null
        if (frame != null) runCatching { windows.removeView(frame) }
    }

    private inner class Root(context: Context) : FrameLayout(context) {
        private var registered: Any? = null

        fun backTaken(on: Boolean) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
            val dispatcher = findOnBackInvokedDispatcher() ?: return
            val old = registered as? OnBackInvokedCallback
            if (on && old == null) {
                val callback = OnBackInvokedCallback { onBack() }
                dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
                registered = callback
            } else if (!on && old != null) {
                dispatcher.unregisterOnBackInvokedCallback(old)
                registered = null
            }
        }

        /** This finger came down on the edge that Android's own swipe home starts from. */
        private var fromEdge = false

        /** The swipe home takes the finger from here, and says so nowhere else when home is what's behind already. */
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) fromEdge = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && windows.maximumWindowMetrics.let {
                val edge = it.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.mandatorySystemGestures()).bottom
                edge > 0 && event.rawY >= it.bounds.bottom - edge
            }
            val taken = super.dispatchTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_CANCEL && fromEdge) post { onLeave() }
            return taken
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBack()
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && typing) {
                val up = insets.isVisible(WindowInsets.Type.ime())
                val height = insets.getInsets(WindowInsets.Type.ime()).bottom
                if (up && height > 0) post { if (typing) keyboard(height) }
                else if (!up && params?.height != WindowManager.LayoutParams.MATCH_PARENT) post { keyboard(0) }
            }
            return super.onApplyWindowInsets(insets)
        }
    }

    private companion object {
        const val BASE = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        const val OPEN = BASE
        const val HIDDEN = BASE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        const val COMPOSE_MS = 1_200L
        const val REST_MS = 120L
        const val WAIT_MS = 5_000L
    }
}
