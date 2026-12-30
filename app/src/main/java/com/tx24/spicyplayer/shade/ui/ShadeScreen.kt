package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.shade.NoteBit
import com.tx24.spicyplayer.shade.QuietNotes
import com.tx24.spicyplayer.shade.ShadeLayout
import com.tx24.spicyplayer.shade.ShadeMotion
import com.tx24.spicyplayer.shade.ShadePart
import com.tx24.spicyplayer.shade.notes.NoteKind
import kotlin.math.abs

/** How far the panel is pulled open, and how a finger on the panel itself closes it again. */
interface ShadePull {
    /** 0 closed, 1 open, a little past 1 while it's being overpulled. Read while drawing. */
    val progress: Float
    /** Where the pull began across the screen, 0 to 1: Bloom grows from there. */
    val from: Float get() = 0.5f
    /** The finger on the panel moved up by [px]; true when it was used to close it. */
    fun drag(px: Float): Boolean = false
    fun release(velocity: Float): Boolean = false
}

/** The whole control centre: everything in it is drawn from [model], and every press goes to [actions]. */
@Composable
fun ShadeScreen(
    model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull,
    insets: ShadeInsets = ShadeInsets(), modifier: Modifier = Modifier,
) {
    val look = model.look ?: return
    CompositionLocalProvider(LocalShadeLook provides look) {
        Box(
            modifier.fillMaxSize()
                // Sees every finger without taking any, so nothing dragged is ever left half way.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val up = awaitPointerEvent(PointerEventPass.Final).changes.none { it.pressed }
                            actions.touched()
                            if (up) actions.fingersLeft()
                        }
                    }
                }
                .pointerInput(Unit) {
                    var landed = Offset.Zero
                    detectTapGestures(
                        onPress = { landed = it },
                        onLongPress = { if (model.duo && model.page == ShadePage.Controls && model.sheet == null && !model.editing) { actions.haptic(ShadeHaptic.Long); model.editing = true } },
                    ) { if ((it - landed).getDistance() >= FAR * viewConfiguration.touchSlop) Unit else if (model.sheet != null) model.sheet = null else if (model.duo && model.editing) model.editing = false else if (model.tune.closeOnTap) actions.close() }
                },
        ) {
            if (model.duo) Duo(model, actions, slots, pull, insets) else One(model, actions, slots, pull, insets)
            // Got ready under the finger, before there's a pull, the panel has nothing to see: not even what last lay over it.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (pull.progress > 0f) 1f else 0f }) { Over(model, actions, insets) }
        }
    }
}

/** Everything on one panel (or its two pages), over the blurred screen. */
@Composable
private fun One(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, insets: ShadeInsets) {
    slots.backdrop(Modifier.fillMaxSize(), null) { (pull.progress * 1.35f).coerceIn(0f, 1f) }
    Box(
        Modifier.fillMaxSize().graphicsLayer {
            val p = pull.progress
            val near = p.coerceAtMost(1f)
            when (model.motion) {
                ShadeMotion.Cascade -> Unit
                ShadeMotion.Slide -> translationY = -(1f - near) * size.height + (p - near) * size.height * 0.2f
                ShadeMotion.Bloom -> {
                    transformOrigin = TransformOrigin(pull.from, 0f)
                    val s = 0.72f + 0.28f * near + (p - near) * 0.1f
                    scaleX = s; scaleY = s
                    alpha = (near * 1.6f - 0.2f).coerceIn(0f, 1f)
                }
                ShadeMotion.Zoom -> {
                    val s = 0.86f + 0.14f * near + (p - near) * 0.1f
                    scaleX = s; scaleY = s
                    alpha = (near * 1.5f - 0.2f).coerceIn(0f, 1f)
                }
                ShadeMotion.Rise -> { translationY = (1f - near) * size.height * 0.22f + (p - near) * size.height * 0.1f; alpha = (near * 1.4f).coerceAtMost(1f) }
                ShadeMotion.Fade -> alpha = near
            }
        },
        contentAlignment = Alignment.TopCenter,
    ) {
        Panel(model, actions, slots, pull, insets)
    }
}

/**
 * The two panels: the notifications come down as one sheet with the wallpaper on it, its lower edge
 * under the finger; the controls grow out of their corner over the blurred screen.
 */
@Composable
private fun Duo(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, insets: ShadeInsets) {
    val look = LocalShadeLook.current
    val closing = closing(model, pull)
    val sheet = remember { GlassSheet() }
    // Only the lens has to know where on the picture it lies.
    val followed = if (look.lens) Modifier.onGloballyPositioned { sheet.at = it } else Modifier
    // Both stay put together, so whichever is pulled is there at once.
    Kept(model.page == ShadePage.Notes) {
        CompositionLocalProvider(LocalGlassSheet provides sheet) {
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    val p = pull.progress.coerceIn(0f, 1f)
                    translationY = -(1f - p) * size.height
                    clip = p < 1f
                    shape = SHEET
                }.then(followed),
            ) {
                slots.backdrop(Modifier.fillMaxSize(), veil(model), null)
                DuoNotes(model, actions, slots, pull, insets, closing)
            }
        }
    }
    Kept(model.page == ShadePage.Controls) {
        slots.backdrop(Modifier.fillMaxSize(), veil(model)) { (pull.progress * 1.35f).coerceIn(0f, 1f) }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                val p = pull.progress
                val near = p.coerceAtMost(1f)
                transformOrigin = TransformOrigin(if (model.tune.swapped) 0.12f else 0.88f, 0f)
                val s = 0.80f + 0.20f * near + (p - near) * 0.12f
                scaleX = s; scaleY = s
                translationY = -(1f - near) * 70.dp.toPx() + (p - near) * 160.dp.toPx()
                alpha = (near * 1.5f - 0.15f).coerceIn(0f, 1f)
            },
        ) { DuoControls(model, actions, slots, pull, insets) }
    }
}

/** Whether what's drawn here is the panel that shows: the videos and the lyrics of the other one rest. */
val LocalShowing = compositionLocalOf { true }

/** Puts [content] together and measures it, and places it only while it's the one that [shows]. */
@Composable
private fun Kept(shows: Boolean, content: @Composable BoxScope.() -> Unit) {
    CompositionLocalProvider(LocalShowing provides shows) {
        Box(
            Modifier.fillMaxSize().layout { measurable, constraints ->
                val placed = measurable.measure(constraints)
                layout(placed.width, placed.height) { if (shows) placed.place(0, 0) }
            },
            content = content,
        )
    }
}

private val SHEET = RoundedCornerShape(bottomStart = 44.dp, bottomEnd = 44.dp)

/** With two panels, white words sit right on the song's picture, whatever its colours. */
private fun veil(model: ShadeModel): Brush? = MUSIC_VEIL.takeIf { model.musicBehind }

private val MUSIC_VEIL = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.30f), 0.45f to Color.Black.copy(alpha = 0.16f), 1f to Color.Black.copy(alpha = 0.26f))

/** Pushing up past the end of what scrolls closes the panel, and pulling back down takes that back. */
@Composable
internal fun closing(model: ShadeModel, pull: ShadePull): NestedScrollConnection {
    val now by rememberUpdatedState(pull)
    return remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0 && now.progress < 1f && now.drag(-available.y)) Offset(0f, available.y) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0 && !model.editing && source == Dragged && now.drag(-available.y)) Offset(0f, available.y) else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity =
                if (now.progress < 1f && now.release(available.y)) available else Velocity.Zero
        }
    }
}

/**
 * A list of the panel's, with the rows ahead of a scroll made ready in the time between frames. By
 * itself Compose looks one row ahead, which a hard flick outruns: the rest would be put together
 * in the middle of a frame.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberShadeListState(): LazyListState = rememberLazyListState(ReadyRows)

@OptIn(ExperimentalFoundationApi::class)
private val ReadyRows = LazyLayoutCacheWindow(ahead = 360.dp, behind = 120.dp)

/** The list itself, for one layout or the other. */
@Composable
private fun Panel(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, insets: ShadeInsets) {
    val list = rememberShadeListState()
    val controls = rememberShadeListState()
    BackToTop(model, list, controls)
    LaunchedEffect(model.editing, model.page) { if (model.editing) { list.animateScrollToItem(0); controls.animateScrollToItem(0) } }
    val nested = closing(model, pull)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Sideways there's room for the controls and the notifications beside each other.
        val tune = model.tune
        val beside = tune.wide && maxWidth > maxHeight && maxWidth >= 620.dp && !model.editing
        val split = model.layout == ShadeLayout.Split && !model.editing && !beside
        val padding = PaddingValues(start = tune.side.dp, end = tune.side.dp, top = insets.top + 6.dp + (if (maxWidth > maxHeight) 0 else tune.drop).dp, bottom = insets.bottom + 26.dp)
        Row(
            Modifier.widthIn(max = if (beside) 1000.dp else 520.dp).fillMaxSize().nestedScroll(nested).imePadding()
                .then(if (split) Modifier.pageSwipes(model, actions) else Modifier),
        ) {
            if (beside && tune.swapped) Pane(model, actions, slots, pull, controls, padding, Modifier.weight(1f), header = false, side = ShadePage.Notes)
            Pane(
                model, actions, slots, pull, if (split && model.page == ShadePage.Controls) controls else list, padding, Modifier.weight(1f), pages = split,
                side = if (beside) ShadePage.Controls else if (split) model.page else null, foot = !beside,
            )
            if (beside && !tune.swapped) Pane(model, actions, slots, pull, controls, padding, Modifier.weight(1f), header = false, side = ShadePage.Notes)
        }
    }
}

/** Each opening starts from the top: the lists go back there as the panel closes, out of sight, so there's nothing to do as it opens. */
@Composable
internal fun BackToTop(model: ShadeModel, vararg lists: LazyListState) {
    LaunchedEffect(Unit) {
        snapshotFlow { model.open }.collect {
            for (list in lists) if (list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0) list.scrollToItem(0)
        }
    }
}

/** A swipe across turns the page. */
private fun Modifier.pageSwipes(model: ShadeModel, actions: ShadeActions): Modifier = pointerInput(Unit) {
    var by = 0f
    detectHorizontalDragGestures(
        onDragStart = { by = 0f },
        onDragEnd = { if (abs(by) > 56.dp.toPx()) { actions.haptic(ShadeHaptic.Tick); model.page = if ((by < 0) != model.tune.swapped) ShadePage.Controls else ShadePage.Notes } },
    ) { change, d -> change.consume(); by += d }
}

/** One column of it: everything, or with [side] only the notifications or only what isn't them. */
@Composable
private fun Pane(
    model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, state: LazyListState, padding: PaddingValues,
    modifier: Modifier, side: ShadePage?, header: Boolean = true, pages: Boolean = false, foot: Boolean = true,
) {
    LazyColumn(modifier.fillMaxHeight(), state = state, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(LocalShadeLook.current.gap)) {
        var at = 0
        if (header) piece("header", at++, model, pull) { ShadeHeader(model, actions, Modifier.padding(bottom = 6.dp)) }
        if (pages) piece("pages", at++, model, pull) { Pages(model, actions) }
        if (model.editing) {
            piece("tiles", at++, model, pull) { TileGrid(model, actions) }
            piece("store", at, model, pull) { Box(Modifier.padding(top = 10.dp)) { TileStore(model, actions) } }
            return@LazyColumn
        }
        model.parts.forEach { (part, on) ->
            if (!on) return@forEach
            if (side != null && (part == ShadePart.Notes) != (side == ShadePage.Notes)) return@forEach
            when (part) {
                ShadePart.Player -> if (model.player != null) piece("player", at++, model, pull) { PlayerCard(model, actions, slots) }
                ShadePart.Tiles -> piece("tiles", at++, model, pull) { TileGrid(model, actions) }
                ShadePart.Sliders -> if (model.tune.sliders.isNotEmpty()) piece("sliders", at++, model, pull) { Sliders(model, actions) }
                ShadePart.Notes -> at = notes(at, model, actions, slots, pull)
            }
        }
        if (foot) {
            if (model.tune.foot) piece("foot", at++, model, pull) { Foot(model, actions) }
            if (model.showHistory) piece("history", at, model, pull) { HistoryCard(model, slots, actions) }
        }
    }
}

/** Fingers, not flings: a fling that reaches the end shouldn't close the panel. Named for both spellings of it. */
internal val Dragged = NestedScrollSource.Drag

internal fun LazyListScope.notes(from: Int, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull): Int {
    var at = from
    val tune = model.tune
    val sections = model.listed
    if (!model.notesAllowed || sections.isEmpty()) {
        piece("none", at++, model, pull) { NoNotes(model, actions) }
        return at
    }
    if (tune.shows(NoteBit.Chips) && sections.count { it.kind != null } >= 3) piece("chips", at++, model, pull) { KindChips(model, actions, Modifier.padding(top = 4.dp)) }
    model.showing.forEach { section ->
        val quiet = section.kind == NoteKind.Quiet
        val folds = quiet && tune.quiet == QuietNotes.Folded && model.only == null
        val folded = folds && !model.quietOpen
        // A folded one needs its heading: that's what opens it.
        if (folds || tune.shows(NoteBit.Titles)) piece("title:${section.title}", at++, model, pull) {
            SectionTitle(section, actions, folded = if (folds) folded else null) { actions.haptic(ShadeHaptic.Tick); model.quietOpen = !model.quietOpen }
        }
        if (folded) return@forEach
        section.stacks.forEach { stack ->
            piece("stack:${section.title}:${stack.id}", at++, model, pull) { StackCard(stack, model, actions, slots, quiet = quiet) }
        }
    }
    return at
}

/** One item of the list; in Cascade each comes in a little after the one above it. */
internal fun LazyListScope.piece(id: String, index: Int, model: ShadeModel, pull: ShadePull, content: @Composable LazyItemScope.() -> Unit) {
    item(key = id, contentType = id.substringBefore(':')) {
        Box(
            glide().fillMaxWidth().graphicsLayer {
                if (model.motion != ShadeMotion.Cascade || model.duo) return@graphicsLayer
                val p = pull.progress
                val late = index.coerceAtMost(9) * 0.055f
                val own = ((p - late) / (1f - 9 * 0.055f)).coerceIn(0f, 1f)
                val eased = 1f - (1f - own) * (1f - own)
                translationY = -(1f - eased) * (46.dp.toPx() + index.coerceAtMost(9) * 16.dp.toPx()) + (p - 1f).coerceAtLeast(0f) * (index + 1) * 46.dp.toPx()
                alpha = (own * 1.7f).coerceAtMost(1f)
                val s = 0.94f + 0.06f * eased
                scaleX = s; scaleY = s
                transformOrigin = TransformOrigin(0.5f, 0f)
            },
        ) { content() }
    }
}

@Composable
private fun Pages(model: ShadeModel, actions: ShadeActions) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val count = model.listed.sumOf { it.count }
        (if (model.tune.swapped) listOf(ShadePage.Controls, ShadePage.Notes) else listOf(ShadePage.Notes, ShadePage.Controls)).forEach { page ->
            val words = if (page == ShadePage.Controls) "Controls" else if (count > 0) "Notifications $count" else "Notifications"
            Pill(words, on = model.page == page) { actions.haptic(ShadeHaptic.Tick); model.page = page }
        }
    }
}

@Composable
internal fun Foot(model: ShadeModel, actions: ShadeActions, clear: Boolean = true) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.Rounded.Dashboard, "Open the phone's own panel", size = 40.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); actions.openSystemPanel() }
        RoundButton(Icons.Rounded.Tune, "Control centre settings", size = 40.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); actions.openOwnSettings() }
        RoundButton(Icons.Rounded.History, "Cleared lately", size = 40.dp, glyph = 19.dp, on = model.showHistory) { actions.haptic(ShadeHaptic.Tap); model.showHistory = !model.showHistory }
        Box(Modifier.weight(1f))
        if (clear && model.shown(ShadePart.Notes) && model.tune.shows(NoteBit.ClearAll) && model.clearable().isNotEmpty()) Pill(if (model.only == null) "Clear all" else "Clear these", icon = Icons.Rounded.ClearAll) { actions.haptic(ShadeHaptic.Off); actions.clearAll() }
    }
}

/** What opens over the panel: a sheet, the history, and the line at the bottom. */
@Composable
internal fun Over(model: ShadeModel, actions: ShadeActions, insets: ShadeInsets) {
    val look = LocalShadeLook.current
    val dim = model.sheet != null
    AnimatedVisibility(dim, enter = fadeIn(), exit = fadeOut()) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.38f)).pointerInput(Unit) { detectTapGestures { model.sheet = null } })
    }
    Box(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = insets.top + 90.dp, bottom = insets.bottom + 24.dp), contentAlignment = Alignment.Center) {
        val sheet = model.sheet
        val last = remember { arrayOfNulls<ShadeSheet>(1) }
        if (sheet != null) last[0] = sheet
        AnimatedVisibility(
            sheet != null,
            enter = fadeIn() + scaleIn(spring(dampingRatio = 0.75f, stiffness = 500f), initialScale = 0.86f), exit = fadeOut() + scaleOut(targetScale = 0.92f),
        ) { last[0]?.let { SheetCard(it, model, actions, Modifier.widthIn(max = 440.dp)) } }
    }
    Box(Modifier.fillMaxSize().padding(bottom = insets.bottom + 22.dp, start = 18.dp, end = 18.dp), contentAlignment = Alignment.BottomCenter) {
        val line = model.undo ?: model.message
        val shown = remember { arrayOf("") }
        if (line != null) shown[0] = line
        AnimatedVisibility(line != null, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
            Row(
                Modifier.shadeSurface(look, Surface.Card, 24.dp, look.solidCard.copy(alpha = 0.95f)).padding(start = 18.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Words(shown[0], Modifier.weight(1f, fill = false).padding(vertical = 7.dp), size = 14.sp, lines = 3)
                Gap(10.dp)
                val button = model.messageButton
                if (model.undo != null) Pill("Undo", on = true) { actions.haptic(ShadeHaptic.Tap); actions.undoDismiss() }
                else if (button != null) Pill(button, on = true) { actions.haptic(ShadeHaptic.Tap); actions.pressMessage() }
            }
        }
    }
}
