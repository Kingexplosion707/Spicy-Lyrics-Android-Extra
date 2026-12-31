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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.tx24.spicyplayer.haptics.LyricHapticTimes
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.overlay.songColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
    val looks by rememberUpdatedState(look)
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
            stage.step(dt, looks)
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
    private val line = EdgeMesh()
    /** What's between the edge and the line, for the Wave. */
    private val behind = EdgeMesh(glows = false)
    private val ring = EdgeMesh()

    /** [dt] seconds pass, and the light moves on as [look] has it. */
    fun step(dt: Float, look: EdgeLook) {
        motion.softness = look.softness
        clock.advance(dt, motion, look.drift)
    }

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
        val shape = clock.shape(size, look, dp, drift)
        val paint = EdgePaint(look, coverHue, clock.drifted)
        when (look.style) {
            EdgeStyle.Bars -> drawBars(look, shape, motion, paint, thick, look.reach * dp, shown, only)
            EdgeStyle.Dots -> drawDots(look, shape, motion, paint, thick, shown, only)
            else -> {
                if (clock.toLay(shape, look, shown)) lay(line, behind, look, shape, motion, clock, paint, thick, look.reach * dp, shown)
                if (look.style == EdgeStyle.Wave && look.glow > 0f) draw(behind, only)
                draw(line, only)
            }
        }
        val round = shape.ring ?: return
        val level = motion.level * look.strength
        val color = paint.at(0.5f)
        ring.fit(round.count)
        for (i in 0 until round.count) {
            ring.put(round, i, color, shown * lit(level), thick * 0.7f, look.glow, into = -(thick * (1f + level) + 2f * dp))
        }
        ring.close()
        draw(ring, only)
    }

    private fun DrawScope.draw(mesh: EdgeMesh, only: EdgeRect?) = drawIntoCanvas { canvas ->
        val across = mesh.across
        mesh.stretches(only) { row, long ->
            canvas.nativeCanvas.drawBitmapMesh(WHITE, across - 1, long, mesh.places, row * across * 2, mesh.colors, row * across, null)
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
    // Doubles: the light over every app keeps one of these for days.
    var seconds = 0.0
        private set
    /** How far the colours have drifted, in seconds at the usual speed. */
    var drifted = 0.0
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
    private var phoneSize = Size.Unspecified
    private var phoneKey: Any? = null
    /** Rises with each look at the phone's screen, for the outline to follow. */
    private var phones = 0
    private var shape: EdgeShape? = null

    // What the light was last laid out for.
    private var laidShape: EdgeShape? = null
    private var laidLook: EdgeLook? = null
    private var laidShown = 0f

    /** Whether the light has yet to be laid out for this: once a frame, however many windows it's drawn in. */
    fun toLay(shape: EdgeShape, look: EdgeLook, shown: Float): Boolean {
        if (laidShape === shape && laidLook === look && laidShown == shown) return false
        laidShape = shape
        laidLook = look
        laidShown = shown
        return true
    }

    fun advance(dt: Float, motion: EdgeMotion, drift: Float) {
        laidShape = null
        seconds += dt
        drifted += dt * drift
        run = (run + dt * (0.09f + 0.3f * motion.level + 0.12f * motion.beat)) % 1f
        sinceBeat += dt
        if (motion.beats != beats) {
            beats = motion.beats
            sinceBeat = 0f
        }
    }

    /** The phone's corners and camera, looked up again only when the screen's size or way up changes. */
    fun screen(size: Size, screenKey: Any, look: () -> PhoneScreen) {
        if (size == phoneSize && screenKey == phoneKey) return
        phoneSize = size
        phoneKey = screenKey
        phones++
        phone = look()
    }

    fun shape(size: Size, look: EdgeLook, dp: Float, drift: Float): EdgeShape {
        val inset = look.inset * dp + look.thickness * dp * look.style.middle + drift
        shape?.let { if (it.fits(size, look, inset, phones)) return it }
        val radii = look.corner?.let { r -> FloatArray(4) { r * dp } } ?: phone.radii ?: FloatArray(4) { DEFAULT_CORNER_DP * dp }
        val around = 2f * (size.width + size.height)
        val count = when (look.style) {
            EdgeStyle.Bars -> (around / ((look.thickness * 1.9f).coerceAtLeast(5f) * dp)).toInt().coerceIn(40, 260)
            EdgeStyle.Dots -> (around / ((look.thickness * 4.2f).coerceAtLeast(10f) * dp)).toInt().coerceIn(24, 220)
            // The same all the way along, so only the corners take more than their ends.
            EdgeStyle.Fade -> 1
            // Its line bends all the way along.
            EdgeStyle.Wave -> 2 * POINTS
            else -> POINTS
        }
        val turns = if (look.style == EdgeStyle.Bars || look.style == EdgeStyle.Dots) 0 else TURNS
        val outline = EdgeOutline(size.width, size.height, inset, radii, count, phone.camera, CAMERA_CLEARANCE_DP * dp, turns)
        val ring = phone.camera?.takeIf { look.cameraRing }?.let { box ->
            val w = box.right - box.left
            val h = box.bottom - box.top
            EdgeOutline(w, h, 0f, FloatArray(4) { minOf(w, h) / 2f }, 4 * TURNS, turns = TURNS, left = box.left, top = box.top)
        }
        return EdgeShape(outline, ring, size, look, inset, phones).also { shape = it }
    }
}

/** The outline and the camera's ([ring]), with what drawing them takes that stays the same from frame to frame. */
private class EdgeShape(
    val outline: EdgeOutline, val ring: EdgeOutline?, private val size: Size, look: EdgeLook, private val inset: Float, private val phones: Int,
) {
    private val style = look.style
    private val corner = look.corner
    private val thickness = look.thickness
    private val sides = look.sides
    private val cameraRing = look.cameraRing

    /** How lit each point is ([EdgeSides.share]); null where all of them are whole. */
    private val shares: FloatArray? =
        if (sides == EdgeSides.All) null else FloatArray(outline.count) { sides.share(outline.inX[it], outline.inY[it]) }

    /** How far each point is from the nearest corner, along the edge, in widths of the screen's shorter side. */
    val fromCorner by lazy(LazyThreadSafetyMode.NONE) {
        val o = outline
        val corners = listOf(0f to 0f, size.width to 0f, size.width to size.height, 0f to size.height).map { (cx, cy) ->
            (0 until o.count).minBy { hypot(o.x[it] - cx, o.y[it] - cy) }
        }
        FloatArray(o.count) { i -> corners.minOf { c -> abs(o.at[i] - o.at[c]).let { minOf(it, 1f - it) } } * o.length / size.minDimension }
    }

    /** How far in from the outline each point's light is, for the Wave. */
    val far = FloatArray(outline.count)

    fun fits(size: Size, look: EdgeLook, inset: Float, phones: Int): Boolean =
        size == this.size && look.style == style && look.corner == corner && look.thickness == thickness && look.sides == sides &&
            look.cameraRing == cameraRing && inset == this.inset && phones == this.phones

    fun share(i: Int): Float {
        val shares = shares ?: return 1f
        return shares[i]
    }
}

/** The colour at each place round the edge (0 to 1, the whole way round) at a moment, as ARGB. */
private class EdgePaint(look: EdgeLook, cover: FloatArray?, private val drifted: Double) {
    private val color = look.color
    /** The one colour picked, as it is. */
    private val own = look.own or (0xFF shl 24)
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

    /** One colour for the whole edge, drifting. */
    fun whole(): Int = when (color) {
        EdgeColor.Own -> own
        EdgeColor.Rainbow -> brightHue(drifted * 20, saturation)
        else -> brightHue(hue + 24 * sin(drifted * 0.35), saturation)
    }

    /** The colour [at] (0 to 1 round the edge), all of it turning slowly. */
    fun at(at: Float): Int {
        val turned = at + drifted * 0.045
        return when (color) {
            EdgeColor.Own -> own
            EdgeColor.Rainbow -> brightHue(turned * 360, saturation)
            else -> brightHue(hue + 62 * sin(turned * 2 * PI), saturation)
        }
    }
}

private fun lit(level: Float) = (0.32f + 0.95f * level).coerceIn(0f, 1f)

/** A line of one [width] along the outline itself, in the colours of [paint] and as bright at each point as [light] says. */
private inline fun EdgeMesh.line(shape: EdgeShape, paint: EdgePaint, shown: Float, width: Float, glow: Float, light: (Int) -> Float) {
    val o = shape.outline
    for (i in 0 until o.count) put(o, i, paint.at(o.at[i]), shown * light(i) * shape.share(i), width, glow)
}

/** Lays one frame of the light along the outline, for the styles that are one line all the way round. */
private fun lay(
    mesh: EdgeMesh, behind: EdgeMesh, look: EdgeLook, shape: EdgeShape, motion: EdgeMotion, clock: Clock, paint: EdgePaint,
    thick: Float, reach: Float, shown: Float,
) {
    val o = shape.outline
    val n = o.count
    val level = (motion.level * look.strength).coerceIn(0f, 1.2f)
    fun band(i: Int) = (motion.band(EdgeOutline.climb(o.at[i])) * look.strength).coerceIn(0f, 1.2f)
    mesh.fit(n)
    when (look.style) {
        EdgeStyle.Spectrum -> mesh.line(shape, paint, shown, thick * (0.75f + 0.7f * level), look.glow) { i -> lit(band(i)) }
        EdgeStyle.Wave -> {
            val far = shape.far
            for (i in 0 until n) {
                val ripple = 0.72f + 0.28f * sin(o.at[i] * 2.0 * PI * 9 + clock.seconds * 2.2).toFloat()
                far[i] = minOf(thick * 0.5f + reach * band(i) * ripple * shape.share(i), o.room[i])
            }
            behind.fit(n)
            val faint = 0.3f * shown * look.glow.coerceAtMost(1.5f)
            // From where the line rests, which with no inset is the very edge of the screen.
            val edge = -thick * 0.5f
            for (i in 0 until n) {
                val color = paint.at(o.at[i])
                behind.put(o, i, color, faint * shape.share(i), far[i] - edge, 0f, into = (far[i] + edge) / 2f)
                val before = if (i == 0) n - 1 else i - 1
                val after = if (i == n - 1) 0 else i + 1
                // Where it climbs, as wide across as where it runs along the edge.
                val run = hypot(o.x[after] - o.x[before], o.y[after] - o.y[before])
                val steep = if (run > 1f) hypot(1f, (far[after] - far[before]) / run).coerceAtMost(2f) else 1f
                mesh.put(o, i, color, shown * lit(level) * shape.share(i), thick * 0.8f * steep, look.glow, into = far[i])
            }
            behind.close()
        }
        EdgeStyle.Corners -> {
            // How loud each end's corners are; the bottom ones have the beat too.
            val bass = (maxOf(motion.band(0.05f), motion.beat * 0.8f) * look.strength).coerceIn(0f, 1.2f)
            val highs = (motion.band(0.62f) * look.strength).coerceIn(0f, 1.2f)
            mesh.line(shape, paint, shown, thick * (0.9f + 0.8f * level), look.glow) { i ->
                val loud = if (o.y[i] > (o.bounds.top + o.bounds.bottom) / 2f) bass else highs
                val away = shape.fromCorner[i] / (0.12f + 0.5f * loud)
                lit(loud) * exp(-away * away)
            }
        }
        EdgeStyle.Chase -> mesh.line(shape, paint, shown, thick * (0.9f + 0.8f * level), look.glow) { i ->
            // Each light's tail, by how far behind it a place is; right in front of it, it fades in.
            val behind = ((clock.run - o.at[i]) * 2f % 1f + 1f) % 1f
            val front = 1f - (1f - behind) / CHASE_FRONT
            (0.6f + 0.4f * level.coerceAtMost(1f)) * maxOf(exp(-behind * 3.4f), if (front > 0f) front * front else 0f)
        }
        EdgeStyle.Beat -> {
            // The light's front runs from the bottom to the top in about half a second.
            val front = clock.sinceBeat * 2.1f
            val left = exp(-clock.sinceBeat * 1.7f)
            mesh.line(shape, paint, shown, thick * (0.8f + 1.1f * motion.beat), look.glow) { i ->
                val away = EdgeOutline.climb(o.at[i]) - front
                val burst = exp(-away * away * (if (away > 0f) 260f else 9f)) * left
                (0.1f + 0.2f * level + burst * look.strength).coerceIn(0f, 1f)
            }
        }
        else -> {
            val color = paint.whole()
            for (i in 0 until n) mesh.put(o, i, color, shown * lit(level) * shape.share(i), thick * (0.7f + 0.9f * level), look.glow)
        }
    }
    mesh.close()
}

private fun DrawScope.drawBars(
    look: EdgeLook, shape: EdgeShape, motion: EdgeMotion, paint: EdgePaint, thick: Float, reach: Float, shown: Float, only: EdgeRect?,
) {
    val o = shape.outline
    for (i in 0 until o.count) {
        val share = shape.share(i)
        if (share == 0f || only != null && !only.near(o.x[i], o.y[i], reach * 1.2f + thick * 2f)) continue
        val band = (motion.band(EdgeOutline.climb(o.at[i])) * look.strength).coerceIn(0f, 1.2f)
        val far = minOf(thick * 0.5f + reach * band * share, o.room[i])
        val color = Color(paint.at(o.at[i]))
        val from = Offset(o.x[i], o.y[i])
        val to = Offset(o.x[i] + o.inX[i] * far, o.y[i] + o.inY[i] * far)
        if (look.glow > 0f) drawLine(color, from, to, thick * 2.6f, StrokeCap.Round, alpha = 0.16f * shown * look.glow * share)
        drawLine(color, from, to, thick, StrokeCap.Round, alpha = shown * lit(band) * share)
    }
}

private fun DrawScope.drawDots(
    look: EdgeLook, shape: EdgeShape, motion: EdgeMotion, paint: EdgePaint, thick: Float, shown: Float, only: EdgeRect?,
) {
    val o = shape.outline
    for (i in 0 until o.count) {
        val share = shape.share(i)
        if (share == 0f || only != null && !only.near(o.x[i], o.y[i], thick * EDGE_DOT_MOST * EDGE_DOT_GLOW)) continue
        val band = (motion.band(EdgeOutline.climb(o.at[i])) * look.strength).coerceIn(0f, 1.2f)
        val radius = thick * (DOT_REST + (EDGE_DOT_MOST - DOT_REST) * band.coerceAtMost(1f) * share)
        val color = Color(paint.at(o.at[i]))
        val at = Offset(o.x[i], o.y[i])
        if (look.glow > 0f) drawCircle(color, radius * EDGE_DOT_GLOW, at, alpha = (0.16f * shown * look.glow * share).coerceAtMost(1f))
        drawCircle(color, radius, at, alpha = shown * lit(band) * share)
    }
}

/** The cover's colour as hue, saturation and value. */
internal fun hueOf(cover: Bitmap): FloatArray =
    FloatArray(3).also { android.graphics.Color.colorToHSV(songColor(cover).toArgb(), it) }

private const val FADE_IN_MS = 700
/** How long it takes to fade once the music stops. */
internal const val EDGE_FADE_OUT_MS = 900
/** How many points a line all the way round has, about, and how many steps each corner has at least. */
private const val POINTS = 144
private const val TURNS = 12
/** How far ahead of a chasing light its glow reaches, as a share of the way to the next one. */
private const val CHASE_FRONT = 0.035f
/** What the mesh colours: one white pixel. */
private val WHITE by lazy { Bitmap.createBitmap(intArrayOf(-1), 1, 1, Bitmap.Config.ARGB_8888) }
/** A dot's radius while its part of the sound is quiet, in thicknesses. */
private const val DOT_REST = 0.45f
private const val DEFAULT_HUE = 265f
/** For a phone that doesn't say how round its corners are. */
internal const val DEFAULT_CORNER_DP = 36f
private const val CAMERA_CLEARANCE_DP = 5f
private const val PREVIEW_WIDTH_DP = 300f
