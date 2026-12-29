package com.tx24.spicyplayer.ui.share

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import com.tx24.spicyplayer.lyrics.spicy.canvas.StackBlur
import com.tx24.spicyplayer.ui.background.CoverColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A card to share a few lines of a song as a picture: the lines in large bold type sized to fit,
 * the song's cover, title and artist, and the app's name small at the bottom, over what the
 * [CardLook] says. Drawn with the platform's canvas, so it can be made off the main thread.
 */
internal object LyricsCard {
    /** More lines than this would only be small print. */
    const val MAX_LINES = 8

    /** The card at [scale] times its full size (a preview is smaller). */
    fun render(lines: List<CardLine>, title: String, artist: String, cover: Bitmap?, style: CardStyle, scale: Float = 1f): Bitmap {
        val w = (style.shape.width * scale).roundToInt().coerceAtLeast(1)
        val h = (style.shape.height * scale).roundToInt().coerceAtLeast(1)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        // A picture kept on the GPU can't be drawn or read here.
        val onGpu = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && cover?.config == Bitmap.Config.HARDWARE
        val art = if (onGpu) cover?.copy(Bitmap.Config.ARGB_8888, false) else cover
        Painter(Canvas(out), w.toFloat(), h.toFloat(), scale, style, title, artist, art).draw(lines)
        return out
    }

    private class Painter(
        val canvas: Canvas, val w: Float, val h: Float, val s: Float,
        val style: CardStyle, val title: String, val artist: String, val cover: Bitmap?,
    ) {
        private val pad = PAD * s
        private val onPicture = style.look == CardLook.Cover && cover != null
        private val ink = if (style.look == CardLook.Light) DARK_INK else WHITE

        fun draw(lines: List<CardLine>) {
            if (!onPicture) background()
            val story = style.shape == CardShape.Story
            val top = if (story) STORY_TOP * s else pad
            val bottom = h - if (story) STORY_BOTTOM * s else pad
            val lyricsBottom = if (style.signed) bottom - FOOTER_SIZE * s * 2f else bottom
            when {
                style.shape == CardShape.Wide -> wide(lines)
                onPicture -> {
                    // The cover has the top: the lines end where the song's name begins, at the bottom.
                    val song = song(null, pad, w - 2 * pad, style.centered)
                    val songTop = lyricsBottom - song.height
                    val end = songTop - GAP * s * 0.6f
                    val block = fit(lines, w - 2 * pad, end - max(top, h * COVER_CLEAR))
                    overCover(cover!!, end - block.height)
                    draw(block, pad, end - block.height)
                    song.draw(songTop)
                }
                else -> {
                    val song = song(cover, pad, w - 2 * pad, style.centered)
                    val block = fit(lines, w - 2 * pad, lyricsBottom - top - song.height - GAP * s)
                    // A story is tall: the song and its lines sit together in the middle of it.
                    val start = if (story) top + ((lyricsBottom - top - song.height - GAP * s - block.height) / 2f).coerceAtLeast(0f) else top
                    song.draw(start)
                    draw(block, pad, start + song.height + GAP * s)
                }
            }
            if (style.signed) sign(bottom)
        }

        /** Side by side: the song on one side, with its cover, and the lines on the other. */
        private fun wide(lines: List<CardLine>) {
            val art = cover?.takeUnless { onPicture }
            // The app's name has the bottom right corner to itself.
            val room = h - 2 * pad - if (style.signed) FOOTER_SIZE * s * 3f else 0f
            if (art != null) {
                val side = WIDE_COVER * s
                val song = song(null, pad, side, style.centered)
                val y = (h - side - 32f * s - song.height) / 2f
                picture(art, RectF(pad, y, pad + side, y + side), THUMB_RADIUS * s * 1.4f)
                song.draw(y + side + 32f * s)
                val left = pad + side + GAP * s
                val block = fit(lines, w - pad - left, room)
                draw(block, left, (h - block.height) / 2f)
            } else {
                if (onPicture) overCover(cover!!, 0f)
                // Clear of the cover, where that is the card's other side.
                val width = if (onPicture) w - h * 0.72f - 2 * pad else w - 2 * pad
                val song = song(null, pad, width, centered = false)
                val gap = GAP * s * 0.7f
                val block = fit(lines, width, room - song.height - gap)
                val y = (h - block.height - song.height - gap) / 2f
                draw(block, pad, y)
                song.draw(y + block.height + gap)
            }
        }

        private fun sign(bottom: Float) {
            val paint = textPaint(style.fonts.strong, FOOTER_SIZE * s, FAINT)
            val width = paint.measureText(APP_NAME)
            val x = when {
                style.shape == CardShape.Wide -> w - pad - width
                style.centered -> (w - width) / 2f
                else -> pad
            }
            canvas.drawText(APP_NAME, x, bottom, paint)
        }

        // ---- The song ---------------------------------------------------------------------------

        private inner class Song(val height: Float, private val paint: (top: Float) -> Unit) {
            fun draw(top: Float) = paint(top)
        }

        /** The song's title over its artist, beside [art], or under it when [centered]. */
        private fun song(art: Bitmap?, left: Float, width: Float, centered: Boolean): Song {
            val titlePaint = textPaint(style.fonts.strong, TITLE_SIZE * s, STRONG)
            val artistPaint = textPaint(style.fonts.plain, ARTIST_SIZE * s, SOFT)
            val thumb = if (art == null) 0f else (if (centered) THUMB_CENTERED else THUMB) * s
            val textWidth = (if (centered || art == null) width else width - thumb - HEADER_GAP * s).coerceAtLeast(1f)
            val titleText = TextUtils.ellipsize(title, titlePaint, textWidth, TextUtils.TruncateAt.END).toString()
            val artistText = TextUtils.ellipsize(artist, artistPaint, textWidth, TextUtils.TruncateAt.END).toString()
            val textHeight = (TITLE_SIZE + ARTIST_SIZE) * s * 1.3f
            fun names(x: (TextPaint, String) -> Float, titleBase: Float) {
                canvas.drawText(titleText, x(titlePaint, titleText), titleBase, titlePaint)
                canvas.drawText(artistText, x(artistPaint, artistText), titleBase + ARTIST_SIZE * s * 1.35f, artistPaint)
            }
            if (centered) {
                val gap = if (art == null) 0f else 30f * s
                return Song(thumb + gap + textHeight) { top ->
                    if (art != null) picture(art, RectF(left + (width - thumb) / 2f, top, left + (width + thumb) / 2f, top + thumb), THUMB_RADIUS * s)
                    names({ paint, text -> left + (width - paint.measureText(text)) / 2f }, top + thumb + gap + TITLE_SIZE * s)
                }
            }
            val height = max(thumb, textHeight)
            return Song(height) { top ->
                if (art != null) picture(art, RectF(left, top, left + thumb, top + thumb), THUMB_RADIUS * s)
                names({ _, _ -> if (art == null) left else left + thumb + HEADER_GAP * s }, top + height / 2f - 6f * s)
            }
        }

        // ---- The lines --------------------------------------------------------------------------

        /** The lines laid out at one size, each with where it starts. */
        private inner class Block(val rows: List<Pair<StaticLayout, Float>>, val height: Float)

        /** The lines as large as fit into [room]. */
        private fun fit(lines: List<CardLine>, width: Float, room: Float): Block {
            var size = (if (style.shape == CardShape.Story) LYRICS_STORY_SIZE else LYRICS_MAX_SIZE) * s
            var block = block(lines, width, size)
            while (block.height > room && size > LYRICS_MIN_SIZE * s) {
                size -= 3f * s
                block = block(lines, width, size)
            }
            return block
        }

        private fun block(lines: List<CardLine>, width: Float, size: Float): Block {
            val rows = ArrayList<Pair<StaticLayout, Float>>(lines.size * 2)
            var y = 0f
            lines.forEachIndexed { i, line ->
                if (i > 0) y += size * LINE_GAP
                val layout = paragraph(line.text, textPaint(style.fonts.lyrics, size, STRONG), width)
                rows += layout to y
                y += layout.height
                line.translation?.let {
                    val under = paragraph(it, textPaint(style.fonts.plain, size * TRANSLATION, SOFT), width)
                    y += size * 0.1f
                    rows += under to y
                    y += under.height
                }
            }
            return Block(rows, y)
        }

        private fun draw(block: Block, x: Float, y: Float) = block.rows.forEach { (layout, top) ->
            canvas.save()
            canvas.translate(x, y + top)
            layout.draw(canvas)
            canvas.restore()
        }

        private fun paragraph(text: String, paint: TextPaint, width: Float): StaticLayout =
            StaticLayout.Builder.obtain(text, 0, text.length, paint, width.roundToInt().coerceAtLeast(1))
                .setAlignment(if (style.centered && style.shape != CardShape.Wide) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
                .setLineSpacing(0f, LINE_SPACING)
                .setIncludePad(false)
                .build()

        private fun textPaint(face: Typeface, size: Float, alpha: Int) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = (alpha shl 24) or (ink and 0xFFFFFF)
            typeface = face
        }

        // ---- What's behind them -----------------------------------------------------------------

        private fun background() {
            val art = cover
            when (style.look) {
                CardLook.Dark -> canvas.drawColor(BLACK)
                CardLook.Light -> canvas.drawColor(PAPER)
                CardLook.Color -> canvas.drawColor(if (art == null) NO_COVER_TOP else CoverColors.darkenTo(CoverColors.mainColor(pixels(art)), TEXT_CONTRAST))
                CardLook.Colors -> {
                    val (top, bottom) = if (art == null) NO_COVER_TOP to NO_COVER_BOTTOM else twoColors(pixels(art))
                    fill(LinearGradient(0f, 0f, w, h, top, bottom, Shader.TileMode.CLAMP))
                }
                CardLook.Cover -> noCover()
                CardLook.Blur -> if (art == null || !blurred(art)) noCover() else shade()
            }
        }

        private fun noCover() {
            fill(LinearGradient(0f, 0f, 0f, h, NO_COVER_TOP, NO_COVER_BOTTOM, Shader.TileMode.CLAMP))
            shade()
        }

        /** Darker toward the bottom, for the lines to read on. */
        private fun shade() = fill(LinearGradient(0f, 0f, 0f, h, 0x14000000, 0x8C000000.toInt(), Shader.TileMode.CLAMP))

        /** The cover filling the card, blurred and darkened; false when it couldn't be. */
        private fun blurred(art: Bitmap): Boolean {
            val soft = runCatching {
                val small = Bitmap.createScaledBitmap(art, BLUR_WIDTH, max(1, BLUR_WIDTH * art.height / art.width), true)
                StackBlur.blur(small, BLUR_RADIUS).also { if (small !== art) small.recycle() }
            }.getOrNull() ?: return false
            picture(soft, RectF(0f, 0f, w, h), 0f)
            soft.recycle()
            canvas.drawColor(0x59000000)
            return true
        }

        /**
         * The cover as it is over the card's top (or its right side, on a wide one), melting into
         * its own darkened colour by the time the lines start at [linesTop].
         */
        private fun overCover(art: Bitmap, linesTop: Float) {
            val color = CoverColors.darkenTo(CoverColors.mainColor(pixels(art)), COVER_CONTRAST)
            val clear = color and 0xFFFFFF
            canvas.drawColor(color)
            if (style.shape == CardShape.Wide) {
                picture(art, RectF(w - h, 0f, w, h), 0f)
                canvas.drawRect(w - h - 1f, 0f, w, h, shaded(LinearGradient(w - h, 0f, w - h * 0.3f, 0f, color, clear, Shader.TileMode.CLAMP)))
            } else {
                picture(art, RectF(0f, 0f, w, w), 0f)
                val solid = min(linesTop + LYRICS_MAX_SIZE * s, w)
                canvas.drawRect(0f, 0f, w, w + 1f, shaded(LinearGradient(0f, solid - w * COVER_FADE, 0f, solid, clear, color, Shader.TileMode.CLAMP)))
            }
        }

        /** [art] cropped to fill [rect]. */
        private fun picture(art: Bitmap, rect: RectF, radius: Float) {
            val shader = BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            val scale = max(rect.width() / art.width, rect.height() / art.height)
            shader.setLocalMatrix(Matrix().apply {
                setScale(scale, scale)
                postTranslate(rect.left + (rect.width() - art.width * scale) / 2f, rect.top + (rect.height() - art.height * scale) / 2f)
            })
            canvas.drawRoundRect(rect, radius, radius, shaded(shader))
        }

        private fun fill(shader: Shader) = canvas.drawRect(0f, 0f, w, h, shaded(shader))

        private fun shaded(shader: Shader) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader }
    }

    /** A small copy of [art]'s pixels, row by row. */
    private fun pixels(art: Bitmap): IntArray {
        val small = Bitmap.createScaledBitmap(art, SAMPLE, SAMPLE, true)
        val pixels = IntArray(SAMPLE * SAMPLE)
        small.getPixels(pixels, 0, SAMPLE, 0, 0, SAMPLE, SAMPLE)
        if (small !== art) small.recycle()
        return pixels
    }

    /**
     * Two of a cover's colours, dark enough for white text: its main one, and the main one of the
     * pixels unlike it. A cover of one colour gets a deeper shade of it for the second.
     */
    internal fun twoColors(pixels: IntArray): Pair<Int, Int> {
        val main = CoverColors.mainColor(pixels)
        val others = pixels.filter { distance(it, main) > UNLIKE }
        val second = if (others.size < pixels.size / 12) CoverColors.darkenTo(main, 11.0) else CoverColors.darkenTo(CoverColors.mainColor(others.toIntArray()), TEXT_CONTRAST)
        return CoverColors.darkenTo(main, TEXT_CONTRAST) to second
    }

    private fun distance(a: Int, b: Int): Int = maxOf(
        kotlin.math.abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)),
        kotlin.math.abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)),
        kotlin.math.abs((a and 0xFF) - (b and 0xFF)),
    )

    private const val APP_NAME = "Spicy Lyrics Plus"
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val DARK_INK = 0xFF17131F.toInt()
    private const val BLACK = 0xFF0B0A0E.toInt()
    private const val PAPER = 0xFFF7F4EF.toInt()
    private const val NO_COVER_TOP = 0xFF3B2B55.toInt()
    private const val NO_COVER_BOTTOM = 0xFF120D1A.toInt()
    // How solid the text is.
    private const val STRONG = 0xFF
    private const val SOFT = 0xB8
    private const val FAINT = 0x8C
    /** White text's contrast on a colour of the cover's: what large bold type needs, and some. */
    private const val TEXT_CONTRAST = 4.6
    private const val COVER_CONTRAST = 8.0
    private const val SAMPLE = 48
    private const val UNLIKE = 70
    private const val PAD = 88f
    private const val STORY_TOP = 250f
    private const val STORY_BOTTOM = 330f
    private const val THUMB = 136f
    private const val THUMB_CENTERED = 216f
    private const val THUMB_RADIUS = 20f
    private const val WIDE_COVER = 600f
    /** On the cover itself, this much of the card's height stays free of the lines. */
    private const val COVER_CLEAR = 0.34f
    /** The height it takes the cover to melt away, next to the card's width. */
    private const val COVER_FADE = 0.46f
    private const val HEADER_GAP = 32f
    private const val TITLE_SIZE = 42f
    private const val ARTIST_SIZE = 34f
    private const val GAP = 84f
    private const val LYRICS_MAX_SIZE = 78f
    private const val LYRICS_STORY_SIZE = 88f
    private const val LYRICS_MIN_SIZE = 28f
    private const val LINE_SPACING = 1.14f
    private const val LINE_GAP = 0.24f
    /** A translation's size next to its line's. */
    private const val TRANSLATION = 0.58f
    private const val FOOTER_SIZE = 28f
    private const val BLUR_WIDTH = 72
    private const val BLUR_RADIUS = 7
}
