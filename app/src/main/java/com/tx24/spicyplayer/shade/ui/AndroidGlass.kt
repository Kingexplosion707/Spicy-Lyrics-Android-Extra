package com.tx24.spicyplayer.shade.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap

/**
 * [GLASS_SHADER] run by Android's own runtime shaders. One is enough for every piece: what is
 * drawn with it keeps the values it had right then.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AndroidGlass : GlassPainter {
    private val shader = RuntimeShader(GLASS_SHADER)
    private var bitmap: Bitmap? = null

    override fun brush(back: ImageBitmap, piece: GlassPiece, scaleX: Float, scaleY: Float): Brush {
        val picture = back.asAndroidBitmap()
        if (picture !== bitmap) {
            bitmap = picture
            shader.setInputShader("back", BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { filterMode = BitmapShader.FILTER_MODE_LINEAR })
            shader.setFloatUniform("last", picture.width - 0.5f, picture.height - 0.5f)
        }
        shader.setFloatUniform("size", piece.size.width, piece.size.height)
        shader.setFloatUniform("at", piece.at.x, piece.at.y)
        shader.setFloatUniform("scale", scaleX, scaleY)
        shader.setFloatUniform("radius", piece.radius)
        shader.setFloatUniform("bezel", piece.bezel)
        shader.setFloatUniform("bend", piece.bend)
        shader.setFloatUniform("lift", piece.lift)
        shader.setFloatUniform("calm", piece.calm)
        shader.setFloatUniform("tint", piece.tint.red, piece.tint.green, piece.tint.blue, piece.tint.alpha)
        shader.setFloatUniform("rim", piece.rim.red, piece.rim.green, piece.rim.blue, piece.rim.alpha)
        return ShaderBrush(shader)
    }
}

/** A painter for the panel's glass, or null before Android 13 (or if the phone's driver won't take the shader). */
internal fun androidGlass(): GlassPainter? =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) null else runCatching { AndroidGlass() }.getOrNull()
