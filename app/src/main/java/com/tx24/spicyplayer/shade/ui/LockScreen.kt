package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** Where the fingerprint sensor under the screen is, px. */
@Immutable
data class LockSensor(val x: Float, val y: Float, val radius: Float)

/**
 * The two-panel layout's notifications as the whole lock screen: over black, which is there before
 * and after them. [shown] is how much of it has come up, [lift] how far a finger has pushed it
 * toward unlocking, and [there] how much of all this is left as it goes. Each is read as it's drawn.
 */
@Composable
fun LockScreen(
    model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, insets: ShadeInsets,
    sensor: LockSensor?, open: Boolean, there: () -> Float, shown: () -> Float, lift: () -> Float, modifier: Modifier = Modifier,
) {
    val look = model.look ?: return
    val closing = closing(model, pull)
    val sheet = remember { GlassSheet() }
    val followed = if (look.lens) Modifier.onGloballyPositioned { sheet.at = it } else Modifier
    CompositionLocalProvider(LocalShadeLook provides look, LocalGlassSheet provides sheet) {
        Box(
            modifier.fillMaxSize()
                .graphicsLayer { alpha = there() }
                .background(Color.Black)
                // Sees every finger without taking any, so nothing dragged is ever left half way.
                .pointerInput(Unit) {
                    awaitPointerEventScope { while (true) if (awaitPointerEvent(PointerEventPass.Final).changes.none { it.pressed }) actions.fingersLeft() }
                },
        ) {
            slots.backdrop(Modifier.fillMaxSize().graphicsLayer { alpha = shown() }, null, null)
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val up = lift()
                    val near = shown()
                    alpha = near * (1f - up)
                    translationY = -up * 90.dp.toPx() - (1f - there()) * 60.dp.toPx()
                    val s = 0.96f + 0.04f * near
                    scaleX = s; scaleY = s
                }.then(followed),
            ) {
                DuoNotes(model, actions, slots, pull, insets, closing, lock = DuoLock(sensor?.let { with(LocalDensity.current) { (it.y - it.radius).toDp() } }))
                Top(model, insets, open)
                if (sensor != null) Sensor(sensor)
            }
            Over(model, actions, insets)
        }
    }
}

/** A small padlock where the front camera is not: open once a face has unlocked the phone; and the battery. */
@Composable
private fun Top(model: ShadeModel, insets: ShadeInsets, open: Boolean) {
    val look = LocalShadeLook.current
    Row(
        Modifier.fillMaxWidth().padding(start = 26.dp, end = 22.dp, top = (insets.top - 28.dp).coerceAtLeast(8.dp)),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(if (open) Icons.Rounded.LockOpen else Icons.Rounded.Lock, look.inkSoft, 17.dp)
        BatteryPill(model.header, note = model.header.charging, NoActions)
    }
}

private object NoActions : ShadeActions

/** Shows where to put the finger; the touch itself goes through to Android's own sensor. */
@Composable
private fun Sensor(at: LockSensor) {
    val look = LocalShadeLook.current
    val side = 58.dp
    Box(
        Modifier.offset { val half = side.toPx() / 2; IntOffset((at.x - half).roundToInt(), (at.y - half).roundToInt()) }.size(side).background(Color.Black.copy(alpha = 0.22f), CircleShape),
        contentAlignment = Alignment.Center,
    ) { Glyph(Icons.Rounded.Fingerprint, look.ink.copy(alpha = 0.85f), 34.dp) }
}
