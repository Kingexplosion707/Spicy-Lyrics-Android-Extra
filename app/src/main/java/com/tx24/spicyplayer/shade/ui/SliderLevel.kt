package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Where a slider stands. It changes with every move of a finger, so it's read where the slider is
 * drawn: nothing is composed for a drag but what passes a mark on the way, like the glyph.
 */
@Stable
internal class SliderLevel(private val source: State<() -> Float>) {
    /** What the phone has it at. */
    val value: Float get() = source.value()

    /** Where the finger has it, for as long as it holds it. */
    var held by mutableStateOf<Float?>(null)

    val target: Float get() = held ?: value

    private val drawn = Animatable(Snapshot.withoutReadObservation { value })
    private val swelling = Animatable(0f)

    /** Where the fill ends: with the finger at once, gliding to what the phone changes by itself. */
    val shown: Float get() = drawn.value

    /** 0 let go, 1 held. */
    val swell: Float get() = swelling.value

    suspend fun follow() = coroutineScope {
        launch { snapshotFlow { target }.collect { to -> launch { if (to != drawn.targetValue) drawn.animateTo(to, spring(stiffness = if (held != null) 3000f else 300f)) } } }
        launch { snapshotFlow { if (held != null) 1f else 0f }.collect { to -> launch { if (to != swelling.targetValue) swelling.animateTo(to, spring(dampingRatio = 0.6f)) } } }
    }
}

@Composable
internal fun rememberSliderLevel(value: () -> Float): SliderLevel {
    val source = rememberUpdatedState(value)
    val level = remember { SliderLevel(source) }
    LaunchedEffect(level) { level.follow() }
    return level
}

/** A slider's glyph, by its level, in the fill's ink once the fill is under it: past [covered]. */
@Composable
internal fun LevelGlyph(level: SliderLevel, glyph: (Float) -> ImageVector, covered: Float, size: Dp, modifier: Modifier = Modifier) {
    val look = LocalShadeLook.current
    val icon by remember(level, glyph) { derivedStateOf { glyph(level.shown) } }
    val under by remember(level, covered) { derivedStateOf { level.shown > covered } }
    val ink by animateColorAsState(if (under) look.fillInk else look.tileOffInk, label = "glyph")
    Glyph(icon, ink, size, modifier)
}

/** The level in percent, in the fill's ink once the fill is under it: past [covered], as a share of the slider's width. */
@Composable
internal fun LevelPercent(level: SliderLevel, covered: () -> Float) {
    val look = LocalShadeLook.current
    val percent by remember(level) { derivedStateOf { (level.target * 100).roundToInt() } }
    val under by remember(level, covered) { derivedStateOf { level.shown > covered() } }
    Words("$percent%", size = 13.sp, weight = FontWeight.SemiBold, color = if (under) look.fillInk else look.tileOffInk)
}
