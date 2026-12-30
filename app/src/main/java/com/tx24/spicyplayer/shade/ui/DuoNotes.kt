package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.shade.ClockWeight
import com.tx24.spicyplayer.shade.HeaderBit
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.tiles.TileSize

/**
 * The notifications of the two-panel layout: the date and a large clock, the lyrics being sung, the
 * player, and the notifications in their stacks. Sideways, the clock and the music sit beside them.
 */
@Composable
internal fun DuoNotes(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, insets: ShadeInsets, closing: NestedScrollConnection, lock: DuoLock? = null) {
    val look = LocalShadeLook.current
    val list = rememberLazyListState()
    BackToTop(model, list)
    val duo = model.tune.duo
    val face = model.player
    val lyrics = duo.notesLyrics && face?.hasLyrics == true
    val player = duo.notesPlayer && face != null
    BoxWithConstraints(Modifier.fillMaxSize().nestedScroll(closing).imePadding(), contentAlignment = Alignment.TopCenter) {
        val wide = maxWidth > maxHeight
        // Sideways there's no room for them.
        val corners = duo.corners && !wide
        val sensor = lock?.sensorTop?.takeIf { !wide }
        val foot = maxOf(insets.bottom + if (corners) 92.dp else 40.dp, sensor?.let { maxHeight - it + 12.dp } ?: 0.dp)
        Row(Modifier.widthIn(max = if (wide) 1000.dp else 520.dp).fillMaxSize().padding(horizontal = model.tune.side.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            if (wide) Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(top = insets.top + 8.dp, bottom = foot), verticalArrangement = Arrangement.spacedBy(look.gap)) {
                BigClock(model, actions, 0.8f)
                if (lyrics) Sung(model, actions, slots)
                if (player) PlayerCard(model, actions, slots, plain = true)
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxHeight(), state = list, verticalArrangement = Arrangement.spacedBy(look.gap),
                contentPadding = PaddingValues(top = insets.top + if (wide) 8.dp else 26.dp, bottom = foot),
            ) {
                var at = 0
                if (!wide) {
                    piece("clock", at++, model, pull) { BigClock(model, actions, 1f) }
                    if (lyrics) piece("lyrics", at++, model, pull) { Sung(model, actions, slots) }
                    if (player) piece("player", at++, model, pull) { PlayerCard(model, actions, slots, plain = true) }
                }
                if (model.sections.isNotEmpty()) piece("heading", at++, model, pull) { Heading(model, actions) }
                at = notes(at, model, actions, slots, pull)
                if (model.tune.foot) piece("foot", at++, model, pull) { Foot(model, actions, clear = false) }
                if (model.showHistory) piece("history", at, model, pull) { HistoryCard(model, slots, actions) }
            }
        }
        // The list goes dark under the corner buttons and the sensor, so what passes behind them doesn't fight with them.
        if (corners || sensor != null) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(foot + 36.dp).background(if (lock != null) UNDER_LOCK else if (look.dark) UNDER_DARK else UNDER_LIGHT))
        if (corners) Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 40.dp, end = 40.dp, bottom = insets.bottom + 26.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Corner(TileId.Flashlight, model, actions)
            Corner(TileId.Camera, model, actions)
        }
        // On the lock screen it reaches up between the corner buttons, for a thumb to find without looking.
        if (lock != null) Words("Swipe up to unlock", Modifier.align(Alignment.BottomCenter).padding(bottom = insets.bottom + if (corners) 44.dp else 22.dp), size = 13.sp, weight = FontWeight.Medium, color = look.inkSoft)
        Handle(actions, pull, Modifier.align(Alignment.BottomCenter).fillMaxWidth(if (corners) 0.42f else 1f).height(insets.bottom + if (lock != null && corners) 88.dp else 40.dp), if (lock != null) "Unlock" else "Close")
    }
}

/** What's different with the notifications as the lock screen: how far down the fingerprint sensor starts, where it's under the screen. */
@Immutable
internal class DuoLock(val sensorTop: Dp?)

private val UNDER_DARK = Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000), Color(0xE0000000)))
private val UNDER_LOCK = Brush.verticalGradient(0f to Color.Transparent, 0.42f to Color(0xC8000000), 1f to Color(0xF2000000))
private val UNDER_LIGHT = Brush.verticalGradient(listOf(Color(0x00FFFFFF), Color(0xB3FFFFFF), Color(0xE0FFFFFF)))

@Composable
private fun Corner(id: TileId, model: ShadeModel, actions: ShadeActions) {
    val place = TilePlace(id.name, TileSize.Small)
    Tile(place, model, actions, Modifier.size(54.dp), names = false, corner = 80.dp)
}

@Composable
private fun BigClock(model: ShadeModel, actions: ShadeActions, scale: Float) {
    val look = LocalShadeLook.current
    val tune = model.tune
    val face = model.header
    val big = tune.clockSize / 100f * scale
    val weight = when (tune.clockWeight) {
        ClockWeight.Auto -> FontWeight.SemiBold
        ClockWeight.Thin -> FontWeight.Thin
        ClockWeight.Regular -> FontWeight.Normal
        ClockWeight.Bold -> FontWeight.Bold
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (tune.shows(HeaderBit.Date)) Words(face.date, Modifier.pressable("Open the calendar", shrink = 0.97f, onTap = actions::openCalendar), size = 18.sp, weight = FontWeight.SemiBold, color = look.ink.copy(alpha = 0.9f))
            if (tune.shows(HeaderBit.Weather)) face.weather?.let { Words(it, size = 18.sp, weight = FontWeight.SemiBold, color = look.ink.copy(alpha = 0.9f)) }
        }
        BoxWithConstraints(contentAlignment = Alignment.Center) {
            // As large as was asked for, and no wider than the panel: with seconds it's twice as long.
            val fits = maxWidth.value / (face.time.length.coerceAtLeast(4) * 0.64f) / (look.textScale * LocalDensity.current.fontScale)
            val size = (88f * big).coerceAtMost(fits)
            Words(face.time, Modifier.pressable("Open the clock", shrink = 0.98f, onTap = actions::openClock), size = size.sp, weight = weight, lineHeight = (size * 1.12f).sp, color = look.ink.copy(alpha = 0.95f))
        }
        if (tune.shows(HeaderBit.Alarm)) face.alarm?.let {
            Row(Modifier.pressable("Next alarm $it", onTap = actions::openClock), verticalAlignment = Alignment.CenterVertically) {
                Glyph(Icons.Rounded.Alarm, look.inkSoft, 15.dp)
                Gap(5.dp)
                Words(it, size = 14.sp, color = look.inkSoft)
            }
        }
        if (tune.line.isNotBlank()) Words(tune.line, size = 14.sp, color = look.inkSoft, lines = 2, centre = true)
    }
}

/** The lyrics straight on the wallpaper, with no card round them. */
@Composable
private fun Sung(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots) {
    val big = model.tune.lyrics / 100f
    Box(Modifier.fillMaxWidth().height(132.dp * big).padding(horizontal = 10.dp).pressable("Open the lyrics", shrink = 0.985f, onTap = actions::openLyrics)) {
        slots.lyrics(Modifier.fillMaxSize(), 0.84f * big, false)
    }
}

@Composable
private fun Heading(model: ShadeModel, actions: ShadeActions) {
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Words("Notifications", Modifier.weight(1f), size = 21.sp, weight = FontWeight.Bold)
        if (model.sections.any { s -> s.stacks.any { t -> t.notes.any { it.clearable } } }) RoundButton(Icons.Rounded.Close, "Clear all", size = 34.dp, glyph = 18.dp) { actions.haptic(ShadeHaptic.Off); actions.clearAll() }
    }
}
