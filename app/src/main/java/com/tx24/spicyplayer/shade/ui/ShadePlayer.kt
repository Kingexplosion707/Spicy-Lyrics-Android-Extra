package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.shade.CoverShape
import com.tx24.spicyplayer.shade.PlayerBack
import com.tx24.spicyplayer.shade.PlayerBit
import com.tx24.spicyplayer.shade.PlayerSize
import com.tx24.spicyplayer.shade.SeekStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The inks of the player card: the look's own, or white over a Canvas. */
internal class PlayerInk(val ink: Color, val soft: Color, val button: Color, val onButton: Color, val rail: Color)

/** The song playing: cover, Canvas, lyrics, seek bar and buttons, in one of three sizes; [plain] leaves the Canvas and the lyrics to what's around it. */
@Composable
internal fun PlayerCard(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, modifier: Modifier = Modifier, plain: Boolean = false) {
    val face = model.player ?: return
    val look = LocalShadeLook.current
    val moving = model.playerCanvas && !plain
    val canvas = moving && model.canvasShowing
    val tune = model.tune
    // Without a Canvas, the card can be washed in the cover's colour instead, as dark as one.
    val wash = model.songColour?.takeIf { tune.playerBack == PlayerBack.Song && !canvas }
    val ink = if (canvas || wash != null) PlayerInk(Color.White, Color.White.copy(alpha = 0.76f), Color.White, Color(0xFF15161A), Color.White.copy(alpha = 0.28f))
    else PlayerInk(look.ink, look.inkSoft, look.accent, look.onAccent, look.ink.copy(alpha = 0.18f))
    val size = if (model.playerSize == PlayerSize.Stage && !canvas && !face.hasLyrics) PlayerSize.Lyrics else model.playerSize
    Box(
        modifier.fillMaxWidth()
            .shadeSurface(look, Surface.Card, look.cardRadius, look.card, glow = look.accent)
            .animateContentSize(spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow)),
    ) {
        if (wash != null) {
            val brush = remember(wash) { Brush.linearGradient(listOf(tone(wash, 0.44f, 1.1f), tone(wash, 0.27f, 0.9f))) }
            Box(Modifier.matchParentSize().padding(if (look.glass) 1.5.dp else 0.dp).background(brush, RoundedCornerShape(look.cardRadius)))
        }
        if (moving) {
            // The glass's own lit edge stays visible around the video.
            val inset = if (look.glass) 1.5.dp else 0.dp
            Box(Modifier.matchParentSize().padding(inset).clip(RoundedCornerShape((look.cardRadius - inset).coerceAtLeast(0.dp)))) {
                // Dark under the video, so white words read on it while its next loop is still loading.
                if (canvas) Box(Modifier.fillMaxSize().background(Color(0xFF16161B)))
                slots.canvas(Modifier.fillMaxSize())
                fun veil(alpha: Float) = Color.Black.copy(alpha = (alpha * tune.canvasDim / 100f).coerceAtMost(0.94f))
                if (canvas) Box(
                    Modifier.fillMaxSize().background(
                        if (size == PlayerSize.Stage) Brush.verticalGradient(0f to veil(0.42f), 0.24f to veil(0.08f), 0.55f to veil(0.18f), 1f to veil(0.72f))
                        else Brush.verticalGradient(0f to veil(0.44f), 1f to veil(0.62f)),
                    ),
                )
            }
        }
        if (plain) PlainPlayer(face, model, actions, slots, ink) else when (size) {
            PlayerSize.Compact -> CompactPlayer(face, model, actions, slots, ink)
            PlayerSize.Lyrics -> LyricsPlayer(face, model, actions, slots, ink)
            PlayerSize.Stage -> StagePlayer(face, model, actions, slots, ink)
        }
    }
}

@Composable
private fun CompactPlayer(face: PlayerFace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, ink: PlayerInk) {
    Column(Modifier.padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(face, model, actions, slots, 52.dp, 12.dp)
            SongName(face, model, actions, ink, Modifier.weight(1f))
            PlainButton(Icons.Rounded.SkipPrevious, "Previous song", ink.ink) { actions.haptic(ShadeHaptic.Tap); actions.previous() }
            PlayButton(face, ink, 46.dp, actions)
            PlainButton(Icons.Rounded.SkipNext, "Next song", ink.ink) { actions.haptic(ShadeHaptic.Tap); actions.next() }
        }
        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            if (model.tune.shows(PlayerBit.Seek)) SeekBar(face, model, actions, slots, ink, Modifier.weight(1f).padding(start = 2.dp)) else Spacer(Modifier.weight(1f))
            SizeButton(model, actions, ink)
        }
    }
}

@Composable
private fun PlainPlayer(face: PlayerFace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, ink: PlayerInk) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(face, model, actions, slots, 56.dp, 13.dp)
            SongName(face, model, actions, ink, Modifier.weight(1f))
            QueueButton(model, actions, ink)
            if (model.tune.shows(PlayerBit.Output)) OutputChip(face, actions, ink)
        }
        if (model.tune.shows(PlayerBit.Seek)) SeekRow(face, model, actions, slots, ink, Modifier.padding(top = 4.dp)) else Spacer(Modifier.height(8.dp))
        Controls(face, model, actions, ink, sizes = false)
    }
}

@Composable
private fun LyricsPlayer(face: PlayerFace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, ink: PlayerInk) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(face, model, actions, slots, 64.dp, 14.dp)
            SongName(face, model, actions, ink, Modifier.weight(1f))
            QueueButton(model, actions, ink)
            if (model.tune.shows(PlayerBit.Output)) OutputChip(face, actions, ink)
        }
        if (face.hasLyrics) {
            val big = model.tune.lyrics / 100f
            Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(96.dp * big).pressable("Open the lyrics", shrink = 0.985f, onTap = actions::openLyrics)) {
                slots.lyrics(Modifier.fillMaxSize(), 0.62f * big, false)
            }
        }
        if (model.tune.shows(PlayerBit.Seek)) SeekRow(face, model, actions, slots, ink, Modifier.padding(top = 6.dp)) else Spacer(Modifier.height(8.dp))
        Controls(face, model, actions, ink)
    }
}

@Composable
private fun StagePlayer(face: PlayerFace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, ink: PlayerInk) {
    Column(Modifier.height(model.tune.stageHeight.dp).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Cover(face, model, actions, slots, 48.dp, 12.dp)
            SongName(face, model, actions, ink, Modifier.weight(1f))
            QueueButton(model, actions, ink)
            if (model.tune.shows(PlayerBit.Output)) OutputChip(face, actions, ink)
        }
        Box(Modifier.fillMaxWidth().weight(1f).padding(vertical = 10.dp).pressable("Open the lyrics", shrink = 0.985f, onTap = actions::openLyrics)) {
            if (face.hasLyrics) slots.lyrics(Modifier.fillMaxSize(), 0.82f * model.tune.lyrics / 100f, true)
        }
        if (model.tune.shows(PlayerBit.Seek)) SeekRow(face, model, actions, slots, ink)
        Controls(face, model, actions, ink)
    }
}

/** The cover and the [gap] after it, or nothing where it's left out. */
@Composable
internal fun Cover(face: PlayerFace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, usual: Dp, gap: Dp) {
    val tune = model.tune
    if (!tune.shows(PlayerBit.Cover)) return
    val size = usual * (tune.coverSize / 100f)
    val record = tune.cover == CoverShape.Record
    var turned by remember { mutableStateOf(0f) }
    // One turn in twelve seconds, and only while it plays: it's the layer that turns, nothing is drawn again.
    // It turns inside the round it's cut to: a round that turned with it would be cut out anew, on the processor, at every step.
    if (record) LaunchedEffect(face.playing) {
        var last = 0L
        model.ticking(33) {
            val now = System.nanoTime() / 1_000_000
            if (last != 0L && now - last < 500) turned = (turned + (now - last) * 0.03f) % 360f
            last = now
            face.playing
        }
    }
    val shape = when (tune.cover) { CoverShape.Rounded -> RoundedCornerShape(size * 0.22f); CoverShape.Square -> RoundedCornerShape(3.dp); CoverShape.Record -> CircleShape }
    Box(
        Modifier.pressable(if (tune.coverOpensLyrics) "Open the lyrics" else "Open ${face.app}", onTap = if (tune.coverOpensLyrics) actions::openLyrics else actions::openPlayer)
            .size(size).clip(shape),
        contentAlignment = Alignment.Center,
    ) {
        slots.cover(Modifier.fillMaxSize().then(if (record) Modifier.graphicsLayer { rotationZ = turned } else Modifier))
        if (record) Box(Modifier.size(size * 0.2f).background(Color(0xFF15161A), CircleShape), contentAlignment = Alignment.Center) { Box(Modifier.size(size * 0.06f).background(Color.White.copy(alpha = 0.7f), CircleShape)) }
    }
    Gap(gap)
}

/** The song and who sings it; a sideways swipe changes over to another player, where there are several. */
@Composable
internal fun SongName(face: PlayerFace, model: ShadeModel, actions: ShadeActions, ink: PlayerInk, modifier: Modifier) {
    val go by rememberUpdatedState(actions::switchPlayer)
    Column(
        // With no cover to tap, the name opens the player.
        modifier.then(if (model.tune.shows(PlayerBit.Cover)) Modifier else Modifier.pressable("Open ${face.app}", shrink = 0.98f, onTap = actions::openPlayer)).then(
            if (face.players < 2) Modifier else Modifier.pointerInput(face.players) {
                var by = 0f
                detectHorizontalDragGestures(onDragStart = { by = 0f }, onDragEnd = { if (abs(by) > 48.dp.toPx()) go(if (by < 0) 1 else -1) }) { change, d ->
                    change.consume(); by += d
                }
            },
        ),
    ) {
        AnimatedContent(face.title to face.artist, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "song") { (title, artist) ->
            Column {
                Words(title, size = 16.sp, weight = FontWeight.SemiBold, color = ink.ink)
                Words(artist, size = 13.5.sp, weight = FontWeight.Normal, color = ink.soft)
            }
        }
        if (face.players > 1) Row(Modifier.padding(top = 5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(face.players) { i ->
                Box(Modifier.size(if (i == face.player) 12.dp else 5.dp, 5.dp).background(ink.ink.copy(alpha = if (i == face.player) 0.9f else 0.35f), RoundedCornerShape(3.dp)))
            }
        }
    }
}

/** What's next, where the player says. */
@Composable
internal fun QueueButton(model: ShadeModel, actions: ShadeActions, ink: PlayerInk) {
    if (model.queue.isNotEmpty() && model.tune.shows(PlayerBit.Queue)) PlainButton(Icons.Rounded.QueueMusic, "Up next", ink.soft, 38.dp, 20.dp) { actions.haptic(ShadeHaptic.Tap); model.sheet = ShadeSheet.Queue }
}

@Composable
internal fun OutputChip(face: PlayerFace, actions: ShadeActions, ink: PlayerInk) {
    Row(
        Modifier.pressable("Choose where the sound plays", onTap = { actions.haptic(ShadeHaptic.Tap); actions.outputs() })
            .height(32.dp).background(ink.ink.copy(alpha = 0.14f), RoundedCornerShape(16.dp)).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(Icons.Rounded.Speaker, ink.ink, 15.dp)
        if (face.output != null) {
            Gap(6.dp)
            Words(face.output, Modifier.padding(end = 1.dp).widthIn(max = 112.dp), size = 12.sp, weight = FontWeight.SemiBold, color = ink.ink)
        }
    }
}

@Composable
internal fun Controls(face: PlayerFace, model: ShadeModel, actions: ShadeActions, ink: PlayerInk, sizes: Boolean = true) {
    val extras = model.tune.shows(PlayerBit.Extras)
    val mode = face.mode.takeIf { extras }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        val like = face.like.takeIf { extras }
        if (like != null) ExtraButton(like, Icons.Rounded.FavoriteBorder, ink, actions) else Spacer(Modifier.size(44.dp))
        PlainButton(Icons.Rounded.SkipPrevious, "Previous song", ink.ink, 52.dp, 34.dp) { actions.haptic(ShadeHaptic.Tap); actions.previous() }
        PlayButton(face, ink, 60.dp, actions)
        PlainButton(Icons.Rounded.SkipNext, "Next song", ink.ink, 52.dp, 34.dp) { actions.haptic(ShadeHaptic.Tap); actions.next() }
        if (mode != null) ExtraButton(mode, Icons.Rounded.Shuffle, ink, actions) else if (sizes) SizeButton(model, actions, ink) else Spacer(Modifier.size(44.dp))
    }
    if (mode != null && sizes) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
        // The card's own handle: opens it out, or folds it up from its largest.
        Box(
            Modifier.pressable(sizeLabel(model), onTap = { cycleSize(model, actions) }).size(72.dp, 18.dp),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size(34.dp, 4.dp).background(ink.ink.copy(alpha = 0.32f), RoundedCornerShape(2.dp))) }
    }
}

private fun sizeLabel(model: ShadeModel) = if (model.playerSize == PlayerSize.Stage) "Make the player small" else "Make the player larger"

private fun cycleSize(model: ShadeModel, actions: ShadeActions) {
    val next = PlayerSize.entries[(model.playerSize.ordinal + 1) % PlayerSize.entries.size]
    actions.haptic(ShadeHaptic.Tap)
    model.playerSize = next
    actions.resizePlayer(next)
}

@Composable
private fun SizeButton(model: ShadeModel, actions: ShadeActions, ink: PlayerInk) =
    PlainButton(if (model.playerSize == PlayerSize.Stage) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, sizeLabel(model), ink.soft, 40.dp, 22.dp) { cycleSize(model, actions) }

@Composable
internal fun PlainButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tint: Color, size: Dp = 44.dp, glyph: Dp = 28.dp, onClick: () -> Unit) {
    Box(Modifier.pressable(label, shrink = 0.82f, onTap = onClick).size(size), contentAlignment = Alignment.Center) {
        Glyph(icon, tint, glyph)
    }
}

@Composable
private fun ExtraButton(button: PlayerButton, fallback: androidx.compose.ui.graphics.vector.ImageVector, ink: PlayerInk, actions: ShadeActions) {
    Box(
        Modifier.pressable(button.label, shrink = 0.82f) { actions.haptic(ShadeHaptic.Tap); actions.playerButton(button) }.size(44.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (button.icon != null) Image(button.icon, null, colorFilter = ColorFilter.tint(ink.ink), modifier = Modifier.size(24.dp))
        else Glyph(fallback, ink.ink, 24.dp)
    }
}

/** Play or pause: a squarish button while playing, round while it's paused. */
@Composable
internal fun PlayButton(face: PlayerFace, ink: PlayerInk, size: Dp, actions: ShadeActions) {
    val round by animateFloatAsState(if (face.playing) 0.34f else 0.5f, spring(dampingRatio = 0.6f, stiffness = 350f), label = "play")
    Box(
        Modifier.pressable(if (face.playing) "Pause" else "Play", shrink = 0.86f) { actions.haptic(if (face.playing) ShadeHaptic.Off else ShadeHaptic.On); actions.playPause() }
            .size(size).drawBehind {
                drawRoundRect(ink.button, cornerRadius = androidx.compose.ui.geometry.CornerRadius(this.size.minDimension * round))
            },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(face.playing, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "playIcon") { playing ->
            Glyph(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, ink.onButton, size * 0.54f)
        }
    }
}

@Composable
internal fun SeekRow(face: PlayerFace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, ink: PlayerInk, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(0L) }
    LaunchedEffect(face.playing, face.title) {
        model.ticking(250) { shown = slots.positionMs(); face.playing }
    }
    if (!model.tune.shows(PlayerBit.Times)) return SeekBar(face, model, actions, slots, ink, modifier.fillMaxWidth())
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Words(clock(shown), size = 11.5.sp, color = ink.soft)
        SeekBar(face, model, actions, slots, ink, Modifier.weight(1f).padding(horizontal = 10.dp)) { shown = it }
        Words(if (face.durationMs > 0) clock(face.durationMs) else "", size = 11.5.sp, color = ink.soft)
    }
}

internal fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * A wave that runs while the song plays and lies flat when it's paused; the rest of the song is a
 * plain line. Dragged from anywhere on it. Redrawn about thirty times a second, and only while it plays.
 */
@Composable
internal fun SeekBar(face: PlayerFace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, ink: PlayerInk, modifier: Modifier, onDrag: (Long) -> Unit = {}) {
    var held by remember { mutableStateOf<Float?>(null) }
    var frame by remember { mutableStateOf(0L) }
    val duration = face.durationMs
    val style = model.tune.seek
    LaunchedEffect(face.playing, face.title, duration, style) {
        // Only the wave moves between one second and the next.
        model.ticking(if (style == SeekStyle.Wave) 33 else 200) { frame = System.nanoTime() / 1_000_000; face.playing }
    }
    val height by animateFloatAsState(if (face.playing && held == null && style == SeekStyle.Wave) 1f else 0f, spring(stiffness = Spring.StiffnessLow), label = "wave")
    val seek by rememberUpdatedState(actions::seek)
    val tell by rememberUpdatedState(onDrag)
    val length by rememberUpdatedState(duration)
    val strips = LocalStrips.current
    val strip = remember { WaveStrip() }
    val paint = remember { Paint().apply { color = Color.White } }
    val path = remember { Path() }
    Box(
        modifier.height(36.dp)
            .semantics { contentDescription = "Song position"; stateDescription = clock(slots.positionMs()) }
            .then(
                if (!face.canSeek || duration <= 0) Modifier else Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                        held = at(down.position.x)
                        tell((held!! * length).toLong())
                        down.consume()
                        horizontalDrag(down.id) { it.consume(); held = at(it.position.x); tell((held!! * length).toLong()) }
                        seek((held!! * length).toLong())
                        held = null
                    }
                },
            )
            .drawBehind {
                val now = frame
                val part = held ?: if (duration <= 0) 0f else (slots.positionMs().toFloat() / duration).coerceIn(0f, 1f)
                val y = size.height / 2
                val w = 3.6.dp.toPx()
                val x = size.width * part
                if (style == SeekStyle.Bar) {
                    val thick = (if (held != null) 13.dp else 9.dp).toPx()
                    drawLine(ink.rail, Offset(thick / 2, y), Offset(size.width - thick / 2, y), thick, StrokeCap.Round)
                    drawLine(ink.button, Offset(thick / 2, y), Offset(x.coerceIn(thick / 2, size.width - thick / 2), y), thick, StrokeCap.Round)
                    return@drawBehind
                }
                val gap = 7.dp.toPx()
                if (x + gap < size.width) drawLine(ink.rail, Offset(x + gap, y), Offset(size.width, y), w, StrokeCap.Round)
                val tall = 3.4.dp.toPx() * height
                val long = 26.dp.toPx()
                val phase = (now % 1600L) / 1600f * 2f * PI.toFloat()
                val end = (x - gap).coerceAtLeast(0f)
                when {
                    end <= 1f -> Unit
                    tall == 0f -> drawLine(ink.button, Offset(0f, y), Offset(end, y), w, StrokeCap.Round)
                    strips -> drawIntoCanvas { it.drawVertices(strip.lay(size.width, 1.6.dp.toPx(), end, x, y, w, long, tall, phase, ink.button), BlendMode.Modulate, paint) }
                    else -> {
                        path.rewind()
                        path.moveTo(0f, y + sin(-phase) * tall)
                        var at = 0f
                        while (at < end) {
                            at = (at + 3f).coerceAtMost(end)
                            path.lineTo(at, y + sin(at / long * 2f * PI.toFloat() - phase) * tall * ((x - at) / long).coerceIn(0f, 1f))
                        }
                        drawPath(path, ink.button, style = Stroke(w, cap = StrokeCap.Round))
                    }
                }
                val tallHandle = (if (held != null) 22.dp else 16.dp).toPx()
                drawLine(ink.button, Offset(x.coerceIn(w / 2, size.width - w / 2), y - tallHandle / 2), Offset(x.coerceIn(w / 2, size.width - w / 2), y + tallHandle / 2), w * 1.25f, StrokeCap.Round)
            },
    )
}
