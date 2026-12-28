package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import com.tx24.spicyplayer.shade.ShadeAccent
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.shade.ShadeTheme
import com.tx24.spicyplayer.shade.ui.ShadeLook
import com.tx24.spicyplayer.shade.ui.WallpaperColors
import com.tx24.spicyplayer.shade.ui.shadeLook
import com.tx24.spicyplayer.ui.background.CoverColors
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.parseHexColor

/** Works out the control centre's colours from its settings, the wallpaper and the song's cover. */
internal object ShadeColors {
    private val FALLBACK = Color(0xFF5B8CFF)

    fun look(context: Context, settings: AppSettings, cover: Color?): ShadeLook {
        val dark = when (settings.shadeTheme) {
            ShadeTheme.Dark -> true
            ShadeTheme.Light -> false
            ShadeTheme.Auto -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val style = settings.shadeStyle
        val source = settings.shadeAccent.takeIf { it != ShadeAccent.Auto } ?: if (style == ShadeStyle.Spicy) ShadeAccent.Song else ShadeAccent.Wallpaper
        val phone = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Color(context.getColor(android.R.color.system_accent1_500)) else FALLBACK
        val accent = when (source) {
            ShadeAccent.Song -> cover ?: phone
            ShadeAccent.Custom -> parseHexColor(settings.shadeAccentColor)?.let(::Color) ?: phone
            else -> phone
        }
        val wallpaper = if (style == ShadeStyle.MaterialYou && source == ShadeAccent.Wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) wallpaper(context, dark) else null
        return shadeLook(style, dark, accent, wallpaper, round = settings.shadeRound / 100f, clear = settings.shadeClear / 100f)
    }

    /** The tones Android's own shade uses. */
    @RequiresApi(Build.VERSION_CODES.S)
    private fun wallpaper(context: Context, dark: Boolean): WallpaperColors {
        fun c(id: Int) = Color(context.getColor(id))
        return if (dark) WallpaperColors(
            primary = c(android.R.color.system_accent1_200), onPrimary = c(android.R.color.system_accent1_800),
            container = c(android.R.color.system_accent1_700), onContainer = c(android.R.color.system_accent1_100),
            surface = c(android.R.color.system_neutral1_900), surfaceHigh = c(android.R.color.system_neutral1_800),
            onSurface = c(android.R.color.system_neutral1_100), onSurfaceSoft = c(android.R.color.system_neutral2_200),
        ) else WallpaperColors(
            primary = c(android.R.color.system_accent1_600), onPrimary = Color.White,
            container = c(android.R.color.system_accent1_100), onContainer = c(android.R.color.system_accent1_900),
            surface = c(android.R.color.system_neutral1_50), surfaceHigh = c(android.R.color.system_neutral1_100),
            onSurface = c(android.R.color.system_neutral1_900), onSurfaceSoft = c(android.R.color.system_neutral2_700),
        )
    }

    /** A cover's main colour. */
    fun ofCover(cover: Bitmap): Color? = runCatching {
        val small = Bitmap.createScaledBitmap(cover, 32, 32, true).let { if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O && it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it }
        val pixels = IntArray(32 * 32)
        small.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        Color(CoverColors.mainColor(pixels))
    }.getOrNull()
}
