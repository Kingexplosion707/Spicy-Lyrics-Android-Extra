package com.tx24.spicyplayer.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.stats.ListeningLog
import com.tx24.spicyplayer.ui.components.LocalUiAnimations
import com.tx24.spicyplayer.ui.components.outlinedCard
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicyMotion
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.ui.theme.SpicyType

/** One bar of a [TimeChart]: the time it stands for, what's written under it (blank for most), and what it is in words. */
@Immutable
internal data class TimeBar(val ms: Long, val label: String, val name: String)

/** The numbers over the charts, three to a row: each a value over what it is. */
@Composable
internal fun StatTiles(tiles: List<Pair<String, String>>) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = SpicySpacing.S2).outlinedCard(tinted = true).padding(SpicySpacing.S4),
        verticalArrangement = Arrangement.spacedBy(SpicySpacing.S4),
    ) {
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
                row.forEach { (value, name) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(value, style = SpicyType.Headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(name, style = SpicyType.Footnote.copy(color = SpicyColors.TextSecondary))
                    }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * Time played, a bar each: a tap on a bar (or a finger drawn across them) reads it out over the
 * chart, where [summary] stands until then.
 */
@Composable
internal fun TimeChart(title: String, summary: String, bars: List<TimeBar>) {
    var picked by remember(bars) { mutableIntStateOf(-1) }
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    fun pick(x: Float, width: Float, again: Boolean) {
        val at = (x / width * bars.size).toInt().coerceIn(bars.indices)
        when {
            at != picked -> picked = at
            again -> picked = -1
            else -> return
        }
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
    }
    val most = bars.maxOf { it.ms }
    val step = remember(bars) { axisStepMs(most) }
    val top = remember(bars) { ((most + step - 1) / step).coerceAtLeast(1) * step }
    val grown = remember { Animatable(0f) }
    val animate = LocalUiAnimations.current
    LaunchedEffect(bars) {
        if (animate) { grown.snapTo(0f); grown.animateTo(1f, tween(SpicyMotion.MODAL_MS * 2, easing = SpicyMotion.Standard)) } else grown.snapTo(1f)
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = SpicySpacing.S2).outlinedCard(tinted = true).padding(SpicySpacing.S4),
        verticalArrangement = Arrangement.spacedBy(SpicySpacing.S3),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = SpicyType.Caption.copy(color = SpicyColors.TextSecondary))
            val bar = bars.getOrNull(picked)
            Text(
                if (bar == null) summary else "${bar.name}: ${if (bar.ms <= 0) "nothing" else ListeningLog.duration(bar.ms)}",
                style = SpicyType.Body.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        val measurer = rememberTextMeasurer()
        val small = SpicyType.Footnote.copy(color = SpicyColors.TextSecondary, fontSize = SpicyType.Footnote.fontSize * 0.86f)
        val ticks = remember(bars, small) { (1..(top / step)).map { it * step to measurer.measure(axisLabel(it * step), small) } }
        val labels = remember(bars, small) { bars.map { if (it.label.isBlank()) null else measurer.measure(it.label, small) } }
        val gutter = with(LocalDensity.current) { (ticks.maxOf { it.second.size.width }).toDp() + 8.dp }
        val ink = SpicyColors.Accent
        val line = SpicyColors.HairlineStrong
        Row(Modifier.fillMaxWidth().height(CHART_HEIGHT)) {
            Canvas(
                Modifier
                    .weight(1f)
                    .height(CHART_HEIGHT)
                    .semantics { contentDescription = "$title. $summary" }
                    .pointerInput(bars) { detectTapGestures { pick(it.x, size.width.toFloat(), again = true) } }
                    .pointerInput(bars) {
                        detectHorizontalDragGestures(
                            onDragStart = { pick(it.x, size.width.toFloat(), again = false) },
                        ) { change, _ ->
                            change.consume()
                            pick(change.position.x, size.width.toFloat(), again = false)
                        }
                    },
            ) {
                val base = size.height - LABEL_ROOM.toPx()
                val roof = TOP_ROOM.toPx()
                fun yOf(ms: Long) = base - (base - roof) * ms / top
                val hair = 1.dp.toPx()
                ticks.forEach { (ms, _) -> drawLine(line, Offset(0f, yOf(ms)), Offset(size.width, yOf(ms)), hair) }
                drawLine(line, Offset(0f, base), Offset(size.width, base), hair)
                val slot = size.width / bars.size
                val width = (slot - 2.dp.toPx()).coerceIn(1f, 24.dp.toPx())
                val radius = CornerRadius(minOf(4.dp.toPx(), width * 0.35f))
                val path = Path()
                bars.forEachIndexed { i, bar ->
                    val left = slot * i + (slot - width) / 2f
                    if (bar.ms > 0) {
                        // Never less than a sliver, so a day with a minute of music shows it had some.
                        val height = ((base - yOf(bar.ms)) * grown.value).coerceAtLeast(2.dp.toPx())
                        path.rewind()
                        path.addRoundRect(RoundRect(left, base - height, left + width, base, topLeftCornerRadius = radius, topRightCornerRadius = radius))
                        drawPath(path, ink, alpha = if (picked < 0 || picked == i) 0.92f else 0.4f)
                    }
                    labels[i]?.let {
                        val x = (left + width / 2f - it.size.width / 2f).coerceIn(0f, (size.width - it.size.width).coerceAtLeast(0f))
                        drawText(it, topLeft = Offset(x, base + 6.dp.toPx()))
                    }
                }
            }
            // The axis, beside the bars so no number sits on one.
            Canvas(Modifier.width(gutter).height(CHART_HEIGHT)) {
                val base = size.height - LABEL_ROOM.toPx()
                val roof = TOP_ROOM.toPx()
                ticks.forEach { (ms, text) ->
                    drawText(text, topLeft = Offset(size.width - text.size.width, base - (base - roof) * ms / top - text.size.height / 2f))
                }
            }
        }
    }
}

/** One place of a chart: its number (if it has one), the name over its detail, the value, and a bar as long as its [share] of the first. */
@Composable
internal fun RankRow(place: Int?, name: String, detail: String?, value: String, share: Float) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = SpicySpacing.S3, vertical = SpicySpacing.S2),
        horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S3),
    ) {
        if (place != null) Text(
            "$place",
            style = SpicyType.Body.copy(color = SpicyColors.TextTertiary, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            modifier = Modifier.width(24.dp),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
                Text(name, style = SpicyType.Body.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).alignByBaseline())
                Text(value, style = SpicyType.Caption.copy(color = SpicyColors.TextSecondary), maxLines = 1, modifier = Modifier.alignByBaseline())
            }
            if (!detail.isNullOrBlank()) {
                Text(detail, style = SpicyType.Footnote.copy(color = SpicyColors.TextSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(
                Modifier.padding(top = 4.dp).fillMaxWidth(share.coerceIn(0.01f, 1f)).height(3.dp).clip(CircleShape)
                    .background(SpicyColors.Accent.copy(alpha = 0.55f)),
            )
        }
    }
}

/** The step between a chart's lines, for two or three of them up to [mostMs]: a round number of minutes or hours. */
internal fun axisStepMs(mostMs: Long): Long {
    val minutes = mostMs / 60_000.0
    return (AXIS_STEPS.firstOrNull { minutes <= it * 3 } ?: AXIS_STEPS.last().let { last -> (minutes / 3 / last).toLong() * last + last }) * 60_000L
}

/** "30 min" or "2 h". */
internal fun axisLabel(ms: Long): String = (ms / 60_000L).let { if (it < 60) "$it min" else if (it % 60 == 0L) "${it / 60} h" else "${it / 60} h ${it % 60}" }

private val AXIS_STEPS = listOf(1L, 2, 5, 10, 15, 30, 60, 120, 180, 300, 600, 1_200, 1_800, 3_000, 6_000)
private val CHART_HEIGHT = 148.dp
private val LABEL_ROOM = 20.dp
/** Half a line of text over the highest line, for its number. */
private val TOP_ROOM = 8.dp
