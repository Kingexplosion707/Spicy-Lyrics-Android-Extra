package com.tx24.spicyplayer.ui.share

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import androidx.core.content.res.ResourcesCompat
import com.tx24.spicyplayer.R
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.FontGallery
import com.tx24.spicyplayer.ui.settings.LyricsFont
import com.tx24.spicyplayer.ui.settings.LyricsFontFile

/** What's behind the lines on a shared card. */
enum class CardLook(val label: String) {
    Blur("Blurred cover"),
    Cover("Cover"),
    Colors("Colours"),
    Color("One colour"),
    Dark("Black"),
    Light("White"),
}

/** A shared card's proportions, and its size in pixels. */
enum class CardShape(val label: String, val width: Int, val height: Int) {
    Post("Post", 1080, 1350),
    Square("Square", 1080, 1080),
    /** Kept clear of the top and bottom, where story viewers put their own things. */
    Story("Story", 1080, 1920),
    Wide("Wide", 1920, 1080),
}

/** One line on a card, over its translation where that's wanted. */
internal data class CardLine(val text: String, val translation: String? = null)

/** How a card looks. */
internal class CardStyle(
    val look: CardLook = CardLook.Blur,
    val shape: CardShape = CardShape.Post,
    val centered: Boolean = false,
    /** The app's name at the bottom. */
    val signed: Boolean = true,
    val fonts: CardFonts = CardFonts.System,
)

/** The typefaces a card is set in: the lines', and the song's title and artist. */
internal class CardFonts(val lyrics: Typeface, val strong: Typeface, val plain: Typeface) {
    companion object {
        val System = CardFonts(Typeface.DEFAULT_BOLD, Typeface.DEFAULT_BOLD, Typeface.DEFAULT)

        /** The app's own typefaces, with the lines in the lyrics' font when [own]. Reads files: not on the main thread. */
        fun of(context: Context, settings: AppSettings, own: Boolean): CardFonts {
            val bold = ResourcesCompat.getFont(context, R.font.lyrics_bold) ?: Typeface.DEFAULT_BOLD
            val medium = ResourcesCompat.getFont(context, R.font.lyrics_medium) ?: Typeface.DEFAULT
            val weight = settings.lyricsWeight.weight.weight
            val lyrics = if (!own) null else when (settings.lyricsFont) {
                LyricsFont.Default -> null
                LyricsFont.System ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) Typeface.create(Typeface.SANS_SERIF, weight, false) else Typeface.DEFAULT_BOLD
                LyricsFont.Custom -> LyricsFontFile.typeface(context, settings.customFontFile, weight)
                LyricsFont.Gallery -> FontGallery.typeface(context, settings.galleryFont, weight)
            }
            return CardFonts(lyrics ?: bold, bold, medium)
        }
    }
}
