package com.tx24.spicyplayer.lyrics.spicy.canvas

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.tx24.spicyplayer.lyrics.spicy.RenderConfig
import com.tx24.spicyplayer.lyrics.spicy.animation.ElementState
import com.tx24.spicyplayer.lyrics.spicy.animation.LineAnimState
import com.tx24.spicyplayer.lyrics.spicy.animation.WordAnimState
import com.tx24.spicyplayer.lyrics.spicy.models.Line
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.lyrics.spicy.models.Word
import org.junit.Assert.assertEquals
import org.junit.Test

/** Lines with no blur on them have to show too: next to the line being sung, and with the blur turned off. */
class RestingLinesShowTest {
    private val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)

    /** The most opaque pixel of the line as it's drawn, 0 when nothing shows. */
    private fun opacityDrawn(type: LyricsType, config: RenderConfig, state: ElementState, lit: Float = 0f, words: List<String> = listOf("Paper", "boats")): Float {
        val line = Line(words.mapIndexed { i, text -> Word(text, i * 500L, (i + 1) * 500L) }, 0, 1_000)
        val layout = LyricsLayoutCalculator.calculateLineLayouts(
            listOf(line), 800f, measurer, 1f, type, 1f, false, config.isBloom, false, 0.75f,
        ).single()
        val wordStates = line.words.map { WordAnimState(scale = 1f, yOffset = 0f, glow = 0f, gradientPosition = if (state == ElementState.NotSung) -20f else 100f, state = state) }
        val animation = LineAnimState(
            opacity = 1f, blur = 0f, scale = 1f, isActive = state == ElementState.Active, wordStates = wordStates,
            isBackground = false, isSongwriter = false, state = state, lit = lit,
        )
        val picture = ImageBitmap(800, 240)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(picture), Size(800f, 240f)) {
            if (type == LyricsType.Line) drawLineModeLine(layout, animation, 20f, 60f, 0f, config)
            else drawStandardLine(layout, animation, 20f, 60f, 0f, config)
        }
        val pixels = picture.toPixelMap()
        var most = 0f
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) most = maxOf(most, pixels[x, y].alpha)
        return most
    }

    private val spring = RenderConfig()
    private val bloom = RenderConfig(bloom = true)

    @Test
    fun `the line just sung stays until the next one starts`() {
        assertEquals(spring.gradientAlphaBright, opacityDrawn(LyricsType.Syllable, spring, ElementState.Sung), TOLERANCE)
    }

    @Test
    fun `the lines to come show with the blur off`() {
        assertEquals(spring.gradientAlphaDim, opacityDrawn(LyricsType.Syllable, spring, ElementState.NotSung), TOLERANCE)
        assertEquals(spring.lineGradientAlphaDim, opacityDrawn(LyricsType.Line, spring, ElementState.NotSung), TOLERANCE)
    }

    @Test
    fun `a line-synced line being sung shows in Bloom`() {
        assertEquals(bloom.gradientAlphaBright, opacityDrawn(LyricsType.Line, bloom, ElementState.Active, lit = 1f), TOLERANCE)
    }

    @Test
    fun `an emoji shows as the same silhouette as the words`() {
        assertEquals(spring.gradientAlphaDim, opacityDrawn(LyricsType.Syllable, spring, ElementState.NotSung, words = listOf("love", "\u2764")), TOLERANCE)
    }

    private companion object {
        const val TOLERANCE = 0.03f
    }
}
