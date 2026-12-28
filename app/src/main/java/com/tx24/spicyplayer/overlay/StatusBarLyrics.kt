package com.tx24.spicyplayer.overlay

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.WordTiming
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricsLayoutCalculator
import com.tx24.spicyplayer.lyrics.spicy.canvas.drawGlow
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.lyrics.spicy.parser.CjkDetector
import com.tx24.spicyplayer.playback.LiveLyrics
import com.tx24.spicyplayer.translation.TranslationResult
import com.tx24.spicyplayer.translation.plainTranslation
import kotlinx.coroutines.flow.first

/**
 * The status bar style: the line being sung, on one row in the status bar, filling word by word as
 * it's sung, from dim to white. Lines timed only as a whole are laid out word by word
 * ([WordTiming]). Under it, smaller, where the bar is tall enough ([barRowFonts]): the backing
 * vocals sung with it, and its translation. Between lines it shows ♪.
 *
 * With [room] in two stretches, one on each side of the camera, a line runs from the left one on
 * into the right one and never under the camera; too long for both, it turns the page as it's sung
 * ([barPages]). In one stretch a long line slides along so the word being sung stays in view.
 */
@Composable
internal fun StatusBarLyrics(
    live: LiveLyrics,
    visible: () -> Boolean,
    modifier: Modifier,
    color: Color = Color.White,
    glow: Boolean = true,
    glowStrength: Float = 1f,
    /** The text's size against the usual one. */
    textScale: Float = 1f,
    /** The backing vocals as a smaller row under the line. */
    backing: Boolean = true,
    /** The line's translation as a smaller row under it, when the song is translated. */
    translated: Boolean = true,
    /** The stretches to draw in, or null for the whole width. Read while drawing. */
    room: () -> List<BarSegment>? = { null },
) {
    // On a song change the last song's line stays until the new one's are ready or start
    // (Settings → Scroll & Sync → Song changes), on its own clock.
    val settings = remember { com.tx24.spicyplayer.ui.settings.AppSettings(live.appContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)) }
    val transition = com.tx24.spicyplayer.lyrics.rememberSongTransition(
        live.lyricsState, live.translation, live.track?.key, live::positionMs,
        settings.lyricsSongTransition, settings.lyricsHoldUntilFirstLine,
    )
    val outgoing = transition.outgoing
    val lyrics = outgoing?.lyrics ?: live.lyrics
    val translation = if (outgoing != null) outgoing.translation else live.translation
    val clock: () -> Long = outgoing?.let { it::timeMs } ?: live::positionMs
    val lines = remember(lyrics, translation) { lyrics?.let { barLines(it, translation) }.orEmpty() }
    // The clock is read while drawing; only a change of line recomposes.
    val nowState = remember { mutableLongStateOf(clock()) }
    val running = live.playing && (outgoing == null || outgoing.runs)
    LaunchedEffect(running, lines, outgoing) {
        nowState.longValue = clock()
        var drawnAt = 0L
        while (running) {
            // Hidden, it asks for no frames at all until it shows again.
            if (!visible()) androidx.compose.runtime.snapshotFlow { visible() }.first { it }
            withFrameMillis { at ->
                // About 60 a second, even while the app under it runs the screen faster.
                if (at - drawnAt >= MIN_FRAME_MS) {
                    drawnAt = at
                    nowState.longValue = clock()
                }
            }
        }
    }
    val index by remember(lines) { androidx.compose.runtime.derivedStateOf { currentLine(lines, nowState.longValue) } }
    val line = lines.getOrNull(index) ?: BETWEEN_LINES
    val measurer = rememberTextMeasurer()
    val font = LyricsLayoutCalculator.fontOverride
    val screen = LocalDensity.current
    Spacer(
        modifier.drawWithCache {
            // Laid out once per line, size and place, not on every frame of its fill.
            val rows = layOutRows(
                line, backing, translated, measurer, screen, font, textScale,
                size.width, size.height, room() ?: listOf(BarSegment(0, size.width.toInt())),
            )
            onDrawBehind {
                val now = nowState.longValue
                for (row in rows) drawRow(row, now, color, glow, glowStrength)
            }
        },
    )
}

/** A line's text and where each word sits in it, with its times. */
internal class LineText(val text: String, val words: List<Span>)
internal class Span(
    val start: Int, val end: Int, val startMs: Long, val endMs: Long,
    /** Glued to the word before it: a syllable of the same word. */
    val attached: Boolean = false,
)

/** A sung line with what goes under it. */
internal class BarLine(val startMs: Long, val endMs: Long, val main: LineText, val backing: LineText?, val translation: LineText?)

private val BETWEEN_LINES = BarLine(0L, 0L, LineText(INSTRUMENTAL, emptyList()), null, null)

/** The lead lines in order, each with the backing vocals of its group and its translation. */
internal fun barLines(lyrics: LyricsState.Ready, translation: TranslationResult?): List<BarLine> {
    if (lyrics.lyricsType == LyricsType.Static) return emptyList()
    fun sung(line: TimedLine) = !line.untimed && line.words.any { it.text.isNotBlank() }
    val timed = WordTiming.spread(lyrics.lines, lyrics.lyricsType)
    val texts = translation?.texts?.takeIf { it.size == lyrics.lines.size }
    val backing = timed.filter { it.role == LineRole.BACKGROUND && it.groupId != null && sung(it) }.groupBy { it.groupId }
    return timed.withIndex().filter { (_, line) -> line.role == LineRole.LEAD && sung(line) }.map { (index, line) ->
        val main = lineText(line.words.map { Piece(it.text, it.startMs, it.endMs, it.attached) })
        val under = line.groupId?.let(backing::get)?.sortedBy { it.startMs }?.flatMap { part ->
            part.words.mapIndexed { i, w -> Piece(w.text, w.startMs, w.endMs, w.attached && i > 0) }
        }?.let(::lineText)?.takeIf { it.words.isNotEmpty() }
        val end = maxOf(main.words.maxOf { it.endMs }, under?.words?.maxOf { it.endMs } ?: 0L)
        val translated = texts?.get(index)?.let { plainTranslation(main.text, it) }
            ?.takeIf { it.isNotBlank() && !it.equals(main.text, ignoreCase = true) }
            ?.let { spreadText(it, line.startMs, end) }
        BarLine(line.startMs, end, main, under, translated)
    }.sortedBy { it.startMs }
}

/** The line being sung at [now], or -1 before the first or in a long gap. */
internal fun currentLine(lines: List<BarLine>, now: Long): Int {
    val i = lines.indexOfLast { it.startMs <= now }
    if (i < 0) return -1
    val next = lines.getOrNull(i + 1)
    return if (now > lines[i].endMs + GAP_GRACE_MS && (next == null || now < next.startMs)) -1 else i
}

private class Piece(val text: String, val startMs: Long, val endMs: Long, val attached: Boolean)

private fun lineText(words: List<Piece>): LineText {
    val text = StringBuilder()
    val spans = ArrayList<Span>()
    for (word in words) {
        if (word.text.isBlank()) continue
        val attached = word.attached && spans.isNotEmpty()
        if (spans.isNotEmpty() && !attached) text.append(' ')
        val start = text.length
        text.append(word.text.trim())
        spans += Span(start, text.length, word.startMs, word.endMs, attached)
    }
    return LineText(text.toString(), spans)
}

/** [text] with its words (or, unspaced, its characters) shared out over the line's time, so a long one turns its pages with it. */
private fun spreadText(text: String, startMs: Long, endMs: Long): LineText {
    val clean = text.trim().replace(SPACES, " ")
    val words = if (' ' in clean || clean.none(CjkDetector::isCjk)) clean.split(' ') else clean.map(Char::toString)
    val spaced = ' ' in clean
    val total = words.sumOf { it.length }.coerceAtLeast(1)
    val span = (endMs - startMs).coerceAtLeast(1L)
    var done = 0
    return lineText(words.map { word ->
        val from = startMs + span * done / total
        done += word.length
        Piece(word, from, startMs + span * done / total, attached = !spaced)
    })
}

/** One row of the bar: its pages of pieces, each laid out on its own. */
private class Row(val top: Float, val pages: List<List<Drawn>>, val fills: Boolean)
private class Drawn(val layout: TextLayoutResult, val text: LineText, val left: Float, val width: Float, val atEnd: Boolean) {
    val endMs = text.words.lastOrNull()?.endMs ?: 0L
}

private fun layOutRows(
    line: BarLine, backing: Boolean, translated: Boolean,
    measurer: TextMeasurer, density: Density, font: FontFamily?, textScale: Float,
    width: Float, height: Float, segments: List<BarSegment>,
): List<Row> {
    if (height <= 0f || width <= 0f || segments.isEmpty()) return emptyList()
    fun measure(text: String, fontPx: Float, weight: FontWeight) = measurer.measure(
        text, TextStyle(fontSize = with(density) { fontPx.toSp() }, fontWeight = weight, fontFamily = font), softWrap = false, maxLines = 1,
    )
    val mainFont = height * TEXT_HEIGHT_SHARE * textScale
    val main = measure(line.main.text, mainFont, FontWeight.SemiBold)
    // The backing vocals first: with room for one row, they take it and the translation waits for a line without them.
    val under = listOfNotNull(
        line.backing?.takeIf { backing }?.let { it to true },
        line.translation?.takeIf { translated }?.let { it to false },
    )
    val fonts = barRowFonts(height, main.size.height.toFloat(), mainFont, under.size, with(density) { LEAST_ROW_FONT_DP.toPx() })
    val small = fonts.zip(under) { fontPx, (text, fills) -> Triple(measure(text.text, fontPx, FontWeight.Medium), text, fills to fontPx) }
    var top = (height - main.size.height - small.sumOf { it.first.size.height }) / 2f
    val rows = ArrayList<Row>()
    fun add(whole: TextLayoutResult, text: LineText, fontPx: Float, weight: FontWeight, fills: Boolean) {
        rows += Row(top, pagesOf(whole, text, segments) { measure(it, fontPx, weight) }, fills)
        top += whole.size.height
    }
    add(main, line.main, mainFont, FontWeight.SemiBold, fills = true)
    for ((layout, text, how) in small) add(layout, text, how.second, FontWeight.Medium, how.first)
    return rows
}

private fun pagesOf(whole: TextLayoutResult, text: LineText, segments: List<BarSegment>, measure: (String) -> TextLayoutResult): List<List<Drawn>> {
    val first = segments.first()
    if (segments.size == 1 || text.words.isEmpty()) {
        // Hugging the camera when there's a stretch on either side of it.
        return listOf(listOf(Drawn(whole, text, first.left.toFloat(), first.width.toFloat(), atEnd = segments.size > 1)))
    }
    val words = text.words
    val pages = barPages(
        FloatArray(words.size) { whole.getHorizontalPosition(words[it].start, true) },
        FloatArray(words.size) { whole.getHorizontalPosition(words[it].end, true) },
        // A word isn't split between its syllables, but a line written without spaces can turn anywhere.
        BooleanArray(words.size) { !words[it].attached || CjkDetector.isCjk(text.text[words[it].start]) },
        segments.map { it.width.toFloat() },
    )
    return pages.map { page ->
        page.map { piece ->
            val from = words[piece.first].start
            val part = LineText(
                text.text.substring(from, words[piece.last].end),
                words.subList(piece.first, piece.last + 1).map { Span(it.start - from, it.end - from, it.startMs, it.endMs, it.attached) },
            )
            val segment = segments[piece.segment]
            Drawn(measure(part.text), part, segment.left.toFloat(), segment.width.toFloat(), atEnd = piece.segment == 0)
        }
    }
}

private fun DrawScope.drawRow(row: Row, now: Long, color: Color, glow: Boolean, glowStrength: Float) {
    // The next page takes over as this one's last word ends, so its first is there to read before it's sung.
    val page = row.pages.firstOrNull { page -> page.any { now < it.endMs } } ?: row.pages.lastOrNull() ?: return
    for (piece in page) {
        val layout = piece.layout
        val fillX = fillPosition(layout, piece.text, now)
        val overflow = (layout.size.width - piece.width).coerceAtLeast(0f)
        val shift = if (overflow > 0f) (fillX - piece.width * FOLLOW_AT).coerceIn(0f, overflow) else 0f
        val left = if (piece.atEnd && overflow == 0f) piece.left + piece.width - layout.size.width else piece.left
        val draw: DrawScope.() -> Unit = {
            translate(left = left - shift, top = row.top) {
                if (!row.fills) {
                    drawText(layout, color = color.copy(alpha = TRANSLATION_ALPHA))
                } else {
                    drawText(layout, color = color.copy(alpha = DIM_ALPHA))
                    if (fillX > 0f) {
                        clipRect(right = fillX) {
                            // The glow as its own soft pass under the sung words.
                            if (glow) {
                                drawGlow(
                                    layout, Offset.Zero,
                                    Shadow(color.copy(alpha = GLOW_ALPHA), Offset.Zero, layout.size.height * GLOW_BLUR_SHARE),
                                    glowStrength,
                                )
                            }
                            drawText(layout, color = color, topLeft = Offset.Zero, shadow = Shadow.None)
                        }
                    }
                }
            }
        }
        // Too wide for its stretch, it's cut at the edge instead of running on under the camera.
        if (overflow > 0f) clipRect(left = piece.left, right = piece.left + piece.width) { draw() } else draw()
    }
}

/** How far along the line the fill has reached at [now], in px. */
private fun fillPosition(layout: TextLayoutResult, text: LineText, now: Long): Float {
    if (text.words.isEmpty()) return 0f
    var x = 0f
    for (span in text.words) {
        if (now < span.startMs) break
        val from = layout.getHorizontalPosition(span.start, true)
        val to = layout.getHorizontalPosition(span.end, true)
        val progress = ((now - span.startMs).toFloat() / (span.endMs - span.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
        x = from + (to - from) * progress
    }
    return x
}

private const val MIN_FRAME_MS = 14L
/** The glow's strength and spread against the text's height. */
private const val GLOW_ALPHA = 0.85f
private const val GLOW_BLUR_SHARE = 0.45f
private const val INSTRUMENTAL = "♪"
/** The text's height against the status bar's. */
private const val TEXT_HEIGHT_SHARE = 0.46f
/** The smallest a row under the line gets before it's left out. */
private val LEAST_ROW_FONT_DP = androidx.compose.ui.unit.Dp(8.5f)
/** A translation has no timing of its own to fill by. */
private const val TRANSLATION_ALPHA = 0.8f
private val SPACES = Regex("\\s+")
/** Words not yet sung. */
private const val DIM_ALPHA = 0.42f
/** A long line slides so the word being sung stays this far across. */
private const val FOLLOW_AT = 0.6f
/** A line counts as sung this long after its last word, so a held note doesn't flicker to ♪. */
private const val GAP_GRACE_MS = 1_500L
