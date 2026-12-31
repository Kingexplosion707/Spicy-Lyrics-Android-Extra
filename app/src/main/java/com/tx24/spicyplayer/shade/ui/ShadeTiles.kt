package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.tx24.spicyplayer.shade.tiles.TileCell
import com.tx24.spicyplayer.shade.tiles.TileFace
import com.tx24.spicyplayer.shade.tiles.TileGroup
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.DuoPiece
import com.tx24.spicyplayer.shade.tiles.TileLayout
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.tiles.TileSize
import com.tx24.spicyplayer.shade.tiles.packTiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.hypot

/**
 * The tiles on their grid; while [ShadeModel.editing] they're dragged about, resized and taken off.
 * [places] and [onSave] are whose they are, [square] makes a small one as tall as it's wide, and
 * [each] draws one.
 */
@Composable
internal fun TileGrid(
    model: ShadeModel, actions: ShadeActions, modifier: Modifier = Modifier,
    places: List<TilePlace> = model.tiles, onSave: (List<TilePlace>) -> Unit = actions::saveTiles,
    columns: Int = model.columns, rows: Int = model.tune.tileRows, square: Boolean = false, gap: Dp = LocalShadeLook.current.gap,
    each: @Composable (TilePlace, Modifier, Boolean) -> Unit = { place, m, on -> Tile(place, model, actions, m, enabled = on) },
) {
    val look = LocalShadeLook.current
    // While editing, the order here is the one being dragged about; saved with every drop.
    var tiles by remember(places) { mutableStateOf(places) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var drag by remember { mutableStateOf(Offset.Zero) }
    val map = remember { GridMap() }
    val scope = rememberCoroutineScope()
    val glides = remember { HashMap<String, Glide>() }
    val tall = model.tune.tileHeight.dp
    fun save(next: List<TilePlace>) { tiles = next; onSave(next) }

    // Only the first rows until the rest are asked for; every one of them while editing.
    val shown = if (rows == 0 || model.editing || model.allTiles) tiles else remember(tiles, rows, columns) { firstRows(tiles, columns, rows) }
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
    Layout(
        modifier = Modifier.fillMaxWidth(),
        content = {
            shown.forEach { place ->
                key(place.id) {
                    val lifted = dragged == place.id
                    TileSlot(
                        place, model, actions, lifted,
                        modifier = Modifier.zIndex(if (lifted) 1f else 0f),
                        dragBy = { if (lifted) drag else Offset.Zero },
                        editing = model.editing,
                        each = each,
                        onRemove = { save(tiles - place) },
                        onResize = { save(tiles.map { if (it.id == place.id) it.copy(size = TileLayout.nextSize(it)) else it }) },
                        dragModifier = if (!model.editing) Modifier else Modifier.pointerInput(place.id) {
                            detectDragGestures(
                                onDragStart = { dragged = place.id; drag = Offset.Zero; actions.haptic(ShadeHaptic.Long) },
                                onDragEnd = { dragged = null; drag = Offset.Zero; onSave(tiles) },
                                onDragCancel = { dragged = null; drag = Offset.Zero; tiles = places },
                            ) { change, by ->
                                change.consume()
                                drag += by
                                val at = (map.centres[place.id] ?: return@detectDragGestures) + drag
                                val over = map.centres.filterKeys { it != place.id }.minByOrNull { (_, c) -> hypot(c.x - at.x, c.y - at.y) } ?: return@detectDragGestures
                                val reach = map.height * 0.55f
                                if (hypot(over.value.x - at.x, over.value.y - at.y) < reach) {
                                    val from = tiles.indexOfFirst { it.id == place.id }
                                    val to = tiles.indexOfFirst { it.id == over.key }
                                    if (from >= 0 && to >= 0 && from != to) {
                                        val was = map.centres.getValue(place.id)
                                        tiles = tiles.toMutableList().apply { add(to, removeAt(from)) }
                                        // It stays under the finger: its home moved, so the drag is measured from there.
                                        val now = map.middle(packTiles(tiles.map { it.size }, columns)[to])
                                        drag += was - now
                                        map.centres[place.id] = now
                                        actions.haptic(ShadeHaptic.Tick)
                                    }
                                }
                            }
                        },
                    )
                }
            }
        },
    ) { measurables, constraints ->
        val gap = gap.roundToPx()
        val cell = (constraints.maxWidth - gap * (columns - 1)) / columns
        val height = if (square) cell else tall.roundToPx()
        val cells = packTiles(shown.map { it.size }, columns)
        map.cell = cell; map.height = height; map.gap = gap
        val placeables = measurables.mapIndexed { i, m ->
            val c = cells[i]
            m.measure(Constraints.fixed(cell * c.width + gap * (c.width - 1), height * c.height + gap * (c.height - 1)))
        }
        val rows = cells.maxOfOrNull { it.row + it.height } ?: 0
        layout(constraints.maxWidth, (rows * height + (rows - 1).coerceAtLeast(0) * gap)) {
            map.centres.keys.retainAll(shown.map { it.id }.toSet())
            placeables.forEachIndexed { i, p ->
                val c = cells[i]
                val id = shown[i].id
                val at = IntOffset(c.column * (cell + gap), c.row * (height + gap))
                map.centres[id] = map.middle(c)
                val glide = glides.getOrPut(id) { Glide(scope) }
                glide.to(at, still = dragged == id || !model.editing)
                p.placeWithLayer(at) { translationX = glide.offset.x; translationY = glide.offset.y }
            }
        }
    }
    if (rows > 0 && !model.editing && (model.allTiles || shown.size < tiles.size)) Box(
        Modifier.pressable(if (model.allTiles) "Fewer tiles" else "More tiles", onTap = { actions.haptic(ShadeHaptic.Tick); model.allTiles = !model.allTiles }).fillMaxWidth().height(30.dp),
        contentAlignment = Alignment.Center,
    ) { Glyph(if (model.allTiles) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, look.inkSoft, 24.dp) }
    }
}

/** The tiles that fit whole in the first [rows]. */
internal fun firstRows(tiles: List<TilePlace>, columns: Int, rows: Int): List<TilePlace> {
    val cells = packTiles(tiles.map { it.size }, columns)
    return tiles.filterIndexed { i, _ -> cells[i].row + cells[i].height <= rows }
}

/** Where each tile's middle is, and the grid's own sizes: written as it's laid out, read by the drag. Not state. */
private class GridMap {
    val centres = HashMap<String, Offset>()
    var cell = 0
    var height = 0
    var gap = 0

    fun middle(c: TileCell) = Offset(
        c.column * (cell + gap) + (cell * c.width + gap * (c.width - 1)) / 2f,
        c.row * (height + gap) + (height * c.height + gap * (c.height - 1)) / 2f,
    )
}

/** Moves smoothly to wherever the grid puts it next, instead of jumping there. */
private class Glide(private val scope: CoroutineScope) {
    private var at: IntOffset? = null
    private val behind = Animatable(Offset.Zero, Offset.VectorConverter)
    val offset: Offset get() = behind.value

    fun to(place: IntOffset, still: Boolean) {
        val was = at
        at = place
        if (was == null || was == place || still) return
        val gapNow = Offset((was.x - place.x).toFloat(), (was.y - place.y).toFloat()) + behind.value
        scope.launch {
            behind.snapTo(gapNow)
            behind.animateTo(Offset.Zero, spring(dampingRatio = 0.78f, stiffness = 420f))
        }
    }
}

/** A tile in its place; while editing, with its two handles and lifted under the finger. */
@Composable
private fun TileSlot(
    place: TilePlace, model: ShadeModel, actions: ShadeActions, lifted: Boolean, modifier: Modifier,
    dragBy: () -> Offset, editing: Boolean, each: @Composable (TilePlace, Modifier, Boolean) -> Unit, onRemove: () -> Unit, onResize: () -> Unit, dragModifier: Modifier,
) {
    val look = LocalShadeLook.current
    Box(
        modifier
            .graphicsLayer {
                val by = dragBy()
                translationX = by.x
                translationY = by.y
                val s = if (lifted) 1.06f else 1f
                scaleX = s; scaleY = s
                alpha = if (lifted) 0.92f else 1f
            },
    ) {
        each(place, Modifier.fillMaxSize(), !editing)
        if (editing) {
            Box(Modifier.fillMaxSize().then(dragModifier))
            Badge(Icons.Rounded.Remove, "Remove ${tileLabel(place, model)}", Modifier.align(Alignment.TopStart).offset((-6).dp, (-6).dp), look, onRemove)
            if (TileLayout.nextSize(place) != place.size) Badge(Icons.Rounded.OpenInFull, "Resize ${tileLabel(place, model)}", Modifier.align(Alignment.BottomEnd).offset(6.dp, 6.dp), look, onResize)
        }
    }
}

@Composable
private fun Badge(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, modifier: Modifier, look: ShadeLook, onClick: () -> Unit) {
    Box(modifier.pressable(label, onTap = onClick).size(30.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(24.dp).drawBehind {
                drawCircle(if (look.dark) Color(0xFFF4F5F7) else Color(0xFF1C1E22))
            },
            contentAlignment = Alignment.Center,
        ) { Glyph(icon, if (look.dark) Color(0xFF1C1E22) else Color.White, 14.dp) }
    }
}

internal fun tileLabel(place: TilePlace, model: ShadeModel): String =
    model.faces[place.id]?.label ?: place.own?.label ?: DuoPiece.of(place.id)?.label ?: model.foreignTiles[place.id]?.label ?: "Tile"

/** One tile: its glyph, and with room its name and what it's doing. Its shape and colour change as it's switched. */
@Composable
internal fun Tile(
    place: TilePlace, model: ShadeModel, actions: ShadeActions, modifier: Modifier = Modifier, enabled: Boolean = true,
    names: Boolean = model.tileLabels, corner: Dp? = null,
) {
    val look = LocalShadeLook.current
    val face = model.faces[place.id] ?: TileFace()
    val on = face.on && !face.missing
    val icon = model.tune.tileIcon / 100f
    val kind = if (look.byKind) kindColour(place.own?.group ?: TileGroup.Apps, look.dark) else null
    val lit = kind?.first ?: look.tileOn
    val fill by animateColorAsState(if (on) lit else look.tileOff, spring(stiffness = Spring.StiffnessMediumLow), label = "tile")
    val ink by animateColorAsState((if (on) kind?.second ?: look.tileOnInk else look.tileOffInk).copy(alpha = if (face.missing) 0.4f else 1f), label = "tileInk")
    val radius by animateDpAsState(corner ?: if (on) look.tileRadiusOn else look.tileRadius, spring(dampingRatio = 0.6f, stiffness = 350f), label = "tileShape")
    val label = tileLabel(place, model)
    val box = modifier.pressable(
        label, enabled = enabled, role = Role.Switch, state = face.detail ?: if (on) "On" else "Off",
        onHold = { actions.haptic(ShadeHaptic.Long); actions.holdTile(place) },
        onTap = { actions.haptic(if (on) ShadeHaptic.Off else ShadeHaptic.On); actions.tapTile(place) },
    ).shadeSurface(look, if (on) Surface.TileOn else Surface.Tile, radius, fill, glow = if (on) lit else null)
    when (place.size) {
        TileSize.Small -> Column(box, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            TileGlyph(place, model, on, ink, 24.dp * icon)
            if (names) {
                Spacer(Modifier.height(4.dp))
                Words(shortLabel(label), Modifier.padding(horizontal = 4.dp), size = 10.5.sp, weight = FontWeight.Medium, color = ink.copy(alpha = ink.alpha * 0.86f))
            }
        }
        TileSize.Wide -> Row(box.padding(start = 16.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            TileGlyph(place, model, on, ink, 26.dp * icon)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Words(label, size = 14.sp, weight = FontWeight.SemiBold, color = ink, lines = if (corner == null) 1 else 2, lineHeight = 17.sp)
                if (model.tune.tileDetail) Words(face.detail ?: if (on) "On" else "Off", size = 12.sp, weight = FontWeight.Normal, color = ink.copy(alpha = ink.alpha * 0.75f))
            }
        }
        else -> Column(box.padding(16.dp)) {
            TileGlyph(place, model, on, ink, 32.dp * icon)
            Spacer(Modifier.weight(1f))
            Words(label, size = 16.sp, weight = FontWeight.SemiBold, color = ink, lines = 2)
            if (model.tune.tileDetail) Words(face.detail ?: if (on) "On" else "Off", size = 13.sp, weight = FontWeight.Normal, color = ink.copy(alpha = ink.alpha * 0.75f), lines = 2)
        }
    }
}

/** Names that are too long for one square, cut to a word that still says it. */
private fun shortLabel(label: String): String = when (label) {
    "Do Not Disturb" -> "DND"
    "Airplane mode" -> "Airplane"
    "Battery Saver" -> "Saver"
    "Lyrics overlay" -> "Overlay"
    "Always-on lyrics" -> "Always-on"
    "Motion lyrics" -> "Motion"
    "Music haptics" -> "Haptics"
    "Edge visualizer" -> "Edge light"
    "Colour inversion" -> "Invert"
    "Colour correction" -> "Colours"
    "Screen timeout" -> "Timeout"
    "Screen record" -> "Record"
    "Scan QR code" -> "Scan QR"
    "Camera access" -> "Camera"
    "Home controls" -> "Home"
    "Phone's panel" -> "Panel"
    "Auto brightness" -> "Auto light"
    "Always-on display" -> "AOD"
    "Lyrics notification" -> "Live line"
    "Listening stats" -> "Stats"
    else -> label
}

@Composable
internal fun TileGlyph(place: TilePlace, model: ShadeModel, on: Boolean, ink: Color, size: Dp) {
    val own = place.own
    val foreign = model.foreignTiles[place.id]?.icon
    when {
        own != null -> Glyph(own.icon(on), ink, size)
        // An app keeps its own icon, colours and all.
        foreign != null && place.app != null -> Image(foreign, null, alpha = ink.alpha, modifier = Modifier.size(size * 1.25f))
        foreign != null -> Image(foreign, null, colorFilter = ColorFilter.tint(ink), modifier = Modifier.size(size))
        else -> Glyph(Icons.Rounded.Apps, ink, size)
    }
}

/** Under the grid while editing: every tile that isn't on it, by kind; a tap adds it. */
@Composable
internal fun TileStore(
    model: ShadeModel, actions: ShadeActions, places: List<TilePlace> = model.tiles, onSave: (List<TilePlace>) -> Unit = actions::saveTiles,
    columns: Int = model.columns, pieces: List<DuoPiece> = emptyList(), round: Boolean = false,
) {
    val look = LocalShadeLook.current
    LaunchedEffect(Unit) { actions.loadStore() }
    val used = places.map { it.id }.toSet()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Words("Drag to move, tap the corner to resize. Tap one below to add it.", color = look.inkSoft, size = 13.sp, lines = 2)
        val left = pieces.filter { it.place.id !in used }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Any app", icon = Icons.Rounded.Apps) { actions.haptic(ShadeHaptic.Tap); model.sheet = ShadeSheet.Apps }
            left.forEach { piece -> Pill(piece.label, icon = Icons.Rounded.Add) { actions.haptic(ShadeHaptic.On); onSave(places + piece.place) } }
        }
        TileGroup.entries.forEach { group ->
            val own = TileId.entries.filter { it.group == group && it.name !in used }.map { TilePlace(it.name, TileSize.Small) }
            val foreign = if (group == TileGroup.Apps) model.foreignTiles.values.filter { it.id.startsWith(TilePlace.FOREIGN) && it.id !in used }.sortedBy { it.label }.map { TilePlace(it.id, TileSize.Small) } else emptyList()
            val all = own + foreign
            if (all.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Words(group.label, color = look.inkSoft, size = 13.sp, weight = FontWeight.SemiBold)
                    all.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(look.gap)) {
                            row.forEach { place ->
                                Box(Modifier.weight(1f).height(model.tune.tileHeight.dp)) {
                                    val label = tileLabel(place, model)
                                    Column(
                                        Modifier.fillMaxSize().pressable("Add $label") { actions.haptic(ShadeHaptic.On); onSave(places + place) }
                                            .shadeSurface(look, Surface.Tile, if (round) 26.dp else look.tileRadius, look.tileOff),
                                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                                    ) {
                                        TileGlyph(place, model, true, look.tileOffInk, 22.dp)
                                        Spacer(Modifier.height(4.dp))
                                        Words(shortLabel(label), Modifier.padding(horizontal = 4.dp), size = 10.5.sp, color = look.tileOffInk.copy(alpha = 0.86f))
                                    }
                                    Badge(Icons.Rounded.Add, "Add $label", Modifier.align(Alignment.TopEnd).offset(4.dp, (-4).dp), look) {
                                        actions.haptic(ShadeHaptic.On); onSave(places + place)
                                    }
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
}
