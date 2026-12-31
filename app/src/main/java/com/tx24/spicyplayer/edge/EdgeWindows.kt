package com.tx24.spicyplayer.edge

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tx24.spicyplayer.smooth.SmoothCheck
import com.tx24.spicyplayer.smooth.SmoothWindow

/**
 * The windows the light over every app draws in: four strips along the screen's edges
 * ([edgeStrips]) instead of one over all of it, so nothing at all lies over the middle, where an
 * app that refuses touches under another's window (a bank's, say) has its buttons.
 *
 * Touches go through them. Android only allows that through a window that's a fifth see-through,
 * so the light is that much fainter here than on the wallpaper. Android itself keeps them under
 * the keyboard, the status bar's icons and the lock screen, and hides them over its permission
 * questions.
 *
 * Plain views, drawn once a frame by [EdgeOverlayService]: no Compose runtime kept going for it.
 * Main thread only.
 */
@RequiresApi(Build.VERSION_CODES.O)
internal class EdgeWindows(context: Context, private val paint: DrawScope.(part: EdgeRect) -> Unit) {
    private val windowContext: Context = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        context.createDisplayContext(context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY))
            .createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
    } else context
    private val manager = windowContext.getSystemService(WindowManager::class.java)
    private var density = Density(windowContext)
    /** The screen's corners and camera, as it stood when these went up. */
    var phone: PhoneScreen = PhoneScreen.NONE
        private set
    private var strips: List<Strip> = emptyList()

    /** The screen they were put up for. */
    private var fitted: Triple<Int, Int, Int>? = null

    /** The screen has been turned, or changed size, since they went up. */
    fun outgrown(): Boolean = screenNow() != fitted

    val shown: Boolean get() = strips.isNotEmpty()

    /** Puts them up (again, for a new size or look); false when Android won't have them. */
    fun show(look: EdgeLook): Boolean {
        remove()
        val screen = screenNow()
        fitted = screen
        val (width, height) = screen
        phone = PhoneScreen.of(windowContext)
        density = Density(windowContext)
        val dp = density.density
        val corner = look.corner?.times(dp) ?: phone.radii?.max() ?: (DEFAULT_CORNER_DP * dp)
        val ring = phone.camera?.takeIf { look.cameraRing }?.let {
            val out = look.ringDepth * dp
            EdgeRect(it.left - out, it.top - out, it.right + out, it.bottom + out)
        }
        val added = ArrayList<Strip>()
        val done = runCatching {
            for (part in edgeStrips(width, height, look.depth * dp, corner, ring, look.sides)) {
                val strip = Strip(windowContext, part, width.toFloat(), height.toFloat())
                manager.addView(strip, params(part))
                added += strip
            }
        }.isSuccess
        strips = added
        if (!done) remove()
        return done
    }

    fun remove() {
        val old = strips
        strips = emptyList()
        for (strip in old) runCatching { manager.removeView(strip) }
    }

    fun redraw() {
        for (strip in strips) strip.invalidate()
    }

    @SuppressLint("RtlHardcoded")
    private fun params(part: EdgeRect) = WindowManager.LayoutParams(
        (part.right - part.left).toInt(), (part.bottom - part.top).toInt(), part.left.toInt(), part.top.toInt(),
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        alpha = TOUCH_THROUGH_ALPHA
        title = "Screen edge visualizer"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) setFitInsetsTypes(0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    /** The whole screen's width and height, the way up it is now, and which way that is. */
    @Suppress("DEPRECATION")
    private fun screenNow(): Triple<Int, Int, Int> {
        val display = windowContext.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val size = Point()
        display.getRealSize(size)
        return Triple(size.x.coerceAtLeast(1), size.y.coerceAtLeast(1), display.rotation)
    }

    /** One strip: the whole screen's light, moved so its own part lands on it. */
    @SuppressLint("ViewConstructor")
    private inner class Strip(context: Context, private val part: EdgeRect, private val fullWidth: Float, private val fullHeight: Float) : View(context) {
        private val scope = CanvasDrawScope()

        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            // The app under it picks the screen's rate, not this.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                setRequestedFrameRate(REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE)
            }
            SmoothCheck.watch(SmoothWindow.Edge, this)
        }

        override fun onDraw(canvas: android.graphics.Canvas) {
            val size = Size(width.toFloat(), height.toFloat())
            scope.draw(density, LayoutDirection.Ltr, Canvas(canvas), size) {
                inset(-part.left, -part.top, part.left + size.width - fullWidth, part.top + size.height - fullHeight) { paint(part) }
            }
        }
    }

    private companion object {
        /** Android 12 blocks touches through windows over 0.8; exactly that can round over it. */
        const val TOUCH_THROUGH_ALPHA = 0.78f
    }
}
