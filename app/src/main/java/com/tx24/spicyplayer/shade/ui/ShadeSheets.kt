package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RingVolume
import androidx.compose.material.icons.rounded.Search
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.tiles.TileSize

/** The card that opens over the panel for one thing: all the volumes, a timer, the queue. */
@Composable
internal fun SheetCard(sheet: ShadeSheet, model: ShadeModel, actions: ShadeActions, modifier: Modifier = Modifier) {
    val look = LocalShadeLook.current
    // Glass over glass reads badly, so a sheet's own card is nearly solid.
    val color = look.solidCard.copy(alpha = if (look.glass) 0.90f else 0.98f)
    Column(
        modifier.fillMaxWidth().shadeSurface(look, Surface.Card, look.cardRadius, color)
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Words(sheet.title, Modifier.weight(1f), size = 18.sp, weight = FontWeight.SemiBold)
            RoundButton(Icons.Rounded.Close, "Close", size = 34.dp, glyph = 18.dp) { model.sheet = null }
        }
        when (sheet) {
            ShadeSheet.Connections -> Connections(model, actions)
            ShadeSheet.Brightness -> BrightnessSheet(model, actions)
            ShadeSheet.Volume -> {
                // Which there are, not how loud: that changes with every move of a finger.
                val all by remember { derivedStateOf { model.volumes.map { it.id to it.label } } }
                all.forEach { (id, label) ->
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Words(label, color = look.inkSoft, size = 13.sp)
                        FatSlider({ model.volumeOf(id) }, label, { volumeIcon(id) }, { level, _ -> actions.volumeOf(id, level) }, height = 46.dp, haptic = actions::haptic)
                    }
                }
                Pill("Choose where the sound plays") { actions.outputs() }
            }
            ShadeSheet.Flashlight -> {
                var level by remember { mutableStateOf(model.flashlight) }
                FatSlider({ level }, "Flashlight brightness", { Icons.Rounded.FlashlightOn }, { l, _ -> level = l; actions.flashlightStrength(l) }, haptic = actions::haptic)
                Words("Hold the tile to come back here.", color = look.inkSoft, size = 13.sp)
            }
            ShadeSheet.Timer -> Minutes(listOf(1, 3, 5, 10, 15, 20, 30, 45, 60), actions) { actions.startTimer(it); model.sheet = null }
            ShadeSheet.KeepAwake -> {
                Words("Keeps the screen on, then goes back to your own setting.", color = look.inkSoft, size = 13.sp, lines = 2)
                Minutes(listOf(5, 10, 30, 60, 120), actions, zero = "Until I stop it") { actions.keepAwake(it); model.sheet = null }
            }
            ShadeSheet.SleepTimer -> {
                Words("The music fades out when it ends.", color = look.inkSoft, size = 13.sp)
                Minutes(listOf(5, 10, 15, 30, 45, 60, 90, 120), actions, zero = "This song") { actions.sleepTimer(it); model.sheet = null }
            }
            ShadeSheet.Queue -> Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (model.queue.isEmpty()) Words("This player doesn't say what's next.", color = look.inkSoft, size = 14.sp)
                model.queue.forEach { song ->
                    Column(Modifier.fillMaxWidth().pressable("Play ${song.title}", shrink = 0.98f) { actions.playFromQueue(song); model.sheet = null }.padding(vertical = 9.dp)) {
                        Words(song.title, size = 15.sp, weight = FontWeight.SemiBold)
                        Words(song.artist, size = 13.sp, color = look.inkSoft)
                    }
                }
            }
            ShadeSheet.Power -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BigChoice(Icons.Rounded.Lock, "Lock", Modifier.weight(1f)) { model.sheet = null; actions.lock() }
                BigChoice(Icons.Rounded.PowerSettingsNew, "Power menu", Modifier.weight(1f)) { model.sheet = null; actions.power() }
            }
            ShadeSheet.Apps -> Apps(model, actions)
        }
    }
}

private val ShadeSheet.title: String get() = when (this) {
    ShadeSheet.Connections -> "Connections"
    ShadeSheet.Brightness -> "Brightness"
    ShadeSheet.Volume -> "Volume"
    ShadeSheet.Flashlight -> "Flashlight"
    ShadeSheet.Timer -> "Start a timer"
    ShadeSheet.KeepAwake -> "Keep the screen on"
    ShadeSheet.SleepTimer -> "Stop the music in"
    ShadeSheet.Queue -> "Up next"
    ShadeSheet.Power -> "Power"
    ShadeSheet.Apps -> "Add an app"
}

/** By `AudioManager.STREAM_*`. */
internal fun volumeIcon(stream: Int): ImageVector = when (stream) {
    0 -> Icons.Rounded.Call
    2 -> Icons.Rounded.RingVolume
    4 -> Icons.Rounded.Alarm
    5 -> Icons.Rounded.Notifications
    else -> Icons.Rounded.MusicNote
}

@Composable
private fun Minutes(choices: List<Int>, actions: ShadeActions, zero: String? = null, onPick: (Int) -> Unit) {
    val all = choices.map { it to if (it < 60) "$it min" else if (it % 60 == 0) "${it / 60} h" else "${it / 60} h ${it % 60}" } +
        listOfNotNull(zero?.let { 0 to it })
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        all.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { (minutes, words) ->
                    val look = LocalShadeLook.current
                    Box(
                        Modifier.weight(1f).pressable(words) { actions.haptic(ShadeHaptic.On); onPick(minutes) }
                            .shadeSurface(look, Surface.Tile, 20.dp, look.tileOff).padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { Words(words, size = 14.sp, weight = FontWeight.SemiBold, color = look.tileOffInk) }
                }
                repeat(3 - row.size) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** Every app on the phone; a tap puts one on the grid, another takes it off. */
@Composable
private fun Apps(model: ShadeModel, actions: ShadeActions) {
    val look = LocalShadeLook.current
    LaunchedEffect(Unit) { actions.loadApps() }
    val apps = model.apps ?: return Words("Looking for them", color = look.inkSoft, size = 14.sp)
    var search by remember { mutableStateOf<String?>(null) }
    val found = remember(apps, search) { search?.trim().let { s -> if (s.isNullOrEmpty()) apps else apps.filter { it.label.contains(s, ignoreCase = true) } } }
    val keys = LocalSoftwareKeyboardController.current
    search?.let { typed -> TypeBox(typed, "An app's name", actions, ImeAction.Search, { keys?.hide() }) { search = it } }
        ?: Pill("Search", icon = Icons.Rounded.Search) { actions.haptic(ShadeHaptic.Tap); search = "" }
    val places = if (model.duo) model.duoTiles else model.tiles
    // As tall whatever is found, so nothing moves while typing.
    LazyVerticalGrid(GridCells.Adaptive(74.dp), Modifier.height(400.dp)) {
        items(found, key = { it.id }) { app ->
            val on = places.any { it.id == app.id }
            val icon by produceState<ImageBitmap?>(null, app.id) { value = actions.appIcon(app.id.removePrefix(TilePlace.LAUNCH)) }
            Column(
                Modifier.pressable(app.label, role = Role.Switch, state = if (on) "On the grid" else "Not on the grid") {
                    actions.haptic(if (on) ShadeHaptic.Off else ShadeHaptic.On)
                    val now = if (on) places.filter { it.id != app.id } else places + TilePlace(app.id, TileSize.Small)
                    if (model.duo) actions.saveDuo(now) else actions.saveTiles(now)
                }.padding(vertical = 9.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(Modifier.size(46.dp)) {
                    icon?.let { Image(it, null, Modifier.fillMaxSize()) }
                    if (on) Box(Modifier.align(Alignment.BottomEnd).size(20.dp).drawBehind { drawCircle(look.accent) }, contentAlignment = Alignment.Center) { Glyph(Icons.Rounded.Check, look.onAccent, 14.dp) }
                }
                Words(app.label, size = 11.sp, color = look.inkSoft)
            }
        }
    }
}

@Composable
private fun BigChoice(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val look = LocalShadeLook.current
    Column(
        modifier.pressable(label, onTap = onClick).shadeSurface(look, Surface.Tile, look.tileRadius, look.tileOff).padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Glyph(icon, look.tileOffInk, 28.dp)
        Words(label, size = 14.sp, weight = FontWeight.SemiBold, color = look.tileOffInk)
    }
}
