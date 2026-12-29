package com.tx24.spicyplayer.ui.lyrics

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.lyrics.spicy.canvas.HeldLine
import com.tx24.spicyplayer.ui.components.GlassCapsule
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.ui.theme.SpicyType

/**
 * What the lyrics screen has going on for its lines: the menu of a held line, Find in lyrics, a
 * pinch on its way to a new text size, and the few words shown over the lyrics for a moment.
 */
@Stable
internal class LyricsTools {
    /** The line whose menu is open ([LineMenuModal]). */
    var held by mutableStateOf<HeldLine?>(null)

    /** Find in lyrics is open ([FindInLyricsModal]). */
    var finding by mutableStateOf(false)

    /** The line Share lyrics opens on, when it was opened from one; null picks the one being sung. */
    var sharing by mutableStateOf<HeldLine?>(null)

    val flash = LyricsFlash()

    /** The text size the lyrics had been laid out at when two fingers took hold of them; 0 otherwise. */
    private var pinchedAt by mutableFloatStateOf(0f)
    private var stretch by mutableFloatStateOf(1f)

    /** Two fingers have stretched lyrics laid out at [size] to [by] times that. */
    fun pinch(size: Float, by: Float) {
        pinchedAt = size
        stretch = by
    }

    /**
     * How much bigger to draw lyrics laid out at [size]: as stretched as the fingers have them, and
     * no longer once they've been laid out again at the size that was let go at.
     */
    fun stretchAt(size: Float): Float = if (pinchedAt > 0f && size == pinchedAt) stretch else 1f

    fun endPinch() {
        pinchedAt = 0f
        stretch = 1f
    }

    val open: Boolean get() = held != null || finding

    fun close() {
        held = null
        finding = false
    }
}

/** A few words over the lyrics for a moment: how far a double tap went, or the size a pinch has reached. */
@Stable
internal class LyricsFlash {
    var text by mutableStateOf("")
        private set

    /** Where across the lyrics: -1 left, 0 middle, 1 right. */
    var side by mutableFloatStateOf(0f)
        private set
    private var held by mutableStateOf(false)
    private val fade = Animatable(0f)
    internal val alpha: Float get() = if (held) 1f else fade.value

    /** Shows [text] at once, then lets it fade. A new one takes the last one's place. */
    suspend fun show(text: String, side: Float = 0f) {
        this.text = text
        this.side = side
        fade.snapTo(1f)
        held = false
        fade.animateTo(0f, tween(FADE_MS, delayMillis = HOLD_MS))
    }

    /** Shows [text] in the middle until the next [show]. */
    fun hold(text: String) {
        this.text = text
        side = 0f
        held = true
    }

    private companion object {
        const val HOLD_MS = 450
        const val FADE_MS = 300
    }
}

/** Draws [flash] over the lyrics it's in. */
@Composable
internal fun BoxScope.LyricsFlashText(flash: LyricsFlash, modifier: Modifier = Modifier) {
    if (flash.text.isEmpty()) return
    Text(
        flash.text,
        style = SpicyType.Title.copy(color = Color.White),
        maxLines = 1,
        modifier = modifier
            // Above the middle: the controls' shade blurs what's below it.
            .align(BiasAlignment(flash.side * 0.6f, -0.4f))
            .graphicsLayer { alpha = flash.alpha }
            .background(Color.Black.copy(alpha = 0.5f), CircleShape)
            .padding(horizontal = SpicySpacing.S4, vertical = SpicySpacing.S2),
    )
}

/** Says that part of the song repeats, and stops it: a glass pill that stays while it does. */
@Composable
internal fun RepeatPill(lines: Int, onStop: () -> Unit, modifier: Modifier = Modifier) {
    GlassCapsule(modifier) {
        Row(
            Modifier
                .clip(CircleShape)
                .clickable(
                    remember { MutableInteractionSource() }, indication = null,
                    onClickLabel = "Stop repeating", role = Role.Button, onClick = onStop,
                )
                .padding(start = SpicySpacing.S3, end = SpicySpacing.S3, top = 9.dp, bottom = 9.dp),
            horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Repeat, null, Modifier.size(18.dp), tint = SpicyColors.TextPrimary)
            Text(
                if (lines <= 1) "Repeating this line" else "Repeating $lines lines",
                style = SpicyType.Caption.copy(color = SpicyColors.TextPrimary, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
            )
            Icon(Icons.Rounded.Close, null, Modifier.size(16.dp), tint = SpicyColors.TextSecondary)
        }
    }
}
