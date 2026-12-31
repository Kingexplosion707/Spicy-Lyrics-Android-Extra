package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricsLayoutCalculator
import com.tx24.spicyplayer.shade.DuoTune
import com.tx24.spicyplayer.shade.HeaderBit
import com.tx24.spicyplayer.shade.PlayerBit
import com.tx24.spicyplayer.shade.NoteBit
import com.tx24.spicyplayer.shade.HiddenBits
import com.tx24.spicyplayer.shade.LookTune
import com.tx24.spicyplayer.shade.ShadeAccent
import com.tx24.spicyplayer.shade.ShadeFont
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.shade.ShadeTheme
import com.tx24.spicyplayer.shade.ShadeTune
import com.tx24.spicyplayer.shade.SliderKind
import com.tx24.spicyplayer.shade.ui.ShadeLook
import com.tx24.spicyplayer.shade.ui.WallpaperColors
import com.tx24.spicyplayer.shade.ui.overMusic
import com.tx24.spicyplayer.shade.ui.shadeLook
import com.tx24.spicyplayer.shade.ui.tuned
import com.tx24.spicyplayer.ui.background.CoverColors
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.parseHexColor

/** Works out the control centre's colours from its settings, the wallpaper and the song's cover. */
internal object ShadeColors {
    private val FALLBACK = Color(0xFF5B8CFF)

    fun look(context: Context, settings: AppSettings, cover: Color?, overMusic: Boolean = false, glass: Boolean = settings.shadeDuo): ShadeLook {
        // White words over the song's own picture, whatever the phone's theme.
        val dark = overMusic || when (settings.shadeTheme) {
            ShadeTheme.Dark -> true
            ShadeTheme.Light -> false
            ShadeTheme.Auto -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        }
        val style = if (glass) ShadeStyle.LiquidGlass else settings.shadeStyle
        val source = settings.shadeAccent.takeIf { it != ShadeAccent.Auto } ?: if (style == ShadeStyle.Spicy) ShadeAccent.Song else ShadeAccent.Wallpaper
        val phone = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Color(context.getColor(android.R.color.system_accent1_500)) else FALLBACK
        val accent = when (source) {
            ShadeAccent.Song -> cover ?: phone
            ShadeAccent.Custom -> parseHexColor(settings.shadeAccentColor)?.let(::Color) ?: phone
            else -> phone
        }
        val wallpaper = if (style == ShadeStyle.MaterialYou && source == ShadeAccent.Wallpaper && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) wallpaper(context, dark) else null
        return shadeLook(style, dark, accent, wallpaper, round = settings.shadeRound / 100f, clear = settings.shadeClear / 100f).tuned(tune(settings), accent, font(settings.shadeFont)).let { if (overMusic) it.overMusic() else it }
    }

    private fun tune(s: AppSettings) = LookTune(
        dim = s.shadeDim, tint = s.shadeTint, edge = s.shadeEdge, bend = s.shadeBend, glow = s.shadeGlow, gap = s.shadeGap,
        round = s.shadeRound, shape = s.shadeTileShape, on = s.shadeTileColour, text = s.shadeText, weight = s.shadeWeight,
    )

    private fun font(font: ShadeFont): FontFamily? = when (font) {
        ShadeFont.Phone -> null
        ShadeFont.App -> LyricsLayoutCalculator.spicyFontFamily
        ShadeFont.Serif -> FontFamily.Serif
        ShadeFont.Mono -> FontFamily.Monospace
    }

    /** The finer choices about what shows and where. */
    fun layout(s: AppSettings) = ShadeTune(
        clockSize = s.shadeClockSize, clockWeight = s.shadeClockWeight, clockCentre = s.shadeClockCentre, line = s.shadeLine.trim(),
        headerHidden = HiddenBits.parse(s.shadeHeaderHidden, HeaderBit.entries),
        tileHeight = s.shadeTileHeight, tileIcon = s.shadeTileIcon, tileRows = s.shadeTileRows, tileDetail = s.shadeTileDetail,
        sliders = SliderKind.parse(s.shadeSliders), sliderHeight = s.shadeSliderHeight, sliderPercent = s.shadeSliderPercent,
        side = s.shadeSide, drop = s.shadeDrop, wide = s.shadeWide, swapped = s.shadeSwapped, foot = s.shadeFoot, closeOnTap = s.shadeCloseTap,
        canvasDim = s.shadeCanvasDim, cover = s.shadeCover, coverSize = s.shadeCoverSize, coverOpensLyrics = s.shadeCoverLyrics, seek = s.shadeSeek,
        playerHidden = HiddenBits.parse(s.shadePlayerHidden, PlayerBit.entries), playerBack = s.shadePlayerBack, lyrics = s.shadeLyrics, stageHeight = s.shadeStageHeight,
        density = s.shadeNoteDensity, noteLines = s.shadeNoteLines, noteIcon = s.shadeNoteIcon, noteTint = s.shadeNoteTint,
        noteHidden = HiddenBits.parse(s.shadeNoteHidden, NoteBit.entries), quiet = s.shadeQuietNotes, swipeLeft = s.shadeSwipeLeft, swipeRight = s.shadeSwipeRight, snooze = s.shadeSnooze.minutes,
        private = s.shadePrivate, openOut = s.shadeOpenOut,
        duo = DuoTune(
            notesMusic = s.shadeDuoNotesMusic, controlsMusic = s.shadeDuoControlsMusic, notesLyrics = s.shadeDuoLyrics, notesPlayer = s.shadeDuoPlayer,
            corners = s.shadeDuoCorners, names = s.shadeDuoNames, pages = s.shadeDuoPages,
        ),
    )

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
