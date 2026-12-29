package com.tx24.spicyplayer.edge

import android.content.Context
import android.graphics.Bitmap
import android.hardware.display.DisplayManager
import android.os.Build
import android.view.Display
import android.view.RoundedCorner
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.tx24.spicyplayer.haptics.LyricHapticTimes
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.overlay.songColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.sin

/** The phone's own screen: its corners' radii (top left, top right, bottom right, bottom left) and camera cutout, in pixels. */
internal class PhoneScreen(val radii: FloatArray?, val camera: EdgeRect?) {
    companion object {
        val NONE = PhoneScreen(null, null)

        /** As the main display stands now (turned on its side, its corners and camera turn too). */
        fun of(context: Context): PhoneScreen = runCatching {
            val display = context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY) ?: return NONE
            val radii = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val corners = listOf(
                    RoundedCorner.POSITION_TOP_LEFT, RoundedCorner.POSITION_TOP_RIGHT,
                    RoundedCorner.POSITION_BOTTOM_RIGHT, RoundedCorner.POSITION_BOTTOM_LEFT,
                ).map { display.getRoundedCorner(it)?.radius?.toFloat() }
                if (corners.all { it == null }) null else FloatArray(4) { corners[it] ?: 0f }
            } else {
                null
            }
            val box = android.graphics.RectF()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) display.cutout?.let { cutout ->
                // The hole itself where the phone gives its shape; else the box round it.
                val shape = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) cutout.cutoutPath else null
                if (shape != null && !shape.isEmpty) {
                    @Suppress("DEPRECATION")
                    shape.computeBounds(box, true)
                } else {
                    cutout.boundingRects.firstOrNull()?.let(box::set)
                }
            }
            PhoneScreen(radii, if (box.isEmpty) null else EdgeRect(box.left, box.top, box.right, box.bottom))
        }.getOrDefault(NONE)
    }
}

/**
 * The screen edge visualizer: light round the edge of the screen that moves with the music, in
 * one of the [EdgeStyle]s. It fades out when the music stops and then draws nothing. Drawn only:
 * touches go through.
 *
 * It moves by the laptop's sound while that's followed and playing ([LaptopSound]), else by the
 * phone's where Android lets the app hear it ([EdgeSound]), else by when the lyrics' words start.
 */
@Composable
internal fun EdgeVisualizer(
    look: EdgeLook,
    playing: Boolean,
    cover: Bitmap?,
    /** When the lyrics' words start, in song ms ([rememberWordTimes]). */
    wordTimes: LongArray,
    positionMs: () -> Long,
    modifier: Modifier = Modifier,
    /** The most frames a second it draws. */
    maxFrameRate: Float = 60f,
    /** Moves it in from the edge this many pixels more, so it doesn't rest on the same ones. */
    drift: () -> Float = { 0f },
    /** When (uptime) [playing] last ended, where this isn't drawn all the time: the fade runs from then. */
    stoppedAtMs: () -> Long = { Long.MAX_VALUE },
    /** The settings' small preview: sizes shrink to its width, and it isn't the phone's own screen. */
    preview: Boolean = false,
) {
    // By the clock, not by the frames drawn: hidden halfway through a fade, it's over when seen again.
    var presence by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        val from = presence
        val now = android.os.SystemClock.uptimeMillis()
        val since = if (playing) now else minOf(now, stoppedAtMs())
        do {
            withFrameNanos {}
            val passed = (android.os.SystemClock.uptimeMillis() - since) / (if (playing) FADE_IN_MS else EDGE_FADE_OUT_MS).toFloat()
            val eased = FastOutSlowInEasing.transform(passed.coerceIn(0f, 1f))
            presence = from + ((if (playing) 1f else 0f) - from) * eased
        } while (passed < 1f)
    }
    val gone by remember { derivedStateOf { presence < 0.004f } }
    if (gone && !playing) return

    val context = LocalContext.current
    val coverHue by produceState<FloatArray?>(null, cover) {
        value = cover?.let { withContext(Dispatchers.Default) { hueOf(it) } } ?: value
    }
    val times by rememberUpdatedState(wordTimes)
    val stage = remember { EdgeStage() }
    val sound = remember(look.sound, preview) { if (look.sound && !preview) EdgeSound(context) else null }
    DisposableEffect(sound) { onDispose { sound?.close() } }
    val isPlaying by rememberUpdatedState(playing)
    val position by rememberUpdatedState(positionMs)
    // The last frame's time: read while drawing, so each step redraws.
    var frame by remember { mutableLongStateOf(0L) }
    LaunchedEffect(sound, maxFrameRate) {
        val step = (1_000_000_000f / maxFrameRate * 0.9f).toLong()
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L && now - last < step) return@withFrameNanos
            val dt = if (last == 0L) 1f / maxFrameRate else ((now - last) / 1e9f).coerceIn(0.001f, 0.1f)
            last = now
            val laptop = if (preview) null else LaptopSound.latest()
            val block = if (laptop == null) sound?.latest() else null
            when {
                laptop != null -> stage.motion.take(laptop.bands, laptop.beats, dt)
                !isPlaying -> stage.motion.rest(dt)
                block == null -> stage.motion.follow(position(), times, dt)
                else -> stage.motion.hear(block.samples, block.sampleRate, dt)
            }
            stage.step(dt)
            frame = now
        }
    }

    val density = LocalDensity.current.density
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    Canvas(modifier.fillMaxSize()) {
        if (frame < 0L || size.minDimension < 2f) return@Canvas
        val dp = if (preview) size.width / PREVIEW_WIDTH_DP else density
        with(stage) {
            drawLight(
                look, coverHue, presence * look.brightness, dp, configuration to preview,
                { if (preview) PhoneScreen.NONE else PhoneScreen.of(context) }, drift(),
            )
        }
    }
}

/**
 * The light itself: what moves it ([motion]), what carries over from frame to frame, and how it's
 * drawn. For [EdgeVisualizer], and for the windows over every app ([EdgeOverlayService]).
 */
internal class EdgeStage {
    val motion = EdgeMotion()
    private val clock = Clock()

    /** [dt] seconds pass. */
    fun step(dt: Float) = clock.advance(dt, motion)

    /**
     * Draws it round a screen the size of this scope, [shown] (0 to 1) bright, with [dp] pixels to
     * a dp. [phone] is asked again only when the size or [screenKey] changes. [only]: the part of
     * the screen that will be seen, to leave out what's elsewhere.
     */
    fun DrawScope.drawLight(
        look: EdgeLook, coverHue: FloatArray?, shown: Float, dp: Float, screenKey: Any, phone: () -> PhoneScreen,
        drift: Float = 0f, only: EdgeRect? = null,
    ) {
        if (shown <= 0f) return
        clock.screen(size, screenKey, phone)
        val thick = look.thickness * dp
        val outline = clock.outline(size, look, dp, drift)
        val paint = EdgePaint(look.color, coverHue, clock.seconds)
        drawEdge(look, outline, motion, clock, paint, thick, look.reach * dp, shown, only)
        val camera = clock.phone.camera
        if (look.cameraRing && camera != null) {
            val grow = thick * (1f + motion.level * look.strength) + 2f * dp
            glowRing(camera, grow, thick * 0.7f, look.glow, paint.at(0.5f), shown * lit(motion.level * look.strength))
        }
    }
}

/** When [lyrics]' words start, for the visualizer to move on where it can't hear the sound. */
@Composable
internal fun rememberWordTimes(lyrics: LyricsState.Ready?): LongArray {
    val times by produceState(LongArray(0), lyrics) {
        value = withContext(Dispatchers.Default) { LyricHapticTimes.of(lyrics).wordTimes.toLongArray() }
    }
    return times
}

/** What carries over from frame to frame: time, the lights' place, and the outline while nothing about it changes. */
private class Clock {
    var seconds = 0f
        private set
    /** How far round the chasing lights are, 0 to 1. */
    var run = 0f
        private set
    /** Seconds since the last beat. */
    var sinceBeat = 10f
        private set
    var phone: PhoneScreen = PhoneScreen.NONE
        private set
    private var beats = 0
    private var phoneFor: Any? = null
    private var outline: EdgeOutline? = null
    private var outlineFor: Any? = null
    /** The outline as a path, made once with it. */
    var path = Path()
        private set

    /** What this frame is drawn with, kept while it's drawn in several windows. */
    private var brush: Brush? = null
    private var brushFor: Any? = null
    private var inner: Path? = null
    private var innerFor: Any? = null

    /** [make]'s brush, made once a frame for each outline. */
    fun brush(o: EdgeOutline, make: () -> Brush): Brush =
        brush?.takeIf { brushFor === o } ?: make().also { brush = it; brushFor = o }

    /** The same for the Wave's inner line. */
    fun inner(o: EdgeOutline, make: () -> Path): Path =
        inner?.takeIf { innerFor === o } ?: make().also { inner = it; innerFor = o }

    fun advance(dt: Float, motion: EdgeMotion) {
        brush = null
        inner = null
        seconds += dt
        run = (run + dt * (0.09f + 0.3f * motion.level + 0.12f * motion.beat)) % 1f
        sinceBeat += dt
        if (motion.beats != beats) {
            beats = motion.beats
            sinceBeat = 0f
        }
    }

    /** The phone's corners and camera, looked up again only when the screen's size or way up changes. */
    fun screen(size: Size, screenKey: Any, look: () -> PhoneScreen) {
        val key = size to screenKey
        if (key == phoneFor) return
        phoneFor = key
        phone = look()
    }

    fun outline(size: Size, look: EdgeLook, dp: Float, drift: Float): EdgeOutline {
        val inset = look.inset * dp + look.thickness * dp * 0.5f + drift
        val key = listOf(size, look.style, look.corner, inset, phoneFor)
        outline?.let { if (key == outlineFor) return it }
        val radii = look.corner?.let { r -> FloatArray(4) { r * dp } } ?: phone.radii ?: FloatArray(4) { DEFAULT_CORNER_DP * dp }
        val around = 2f * (size.width + size.height)
        val count = when (look.style) {
            EdgeStyle.Bars -> (around / ((look.thickness * 1.9f).coerceAtLeast(5f) * dp)).toInt().coerceIn(40, 260)
            else -> POINTS
        }
        return EdgeOutline(size.width, size.height, inset, radii, count, phone.camera, CAMERA_CLEARANCE_DP * dp).also {
            outline = it
            outlineFor = key
            path = edgePath(it)
        }
    }
}

/** The colour at each place round the edge (0 to 1, the whole way round) at a moment. */
private class EdgePaint(private val color: EdgeColor, cover: FloatArray?, private val seconds: Float) {
    private val hue: Float
    private val saturation: Float

    init {
        when {
            color == EdgeColor.White || (color == EdgeColor.Cover && cover != null && cover[1] < 0.08f) -> {
                hue = 0f
                saturation = 0f
            }
            color == EdgeColor.Cover -> {
                hue = cover?.get(0) ?: DEFAULT_HUE
                saturation = ((cover?.get(1) ?: 0.6f) * 1.45f).coerceAtMost(0.9f)
            }
            else -> {
                hue = color.hue ?: 0f
                saturation = 0.78f
            }
        }
    }

    private fun of(h: Float): Color = Color.hsv(((h % 360f) + 360f) % 360f, saturation, 1f)

    /** One colour for the whole edge, drifting. */
    fun whole(): Color = if (color == EdgeColor.Rainbow) of(seconds * 20f) else of(hue + 24f * sin(seconds * 0.35f))

    /** The colour [at] (0 to 1 round the edge), all of it turning slowly. */
    fun at(at: Float): Color {
        val turned = at + seconds * 0.045f
        return if (color == EdgeColor.Rainbow) of(turned * 360f) else of(hue + 62f * sin(turned * 2f * PI.toFloat()))
    }
}

private fun lit(level: Float) = (0.32f + 0.95f * level).coerceIn(0f, 1f)

private fun DrawScope.drawEdge(
    look: EdgeLook, o: EdgeOutline, motion: EdgeMotion, clock: Clock, paint: EdgePaint, thick: Float, reach: Float, shown: Float,
    only: EdgeRect? = null,
) {
    val level = (motion.level * look.strength).coerceIn(0f, 1.2f)
    val n = o.count
    fun band(i: Int) = (motion.band(EdgeOutline.climb(i, n)) * look.strength).coerceIn(0f, 1.2f)
    when (look.style) {
        EdgeStyle.Fade -> {
            val brush = androidx.compose.ui.graphics.SolidColor(paint.whole())
            glowEdge(o, clock.path, brush, thick * (0.7f + 0.9f * level), look.glow, shown * lit(level))
        }
        EdgeStyle.Spectrum -> {
            val brush = around(o, clock) { i -> paint.at(i.toFloat() / n).copy(alpha = lit(band(i))) }
            glowEdge(o, clock.path, brush, thick * (0.75f + 0.7f * level), look.glow, shown)
        }
        EdgeStyle.Wave -> {
            val inner = clock.inner(o) {
                Path().apply {
                    for (i in 0..n) {
                        val k = i % n
                        val ripple = 0.72f + 0.28f * sin(i * 2f * PI.toFloat() * 9f / n + clock.seconds * 2.2f)
                        val far = minOf(thick * 0.5f + reach * band(k) * ripple, o.room[k])
                        val px = o.x[k] + o.inX[k] * far
                        val py = o.y[k] + o.inY[k] * far
                        if (i == 0) moveTo(px, py) else lineTo(px, py)
                    }
                    close()
                }
            }
            val body = Path().apply { fillType = PathFillType.EvenOdd }
            body.addPath(clock.path)
            body.addPath(inner)
            val brush = around(o, clock) { i -> paint.at(i.toFloat() / n) }
            drawPath(body, brush, alpha = 0.3f * shown * look.glow.coerceAtMost(1.5f))
            glowLine(inner, brush, thick * 0.8f, look.glow, shown * lit(level))
        }
        EdgeStyle.Bars -> for (i in 0 until n) {
            if (only != null && !only.near(o.x[i], o.y[i], reach * 1.2f + thick * 2f)) continue
            val far = minOf(thick * 0.5f + reach * band(i), o.room[i])
            val color = paint.at(i.toFloat() / n)
            val from = Offset(o.x[i], o.y[i])
            val to = Offset(o.x[i] + o.inX[i] * far, o.y[i] + o.inY[i] * far)
            if (look.glow > 0f) drawLine(color, from, to, thick * 2.6f, StrokeCap.Round, alpha = 0.16f * shown * look.glow)
            drawLine(color, from, to, thick, StrokeCap.Round, alpha = shown * lit(band(i)))
        }
        EdgeStyle.Chase -> {
            // Each light's tail, by how far behind it a place is.
            fun lightAt(i: Int): Float {
                val behind = ((clock.run - i.toFloat() / n) * 2f % 1f + 1f) % 1f
                return exp(-behind * 3.4f)
            }
            val brush = around(o, clock) { i -> paint.at(i.toFloat() / n).copy(alpha = lightAt(i)) }
            glowEdge(o, clock.path, brush, thick * (0.9f + 0.8f * level), look.glow, shown * (0.6f + 0.4f * level.coerceAtMost(1f)))
        }
        EdgeStyle.Beat -> {
            // The light's front runs from the bottom to the top in about half a second.
            val front = clock.sinceBeat * 2.1f
            val left = exp(-clock.sinceBeat * 1.7f)
            fun lightAt(i: Int): Float {
                val away = EdgeOutline.climb(i, n) - front
                val burst = exp(-away * away * (if (away > 0f) 260f else 9f)) * left
                return (0.1f + 0.2f * level + burst * look.strength).coerceIn(0f, 1f)
            }
            val brush = around(o, clock) { i -> paint.at(i.toFloat() / n).copy(alpha = lightAt(i)) }
            glowEdge(o, clock.path, brush, thick * (0.8f + 1.1f * motion.beat), look.glow, shown)
        }
    }
}

private fun edgePath(o: EdgeOutline) = Path().apply {
    moveTo(o.x[0], o.y[0])
    for (i in 1 until o.count) lineTo(o.x[i], o.y[i])
    close()
}

/** A line with its glow: wide faint strokes under a bright one. */
private fun DrawScope.glowLine(path: Path, brush: Brush, width: Float, glow: Float, alpha: Float) =
    glow(width, glow, alpha) { stroke, a -> drawPath(path, brush, a, Stroke(stroke, join = StrokeJoin.Round)) }

/** The same right round the edge. As one rounded rectangle, where its corners are alike, which costs the GPU far less than the same shape as a path. */
private fun DrawScope.glowEdge(o: EdgeOutline, path: Path, brush: Brush, width: Float, glow: Float, alpha: Float) {
    val radius = o.radius ?: return glowLine(path, brush, width, glow, alpha)
    val at = Offset(o.bounds.left, o.bounds.top)
    val size = Size(o.bounds.right - o.bounds.left, o.bounds.bottom - o.bounds.top)
    glow(width, glow, alpha) { stroke, a -> drawRoundRect(brush, at, size, CornerRadius(radius), a, Stroke(stroke)) }
}

private inline fun glow(width: Float, glow: Float, alpha: Float, stroke: (width: Float, alpha: Float) -> Unit) {
    if (glow > 0f) for ((wide, faint) in GLOW) stroke(width * (1f + wide * glow), (faint * alpha * glow).coerceIn(0f, 1f))
    stroke(width, alpha.coerceIn(0f, 1f))
}

private fun DrawScope.glowRing(box: EdgeRect, grow: Float, width: Float, glow: Float, color: Color, alpha: Float) {
    val w = box.right - box.left + grow * 2
    val h = box.bottom - box.top + grow * 2
    fun ring(stroke: Float, a: Float) = drawRoundRect(
        color, Offset(box.left - grow, box.top - grow), Size(w, h), CornerRadius(minOf(w, h) / 2f), Stroke(stroke), a.coerceIn(0f, 1f),
    )
    if (glow > 0f) for ((wide, faint) in GLOW) ring(width * (1f + wide * glow), faint * alpha * glow)
    ring(width, alpha)
}

/** A sweep of colours round the screen's middle, each at the angle its place on the edge has from there. */
private fun DrawScope.around(o: EdgeOutline, clock: Clock, colorAt: (Int) -> Color): Brush = clock.brush(o) {
    val stops = ArrayList<Pair<Float, Color>>(STOPS + 2)
    for (s in 0 until STOPS) {
        val i = s * o.count / STOPS
        val turn = atan2(o.y[i] - center.y, o.x[i] - center.x) / (2f * PI.toFloat())
        stops += (if (turn < 0f) turn + 1f else turn) to colorAt(i)
    }
    stops.sortBy { it.first }
    // Where the sweep starts and ends (three o'clock), the colour halfway between its neighbours.
    val first = stops.first()
    val last = stops.last()
    val gap = first.first + 1f - last.first
    val seam = androidx.compose.ui.graphics.lerp(last.second, first.second, if (gap > 0f) (1f - last.first) / gap else 0.5f)
    val all = listOf(0f to seam) + stops + listOf(1f to seam)
    Brush.sweepGradient(*all.toTypedArray(), center = center)
}

/** The cover's colour as hue, saturation and value. */
internal fun hueOf(cover: Bitmap): FloatArray =
    FloatArray(3).also { android.graphics.Color.colorToHSV(songColor(cover).toArgb(), it) }

private const val FADE_IN_MS = 700
/** How long it takes to fade once the music stops. */
internal const val EDGE_FADE_OUT_MS = 900
private const val POINTS = 288
private const val STOPS = 72
private const val DEFAULT_HUE = 265f
/** For a phone that doesn't say how round its corners are. */
internal const val DEFAULT_CORNER_DP = 36f
private const val CAMERA_CLEARANCE_DP = 5f
private const val PREVIEW_WIDTH_DP = 300f
/** The glow's strokes: how much wider than the line, and how faint. */
private val GLOW = listOf(EDGE_GLOW_WIDEST to 0.07f, 3.6f to 0.13f, 1.4f to 0.26f)
