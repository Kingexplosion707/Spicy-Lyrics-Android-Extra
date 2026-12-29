package com.tx24.spicyplayer.shade.system

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.Paint
import android.graphics.Rect
import android.hardware.HardwareBuffer
import android.os.Build
import android.os.SystemClock
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.tx24.spicyplayer.lyrics.spicy.canvas.StackBlur
import com.tx24.spicyplayer.nativecore.SpicyNative
import java.nio.IntBuffer
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * What shows behind the cards: the screen as it was when the finger landed, or the song's cover.
 * It's taken once, made small and blurred (in Rust, where it's there), and dropped as the panel
 * closes: nothing is blurred while the panel is open, and the picture never leaves memory.
 */
internal class ShadeBackdropPicture(private val service: AccessibilityService) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "shade-backdrop").apply { priority = Thread.NORM_PRIORITY + 1 } }
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var turns = 0
    /** Whose picture is wanted now. */
    private var asked = 0
    private var tookAt = 0L

    /** The last picture of the screen, kept for as long as Android wouldn't take another. */
    private class Shot(val turn: Int, var near: ImageBitmap? = null, var far: ImageBitmap? = null)
    private var shot: Shot? = null
    private val forget = Runnable { shot = null }

    /** How strong the blur is, in percent. */
    @Volatile var strength = 100
    /** Softly blurred for the whole panel, and barely blurred for the glass to bend. */
    var far by mutableStateOf<ImageBitmap?>(null)
        private set
    var near by mutableStateOf<ImageBitmap?>(null)
        private set

    /**
     * Pictures the screen as it is now. Android allows about three a second: a finger back on the
     * bar sooner than that gets the last one again, and the screen has hardly changed since.
     */
    fun takeScreen() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        main.removeCallbacks(forget)
        val now = SystemClock.uptimeMillis()
        shot?.takeIf { now - tookAt < AGAIN_MS }?.let { last ->
            asked = last.turn
            near = last.near
            far = last.far
            return
        }
        tookAt = now
        asked = ++turns
        shot = Shot(asked)
        runCatching { shoot(asked) }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun shoot(turn: Int) {
        service.takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                result.hardwareBuffer.use { buffer ->
                    val small = runCatching { read(buffer, result.colorSpace) }.getOrNull()
                    if (small != null) return soften(small, turn)
                    val screen = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace) ?: return
                    val plain = screen.copy(Bitmap.Config.ARGB_8888, false) ?: return
                    screen.recycle()
                    make(plain, turn, shrink = SHRINK)
                    plain.recycle()
                }
            }

            // A secure app or too soon after the last: the panel uses its solid colour.
            override fun onFailure(errorCode: Int) = Unit
        })
    }

    /**
     * The screen made small straight from the memory it's in. Copying the bitmap goes through the
     * thread that draws the panel, all of it, right as a pull begins: that's kept for a phone where
     * this can't be done.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun read(buffer: HardwareBuffer, colours: ColorSpace): Bitmap? {
        val w = (buffer.width / SHRINK).toInt().coerceAtLeast(1)
        val h = (buffer.height / SHRINK).toInt().coerceAtLeast(1)
        val pixels = SpicyNative.smallScreen(buffer, w, h) ?: return null
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888, true, colours).apply { copyPixelsFromBuffer(IntBuffer.wrap(pixels)) }
    }

    /** The song's cover in place of the screen. */
    fun useCover(cover: Bitmap?) {
        asked = ++turns
        val turn = asked
        if (cover == null || cover.isRecycled) return clear()
        worker.execute {
            runCatching {
                val plain = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && cover.config == Bitmap.Config.HARDWARE) cover.copy(Bitmap.Config.ARGB_8888, false) else cover
                // Cut to about a phone's shape first, so it isn't squeezed when it's stretched over the screen.
                val w = (plain.height * 0.46f).toInt().coerceIn(1, plain.width)
                make(Bitmap.createBitmap(plain, (plain.width - w) / 2, 0, w, plain.height), turn, shrink = (plain.height / 200f).coerceAtLeast(1f))
            }
        }
    }

    private fun make(plain: Bitmap, turn: Int, shrink: Float) {
        val w = (plain.width / shrink).toInt().coerceAtLeast(1)
        val h = (plain.height / shrink).toInt().coerceAtLeast(1)
        // Halved first: straight to an eighth would skip pixels and shimmer.
        val half = Bitmap.createScaledBitmap(plain, (w * 2).coerceAtLeast(1), (h * 2).coerceAtLeast(1), true)
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(half, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        soften(small, turn)
    }

    private fun soften(small: Bitmap, turn: Int) {
        val w = small.width
        val h = small.height
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        val part = strength / 100f
        val by = (NEAR_RADIUS * part).roundToInt()
        if (by > 0) StackBlur.blurInPlace(pixels, w, h, by, PASSES)
        val close = picture(pixels, w, h)
        val more = (FAR_RADIUS * part).roundToInt()
        if (more > 0) StackBlur.blurInPlace(pixels, w, h, more, PASSES)
        val soft = picture(pixels, w, h)
        main.post {
            shot?.takeIf { it.turn == turn }?.let { it.near = close; it.far = soft }
            if (turn != asked) return@post
            near = close
            far = soft
        }
    }

    private fun picture(pixels: IntArray, w: Int, h: Int): ImageBitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()

    fun clear() {
        asked = ++turns
        near = null
        far = null
        main.removeCallbacks(forget)
        main.postDelayed(forget, AGAIN_MS)
    }

    fun destroy() {
        clear()
        worker.shutdown()
    }

    private companion object {
        const val AGAIN_MS = 350L
        const val SHRINK = 8f
        const val NEAR_RADIUS = 2
        const val FAR_RADIUS = 9
        const val PASSES = 2
    }
}
