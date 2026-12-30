package com.tx24.spicyplayer.shade.lock

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.tx24.spicyplayer.wallpaper.WallpaperIdlePicture

/**
 * What the lock panel has behind it with no song: the picture picked for the live wallpaper, or a
 * soft blend of the wallpaper's colours. The wallpaper itself Android keeps from apps.
 */
internal object LockPicture {
    /** Changes with each picture picked. */
    const val STAMP = WallpaperIdlePicture.PREF_STAMP

    /** The picture as it's shown, and the one the glass is made from. Off the main thread. */
    fun load(context: Context, whole: Boolean): Pair<ImageBitmap, Bitmap>? = runCatching {
        val screen = context.resources.displayMetrics
        val own = if (whole) WallpaperIdlePicture.load(context, screen.widthPixels, screen.heightPixels) else null
        val picture = own ?: blend(colours(context))
        picture.asImageBitmap() to picture
    }.getOrNull()

    private fun colours(context: Context): List<Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            val manager = WallpaperManager.getInstance(context)
            val found = runCatching { manager.getWallpaperColors(WallpaperManager.FLAG_LOCK) ?: manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
            val all = listOfNotNull(found?.primaryColor, found?.secondaryColor, found?.tertiaryColor).map { it.toArgb() }
            if (all.isNotEmpty()) return all
        }
        return listOf(0xFF3A4C8C.toInt(), 0xFF6B4A8E.toInt())
    }

    /** Small: it's stretched over the screen, and there's nothing sharp in it. */
    private fun blend(colours: List<Int>): Bitmap {
        val w = 135
        val h = 300
        val first = calm(colours[0])
        val second = calm(colours.getOrElse(1) { colours[0] })
        val third = calm(colours.getOrElse(2) { colours.getOrElse(1) { colours[0] } })
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        paint.shader = LinearGradient(0f, 0f, w * 0.4f, h.toFloat(), dim(first, 0.75f), dim(second, 0.55f), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        fun light(x: Float, y: Float, r: Float, colour: Int) {
            paint.shader = RadialGradient(x, y, r, colour and 0xFFFFFF or (0xB0 shl 24), colour and 0xFFFFFF, Shader.TileMode.CLAMP)
            canvas.drawCircle(x, y, r, paint)
        }
        light(w * 0.95f, h * 0.18f, w * 1.0f, second)
        light(w * 0.05f, h * 0.55f, w * 0.95f, third)
        light(w * 0.8f, h * 0.92f, w * 0.9f, first)
        return out
    }

    /** No brighter than white words read on. */
    private fun calm(colour: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(colour, hsv)
        hsv[2] = hsv[2].coerceIn(0.25f, 0.62f)
        return Color.HSVToColor(hsv)
    }

    private fun dim(colour: Int, by: Float) = Color.rgb((Color.red(colour) * by).toInt(), (Color.green(colour) * by).toInt(), (Color.blue(colour) * by).toInt())
}
