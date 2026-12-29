package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.shade.SliderKind
import kotlin.math.roundToInt

/** The panel's text: one line unless asked for more, in the look's ink. */
@Composable
internal fun Words(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Medium,
    color: Color = LocalShadeLook.current.ink,
    lines: Int = 1,
    lineHeight: TextUnit = TextUnit.Unspecified,
    centre: Boolean = false,
) {
    val look = LocalShadeLook.current
    Text(
        text, modifier, color = color, textAlign = if (centre) TextAlign.Center else null, fontSize = size * look.textScale, maxLines = lines,
        fontWeight = if (look.heavier == 0) weight else FontWeight((weight.weight + look.heavier).coerceIn(100, 900)),
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(lineHeight = if (lineHeight == TextUnit.Unspecified) lineHeight else lineHeight * look.textScale, letterSpacing = 0.sp, fontFamily = look.font),
    )
}

/**
 * Presses in and springs back, with a tap and an optional hold: every button and tile here. No
 * ripple; the glass and the shapes answer the finger themselves.
 */
internal fun Modifier.pressable(
    label: String,
    enabled: Boolean = true,
    role: Role = Role.Button,
    state: String? = null,
    shrink: Float = 0.94f,
    onHold: (() -> Unit)? = null,
    onTap: () -> Unit,
): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        if (down) shrink else 1f, spring(dampingRatio = 0.55f, stiffness = if (down) Spring.StiffnessMedium else 500f), label = "press",
    )
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val holds = onHold != null
    graphicsLayer { scaleX = scale; scaleY = scale }
        .semantics(mergeDescendants = true) {
            this.role = role
            contentDescription = label
            if (state != null) stateDescription = state
            onClick { tap(); true }
            if (holds) onLongClick { hold?.invoke(); true }
        }
        .then(
            if (!enabled) Modifier else Modifier.pointerInput(holds) {
                var from = Offset.Zero
                detectTapGestures(
                    onPress = { from = it; down = true; tryAwaitRelease(); down = false },
                    onLongPress = if (holds) ({ hold?.invoke() }) else null,
                    // On a busy phone a whole swipe can come as a touch and a lift far from it: that's no tap.
                    onTap = { if ((it - from).getDistance() < FAR * viewConfiguration.touchSlop) tap() },
                )
            },
        )
}

/** A round button with a glyph, on its own bit of glass (or none, when [bare]). */
@Composable
internal fun RoundButton(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    glyph: Dp = 22.dp,
    on: Boolean = false,
    bare: Boolean = false,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val look = LocalShadeLook.current
    Box(
        modifier.pressable(label, shrink = 0.88f, onTap = onClick).size(size)
            .then(if (bare) Modifier else Modifier.shadeSurface(look, if (on) Surface.TileOn else Surface.Tile, size / 2, if (on) look.tileOn else look.tileOff)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = tint ?: if (on) look.tileOnInk else look.tileOffInk, modifier = Modifier.size(glyph))
    }
}

/** A small pill with words in it. */
@Composable
internal fun Pill(text: String, modifier: Modifier = Modifier, on: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit) {
    val look = LocalShadeLook.current
    Row(
        modifier.pressable(text, onTap = onClick)
            .height(34.dp)
            .shadeSurface(look, if (on) Surface.TileOn else Surface.Tile, 17.dp, if (on) look.tileOn else look.tileOff)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val ink = if (on) look.tileOnInk else look.tileOffInk
        if (icon != null) Icon(icon, null, tint = ink, modifier = Modifier.size(16.dp))
        Words(text, size = 13.sp, weight = FontWeight.SemiBold, color = ink)
    }
}

/**
 * A thick slider that fills from the left and can be dragged from anywhere on it: it moves by as
 * much as the finger does, so touching it never makes it jump. [glyph] sits on its left; [end] is
 * a small button on its right.
 */
@Composable
internal fun FatSlider(
    value: Float,
    label: String,
    glyph: (Float) -> ImageVector,
    onChange: (Float, Boolean) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 56.dp,
    haptic: (ShadeHaptic) -> Unit = {},
    percent: Boolean = false,
    end: (@Composable RowScope.() -> Unit)? = null,
) {
    val look = LocalShadeLook.current
    var held by remember { mutableStateOf<Float?>(null) }
    val target = held ?: value
    // Follows the finger at once; what the phone changes by itself glides.
    val shown by animateFloatAsState(target, if (held != null) spring(stiffness = 3000f) else spring(stiffness = 300f), label = "slider")
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    var wide by remember { mutableStateOf(0) }
    val grown by animateDpAsState(if (held != null) height + 4.dp else height, spring(dampingRatio = 0.6f), label = "sliderHeight")
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .onSizeChanged { wide = it.width }
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { change(it.coerceIn(0f, 1f), true); true }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(grown)
                .shadeSurface(look, Surface.Track, look.sliderRadius, look.track)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(look.sliderRadius))
                .drawBehind {
                    val r = look.sliderRadius.toPx().coerceAtMost(size.height / 2)
                    // Never narrower than its own round end, so a low level is still a neat shape.
                    val w = (size.width * shown.coerceIn(0f, 1f)).coerceAtLeast(if (shown > 0.004f) size.height * 0.62f else 0f)
                    if (w > 0f) drawRoundRect(look.fill, Offset.Zero, Size(w, size.height), CornerRadius(minOf(r, w / 2)))
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = current
                        var last = start
                        val dragged = awaitHorizontalTouchSlopOrCancellation(down.id) { drag, _ -> drag.consume() }
                        if (dragged == null) {
                            unheard(down, true)?.let { up -> change((start + (up.position.x - down.position.x) / size.width).coerceIn(0f, 1f), true) }
                            return@awaitEachGesture
                        }
                        val from = dragged.position.x
                        held = start
                        haptic(ShadeHaptic.Tick)
                        var atEnd = start <= 0f || start >= 1f
                        fun to(x: Float) {
                            val next = (start + (x - from) / size.width).coerceIn(0f, 1f)
                            if ((next == 0f || next == 1f) && !atEnd) haptic(ShadeHaptic.Edge)
                            atEnd = next == 0f || next == 1f
                            if (next != last) {
                                last = next
                                held = next
                                change(next, false)
                            }
                        }
                        val lifted = horizontalDrag(dragged.id) { move -> move.consume(); to(move.position.x) }
                        // Where it left counts too: on a busy phone that can be well past the last move heard of.
                        if (lifted) currentEvent.changes.firstOrNull { it.id == dragged.id }?.let { to(it.position.x) }
                        change(last, true)
                        held = null
                    }
                },
        )
        Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            // The glyph takes the fill's ink once the fill is under it.
            val under by animateColorAsState(if (shown > 0.10f) look.fillInk else look.tileOffInk, label = "glyph")
            Icon(glyph(shown), null, tint = under, modifier = Modifier.size(22.dp))
            if (percent) {
                Gap(10.dp)
                val middle = with(LocalDensity.current) { 64.dp.toPx() }
                Words("${(target * 100).roundToInt()}%", size = 13.sp, weight = FontWeight.SemiBold, color = if (shown * wide > middle) look.fillInk else look.tileOffInk)
            }
            Spacer(Modifier.weight(1f))
            end?.invoke(this)
        }
    }
}

/** One of the sliders in the panel, by what it's for. */
@Composable
private fun OneSlider(kind: SliderKind, model: ShadeModel, actions: ShadeActions, first: Boolean, modifier: Modifier = Modifier) {
    val look = LocalShadeLook.current
    val height = model.tune.sliderHeight.dp
    val button = (model.tune.sliderHeight - 16).coerceIn(28, 44).dp
    when (kind) {
        SliderKind.Brightness -> FatSlider(
            model.brightness, "Brightness",
            glyph = { if (it < 0.33f) Icons.Rounded.BrightnessLow else if (it < 0.7f) Icons.Rounded.BrightnessMedium else Icons.Rounded.BrightnessHigh },
            onChange = actions::brightness, modifier = modifier, height = height, haptic = actions::haptic, percent = model.tune.sliderPercent,
        ) {
            val covered = model.brightness > 0.9f
            RoundButton(
                Icons.Rounded.BrightnessAuto, if (model.autoBrightness) "Adaptive brightness on" else "Adaptive brightness off", size = button, bare = true,
                tint = (if (covered) look.fillInk else look.tileOffInk).copy(alpha = if (model.autoBrightness) 1f else 0.38f),
                onClick = actions::toggleAutoBrightness,
            )
        }
        else -> {
            val media = kind == SliderKind.Media
            val level = if (media) model.volume else model.volumes.firstOrNull { it.id == kind.stream }?.level ?: 0f
            FatSlider(
                level, kind.label,
                glyph = { if (media) (if (it <= 0.004f) Icons.Rounded.VolumeMute else if (it < 0.5f) Icons.Rounded.VolumeDown else Icons.Rounded.VolumeUp) else volumeIcon(kind.stream) },
                onChange = { to, done -> if (media) actions.volume(to, done) else actions.volumeOf(kind.stream, to) },
                modifier = modifier, height = height, haptic = actions::haptic, percent = model.tune.sliderPercent,
            ) {
                // All of them, from the first of the sounds.
                if (first) RoundButton(
                    Icons.Rounded.ExpandMore, "All volumes", size = button, bare = true,
                    tint = (if (level > 0.9f) look.fillInk else look.tileOffInk).copy(alpha = 0.8f),
                    onClick = { model.sheet = if (model.sheet == ShadeSheet.Volume) null else ShadeSheet.Volume },
                )
            }
        }
    }
}

@Composable
internal fun Sliders(model: ShadeModel, actions: ShadeActions) {
    val look = LocalShadeLook.current
    val kinds = model.tune.sliders
    val sound = kinds.firstOrNull { it != SliderKind.Brightness }
    Column(verticalArrangement = Arrangement.spacedBy(look.gap)) {
        kinds.chunked(if (model.slidersSideBySide) 2 else 1).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(look.gap)) {
                row.forEach { OneSlider(it, model, actions, first = it == sound, Modifier.weight(1f)) }
            }
        }
    }
}

/** A gap of [width] in a row. */
@Composable internal fun Gap(width: Dp) = Spacer(Modifier.width(width))
