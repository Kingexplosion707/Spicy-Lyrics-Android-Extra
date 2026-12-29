package com.tx24.spicyplayer.ui.share

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsCardTest {
    private val cover = Bitmap.createBitmap(IntArray(64 * 64) { if (it % 64 < 32) 0xFFE05070.toInt() else 0xFF4070E0.toInt() }, 64, 64, Bitmap.Config.ARGB_8888)
    private val lines = List(LyricsCard.MAX_LINES) { CardLine("Hold on, hold on till it's pouring", "Aguanta hasta que llueva") }

    @Test
    fun `every look comes out in every shape, with a cover and without`() {
        for (look in CardLook.entries) for (shape in CardShape.entries) for (art in listOf(cover, null)) {
            val card = LyricsCard.render(lines, "Paper Boats", "The Example Band", art, CardStyle(look, shape), scale = 0.1f)
            assertEquals("$look $shape", shape.width / 10 to shape.height / 10, card.width to card.height)
            // Solid to the last corner: a transparent one turns black where it's pasted.
            for ((x, y) in listOf(0 to 0, card.width - 1 to card.height - 1)) assertEquals("$look $shape", 0xFF, card.getPixel(x, y) ushr 24)
        }
    }

    @Test
    fun `the lines stay clear of the card's edge however many there are`() {
        for (shape in CardShape.entries) {
            val card = LyricsCard.render(lines, "Paper Boats", "The Example Band", null, CardStyle(CardLook.Dark, shape), scale = 0.25f)
            val background = card.getPixel(0, 0)
            val margin = 20 // 88 px at this scale, less a letter's overhang.
            var stray = 0
            for (x in 0 until card.width) for (y in card.height - margin until card.height) if (card.getPixel(x, y) != background) stray++
            assertEquals("$shape", 0, stray)
        }
    }

    @Test
    fun `light cards have dark text`() {
        val card = LyricsCard.render(lines.take(1), "Paper Boats", "The Example Band", null, CardStyle(CardLook.Light, CardShape.Square), scale = 0.25f)
        var dark = 0
        for (x in 0 until card.width) for (y in 0 until card.height) if ((card.getPixel(x, y) and 0xFF) < 0x60) dark++
        assertTrue(dark > 200)
    }
}
