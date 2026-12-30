package com.tx24.spicyplayer.overlay

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.CompositingStrategy
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.WordTiming
import com.tx24.spicyplayer.lyrics.rememberSongTransition
import com.tx24.spicyplayer.lyrics.spicy.RenderConfig
import com.tx24.spicyplayer.lyrics.spicy.animation.LineAnimState
import com.tx24.spicyplayer.lyrics.spicy.canvas.LineLayout
import com.tx24.spicyplayer.lyrics.spicy.canvas.LyricsLayoutCalculator
import com.tx24.spicyplayer.lyrics.spicy.canvas.WordLayout
import com.tx24.spicyplayer.lyrics.spicy.canvas.drawGlow
import com.tx24.spicyplayer.lyrics.spicy.canvas.drawStandardLine
import com.tx24.spicyplayer.lyrics.spicy.canvas.glowSpread
import com.tx24.spicyplayer.lyrics.spicy.canvas.glowStrength
import com.tx24.spicyplayer.lyrics.spicy.canvas.measureSweep
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.lyrics.spicy.parser.CjkDetector
import com.tx24.spicyplayer.lyrics.spicy.parser.RtlDetector
import com.tx24.spicyplayer.playback.LiveLyrics
import com.tx24.spicyplayer.translation.TranslationResult
import com.tx24.spicyplayer.translation.plainTranslation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.ceil

/**
 * The status bar style: the line being sung, on one row in the status bar, filling word by word as
 * it's sung, from dim to white. Lines timed only as a whole are laid out word by word
 * ([WordTiming]). Under it, smaller, where the bar is tall enough ([barRowFonts]): the backing
 * vocals sung with it, and its translation. Between lines it shows what [between] says ([BarGaps]),
 * at the start of a song its name first with [intro].
 *
 * With [room] in two stretches, one on each side of the camera, a line runs from the left one on
 * into the right one and never under the camera; too long for both, it turns the page as it's sung
 * ([barPages]). In one stretch a long line slides along so the word being sung stays in view.
 *
 * With [words], the words rise, swell and light up as they do on the lyrics screen: its animator
 * moves them ([BarVoice]) and its renderer draws them, with these settings.
 *
 * With [pill] a dark pill sits behind the text, as solid as that says and as wide as the line,
 * round the camera with it, so the lyrics can be read over a light app.
 *
 * One line, or page, gives way to the next with [motion], over [motionMs]. The bar is up for as long
 * as music plays, so it does as little as it can: without [words] each row's text and glow are drawn
 * once and kept ([BarPart]) and a frame only moves the fill along; with them it draws while a word
 * is moving; and once all is still it sleeps until the next word ([nextChange]).
 */
@Composable
internal fun StatusBarLyrics(
    live: LiveLyrics,
    visible: () -> Boolean,
    modifier: Modifier,
    /** The text's own colouring and see-through: not the pill's. */
    ink: Modifier = Modifier,
    color: Color = Color.White,
    glow: Boolean = true,
    glowStrength: Float = 1f,
    /** The text's size against the usual one. */
    textScale: Float = 1f,
    /** The backing vocals as a smaller row under the line. */
    backing: Boolean = true,
    /** The line's translation as a smaller row under it, when the song is translated. */
    translated: Boolean = true,
    /** How a line gives way to the next, and how long that takes. */
    motion: BarMotion = BarMotion.Cascade,
    motionMs: Int = 420,
    /** How the words move and light up as they're sung; null only fills them. */
    words: RenderConfig? = null,
    /** The stretches to draw in, or null for the whole width. */
    room: () -> List<BarSegment>? = { null },
    between: BarGap = BarGap.Note,
    intro: Boolean = false,
    /** Where a line sits in the only stretch there is. */
    align: BarAlign = BarAlign.Left,
    pill: Float = 0f,
) {
    // On a song change the last song's line stays until the new one's are ready or start
    // (Settings → Scroll & Sync → Song changes), on its own clock.
    val settings = remember { com.tx24.spicyplayer.ui.settings.AppSettings(live.appContext.getSharedPreferences("ui", android.content.Context.MODE_PRIVATE)) }
    val transition = rememberSongTransition(
        live.lyricsState, live.translation, live.track?.key, live::positionMs,
        // A song that starts with its name needs no lyrics for that.
        enabled = settings.lyricsSongTransition && !intro, settings.lyricsHoldUntilFirstLine,
    )
    val outgoing = transition.outgoing
    val lyrics = outgoing?.lyrics ?: live.lyrics
    val translation = if (outgoing != null) outgoing.translation else live.translation
    val lines = remember(lyrics, translation) { lyrics?.let { barLines(it, translation) }.orEmpty() }
    // The song the lines are of, and how long it is: the last one's while its lines stay up.
    val track = live.track
    val song = remember { arrayOfNulls<Any>(2) }
    if (outgoing == null) {
        song[0] = track?.let { if (it.artist.isBlank()) it.title else "${it.title} — ${it.artist}" }?.takeIf { it.isNotBlank() }
        song[1] = track?.durationMs
    }
    val name = song[0] as String?
    val durationMs = song[1] as Long? ?: 0L
    val settled = outgoing != null || live.settled
    val gaps = remember(lines, between, name, intro, durationMs, settled) { BarGaps(lines, between, name, intro, durationMs, settled) }
    val density = LocalDensity.current
    val pillRoom = if (pill > 0f) with(density) { PILL_ROOM_DP.roundToPx() } else 0
    BarCanvas(
        lines, gaps, if (outgoing != null) outgoing::timeMs else transition::timeMs, live.playing && (outgoing == null || outgoing.runs), outgoing,
        visible, modifier, ink, motion, motionMs,
    ) { size ->
        BarLook(
            size, inset(room() ?: listOf(BarSegment(0, size.width)), pillRoom), density, LyricsLayoutCalculator.fontOverride,
            textScale, color, glow, glowStrength, backing, translated, words, LyricsLayoutCalculator.leadWeight, align, pill,
        )
    }
}

/**
 * [lines] as [clock] comes to them, and what's between them, drawn the way [look] says for the
 * room there is. It moves while the song is [running], and starts over with another [anew].
 */
@Composable
internal fun BarCanvas(
    lines: List<BarLine>, gaps: BarGaps, clock: () -> Long, running: Boolean, anew: Any?,
    visible: () -> Boolean, modifier: Modifier, ink: Modifier, motion: BarMotion, motionMs: Int,
    look: @Composable (IntSize) -> BarLook,
) {
    val now by rememberUpdatedState(clock)
    val measurer = rememberTextMeasurer()
    val graphics = LocalGraphicsContext.current
    val scope = rememberCoroutineScope()
    val stage = remember(measurer, graphics, scope) { BarStage(measurer, graphics, scope) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val looks = look(size)
    // Rises with each change to what's drawn: only drawing reads it, so nothing recomposes.
    val drawn = remember { mutableLongStateOf(0L) }
    LaunchedEffect(stage, looks, lines, gaps, anew, running, motion, motionMs) {
        if (size.width <= 0 || size.height <= 0) return@LaunchedEffect
        var fresh = true
        while (true) {
            // Hidden, it asks for no frames at all until it shows again.
            if (!visible()) snapshotFlow { visible() }.first { it }
            withFrameMillis { at ->
                // In the frame that draws it, so what's up isn't gone for one in between.
                if (fresh) stage.setUp(looks, lines, gaps, motion, motionMs)
                if (stage.step(now(), at) || fresh) drawn.longValue++
                fresh = false
            }
            if (stage.changing) continue
            if (stage.moving) {
                delay(FRAME_REST_MS)
                continue
            }
            if (!running) break
            // Laid out while there's time, not on the frame it's needed.
            stage.prepareNext(now())
            // Being sung, about 60 frames a second even on a faster screen; else until the next word or
            // line (or a look now and then, for a seek).
            delay(if (stage.filling) FRAME_REST_MS else stage.restMs(now()).coerceIn(1L, LONGEST_REST_MS))
        }
    }
    Spacer(
        modifier.onSizeChanged { size = it }.drawBehind {
            if (looks.pill <= 0f) return@drawBehind
            drawn.longValue
            with(stage) { drawPill() }
        }.then(ink).drawBehind {
            drawn.longValue
            with(stage) { draw() }
        },
    )
}

/** Whether [other] is this line over again: the same words, sung at the same time or between lines. */
private fun BarLine.saysTheSame(other: BarLine) = gap == other.gap && main.text == other.main.text && (gap || startMs == other.startMs)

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
internal fun spreadText(text: String, startMs: Long, endMs: Long): LineText {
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

/** Everything a line's layout and drawing depend on beside the line. */
internal data class BarLook(
    val size: IntSize, val segments: List<BarSegment>, val density: Density, val font: FontFamily?, val textScale: Float,
    val color: Color, val glow: Boolean, val glowStrength: Float, val backing: Boolean, val translated: Boolean,
    val words: RenderConfig?, val weight: FontWeight, val align: BarAlign = BarAlign.Left, val pill: Float = 0f,
)

/** One row of the bar: its pages of parts, each laid out on its own. [ends] is when each page has been sung. */
private class Row(val pages: List<List<BarPart>>, val voice: BarVoice?) {
    val ends = LongArray(pages.size) { page -> pages[page].maxOfOrNull { it.endMs } ?: 0L }

    /** The next page takes over as this one's last word ends, so its first is there to read before it's sung. */
    fun pageAt(now: Long): Int = ends.indexOfFirst { now < it }.let { if (it >= 0) it else pages.lastIndex }
}

/** A line laid out: its rows, the sung one first. */
private class Sheet(val line: BarLine, val rows: List<Row>) {
    val pageEnds: LongArray = rows.flatMap { it.ends.asList() }.toLongArray()
    fun pagesAt(now: Long) = IntArray(rows.size) { rows[it].pageAt(now) }

    /** What fills through a gap does it slowly: how long until it's a pixel further. */
    val gapRestMs: Long = if (!line.gap || line.endMs <= line.startMs) Long.MAX_VALUE else {
        val wide = rows.sumOf { row -> row.pages.sumOf { page -> page.sumOf { it.layout.size.width } } }
        ((line.endMs - line.startMs) / wide.coerceAtLeast(1)).coerceAtLeast(GAP_REST_MS)
    }

    /** Round the text on [pages], [room] px clear of it at the sides and [over] above and under it, within a bar [tall]; null with no text. */
    fun around(pages: IntArray, room: Float, over: Float, tall: Float): BarPill? {
        var left = Float.MAX_VALUE
        var right = 0f
        var top = Float.MAX_VALUE
        var bottom = 0f
        for (r in rows.indices) rows[r].pages.getOrNull(pages[r])?.forEach { part ->
            if (part.layout.size.width == 0) return@forEach
            left = minOf(left, part.at)
            right = maxOf(right, part.at + minOf(part.width, part.layout.size.width.toFloat()))
            top = minOf(top, part.top)
            bottom = maxOf(bottom, part.top + part.layout.size.height)
        }
        if (right <= left) return null
        return BarPill(left - room, (top - over).coerceAtLeast(0f), right + room, (bottom + over).coerceAtMost(tall))
    }
    fun release(graphics: GraphicsContext) = rows.forEach { row -> row.pages.forEach { page -> page.forEach { it.release(graphics) } } }
}

/** The words of a row that moves ([BarVoice]), measured one by one (a held one letter by letter), each where the whole row's text has it. */
private class VoiceLayout(val voice: BarVoice, val words: List<WordLayout>) {
    /** Those from the row's word [first] to [last], as a stretch of their own starting at 0. */
    fun part(first: Int, last: Int): List<WordLayout> {
        val some = words.filter { it.sourceWordIndex in first..last }
        val from = some.minOfOrNull { it.relativeOffset.x } ?: 0f
        return some.map { it.copy(relativeOffset = Offset(it.relativeOffset.x - from, 0f)) }
    }
}

/**
 * A stretch of a row in its place. Its text is drawn once as it is before it's sung ([dim]), once
 * sung ([lit]) and once as its glow alone ([halo]); a frame shows those two as far as the fill has
 * got over [dim].
 * A row that moves ([voice]) draws its [moved] words as the lyrics screen's renderer does: those
 * at rest once, kept as a picture ([still]), and only the ones that move afresh each frame.
 */
private class BarPart(
    val layout: TextLayoutResult, text: LineText, val left: Float, val width: Float, val top: Float,
    /** The share of the stretch's spare room that goes before the text: all of it to hug the camera on the right. */
    before: Float, val fills: Boolean,
    /** How strong the glow of the sung words is; 0 for none. */
    private val glow: Float,
    val voice: BarVoice? = null, moved: List<WordLayout> = emptyList(), firstWord: Int = 0,
) {
    private val words = text.words
    private val blur get() = layout.size.height * GLOW_BLUR_SHARE
    private val wordCount = words.size
    private val from = FloatArray(wordCount) { layout.getHorizontalPosition(words[it].start, true) }
    private val to = FloatArray(wordCount) { layout.getHorizontalPosition(words[it].end, true) }
    val endMs = words.lastOrNull()?.endMs ?: 0L
    val overflow = (layout.size.width - width).coerceAtLeast(0f)
    /** Where the text starts, as long as it fits. */
    val at = left + (width - layout.size.width).coerceAtLeast(0f) * before
    /** The fill as last drawn, in px. */
    var fill = 0f
    private var dim: GraphicsLayer? = null
    private var lit: GraphicsLayer? = null
    private var halo: GraphicsLayer? = null
    /** Room for the glow round the text, and what it fades out by where the fill has got to. */
    private val pad = if (glow > 0f && fills) ceil(blur * glowSpread(glow) * GLOW_REACH).toInt() + 1 else 1
    private val soft = layout.size.height * GLOW_EDGE_SHARE
    private val fade by lazy(LazyThreadSafetyMode.NONE) { Brush.horizontalGradient(listOf(Color.White, Color.Transparent), 0f, 2f * soft) }
    private var still: GraphicsLayer? = null
    /** The [BarVoice.restChanges] that [still] and [awake] are from. */
    private var stillAt = -1
    private var awake: LineLayout? = null

    /** How far along the line the fill has reached at [now], in px. */
    fun fillAt(now: Long): Float {
        if (!fills) return 0f
        var x = 0f
        for (i in words.indices) {
            val word = words[i]
            if (now < word.startMs) break
            val progress = ((now - word.startMs).toFloat() / (word.endMs - word.startMs).coerceAtLeast(1)).coerceIn(0f, 1f)
            x = from[i] + (to[i] - from[i]) * progress
        }
        return x
    }

    /** The words that can move by themselves, by their first [words] entry: whole ones, or the characters of a line written without spaces. One when it isn't written left to right in order. */
    private val movers: List<Int> =
        if ((1 until wordCount).any { from[it] < to[it - 1] - 0.5f }) listOf(0)
        else (0 until wordCount).filter { it == 0 || !words[it].attached || CjkDetector.isCjk(text.text[words[it].start]) }
    val moverCount: Int get() = movers.size.coerceAtLeast(1)

    private val moving: LineLayout? = voice?.let { layoutOf(it, moved) }
    /** The same words shared out over the movers. */
    private val movingByMover: List<LineLayout> = voice?.let { v ->
        (0 until moverCount).map { m ->
            val from = firstWord + (movers.getOrNull(m) ?: 0)
            val until = movers.getOrNull(m + 1)?.let { firstWord + it } ?: Int.MAX_VALUE
            layoutOf(v, moved.filter { it.sourceWordIndex in from until until })
        }
    }.orEmpty()

    private fun layoutOf(voice: BarVoice, words: List<WordLayout>) = LineLayout(
        voice.line, words, yOffset = 0f, height = layout.size.height.toFloat(), totalWidth = layout.size.width.toFloat(),
        maxRowWidth = layout.size.width.toFloat(), isInterlude = false, isBackground = false, oppositeAligned = false, isSongwriter = false,
        isRtl = RtlDetector.isRtl(layout.layoutInput.text.text),
    )

    /** The words as they stand now, all of them or [mover]'s alone; false when this row doesn't move by the word. */
    fun DrawScope.drawMoving(graphics: GraphicsContext, look: BarLook, alpha: Float, mover: Int = -1): Boolean {
        val config = look.words ?: return false
        val voice = voice ?: return false
        val pose = voice.pose ?: return false
        // Every view that draws lyrics sets its own before it does.
        glowStrength = look.glowStrength * BAR_GLOW
        val now = if (alpha == 1f) pose else pose.copy(opacity = alpha)
        if (mover >= 0) {
            drawStandardLine(movingByMover.getOrNull(mover) ?: return false, now, 0f, 0f, 0f, config)
            return true
        }
        val all = moving ?: return false
        if (stillAt != voice.restChanges) {
            stillAt = voice.restChanges
            val (rests, moves) = all.words.partition { voice.rests(it.sourceWordIndex) }
            awake = all.copy(words = moves)
            still = if (rests.isEmpty()) { still?.let(graphics::releaseGraphicsLayer); null } else recordStill(still ?: graphics.createGraphicsLayer(), all.copy(words = rests), pose, config)
        }
        still?.let {
            it.alpha = alpha
            drawLayer(it)
        }
        awake?.let { drawStandardLine(it, now, 0f, 0f, 0f, config) }
        return true
    }

    private fun DrawScope.recordStill(layer: GraphicsLayer, words: LineLayout, pose: LineAnimState, config: RenderConfig): GraphicsLayer = layer.apply {
        val room = layout.size.height
        compositingStrategy = CompositingStrategy.Offscreen
        topLeft = IntOffset(-room, -room)
        record(this@recordStill, layoutDirection, IntSize(layout.size.width + 2 * room, layout.size.height + 2 * room)) {
            translate(room.toFloat(), room.toFloat()) { drawStandardLine(words, pose, 0f, 0f, 0f, config) }
        }
    }

    /** Where mover [index]'s own room starts: halfway from the word before it. */
    fun moverEdge(index: Int): Float = when (index) {
        0 -> -pad.toFloat()
        moverCount -> layout.size.width + pad.toFloat()
        else -> movers[index].let { (to[it - 1] + from[it]) / 2f }
    }

    fun DrawScope.draw(graphics: GraphicsContext, look: BarLook, alpha: Float) {
        val under = dim ?: record(graphics) { at ->
            drawText(layout, color = look.color.copy(alpha = if (fills) DIM_ALPHA else TRANSLATION_ALPHA), topLeft = at, shadow = Shadow.None)
        }.also { dim = it }
        under.alpha = alpha
        drawLayer(under)
        if (!fills || fill <= 0f) return
        if (glow > 0f) drawHalo(
            halo ?: record(graphics) { at ->
                drawGlow(layout, at, Shadow(look.color.copy(alpha = GLOW_ALPHA), Offset.Zero, blur), glow)
            }.also { halo = it },
            alpha,
        )
        val sung = lit ?: record(graphics) { at -> drawText(layout, color = look.color, topLeft = at, shadow = Shadow.None) }.also { lit = it }
        sung.alpha = alpha
        clipRect(left = -pad.toFloat(), top = -pad.toFloat(), right = fill, bottom = layout.size.height + pad.toFloat()) { drawLayer(sung) }
    }

    /** The glow of what's sung, fading out where the fill has got to instead of ending in a line there. */
    private fun DrawScope.drawHalo(halo: GraphicsLayer, alpha: Float) {
        val end = layout.size.width.toFloat()
        val top = -pad.toFloat()
        val bottom = layout.size.height - top
        halo.alpha = alpha
        // Over the last of the text it comes out past the end of it too.
        val reach = fill + (pad + soft) * ((fill - end) / (2f * layout.size.height) + 1f).coerceIn(0f, 1f)
        val from = reach - soft
        clipRect(left = -pad.toFloat(), top = top, right = from, bottom = bottom) { drawLayer(halo) }
        if (from >= end + pad) return
        val canvas = drawContext.canvas
        canvas.saveLayer(Rect(from, top, reach + soft, bottom), Paint())
        clipRect(left = from, top = top, right = reach + soft, bottom = bottom) {
            drawLayer(halo)
            // A pixel past the strip all round: its edges fall between pixels.
            translate(left = from) { drawRect(fade, Offset(-1f, top - 1f), Size(2f * soft + 2f, bottom - top + 2f), blendMode = BlendMode.DstIn) }
        }
        canvas.restore()
    }

    /** A picture of the text's own, kept on the GPU: a glow is blurred once, not every frame. [draw] gets where the text goes in it. */
    private fun DrawScope.record(graphics: GraphicsContext, draw: DrawScope.(Offset) -> Unit): GraphicsLayer = graphics.createGraphicsLayer().apply {
        compositingStrategy = CompositingStrategy.Offscreen
        topLeft = IntOffset(-pad, -pad)
        record(this@record, layoutDirection, IntSize(layout.size.width + 2 * pad, layout.size.height + 2 * pad)) {
            draw(Offset(pad.toFloat(), pad.toFloat()))
        }
    }

    fun release(graphics: GraphicsContext) {
        listOfNotNull(dim, lit, halo, still).forEach(graphics::releaseGraphicsLayer)
        dim = null
        lit = null
        halo = null
        still = null
        stillAt = -1
    }
}

/** What the bar shows and how far a change of line has got. [step] moves it on, once a frame; [draw] draws it. Main thread. */
private class BarStage(private val measurer: TextMeasurer, private val graphics: GraphicsContext, private val scope: CoroutineScope) : RememberObserver {
    private var look: BarLook? = null
    private var lines: List<BarLine> = emptyList()
    private var gaps: BarGaps? = null
    private var motion = BarMotion.Off
    private var motionMs = 0L
    private val sheets = LinkedHashMap<BarLine, Sheet>()
    private var index = -1
    private var shown: Sheet? = null
    private var pages = IntArray(0)
    private var leaving: Sheet? = null
    private var leavingPages = IntArray(0)
    /** The rows that change: all of them with the line, else those whose page turned. */
    private var turning = BooleanArray(0)
    private var changeAt = 0L
    private var changeMs = 0L
    private var progress = 1f
    private var restart = false
    private var snap = false
    /** The pill as it is, and the two it's between while a line changes. */
    private var pill: BarPill? = null
    private var pillFrom: BarPill? = null
    private var pillTo: BarPill? = null

    /** One line or page is giving way to the next. */
    var changing = false
        private set
    /** A word is being sung. */
    var filling = false
        private set
    /** A word is still rising or settling. */
    var moving = false
        private set
    private var lastFrameMs = 0L

    private val leadMs: Long get() = if (motion == BarMotion.Off) 0L else motionMs / 2

    fun setUp(look: BarLook, lines: List<BarLine>, gaps: BarGaps, motion: BarMotion, motionMs: Int) {
        if (this.look != look) {
            // Laid out anew (resized, moved, another colour), the line that's up just stays.
            snap = shown != null
            clear()
            this.look = look
        }
        // A style just picked plays at once, on the line that's up.
        if (shown != null && (this.motion != motion || this.motionMs != motionMs.toLong())) restart = true
        this.lines = lines
        this.gaps = gaps
        this.motion = motion
        this.motionMs = motionMs.toLong()
    }

    /** Moves on to [now] in the song, at [frameMs]; true when there's something new to draw. */
    fun step(now: Long, frameMs: Long): Boolean {
        val look = look ?: return false
        // As on the lyrics screen, a long wait counts as two frames.
        val dt = (frameMs - lastFrameMs).coerceIn(1L, LONGEST_STEP_MS) / 1000f
        lastFrameMs = frameMs
        index = currentLine(lines, now, leadMs)
        val line = lines.getOrNull(index) ?: gaps?.at(now) ?: return false
        val sheet = sheetOf(line) ?: return false
        val pagesNow = sheet.pagesAt(now)
        var redraw = false
        if (sheet !== shown || !pagesNow.contentEquals(pages) || restart) {
            val sameLine = sheet === shown && !restart
            // The line that's up, laid out or timed anew (a translation has come under it, the
            // song's name fills once its lyrics are there), just stays.
            val again = sheet !== shown && shown?.line?.saysTheSame(line) == true
            turning = BooleanArray(sheet.rows.size) { !sameLine || pagesNow[it] != pages[it] }
            // Restarted, the line that's up only comes in: it can't be leaving too.
            leaving = shown.takeIf { !restart }
            leavingPages = pages
            leaving?.let { old -> forShown(old, leavingPages) { it.fill = it.fillAt(now) } }
            restart = false
            shown = sheet
            pages = pagesNow
            changeAt = frameMs
            // A quick line's change is quicker, so it's read more than it moves.
            val upFor = sheet.pageEnds.filter { it > now }.minOrNull()?.minus(now)
            changeMs = if (upFor == null) motionMs else minOf(motionMs, maxOf(SHORTEST_CHANGE_MS, upFor * 6 / 10))
            changing = motion != BarMotion.Off && !snap && !again
            snap = false
            pillFrom = pill
            pillTo = if (look.pill > 0f) with(look.density) { sheet.around(pages, PILL_ROOM_DP.toPx(), PILL_OVER_DP.toPx(), look.size.height.toFloat()) } else null
            redraw = true
        }
        if (changing) {
            progress = ((frameMs - changeAt).toFloat() / changeMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            if (progress >= 1f) changing = false
            redraw = true
        }
        if (!changing) {
            progress = 1f
            leaving = null
        }
        if (redraw && look.pill > 0f) pill = pillAt(pillFrom, pillTo, progress)
        moving = false
        for (row in sheet.rows) row.voice?.let { voice ->
            if (voice.step(now, dt)) redraw = true
            if (voice.moving) moving = true
        }
        filling = false
        forShown(sheet, pages) { part ->
            val fill = part.fillAt(now)
            if (abs(fill - part.fill) >= SMALLEST_MOVE_PX || (fill != part.fill && (fill == 0f || redraw))) {
                part.fill = fill
                redraw = true
            }
        }
        filling = nextChange(lines, index, now, leadMs, sheet.pageEnds) == now
        // Come to rest exactly where the word ends.
        if (!filling) forShown(sheet, pages) { part ->
            val fill = part.fillAt(now)
            if (fill != part.fill) { part.fill = fill; redraw = true }
        }
        return redraw
    }

    /** How long until anything changes, from [now] in the song. */
    fun restMs(now: Long): Long {
        val next = nextChange(lines, index, now, leadMs, shown?.pageEnds ?: LongArray(0)).let { if (it == Long.MAX_VALUE) it else it - now }
        val sheet = shown?.takeIf { it.line.gap } ?: return next
        return minOf(next, gaps?.restMs(now) ?: next, sheet.gapRestMs)
    }

    /** Lays out what comes after this line (what shows until the next, then the next), and lets go of what came before. */
    fun prepareNext(now: Long) {
        val at = if (index >= 0) index + 1 else lines.indexOfFirst { it.startMs > now }
        val gap = if (gapAfter(lines, index, leadMs)) gaps?.before(index + 1) else null
        val next = lines.getOrNull(at)
        val wanted = if (gap != null && gap !in sheets) gap else next ?: return
        if (wanted in sheets) return
        sheetOf(wanted)
        val keep = setOf(shown?.line, leaving?.line, gap, next, BarGaps.NOTE)
        val gone = sheets.keys.filter { it !in keep }
        for (line in gone) sheets.remove(line)?.release(graphics)
    }

    private fun sheetOf(line: BarLine): Sheet? {
        val look = look ?: return null
        return sheets.getOrPut(line) { Sheet(line, layOutRows(line, look, measurer, scope)) }
    }

    private inline fun forShown(sheet: Sheet, pages: IntArray, each: (BarPart) -> Unit) {
        for (r in sheet.rows.indices) sheet.rows[r].pages.getOrNull(pages[r])?.forEach(each)
    }

    fun DrawScope.draw() {
        val look = look ?: return
        val sheet = shown ?: return
        val t = progress
        leaving?.let { old ->
            for (r in old.rows.indices) {
                // The rest of the line stays while one of its rows turns a page.
                if (old === sheet && !turning[r]) continue
                old.rows[r].pages.getOrNull(leavingPages.getOrElse(r) { 0 })?.forEach { drawPart(it, look, poseOut(motion, t), cascade = false, t) }
            }
        }
        for (r in sheet.rows.indices) {
            val moves = changing && turning[r]
            sheet.rows[r].pages.getOrNull(pages[r])?.forEach {
                drawPart(it, look, if (moves) poseIn(motion, t) else BarPose.Still, cascade = moves && motion == BarMotion.Cascade, t)
            }
        }
    }

    /** The dark pill behind the text. A plain rounded rectangle: the graphics chip draws it by itself. */
    fun DrawScope.drawPill() {
        val strength = look?.pill ?: return
        val at = pill?.takeIf { it.alpha > 0f } ?: return
        val tall = at.bottom - at.top
        drawRoundRect(Color.Black, Offset(at.left, at.top), Size(at.right - at.left, tall), CornerRadius(tall / 2f), alpha = strength * at.alpha)
    }

    private fun DrawScope.drawPart(part: BarPart, look: BarLook, pose: BarPose, cascade: Boolean, t: Float) {
        if (pose.alpha <= 0f) return
        val overflow = part.overflow
        val shift = if (overflow > 0f) (part.fill - part.width * FOLLOW_AT).coerceIn(0f, overflow) else 0f
        val still = pose === BarPose.Still
        val body: DrawScope.() -> Unit = {
            withTransform({
                translate(part.at - shift + pose.dx * part.width, part.top + pose.dy * size.height)
                if (pose.scaleX != 1f || pose.scaleY != 1f) {
                    scale(pose.scaleX, pose.scaleY, Offset(part.layout.size.width / 2f, part.layout.size.height / 2f))
                }
            }) {
                with(part) {
                    if (cascade) drawCascade(part, look, pose.alpha, t)
                    else if (!drawMoving(graphics, look, pose.alpha)) draw(graphics, look, pose.alpha)
                }
            }
        }
        // Too wide for its stretch, it's cut at the edge instead of running on under the camera; one
        // on the move is too, with a little room for its glow.
        val room = if (overflow > 0f) 0f else GLOW_ROOM_DP.toPx()
        if (overflow > 0f || !still) {
            clipRect(left = part.left - room, right = part.left + part.width + room) { body() }
        } else body()
    }

    /** The words one by one, each still a way below its place: cut out of the row's own picture, or drawn alone where they move. */
    private fun DrawScope.drawCascade(part: BarPart, look: BarLook, alpha: Float, t: Float) {
        val tall = size.height
        for (i in 0 until part.moverCount) {
            translate(top = cascadeDrop(i, part.moverCount, t) * tall) {
                if (with(part) { drawMoving(graphics, look, alpha, i) }) return@translate
                clipRect(left = part.moverEdge(i), top = -tall, right = part.moverEdge(i + 1), bottom = tall * 2f) {
                    with(part) { draw(graphics, look, alpha) }
                }
            }
        }
    }

    private fun clear() {
        sheets.values.forEach { it.release(graphics) }
        sheets.clear()
        shown = null
        leaving = null
        pages = IntArray(0)
        pill = null
        changing = false
    }

    override fun onRemembered() = Unit
    override fun onForgotten() = clear()
    override fun onAbandoned() = clear()
}

private fun layOutRows(line: BarLine, look: BarLook, measurer: TextMeasurer, scope: CoroutineScope): List<Row> {
    val height = look.size.height.toFloat()
    val segments = look.segments
    if (height <= 0f || look.size.width <= 0 || segments.isEmpty()) return emptyList()
    val density = look.density
    val moves = look.words
    // Moving, the text is the lyrics screen's in its font and weight too.
    fun style(text: String, fontPx: Float, weight: FontWeight) = TextStyle(
        // The renderer fills text with a brush, and Android takes how solid that is from here: without
        // a colour it kept the see-through one its glow is drawn with, and lit words vanished.
        color = Color.White,
        fontSize = with(density) { fontPx.toSp() }, fontWeight = weight,
        fontFamily = if (moves != null) LyricsLayoutCalculator.fontFamilyFor(text) else look.font,
        textMotion = if (moves != null) TextMotion.Animated else null,
    )
    fun measure(text: String, style: TextStyle) = measurer.measure(text, style, softWrap = false, maxLines = 1, density = density)
    val mainFont = height * TEXT_HEIGHT_SHARE * look.textScale
    val mainWeight = if (moves != null) look.weight else FontWeight.SemiBold
    val mainStyle = style(line.main.text, mainFont, mainWeight)
    val main = measure(line.main.text, mainStyle)
    // Room over the line for its words to rise into.
    val head = if (moves != null) mainFont * BarVoice.peakEm(moves.isBloom) * moves.wordMotionBoost * liftFor(mainFont, density) else 0f
    // The backing vocals first: with room for one row, they take it and the translation waits for a line without them.
    val under = listOfNotNull(
        line.backing?.takeIf { look.backing }?.let { it to true },
        line.translation?.takeIf { look.translated }?.let { it to false },
    )
    val fonts = barRowFonts(height - head, main.size.height.toFloat(), mainFont, under.size, with(density) { LEAST_ROW_FONT_DP.toPx() })
    val small = fonts.zip(under) { fontPx, (text, fills) ->
        val own = style(text.text, fontPx, if (moves != null && fills) FontWeight.SemiBold else FontWeight.Medium)
        Triple(measure(text.text, own), text, fills to own)
    }
    val tall = main.size.height + small.sumOf { it.first.size.height }
    var top = (height - tall) / 2f
    if (top < head && tall + head <= height) top = head
    val rows = ArrayList<Row>()
    fun add(whole: TextLayoutResult, text: LineText, style: TextStyle, fills: Boolean) {
        // What shows between lines only fills: it isn't sung.
        val voice = if (moves == null || !fills || line.gap || text.words.isEmpty()) null else {
            val fontPx = with(density) { style.fontSize.toPx() }
            voiceLayout(BarVoice(text, moves, scope, liftFor(fontPx, density)), whole, style, ::measure)
        }
        rows += Row(pagesOf(whole, voice?.voice?.text ?: text, look, top, fills, voice) { measure(it, style) }, voice?.voice)
        top += whole.size.height
    }
    add(main, line.main, mainStyle, fills = true)
    for ((layout, text, how) in small) add(layout, text, how.second, how.first)
    return rows
}

/** How much further than by its own size text of [fontPx] rises: about as many pixels as on the lyrics screen. */
private fun liftFor(fontPx: Float, density: Density): Float = (with(density) { LYRICS_FONT_DP.toPx() } / fontPx.coerceAtLeast(1f)).coerceIn(1f, MOST_LIFT)

/** [voice]'s words measured for the lyrics screen's renderer, placed by [whole], the row in one piece. */
private fun voiceLayout(voice: BarVoice, whole: TextLayoutResult, style: TextStyle, measure: (String, TextStyle) -> TextLayoutResult): VoiceLayout {
    val placed = ArrayList<WordLayout>()
    voice.line.words.forEachIndexed { i, word ->
        val span = voice.text.words[i]
        // Two alike would share one layout and with it how they're painted: each gets a spacing of its own, far too small to see.
        val own = style.copy(letterSpacing = (i * 0.0000001f).sp)
        val layout = measure(word.text, own)
        val x = minOf(whole.getHorizontalPosition(span.start, true), whole.getHorizontalPosition(span.end, true))
        val width = layout.size.width.toFloat()
        if (!word.isLetterGroup) {
            placed += WordLayout(word, layout, Offset(x, 0f), sourceWordIndex = i, fullWordWidth = width)
            return@forEachIndexed
        }
        var at = 0
        word.letters.forEachIndexed { j, letter ->
            val from = layout.getHorizontalPosition(at.coerceAtMost(word.text.length), true)
            at += letter.char.length
            placed += WordLayout(
                word, measure(letter.char, own.copy(letterSpacing = (i * 0.0000001f + (j + 1) * 0.00000001f).sp)), Offset(x + from, 0f),
                sourceWordIndex = i, charIndex = j, fullWordWidth = width, startXOffset = from,
            )
        }
    }
    voice.geometry = measureSweep(voice.line.words.size, placed) { i -> voice.line.words[i].let { if (it.isLetterGroup) it.letters.size else 0 } }
    return VoiceLayout(voice, placed)
}

private fun pagesOf(
    whole: TextLayoutResult, text: LineText, look: BarLook, top: Float, fills: Boolean, voice: VoiceLayout?,
    measure: (String) -> TextLayoutResult,
): List<List<BarPart>> {
    val segments = look.segments
    val first = segments.first()
    val glow = if (look.glow) look.glowStrength else 0f
    if (segments.size == 1 || text.words.isEmpty()) {
        // Hugging the camera when there's a stretch on either side of it.
        val words = voice?.part(0, text.words.lastIndex).orEmpty()
        val before = if (segments.size > 1) 1f else look.align.before
        return listOf(listOf(BarPart(whole, text, first.left.toFloat(), first.width.toFloat(), top, before, fills, glow, voice?.voice, words)))
    }
    val words = text.words
    // Written from right to left, it starts right of the camera.
    val inOrder = if (RtlDetector.isRtl(text.text)) segments.asReversed() else segments
    val pages = barPages(
        FloatArray(words.size) { whole.getHorizontalPosition(words[it].start, true) },
        FloatArray(words.size) { whole.getHorizontalPosition(words[it].end, true) },
        // A word isn't split between its syllables, but a line written without spaces can turn anywhere.
        BooleanArray(words.size) { !words[it].attached || CjkDetector.isCjk(text.text[words[it].start]) },
        inOrder.map { it.width.toFloat() },
    )
    return pages.map { page ->
        page.map { piece ->
            val from = words[piece.first].start
            val part = LineText(
                text.text.substring(from, words[piece.last].end),
                words.subList(piece.first, piece.last + 1).map { Span(it.start - from, it.end - from, it.startMs, it.endMs, it.attached) },
            )
            val segment = inOrder[piece.segment]
            BarPart(
                measure(part.text), part, segment.left.toFloat(), segment.width.toFloat(), top, before = if (segment === first) 1f else 0f, fills,
                glow, voice?.voice, voice?.part(piece.first, piece.last).orEmpty(), piece.first,
            )
        }
    }
}

/** How long it rests between frames while a word is sung: under a frame at 60 Hz, over one at 120. */
private const val FRAME_REST_MS = 10L
/** The shortest rest while the wait for a line fills up: 25 frames a second do for that. */
private const val GAP_REST_MS = 40L
/** The longest it sleeps, so a seek shows soon. */
private const val LONGEST_REST_MS = 250L
/** The most time a frame moves the words on by. */
private const val LONGEST_STEP_MS = 34L
/** The lyrics screen's usual text size: what a rise in the bar is measured against. */
private val LYRICS_FONT_DP = androidx.compose.ui.unit.Dp(32f)
private const val MOST_LIFT = 3f
/** Glows are drawn this much stronger than on the lyrics screen, to show on text this small. */
private const val BAR_GLOW = 1.5f
/** The fill moving less than this isn't worth a frame. */
private const val SMALLEST_MOVE_PX = 0.4f
private const val SHORTEST_CHANGE_MS = 160L
/** Room for the glow past a stretch's edge while a row moves: half the gap kept to the camera. */
private val GLOW_ROOM_DP = androidx.compose.ui.unit.Dp(4f)
/** How far the dark pill reaches past the text: at its ends, which the text leaves room for, and above and under it. */
private val PILL_ROOM_DP = androidx.compose.ui.unit.Dp(8f)
private val PILL_OVER_DP = androidx.compose.ui.unit.Dp(1.5f)
/** How far a blur of 1 reaches: past three of its sigmas nothing is left to see. */
private const val GLOW_REACH = 1.8f
/** The glow's strength and spread against the text's height. */
private const val GLOW_ALPHA = 0.85f
private const val GLOW_BLUR_SHARE = 0.45f
/** Half of what the glow fades out over where the fill has got to, against the text's height. */
private const val GLOW_EDGE_SHARE = 0.3f
/** The text's height against the status bar's. */
private const val TEXT_HEIGHT_SHARE = 0.46f
/** The smallest a row under the line gets before it's left out. */
private val LEAST_ROW_FONT_DP = androidx.compose.ui.unit.Dp(8.5f)
/** A translation has no timing of its own to fill by. */
private const val TRANSLATION_ALPHA = 0.8f
private val SPACES = Regex("\\s+")
/** Words not yet sung. */
internal const val DIM_ALPHA = 0.42f
/** A long line slides so the word being sung stays this far across. */
private const val FOLLOW_AT = 0.6f
