@file:OptIn(ExperimentalFoundationApi::class)

package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.BrightnessHigh
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeDown
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.shade.tiles.DuoLayout
import com.tx24.spicyplayer.shade.tiles.DuoPiece
import com.tx24.spicyplayer.shade.tiles.TileFace
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.tiles.TileSize
import kotlinx.coroutines.launch

/** The controls panel's pages, turned by swiping up and down. */
private enum class DuoPage(val label: String, val icon: ImageVector) {
    Controls("Controls", Icons.Rounded.GridView), Music("Music", Icons.Rounded.MusicNote), Connections("Connections", Icons.Rounded.Wifi)
}

/** The corners of the larger pieces. */
internal val DUO_CORNER = 38.dp

/**
 * The controls of the two-panel layout: a grid of round tiles and larger pieces, with the music and
 * the connections on pages of their own under it. [closing] closes it from past the last page.
 */
@Composable
internal fun DuoControls(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, insets: ShadeInsets, closing: NestedScrollConnection) {
    val pages = if (model.tune.duo.pages) DuoPage.entries else listOf(DuoPage.Controls)
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    val turn = { page: DuoPage -> if (page in pages) { actions.haptic(ShadeHaptic.Tick); scope.launch { pager.animateScrollToPage(pages.indexOf(page)) } } }
    LaunchedEffect(model.open, model.editing) { if (model.open && pager.currentPage != 0) pager.scrollToPage(0) }
    BoxWithConstraints(Modifier.fillMaxSize().nestedScroll(closing)) {
        val wide = maxWidth > maxHeight
        val columns = if (wide) 8 else 4
        val room = Modifier.widthIn(max = if (wide) 780.dp else 440.dp).fillMaxWidth().padding(horizontal = 30.dp)
        val gap = 14.dp
        VerticalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !model.editing && pages.size > 1) { at ->
            Box(Modifier.fillMaxSize().padding(top = insets.top + 58.dp, bottom = insets.bottom + 40.dp), contentAlignment = Alignment.TopCenter) {
                when (pages[at.coerceAtMost(pages.lastIndex)]) {
                    DuoPage.Controls -> Column(room.verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                        TileGrid(model, actions, places = model.duoTiles, onSave = actions::saveDuo, columns = columns, rows = 0, square = true, gap = gap) { place, m, on ->
                            DuoItem(place, model, actions, slots, m, on, toMusic = { turn(DuoPage.Music) })
                        }
                        if (model.editing) TileStore(model, actions, model.duoTiles, actions::saveDuo, columns, DuoPiece.entries, round = true)
                    }
                    DuoPage.Music -> MusicPage(model, actions, slots, room.fillMaxHeight(), wide)
                    DuoPage.Connections -> Box(room.fillMaxHeight(), contentAlignment = Alignment.Center) {
                        Box(Modifier.fillMaxWidth().shadeSurface(LocalShadeLook.current, Surface.Card, DUO_CORNER, LocalShadeLook.current.card).verticalScroll(rememberScrollState()).padding(20.dp)) {
                            Connections(model, actions, columns = if (wide) 3 else 2)
                        }
                    }
                }
            }
        }
        Top(model, actions, Modifier.align(Alignment.TopCenter).widthIn(max = if (wide) 780.dp else 440.dp).fillMaxWidth().padding(start = 26.dp, end = 26.dp, top = insets.top + 8.dp))
        if (pages.size > 1 && !model.editing) Column(Modifier.align(Alignment.CenterEnd).padding(end = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            pages.forEachIndexed { i, page ->
                val here = pager.currentPage == i
                Box(Modifier.pressable(page.label, shrink = 0.8f) { turn(page) }.size(22.dp, 30.dp), contentAlignment = Alignment.Center) {
                    val look = LocalShadeLook.current
                    if (here) Icon(page.icon, null, tint = look.ink, modifier = Modifier.size(14.dp))
                    else Box(Modifier.size(6.dp).background(look.inkFaint, CircleShape))
                }
            }
        }
        // Pushing up from the bottom edge closes it from any page.
        Handle(actions, pull, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(insets.bottom + 40.dp))
    }
}

/** The clock and the battery between the edit and power buttons. */
@Composable
private fun Top(model: ShadeModel, actions: ShadeActions, modifier: Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (model.editing) RoundButton(Icons.Rounded.Check, "Done", size = 38.dp, glyph = 20.dp, on = true) { actions.haptic(ShadeHaptic.Tap); model.editing = false }
        else RoundButton(Icons.Rounded.Add, "Edit the controls", size = 38.dp, glyph = 20.dp) { actions.haptic(ShadeHaptic.Tap); model.editing = true }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Words(model.header.time, Modifier.pressable("Open the clock", onTap = actions::openClock), size = 16.sp, weight = FontWeight.SemiBold)
            Gap(14.dp)
            BatteryPill(model.header, false, actions)
        }
        if (model.editing) RoundButton(Icons.Rounded.Tune, "Control centre settings", size = 38.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); actions.openOwnSettings() }
        else RoundButton(Icons.Rounded.PowerSettingsNew, "Power", size = 38.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); model.sheet = ShadeSheet.Power }
    }
}

/** The line at the bottom edge: pushed up, it takes the panel with it. */
@Composable
internal fun Handle(actions: ShadeActions, pull: ShadePull, modifier: Modifier) {
    val now by rememberUpdatedState(pull)
    val look = LocalShadeLook.current
    Box(
        modifier.semantics { contentDescription = "Close" }.pointerInput(Unit) {
            val tracker = VelocityTracker()
            awaitEachGesture {
                val down = awaitFirstDown()
                tracker.resetTracking()
                tracker.addPointerInputChange(down)
                val first = awaitVerticalTouchSlopOrCancellation(down.id) { change, over -> if (over < 0) { change.consume(); now.drag(-over) } } ?: return@awaitEachGesture
                val lifted = verticalDrag(first.id) { tracker.addPointerInputChange(it); now.drag(-it.positionChange().y); it.consume() }
                now.release(if (lifted) tracker.calculateVelocity().y else 0f)
            }
        },
        contentAlignment = Alignment.BottomCenter,
    ) { Box(Modifier.padding(bottom = 9.dp).size(132.dp, 5.dp).background(look.ink.copy(alpha = 0.55f), CircleShape)) }
}

/** One thing on the grid: a tile of its own, or one of the larger pieces. */
@Composable
private fun DuoItem(place: TilePlace, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, modifier: Modifier, on: Boolean, toMusic: () -> Unit) {
    val band = place.size == TileSize.Band
    when (DuoPiece.of(place.id)) {
        null -> Tile(place, model, actions, modifier, enabled = on, names = model.tune.duo.names, corner = if (place.size == TileSize.Large) DUO_CORNER else 80.dp)
        DuoPiece.Connections -> ConnectionsPiece(model, actions, modifier, on, band)
        DuoPiece.Player -> PlayerPiece(model, actions, slots, modifier, on, band, toMusic)
        DuoPiece.Lyrics -> LyricsPiece(model, actions, slots, modifier, on, band, toMusic)
        DuoPiece.Brightness -> TallSlider(
            model.brightness, "Brightness", ::sun, actions::brightness, modifier, on, actions::haptic,
        ) { actions.haptic(ShadeHaptic.Long); model.sheet = ShadeSheet.Brightness }
        DuoPiece.Volume -> TallSlider(
            model.volume, "Media volume", ::speaker, actions::volume, modifier, on, actions::haptic,
        ) { actions.haptic(ShadeHaptic.Long); model.sheet = ShadeSheet.Volume }
    }
}

internal fun sun(level: Float): ImageVector = if (level < 0.33f) Icons.Rounded.BrightnessLow else if (level < 0.7f) Icons.Rounded.BrightnessMedium else Icons.Rounded.BrightnessHigh
internal fun speaker(level: Float): ImageVector = if (level <= 0.004f) Icons.Rounded.VolumeMute else if (level < 0.5f) Icons.Rounded.VolumeDown else Icons.Rounded.VolumeUp

/** What a connection is coloured with while it's on. */
private fun connectionColour(id: TileId): Color = when (id) {
    TileId.Airplane -> Color(0xFFF59A23)
    TileId.MobileData, TileId.Hotspot -> Color(0xFF2FBF71)
    TileId.DataSaver, TileId.Nfc -> Color(0xFF7C6BF2)
    TileId.Cast, TileId.Location -> Color(0xFF17A2B8)
    else -> Color(0xFF2F7BFF)
}

/** A connection's round switch; held, it opens what holding its tile does. */
@Composable
private fun Connection(id: TileId, model: ShadeModel, actions: ShadeActions, modifier: Modifier, enabled: Boolean = true, onHold: (() -> Unit)? = null) {
    val look = LocalShadeLook.current
    val place = remember(id) { TilePlace(id.name, TileSize.Small) }
    val face = model.faces[place.id] ?: TileFace()
    val on = face.on && !face.missing
    val fill by androidx.compose.animation.animateColorAsState(if (on) connectionColour(id) else look.ink.copy(alpha = 0.16f), label = "connection")
    Box(
        modifier.pressable(
            tileLabel(place, model), enabled = enabled, role = Role.Switch, state = face.detail ?: if (on) "On" else "Off", shrink = 0.88f,
            onHold = onHold ?: { actions.haptic(ShadeHaptic.Long); actions.holdTile(place) },
        ) { actions.haptic(if (on) ShadeHaptic.Off else ShadeHaptic.On); actions.tapTile(place) }.drawBehind { drawCircle(fill) },
        contentAlignment = Alignment.Center,
    ) { TileGlyph(place, model, on, (if (on) Color.White else look.ink).copy(alpha = if (face.missing) 0.4f else 1f), 26.dp) }
}

/** Four connections in a square, or eight across; held anywhere, it opens them out with their names. */
@Composable
private fun ConnectionsPiece(model: ShadeModel, actions: ShadeActions, modifier: Modifier, on: Boolean, band: Boolean) {
    val look = LocalShadeLook.current
    val open = { actions.haptic(ShadeHaptic.Long); model.sheet = ShadeSheet.Connections }
    Column(
        modifier.pressable("Connections", enabled = on, shrink = 0.97f, onHold = open, onTap = open).shadeSurface(look, Surface.Card, DUO_CORNER, look.card).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        DuoLayout.Connections.take(if (band) 8 else 4).chunked(if (band) 4 else 2).forEach { row ->
            Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.SpaceBetween) {
                row.forEach { Connection(it, model, actions, Modifier.fillMaxHeight().aspectRatio(1f), on, onHold = open) }
            }
        }
    }
}

/** Every connection with its name and how it stands. */
@Composable
internal fun Connections(model: ShadeModel, actions: ShadeActions, columns: Int = 2) {
    val look = LocalShadeLook.current
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        DuoLayout.Connections.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { id ->
                    val face = model.faces[id.name] ?: TileFace()
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Connection(id, model, actions, Modifier.size(56.dp))
                        Gap(11.dp)
                        Column {
                            Words(tileLabel(TilePlace(id.name, TileSize.Small), model), size = 14.sp, weight = FontWeight.SemiBold, lines = 2, lineHeight = 17.sp)
                            Words(face.detail ?: if (face.missing) "Not on this phone" else if (face.on) "On" else "Off", size = 12.5.sp, color = look.inkSoft)
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The song and its buttons in a square, or with its seek bar all the way across. */
@Composable
private fun PlayerPiece(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, modifier: Modifier, on: Boolean, band: Boolean, toMusic: () -> Unit) {
    val look = LocalShadeLook.current
    val face = model.player
    val ink = plainInk(look)
    val hold = { actions.haptic(ShadeHaptic.Long); toMusic() }
    val card = modifier.pressable(if (face == null) "Music" else "${face.title}, ${face.artist}", enabled = on, shrink = 0.97f, onHold = hold, onTap = toMusic)
        .shadeSurface(look, Surface.Card, DUO_CORNER, look.card)
    if (face == null) return Column(card, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.MusicNote, null, tint = look.inkSoft, modifier = Modifier.size(30.dp))
        Spacer(Modifier.height(8.dp))
        Words("Nothing playing", size = 14.sp, weight = FontWeight.SemiBold, color = look.inkSoft)
    }
    if (band) return Row(card.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(24.dp))) { slots.cover(Modifier.fillMaxSize()) }
        Column(Modifier.weight(1f).padding(start = 16.dp)) {
            Words(face.title, size = 16.sp, weight = FontWeight.SemiBold)
            Words(face.artist, size = 13.5.sp, weight = FontWeight.Normal, color = look.inkSoft)
            SeekBar(face, model, actions, slots, ink, Modifier.fillMaxWidth())
            Buttons(face, actions, ink, on)
        }
    }
    Column(card.padding(start = 16.dp, end = 16.dp, top = 15.dp, bottom = 9.dp)) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.fillMaxHeight().aspectRatio(1f).clip(RoundedCornerShape(14.dp))) { slots.cover(Modifier.fillMaxSize()) }
            Spacer(Modifier.weight(1f))
            Box(Modifier.align(Alignment.Top)) { PlainButton(Icons.Rounded.Speaker, "Choose where the sound plays", look.inkSoft, 34.dp, 20.dp) { if (on) { actions.haptic(ShadeHaptic.Tap); actions.outputs() } } }
        }
        Spacer(Modifier.height(9.dp))
        Words(face.title, size = 14.5.sp, weight = FontWeight.SemiBold)
        Words(face.artist, size = 12.5.sp, weight = FontWeight.Normal, color = look.inkSoft)
        Buttons(face, actions, ink, on)
    }
}

internal fun plainInk(look: ShadeLook) = PlayerInk(look.ink, look.inkSoft, look.accent, look.onAccent, look.ink.copy(alpha = 0.22f))

@Composable
private fun Buttons(face: PlayerFace, actions: ShadeActions, ink: PlayerInk, on: Boolean) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        PlainButton(Icons.Rounded.SkipPrevious, "Previous song", ink.ink, 42.dp, 28.dp) { if (on) { actions.haptic(ShadeHaptic.Tap); actions.previous() } }
        PlainButton(if (face.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (face.playing) "Pause" else "Play", ink.ink, 42.dp, 36.dp) {
            if (on) { actions.haptic(if (face.playing) ShadeHaptic.Off else ShadeHaptic.On); actions.playPause() }
        }
        PlainButton(Icons.Rounded.SkipNext, "Next song", ink.ink, 42.dp, 28.dp) { if (on) { actions.haptic(ShadeHaptic.Tap); actions.next() } }
    }
}

/** The line being sung and the ones around it, on its own piece of glass. */
@Composable
private fun LyricsPiece(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, modifier: Modifier, on: Boolean, band: Boolean, toMusic: () -> Unit) {
    val look = LocalShadeLook.current
    val face = model.player
    Box(
        modifier.pressable("Lyrics", enabled = on, shrink = 0.98f, onHold = { actions.haptic(ShadeHaptic.Long); toMusic() }, onTap = actions::openLyrics)
            .shadeSurface(look, Surface.Card, DUO_CORNER, look.card).padding(horizontal = 18.dp, vertical = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (face?.hasLyrics == true) slots.lyrics(Modifier.fillMaxSize(), (if (band) 0.72f else 0.5f) * model.tune.lyrics / 100f, false)
        else Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lyrics, null, tint = look.inkSoft, modifier = Modifier.size(24.dp))
            Gap(12.dp)
            Words(if (face == null) "Lyrics show here while a song plays" else "No lyrics for this song", size = 14.sp, color = look.inkSoft, lines = 3)
        }
    }
}

/** A tall slider that fills from the bottom; like [FatSlider], it moves by as much as the finger does. */
@Composable
internal fun TallSlider(
    value: Float, label: String, glyph: (Float) -> ImageVector, onChange: (Float, Boolean) -> Unit, modifier: Modifier, enabled: Boolean = true,
    haptic: (ShadeHaptic) -> Unit = {}, corner: Dp = 80.dp, onHold: (() -> Unit)? = null,
) {
    val look = LocalShadeLook.current
    var held by remember { mutableStateOf<Float?>(null) }
    val shown by animateFloatAsState(held ?: value, if (held != null) spring(stiffness = 3000f) else spring(stiffness = 300f), label = "slider")
    val change by rememberUpdatedState(onChange)
    val current by rememberUpdatedState(value)
    val grown by animateDpAsState(if (held != null) 3.dp else 0.dp, spring(dampingRatio = 0.6f), label = "grown")
    Box(
        modifier.pressable(label, enabled = enabled, shrink = 0.98f, onHold = onHold, onTap = {}).semantics {
            contentDescription = label
            progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
            setProgress { change(it.coerceIn(0f, 1f), true); true }
            if (onHold != null) onLongClick { onHold(); true }
        }.drawBehind { if (grown > 0.dp) drawRoundRect(look.ink.copy(alpha = 0.10f), Offset(-grown.toPx(), -grown.toPx()), Size(size.width + 2 * grown.toPx(), size.height + 2 * grown.toPx()), androidx.compose.ui.geometry.CornerRadius(size.width)) },
    ) {
        Box(
            Modifier.fillMaxSize().shadeSurface(look, Surface.Track, corner, look.track).clip(RoundedCornerShape(corner)).drawBehind {
                val h = size.height * shown.coerceIn(0f, 1f)
                if (h > 0f) drawRect(look.fill, Offset(0f, size.height - h), Size(size.width, h))
            }.then(
                if (!enabled) Modifier else Modifier.pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = current
                        var last = start
                        val dragged = awaitVerticalTouchSlopOrCancellation(down.id) { drag, _ -> drag.consume() } ?: return@awaitEachGesture
                        val from = dragged.position.y
                        held = start
                        haptic(ShadeHaptic.Tick)
                        fun to(y: Float) {
                            val next = (start + (from - y) / size.height).coerceIn(0f, 1f)
                            if (next == last) return
                            if (next == 0f || next == 1f) haptic(ShadeHaptic.Edge)
                            last = next
                            held = next
                            change(next, false)
                        }
                        val lifted = verticalDrag(dragged.id) { move -> move.consume(); to(move.position.y) }
                        // Where it left counts too, as in FatSlider.
                        if (lifted) currentEvent.changes.firstOrNull { it.id == dragged.id }?.let { to(it.position.y) }
                        change(last, true)
                        held = null
                    }
                },
            ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val under by androidx.compose.animation.animateColorAsState(if (shown > 0.22f) look.fillInk else look.tileOffInk, label = "glyph")
            Icon(glyph(shown), null, tint = under, modifier = Modifier.padding(bottom = 22.dp).size(28.dp))
        }
    }
}

/** Held open from the grid: the brightness large, with what else changes the screen's light under it. */
@Composable
internal fun BrightnessSheet(model: ShadeModel, actions: ShadeActions) {
    val look = LocalShadeLook.current
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        TallSlider(model.brightness, "Brightness", ::sun, actions::brightness, Modifier.size(112.dp, 260.dp), haptic = actions::haptic, corner = DUO_CORNER)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            @Composable fun Choice(id: TileId) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val place = TilePlace(id.name, TileSize.Small)
                Tile(place, model, actions, Modifier.size(62.dp), names = false, corner = 80.dp)
                Spacer(Modifier.height(6.dp))
                Words(tileLabel(place, model), size = 12.sp, color = look.inkSoft)
            }
            Choice(TileId.DarkTheme)
            Choice(TileId.NightLight)
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                RoundButton(Icons.Rounded.BrightnessAuto, if (model.autoBrightness) "Adaptive brightness on" else "Adaptive brightness off", size = 62.dp, glyph = 26.dp, on = model.autoBrightness, onClick = actions::toggleAutoBrightness)
                Spacer(Modifier.height(6.dp))
                Words("Adaptive", size = 12.sp, color = look.inkSoft)
            }
        }
    }
}

/** The song on a page of its own: its cover, the lyrics with room around them, and every button. */
@Composable
private fun MusicPage(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, modifier: Modifier, wide: Boolean) {
    val look = LocalShadeLook.current
    val face = model.player ?: return Box(modifier, contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Words("Nothing playing", size = 20.sp, weight = FontWeight.SemiBold)
            Pill("Open Spicy Lyrics") { actions.openLyrics() }
        }
    }
    val ink = plainInk(look)
    val big = model.tune.lyrics / 100f
    @Composable fun Words(m: Modifier) = Box(m.pressable("Open the lyrics", shrink = 0.985f, onTap = actions::openLyrics), contentAlignment = Alignment.Center) {
        if (face.hasLyrics) slots.lyrics(Modifier.fillMaxSize(), 0.92f * big, true)
        else Box(Modifier.fillMaxHeight(0.9f).aspectRatio(1f, matchHeightConstraintsFirst = true).clip(RoundedCornerShape(26.dp))) { slots.cover(Modifier.fillMaxSize()) }
    }
    @Composable fun Rest() {
        SeekRow(face, model, actions, slots, ink)
        Controls(face, model, actions, ink, sizes = false)
        FatSlider(model.volume, "Media volume", ::speaker, actions::volume, Modifier.padding(top = 10.dp), height = 44.dp, haptic = actions::haptic)
    }
    @Composable fun Name() = Row(verticalAlignment = Alignment.CenterVertically) {
        if (face.hasLyrics) Cover(face, model, actions, slots, 60.dp, 14.dp)
        SongName(face, model, actions, ink, Modifier.weight(1f))
        QueueButton(model, actions, ink)
        OutputChip(face, actions, ink)
    }
    val card = modifier.shadeSurface(look, Surface.Card, DUO_CORNER, look.card).padding(20.dp)
    if (wide) Row(card, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Name(); Spacer(Modifier.weight(1f)); Rest() }
        Spacer(Modifier.width(20.dp))
        Words(Modifier.weight(1f).fillMaxHeight())
    } else Column(card) {
        Name()
        Words(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp))
        Rest()
    }
}
