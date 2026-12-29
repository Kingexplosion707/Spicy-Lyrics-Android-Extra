package com.tx24.spicyplayer.ui.lyrics

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.lyrics.LyricsFind
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.ui.components.SpicyModal
import com.tx24.spicyplayer.ui.components.SpicySearchBar
import com.tx24.spicyplayer.ui.controls.formatClock
import com.tx24.spicyplayer.ui.share.lineText
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicyRadii
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.ui.theme.SpicyType
import dev.chrisbanes.haze.HazeState

/**
 * Find in lyrics: the whole song as a list, the line being sung marked, narrowed down to the lines
 * with the words typed. Tapping one goes there.
 */
@Composable
internal fun FindInLyricsModal(
    visible: Boolean,
    lyrics: LyricsState.Ready?,
    /** The lyric clock, to mark the line being sung. */
    positionMs: () -> Long,
    backdrop: HazeState?,
    onPick: (FoundLine) -> Unit,
    onDismiss: () -> Unit,
) {
    // Kept through the closing animation.
    var shown by remember { mutableStateOf(lyrics) }
    if (visible && lyrics != null) shown = lyrics
    SpicyModal(visible = visible && shown != null, onDismissRequest = onDismiss, backdrop = backdrop, title = "Find in lyrics", fillBody = true) {
        val current = shown ?: return@SpicyModal
        val lines = remember(current) { foundLines(current) }
        var query by remember(visible) { mutableStateOf("") }
        val matches = remember(lines, query) { lines.filter { query.isBlank() || it.matches(query) } }
        val list = rememberLazyListState()
        // The line being sung as it opened: following it on would move the list under the finger.
        val playing = remember(lines, visible) { if (current.lyricsType == LyricsType.Static) null else playingLine(lines, positionMs()) }
        LaunchedEffect(lines, visible, query) {
            val at = if (query.isBlank() && playing != null) matches.indexOf(playing) else 0
            list.scrollToItem((at - 2).coerceAtLeast(0))
        }
        // As tall whatever is found, so the field stays where it is while typing.
        Column(
            Modifier.fillMaxSize().padding(start = SpicySpacing.S6, end = SpicySpacing.S6, top = SpicySpacing.S5),
            verticalArrangement = Arrangement.spacedBy(SpicySpacing.S3),
        ) {
            SpicySearchBar(query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Words to find…")
            if (matches.isEmpty()) {
                Text("No line has those words.", style = SpicyType.Body.copy(color = SpicyColors.TextSecondary), modifier = Modifier.padding(vertical = SpicySpacing.S3))
            }
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                state = list,
                contentPadding = PaddingValues(bottom = SpicySpacing.S5),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                itemsIndexed(matches, key = { _, line -> line.lead }) { _, line ->
                    FoundRow(line, query, timed = current.lyricsType != LyricsType.Static, playing = line == playing) { onPick(line) }
                }
            }
        }
    }
}

/** A line of the song to go to: its place among the lead lines, when it starts, and its words. */
internal class FoundLine(val lead: Int, val startMs: Long, val text: String, val romanized: String?, val translation: String?) {
    fun matches(query: String): Boolean = LyricsFind.ranges(text, query).isNotEmpty() ||
        romanized?.let { LyricsFind.ranges(it, query).isNotEmpty() } == true ||
        translation?.let { LyricsFind.ranges(it, query).isNotEmpty() } == true
}

internal fun foundLines(lyrics: LyricsState.Ready): List<FoundLine> = lyrics.lines
    .filter { it.role == LineRole.LEAD }
    .mapIndexed { lead, line ->
        FoundLine(lead, line.words.firstOrNull()?.startMs ?: line.startMs, lineText(line), romanizedText(line), line.translation?.takeIf { it.isNotBlank() })
    }
    .filter { it.text.isNotBlank() }

/** The last line that had started by [atMs]; null before the first. */
internal fun playingLine(lines: List<FoundLine>, atMs: Long): FoundLine? = lines.lastOrNull { it.startMs <= atMs }

private fun romanizedText(line: TimedLine): String? {
    if (line.words.none { it.romanized != null }) return null
    return line.words.joinToString("") { word -> (if (word.attached) "" else " ") + (word.romanized ?: word.text) }
        .trim().replace(Regex("\\s+"), " ").takeIf { it.isNotBlank() }
}

@Composable
private fun FoundRow(line: FoundLine, query: String, timed: Boolean, playing: Boolean, onClick: () -> Unit) {
    val mark = SpanStyle(color = SpicyColors.TextPrimary, fontWeight = FontWeight.Bold)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(SpicyRadii.Sm))
            .background(if (playing) SpicyColors.TintBg else Color.Transparent)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = SpicySpacing.S2, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S3),
    ) {
        if (timed) {
            Text(
                formatClock(line.startMs),
                style = SpicyType.Caption.copy(color = SpicyColors.TextTertiary),
                modifier = Modifier.widthIn(min = 36.dp).padding(top = 1.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(marked(line.text, query, mark), style = SpicyType.Body.copy(color = if (playing || query.isBlank()) SpicyColors.TextPrimary else SpicyColors.TextSecondary))
            for (under in listOfNotNull(line.romanized, line.translation)) {
                Text(marked(under, query, mark), style = SpicyType.Caption.copy(color = SpicyColors.TextTertiary))
            }
        }
    }
}

/** [text] with the words found in [mark]. */
private fun marked(text: String, query: String, mark: SpanStyle): AnnotatedString {
    val found = LyricsFind.ranges(text, query)
    if (found.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        found.forEach { addStyle(mark, it.first, it.last + 1) }
    }
}
