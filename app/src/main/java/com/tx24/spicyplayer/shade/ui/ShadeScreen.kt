package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
                .pointerInput(Unit) { detectTapGestures { if (model.sheet != null) model.sheet = null else if (model.tune.closeOnTap) actions.close() } },
        ) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = (pull.progress * 1.35f).coerceIn(0f, 1f) }) {
                slots.backdrop(Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(look.scrim))
            }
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
            Over(model, actions, insets)
        }
    }
}

/** The list itself, for one layout or the other. */
@Composable
private fun Panel(model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull, insets: ShadeInsets) {
    val list = rememberLazyListState()
    val controls = rememberLazyListState()
    // Each opening starts from the top.
    LaunchedEffect(model.open) { if (model.open) { list.scrollToItem(0); controls.scrollToItem(0) } }
    LaunchedEffect(model.editing, model.page) { if (model.editing) { list.animateScrollToItem(0); controls.animateScrollToItem(0) } }
    val closing by rememberUpdatedState(pull)
    // Pushing up past the end of the list closes the panel, and pulling back down takes that back.
    val nested = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset =
                if (available.y > 0 && closing.progress < 1f && closing.drag(-available.y)) Offset(0f, available.y) else Offset.Zero

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                if (available.y < 0 && !model.editing && source == Dragged && closing.drag(-available.y)) Offset(0f, available.y) else Offset.Zero

            override suspend fun onPreFling(available: Velocity): Velocity =
                if (closing.progress < 1f && closing.release(available.y)) available else Velocity.Zero
        }
    }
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
private val Dragged = NestedScrollSource.Drag

private fun LazyListScope.notes(from: Int, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, pull: ShadePull): Int {
    var at = from
    val tune = model.tune
    val sections = if (tune.quiet == QuietNotes.Hidden) model.sections.filter { it.kind != NoteKind.Quiet } else model.sections
    if (!model.notesAllowed || sections.isEmpty()) {
        piece("none", at++, model, pull) { NoNotes(model, actions) }
        return at
    }
    if (tune.shows(NoteBit.Chips) && sections.count { it.kind != null } >= 3) piece("chips", at++, model, pull) { KindChips(model, actions, Modifier.padding(top = 4.dp)) }
    val only = model.only?.takeIf { k -> sections.any { it.kind == k } }
    sections.filter { only == null || it.kind == only }.forEach { section ->
        val quiet = section.kind == NoteKind.Quiet
        val folds = quiet && tune.quiet == QuietNotes.Folded && only == null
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
private fun LazyListScope.piece(id: String, index: Int, model: ShadeModel, pull: ShadePull, content: @Composable LazyItemScope.() -> Unit) {
    item(key = id, contentType = id.substringBefore(':')) {
        Box(
            glide().fillMaxWidth().graphicsLayer {
                if (model.motion != ShadeMotion.Cascade) return@graphicsLayer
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
        val count = model.sections.sumOf { it.count }
        (if (model.tune.swapped) listOf(ShadePage.Controls, ShadePage.Notes) else listOf(ShadePage.Notes, ShadePage.Controls)).forEach { page ->
            val words = if (page == ShadePage.Controls) "Controls" else if (count > 0) "Notifications $count" else "Notifications"
            Pill(words, on = model.page == page) { actions.haptic(ShadeHaptic.Tick); model.page = page }
        }
    }
}

@Composable
private fun Foot(model: ShadeModel, actions: ShadeActions) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(Icons.Rounded.Dashboard, "Open the Pixel's own panel", size = 40.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); actions.openSystemPanel() }
        RoundButton(Icons.Rounded.Tune, "Control centre settings", size = 40.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); actions.openOwnSettings() }
        RoundButton(Icons.Rounded.History, "Cleared lately", size = 40.dp, glyph = 19.dp, on = model.showHistory) { actions.haptic(ShadeHaptic.Tap); model.showHistory = !model.showHistory }
        Box(Modifier.weight(1f))
        val any = model.sections.any { s -> s.stacks.any { t -> t.notes.any { it.clearable } } }
        if (any && model.shown(ShadePart.Notes) && model.tune.shows(NoteBit.ClearAll)) Pill("Clear all", icon = Icons.Rounded.ClearAll) { actions.haptic(ShadeHaptic.Off); actions.clearAll() }
    }
}

/** What opens over the panel: a sheet, the history, and the line at the bottom. */
@Composable
private fun Over(model: ShadeModel, actions: ShadeActions, insets: ShadeInsets) {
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
