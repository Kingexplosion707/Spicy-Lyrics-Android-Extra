package com.tx24.spicyplayer.ui.lyrics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.lyrics.LyricsLoop
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.spicy.canvas.HeldLine
import com.tx24.spicyplayer.ui.components.SpicyModal
import com.tx24.spicyplayer.ui.share.lineText
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicyRadii
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.ui.theme.SpicyType
import dev.chrisbanes.haze.HazeState

/** What the held line's menu can do. Each closes the menu. */
internal class LineActions(
    val onPlayFrom: (HeldLine) -> Unit,
    /** Repeats the line, or with [through][Boolean] everything from the lines repeating now up to it. */
    val onRepeat: (HeldLine, through: Boolean) -> Unit,
    val onStopRepeating: () -> Unit,
    val onCopy: (String) -> Unit,
    val onSave: (HeldLine) -> Unit,
    val onShare: (HeldLine) -> Unit,
    val onLookUp: (HeldLine) -> Unit,
)

/**
 * What [held], a line of [lines], means: from [translated] (the translation on screen, a text for
 * each line) or the source's own; null when it has neither.
 */
internal fun translationOf(held: HeldLine, lines: List<TimedLine>, translated: List<String?>?): String? {
    val index = lines.indexOfFirst { line ->
        (held.sung == null || line.words.firstOrNull()?.startMs == held.sung.first) && lineText(line) == held.text
    }
    if (index < 0) return null
    val shown = translated?.takeIf { it.size == lines.size }?.get(index)
    return (shown ?: lines[index].translation)?.trim()?.takeIf { it.isNotEmpty() && it != held.text }
}

/**
 * Holding a line opens this: the line, and what can be done with it. Playing from it and repeating
 * it need lyrics with timing and a player that seeks.
 */
@Composable
internal fun LineMenuModal(
    line: HeldLine?,
    /** The line's translation, where it has one. */
    translation: (HeldLine) -> String?,
    loop: LyricsLoop?,
    canSeek: Boolean,
    /** Whether the music goes back too, which it doesn't when it's only heard in the room. */
    canRepeat: Boolean,
    actions: LineActions,
    backdrop: HazeState?,
    onDismiss: () -> Unit,
) {
    // Kept through the closing animation.
    var shown by remember { mutableStateOf(line) }
    if (line != null) shown = line
    SpicyModal(visible = line != null, onDismissRequest = onDismiss, backdrop = backdrop, title = "This line") {
        val held = shown ?: return@SpicyModal
        fun choose(action: () -> Unit): () -> Unit = { onDismiss(); action() }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                held.text,
                style = SpicyType.Headline.copy(color = SpicyColors.TextPrimary),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = SpicySpacing.S1, end = SpicySpacing.S1, bottom = SpicySpacing.S2),
            )
            val sung = held.sung?.takeIf { canSeek }
            if (sung != null) {
                MenuRow("Play from here", Icons.Rounded.PlayArrow, choose { actions.onPlayFrom(held) })
                if (loop != null && loop.holds(sung)) {
                    MenuRow("Stop repeating", Icons.Rounded.Stop, choose(actions.onStopRepeating))
                } else if (canRepeat) {
                    if (loop != null) MenuRow("Repeat up to this line", Icons.Rounded.Repeat, choose { actions.onRepeat(held, true) })
                    MenuRow(if (loop != null) "Repeat only this line" else "Repeat this line", Icons.Rounded.RepeatOne, choose { actions.onRepeat(held, false) })
                }
            }
            MenuRow("Copy", Icons.Rounded.ContentCopy, choose { actions.onCopy(held.text) })
            translation(held)?.let { translated ->
                MenuRow("Copy with its translation", Icons.Rounded.Translate, choose { actions.onCopy("${held.text}\n$translated") })
            }
            MenuRow("Keep in Saved lines", Icons.Rounded.BookmarkAdd, choose { actions.onSave(held) })
            MenuRow("Share as a picture", Icons.Rounded.IosShare, choose { actions.onShare(held) })
            MenuRow("Look it up on Genius", Icons.Rounded.TravelExplore, choose { actions.onLookUp(held) })
        }
    }
}

@Composable
private fun MenuRow(label: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SpicyRadii.Sm))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 46.dp)
            .padding(horizontal = SpicySpacing.S2),
        horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = SpicyColors.TextSecondary)
        Text(label, style = SpicyType.Body.copy(color = SpicyColors.TextPrimary, fontWeight = FontWeight.Medium))
    }
}
