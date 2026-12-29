package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Constraints
import kotlinx.coroutines.launch

/**
 * Presses in and springs back, with a tap and an optional hold: every button and tile here. No
 * ripple; the glass and the shapes answer the finger themselves. It's one node and nothing is
 * composed for it: a panel holds dozens, and the list makes more of them as it scrolls.
 */
internal fun Modifier.pressable(
    label: String,
    enabled: Boolean = true,
    role: Role = Role.Button,
    state: String? = null,
    shrink: Float = 0.94f,
    onHold: (() -> Unit)? = null,
    onTap: () -> Unit,
): Modifier = this then Pressable(label, enabled, role, state, shrink, onHold, onTap)

private data class Pressable(
    val label: String, val enabled: Boolean, val role: Role, val state: String?, val shrink: Float, val onHold: (() -> Unit)?, val onTap: () -> Unit,
) : ModifierNodeElement<PressableNode>() {
    override fun create() = PressableNode(this)
    override fun update(node: PressableNode) = node.become(this)
    override fun InspectorInfo.inspectableProperties() { name = "pressable"; properties["label"] = label }
}

private class PressableNode(private var button: Pressable) : DelegatingNode(), LayoutModifierNode, SemanticsModifierNode {
    private var press = Animatable(1f)
    private val layer: GraphicsLayerScope.() -> Unit = { scaleX = press.value; scaleY = press.value }
    private var touch = if (button.enabled) delegate(listener()) else null

    /** Nothing about it changes its size, and its words are told apart in [become]. */
    override val shouldAutoInvalidate get() = false
    override val shouldMergeDescendantSemantics get() = true

    private fun listener() = SuspendingPointerInputModifierNode {
        var from = Offset.Zero
        detectTapGestures(
            onPress = { from = it; press(true); tryAwaitRelease(); press(false) },
            onLongPress = if (button.onHold == null) null else ({ button.onHold?.invoke() }),
            // On a busy phone a whole swipe can come as a touch and a lift far from it: that's no tap.
            onTap = { if ((it - from).getDistance() < FAR * viewConfiguration.touchSlop) button.onTap() },
        )
    }

    private fun press(down: Boolean) {
        coroutineScope.launch { press.animateTo(if (down) button.shrink else 1f, spring(0.55f, if (down) Spring.StiffnessMedium else 500f, 0.01f)) }
    }

    /** Whoever pressed it can't let it go any more. */
    private fun letGo() { if (isAttached) press(false) }

    fun become(next: Pressable) {
        val was = button
        button = next
        val held = (was.onHold == null) != (next.onHold == null)
        when {
            next.enabled && touch == null -> touch = delegate(listener())
            !next.enabled -> touch?.let { undelegate(it); touch = null; letGo() }
            held -> touch?.let { it.resetPointerInputHandler(); letGo() }
        }
        // A list hands its rows on to others while they're off the screen; those are told anew when they're back.
        if (!isAttached) return
        if (held || was.label != next.label || was.role != next.role || was.state != next.state) invalidateSemantics()
    }

    /** Taken off the screen under the finger, it isn't still pressed in when it comes back. */
    override fun onDetach() { press = Animatable(1f) }

    override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) { placeable.placeWithLayer(0, 0, layerBlock = layer) }
    }

    override fun SemanticsPropertyReceiver.applySemantics() {
        role = button.role
        contentDescription = button.label
        button.state?.let { stateDescription = it }
        onClick { button.onTap(); true }
        if (button.onHold != null) onLongClick { button.onHold?.invoke(); true }
    }
}
