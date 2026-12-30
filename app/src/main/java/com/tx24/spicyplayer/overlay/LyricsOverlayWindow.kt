package com.tx24.spicyplayer.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.tx24.spicyplayer.power.PhoneHeat
import com.tx24.spicyplayer.shade.ShadeCover
import com.tx24.spicyplayer.smooth.SmoothCheck
import com.tx24.spicyplayer.smooth.SmoothWindow
import com.tx24.spicyplayer.ui.ComposeWindowOwner
import com.tx24.spicyplayer.ui.FramePace
import com.tx24.spicyplayer.ui.pacedComposition
import com.tx24.spicyplayer.ui.settings.AppSettings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The lyrics overlay's window, floating over other apps: adding and removing it, dragging it,
 * locking it in place and letting touches pass through it. Its place is kept as a fraction of
 * the room it can move in, so it stays put across rotations and screen sizes.
 *
 * Hiding it keeps the window (empty, letting every touch through) for [PARK_MS], so showing it
 * again (leaving the home screen, the song playing again) doesn't lay every line out anew; only
 * after that is it removed. [destroy] removes it at once.
 *
 * [content] draws inside; [LyricsOverlayService] keeps the song and lyrics, and does what a tap or
 * a swipe on it asks for ([onAct]).
 */
internal class LyricsOverlayWindow(
    private val context: Context,
    private val onAct: (OverlayTap) -> Unit,
    private val content: @Composable () -> Unit,
) {
    private val windowContext: Context = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val manager = context.getSystemService(WindowManager::class.java)
        @Suppress("DEPRECATION")
        context.createDisplayContext(manager.defaultDisplay)
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    } else context
    private val windowManager = windowContext.getSystemService(WindowManager::class.java)
    private val prefs = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private var root: DragFrame? = null
    private var owner: ComposeWindowOwner? = null
    private var params: WindowManager.LayoutParams? = null
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private val release = Runnable { destroy() }

    /** Showing: Compose state, so what draws inside rests while it's hidden. */
    private val showing = androidx.compose.runtime.mutableStateOf(false)
    val isShown: Boolean get() = showing.value

    /** Shows it; false without the "Display over other apps" permission or when the window can't be added. */
    fun show(): Boolean {
        if (!Settings.canDrawOverlays(context)) return false
        val parked = root
        if (parked != null) {
            main.removeCallbacks(release)
            if (!showing.value) {
                showing.value = true
                parked.visibility = View.VISIBLE
            }
            applyBehaviour()
            return root != null
        }
        val windowOwner = ComposeWindowOwner()
        val frame = DragFrame(windowContext).apply {
            addView(ComposeView(windowContext).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
                setParentCompositionContext(pacedComposition(FramePace { ShadeCover.step(PhoneHeat.front(0L)) }, windowOwner.lifecycle))
                setContent(content)
            })
        }
        windowOwner.attach(frame)
        val layout = WindowManager.LayoutParams(
            0, 0,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            flags(),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // The whole screen is its room, the status bar too, so it can sit right at the top.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        return runCatching {
            root = frame
            owner = windowOwner
            params = layout
            showing.value = true
            place(layout)
            frame.tellTap()
            SmoothCheck.watch(if (OverlayStyle.from(prefs) == OverlayStyle.StatusBar) SmoothWindow.StatusBar else SmoothWindow.Floating, frame)
            windowManager.addView(frame, layout)
            windowOwner.setActive(true)
            true
        }.getOrElse {
            destroy()
            false
        }
    }

    /** Hides it: the window stays, empty and letting touches through, until [PARK_MS] have passed. */
    fun hide() {
        val frame = root ?: return
        if (!showing.value) return
        showing.value = false
        frame.visibility = View.GONE
        applyBehaviour()
        main.removeCallbacks(release)
        main.postDelayed(release, PARK_MS)
    }

    /** Removes the window and ends what draws in it. */
    fun destroy() {
        main.removeCallbacks(release)
        val frame = root
        root = null
        params = null
        showing.value = false
        owner?.destroy()
        owner = null
        if (frame != null) runCatching { windowManager.removeView(frame) }
    }

    /** Re-reads the size, lock and click-through settings and the screen's size. */
    fun applyBehaviour() {
        val frame = root ?: return
        val p = params ?: return
        runCatching {
            p.flags = flags()
            p.alpha = windowAlpha()
            place(p)
            frame.tellTap()
            windowManager.updateViewLayout(frame, p)
        }.onFailure { destroy() }
    }

    /** The window's size from the settings, and its place from the saved fraction. */
    private fun place(p: WindowManager.LayoutParams) {
        val (availableW, availableH) = availableSize()
        val density = windowContext.resources.displayMetrics.density
        if (OverlayStyle.from(prefs) == OverlayStyle.StatusBar) {
            placeInStatusBar(p, availableW, density)
            return
        }
        p.gravity = Gravity.TOP or Gravity.START
        barSegments = null
        val widthPercent = prefs.getInt(PREF_WIDTH, DEFAULT_WIDTH_PERCENT).coerceIn(45, 100)
        p.width = (availableW * widthPercent / 100f).roundToInt().coerceAtLeast(1)
        p.height = (OverlaySize.from(prefs).heightDp * density).roundToInt().coerceAtMost(availableH)
        val travelX = (availableW - p.width).coerceAtLeast(0)
        val travelY = (availableH - p.height).coerceAtLeast(0)
        p.x = (prefs.getFloat(PREF_X, 0.5f).coerceIn(0f, 1f) * travelX).roundToInt()
        p.y = (prefs.getFloat(PREF_Y, DEFAULT_Y).coerceIn(0f, 1f) * travelY).roundToInt()
        p.alpha = windowAlpha()
    }

    /** Where the status bar style draws inside the window, clear of the camera; null in the other style. Compose state. */
    var barSegments by androidx.compose.runtime.mutableStateOf<List<BarSegment>?>(null)
        private set

    /**
     * The status bar style: a row as tall as the status bar, on both sides of the camera cutout or
     * the one picked, between the left and right edges set for it and moved up or down as set. Moved
     * clear below the camera, it takes the whole stretch between the edges.
     */
    private fun placeInStatusBar(p: WindowManager.LayoutParams, availableW: Int, density: Float) {
        val settings = AppSettings(prefs)
        val bar = statusBarArea()
        fun px(dp: Int) = (dp * density).roundToInt()
        val height = bar.heightPx.coerceAtLeast(px(24))
        val top = px(settings.overlayBarDown)
        val cutout = bar.cutout?.takeIf { top < it.bottom && top + height > it.top }
        val room = barRoom(
            screen = availableW,
            start = bar.startPx + px(settings.overlayBarStart),
            endRoom = bar.endPx + px(settings.overlayBarEnd.let { if (it == HideBar.END && PhoneBar.bare) HideBar.BARE_END else it }),
            cutoutLeft = cutout?.left,
            cutoutRight = cutout?.right,
            gap = px(CUTOUT_GAP_DP),
            side = settings.overlayBarSide,
            least = px(LEAST_WIDTH_DP),
        )
        p.gravity = Gravity.TOP or Gravity.LEFT
        p.x = room.x
        p.y = top
        p.width = room.width
        p.height = height
        p.alpha = windowAlpha()
        if (barSegments != room.segments) barSegments = room.segments
    }

    private class StatusBarArea(val heightPx: Int, val startPx: Int, val endPx: Int, val cutout: android.graphics.Rect?)

    /** The status bar's height and side insets, and the camera cutout at the top of the screen, if any. */
    @Suppress("DEPRECATION")
    private fun statusBarArea(): StatusBarArea {
        val density = windowContext.resources.displayMetrics.density
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val insets = windowManager.currentWindowMetrics.windowInsets
            val bar = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())
            return StatusBarArea(bar.top, bar.left, bar.right, insets.displayCutout?.boundingRectTop?.takeIf { !it.isEmpty })
        }
        val id = windowContext.resources.getIdentifier("status_bar_height", "dimen", "android")
        val height = if (id != 0) windowContext.resources.getDimensionPixelSize(id) else (24 * density).roundToInt()
        return StatusBarArea(height, 0, 0, null)
    }

    private fun savePlace(p: WindowManager.LayoutParams) {
        val (availableW, availableH) = availableSize()
        val travelX = (availableW - p.width).coerceAtLeast(0)
        val travelY = (availableH - p.height).coerceAtLeast(0)
        prefs.edit()
            .putFloat(PREF_X, if (travelX > 0) p.x.toFloat() / travelX else 0.5f)
            .putFloat(PREF_Y, if (travelY > 0) p.y.toFloat() / travelY else DEFAULT_Y)
            .apply()
    }

    /** The whole screen, where the window's coordinates live. */
    @Suppress("DEPRECATION")
    private fun availableSize(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            return bounds.width().coerceAtLeast(1) to bounds.height().coerceAtLeast(1)
        }
        val size = Point()
        windowManager.defaultDisplay.getSize(size)
        return size.x.coerceAtLeast(1) to size.y.coerceAtLeast(1)
    }

    private fun locked() = prefs.getBoolean(PREF_LOCKED, false)
    private fun clickThrough() = prefs.getBoolean(PREF_CLICK_THROUGH, false)

    /**
     * Hidden (parked), fully see-through, so it can never stand between a touch and the app under
     * it; letting touches through, just under what Android allows a touch to pass.
     */
    private fun windowAlpha(): Float = when {
        !showing.value -> 0f
        clickThrough() -> CLICK_THROUGH_ALPHA
        else -> 1f
    }

    private fun flags(): Int {
        val base = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        // Hidden (parked), it never takes a touch.
        return if (clickThrough() || !showing.value) {
            base or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else base
    }

    /**
     * Takes every touch for itself: a drag moves the window, or while it's held in place (locked, or
     * in the status bar) skips songs if that's on; a tap, or two, does what's set for it.
     */
    @SuppressLint("ViewConstructor")
    private inner class DragFrame(context: Context) : FrameLayout(context) {
        private var startX = 0
        private var startY = 0
        private var downX = 0f
        private var downY = 0f
        /** The finger has gone further than a tap does. */
        private var strayed = false
        private var dragging = false
        private var held = false
        /** A tap waits to see whether another one follows. */
        private var waiting = false
        private val oneTap = Runnable {
            waiting = false
            performClick()
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val p = params ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragging = false
                    strayed = false
                    held = locked() || OverlayStyle.from(prefs) == OverlayStyle.StatusBar
                    startX = p.x
                    startY = p.y
                    downX = event.rawX
                    downY = event.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) strayed = true
                    if (!strayed || held) return true
                    dragging = true
                    val (availableW, availableH) = availableSize()
                    val rtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
                    p.x = (startX + dx.toInt() * if (rtl) -1 else 1).coerceIn(0, (availableW - p.width).coerceAtLeast(0))
                    p.y = (startY + dy.toInt()).coerceIn(0, (availableH - p.height).coerceAtLeast(0))
                    runCatching { windowManager.updateViewLayout(this, p) }.onFailure { destroy() }
                }
                MotionEvent.ACTION_UP -> when {
                    dragging -> savePlace(p)
                    strayed -> if (AppSettings(prefs).overlaySwipe) {
                        act(swiped(event.rawX - downX, event.rawY - downY, SWIPE_DP * resources.displayMetrics.density))
                    }
                    event.eventTime - event.downTime < ViewConfiguration.getLongPressTimeout() -> tapped()
                }
                // Taken over by the system halfway: it stays where it was dragged to.
                MotionEvent.ACTION_CANCEL -> if (dragging) savePlace(p)
            }
            return true
        }

        private fun tapped() {
            val double = AppSettings(prefs).overlayDoubleTap
            when {
                double == OverlayTap.Nothing -> performClick()
                waiting -> {
                    forgetTap()
                    act(double)
                }
                else -> {
                    waiting = true
                    postDelayed(oneTap, ViewConfiguration.getDoubleTapTimeout().toLong())
                }
            }
        }

        private fun forgetTap() {
            removeCallbacks(oneTap)
            waiting = false
        }

        /** One tap, a screen reader's too. */
        override fun performClick(): Boolean {
            super.performClick()
            act(AppSettings(prefs).overlayTap)
            return true
        }

        private fun act(what: OverlayTap) {
            if (what == OverlayTap.Nothing) return
            if (AppSettings(prefs).touchHaptics) performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onAct(what)
        }

        /** Has a screen reader say what a tap does. */
        fun tellTap() {
            val tap = AppSettings(prefs).overlayTap
            isClickable = tap != OverlayTap.Nothing
            contentDescription = if (isClickable) "Lyrics overlay: ${tap.label}" else null
        }

        override fun onDetachedFromWindow() {
            forgetTap()
            super.onDetachedFromWindow()
        }
    }

    companion object {
        const val PREF_X = "overlayX"
        const val PREF_Y = "overlayY"
        const val PREF_WIDTH = "overlayWidth"
        const val PREF_LOCKED = "overlayLocked"
        const val PREF_CLICK_THROUGH = "overlayClickThrough"
        const val DEFAULT_WIDTH_PERCENT = 94
        /** Near the top by default, under the status bar. */
        private const val DEFAULT_Y = 0.06f
        /** The status bar style stops this short of the camera cutout. */
        private const val CUTOUT_GAP_DP = 8
        /** ...and is at least this wide on a side. */
        private const val LEAST_WIDTH_DP = 40
        /**
         * Android 12+ blocks touches that pass through another app's window more opaque than
         * 0.8, so a click-through overlay is drawn a little under it (exactly 0.8 can round over).
         */
        private const val CLICK_THROUGH_ALPHA = 0.75f
        /** A finger that goes this far sideways over the overlay held in place skips a song. */
        private const val SWIPE_DP = 48f
        /** How long a hidden overlay keeps its window before it's removed. */
        private const val PARK_MS = 90_000L
    }
}

/** What the overlay looks like: the lyrics as on the lyrics screen, or one line in the status bar. */
internal enum class OverlayStyle(val label: String) {
    Full("Lyrics"),
    StatusBar("Status bar");

    companion object {
        const val PREF = "overlayStyle"
        fun from(prefs: android.content.SharedPreferences): OverlayStyle =
            runCatching { valueOf(prefs.getString(PREF, Full.name)!!) }.getOrDefault(Full)
    }
}

/** How big the overlay is: its height, and its lyrics' size against the lyrics screen's. */
internal enum class OverlaySize(val label: String, val heightDp: Int, val fontScale: Float) {
    Small("Small", 130, 0.62f),
    Medium("Medium", 180, 0.78f),
    Large("Large", 240, 0.95f);

    companion object {
        const val PREF = "overlaySize"
        fun from(prefs: android.content.SharedPreferences): OverlaySize =
            runCatching { valueOf(prefs.getString(PREF, Medium.name)!!) }.getOrDefault(Medium)
    }
}
