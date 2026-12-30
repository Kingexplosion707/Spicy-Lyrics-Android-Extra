package com.tx24.spicyplayer.shade.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.shade.Heading
import com.tx24.spicyplayer.shade.NoteBit
import com.tx24.spicyplayer.shade.NoteSwipe
import com.tx24.spicyplayer.shade.ShadeTune
import com.tx24.spicyplayer.shade.notes.NoteAction
import com.tx24.spicyplayer.shade.notes.NoteAge
import com.tx24.spicyplayer.shade.notes.NoteKind
import com.tx24.spicyplayer.shade.notes.NoteSection
import com.tx24.spicyplayer.shade.notes.NoteStack
import com.tx24.spicyplayer.shade.notes.ShadeNote
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Above the notifications once there are several kinds: a tap shows only that one. */
@Composable
internal fun KindChips(model: ShadeModel, actions: ShadeActions, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Pill("All", on = model.only == null) { actions.haptic(ShadeHaptic.Tick); model.only = null }
        model.listed.forEach { s ->
            val kind = s.kind ?: return@forEach
            Pill("${kind.chip} ${s.count}", on = model.only == kind) { actions.haptic(ShadeHaptic.Tick); model.only = if (model.only == kind) null else kind }
        }
    }
}

private val NoteKind.chip: String get() = when (this) {
    NoteKind.Now -> "Now"
    NoteKind.Reminders -> "Reminders"
    NoteKind.Deliveries -> "Deliveries"
    NoteKind.Other -> "Other"
    NoteKind.Media -> "News"
    else -> label
}

@Composable
internal fun SectionTitle(section: NoteSection, actions: ShadeActions, modifier: Modifier = Modifier, folded: Boolean? = null, onFold: () -> Unit = {}) {
    val look = LocalShadeLook.current
    Row(modifier.fillMaxWidth().padding(start = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Words(section.title, size = 13.5.sp, weight = FontWeight.SemiBold, color = look.inkSoft)
        if (section.count > 1) { Gap(6.dp); Words("${section.count}", size = 13.sp, color = look.inkFaint) }
        if (folded != null) Box(Modifier.pressable(if (folded) "Show ${section.title}" else "Fold ${section.title}", shrink = 0.85f, onTap = onFold).size(34.dp), contentAlignment = Alignment.Center) {
            Glyph(if (folded) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess, look.inkSoft, 20.dp)
        }
        Box(Modifier.weight(1f))
        val clear = section.stacks.flatMap { it.notes }.filter { it.clearable }
        if (clear.isNotEmpty()) {
            Box(Modifier.pressable("Clear ${section.title}", shrink = 0.85f) { actions.haptic(ShadeHaptic.Off); actions.dismiss(clear) }.size(30.dp), contentAlignment = Alignment.Center) {
                Glyph(Icons.Rounded.Close, look.inkFaint, 16.dp)
            }
        }
    }
}

/** An app's (or a conversation's) notifications on one card: the newest, and the rest behind it until it's opened. */
@Composable
internal fun StackCard(stack: NoteStack, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, modifier: Modifier = Modifier, quiet: Boolean = false) {
    val look = LocalShadeLook.current
    var open by remember(stack.id) { mutableStateOf(false) }
    val many = stack.notes.size > 1
    val tune = model.tune
    // The app's colour, thin enough for the words to read on it.
    val card = if (!tune.noteTint) look.card else slots.appColour(stack.pkg)?.let { tone(it, if (look.dark) 0.52f else 0.78f, 1.1f).copy(alpha = 0.34f).compositeOver(look.card) } ?: look.card
    fun gone(notes: List<ShadeNote>, right: Boolean) {
        val clear = notes.filter { it.clearable }
        if ((if (right) tune.swipeRight else tune.swipeLeft) == NoteSwipe.Snooze) clear.forEach { actions.snooze(it, 60) } else actions.dismiss(clear)
    }
    Column(modifier.fillMaxWidth()) {
        SwipeAway(
            enabled = stack.notes.any { it.clearable } && !(open && many), tune = tune, actions = actions,
            onGone = { right -> gone(stack.notes, right) }, onClear = { actions.dismiss(stack.notes.filter { it.clearable }) },
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .shadeSurface(look, Surface.Card, look.cardRadius, card)
                    .animateContentSize(spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow))
                    .padding(vertical = 4.dp),
            ) {
                val shown = if (open || !many) stack.notes else stack.notes.take(1)
                shown.forEachIndexed { i, note ->
                    key(note.key) {
                        if (i > 0) Hairline()
                        // Opened out, each one can be swiped away by itself.
                        if (open && many) SwipeAway(note.clearable, tune, actions, onGone = { right -> gone(listOf(note), right) }, onClear = { actions.dismiss(listOf(note)) }) { NoteRow(note, model, actions, slots, first = i == 0, quiet = quiet) }
                        else NoteRow(note, model, actions, slots, first = true, quiet = quiet, more = if (many) stack.notes.size else 0, onMore = { open = true })
                    }
                }
                if (open && many) Box(Modifier.fillMaxWidth().pressable("Fold up", shrink = 0.98f) { actions.haptic(ShadeHaptic.Tick); open = false }.height(30.dp), contentAlignment = Alignment.Center) {
                    Glyph(Icons.Rounded.ExpandLess, look.inkSoft, 20.dp)
                }
            }
        }
        // The edges of the cards behind.
        if (many && !open && !quiet) Box(
            Modifier.fillMaxWidth().height(7.dp).padding(horizontal = 16.dp).drawBehind {
                val r = CornerRadius(12.dp.toPx())
                val c = if (look.glass) look.card.copy(alpha = (look.card.alpha * 1.3f).coerceAtMost(1f)) else look.card
                clipBelow { drawRoundRect(c, Offset(0f, -size.height * 2), Size(size.width, size.height * 3), r) }
            },
        )
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.clipBelow(block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    drawContext.canvas.save()
    drawContext.canvas.clipRect(0f, 2.dp.toPx(), size.width, size.height)
    block()
    drawContext.canvas.restore()
}

@Composable
private fun Hairline() {
    val look = LocalShadeLook.current
    Box(Modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp).height(1.dp).background(look.ink.copy(alpha = 0.08f)))
}

/**
 * Where a card is while a finger or a spring moves it sideways. The finger writes [x] itself, in
 * step with the touch: nothing it did can arrive late and hold a card that has been let go.
 */
@Stable
internal class Swipe(private val scope: CoroutineScope, slop: Float) {
    private val heading = Heading(slop)
    var x by mutableFloatStateOf(0f)
        private set
    var width = 1f
    private var motion: Job? = null
    /** Let go past the point: on its way out, and no touch or change to the list stops it. */
    private var leaving = false

    fun grab() {
        if (leaving) return
        motion?.cancel()
        heading.start(x)
    }

    fun by(px: Float) {
        if (leaving) return
        x += px
        heading.to(x)
    }

    fun past(): Boolean = abs(x) > width * PAST

    /** Let go with the speed that was [reported]; [flick] is the speed that's enough by itself, px/s. */
    fun letGo(reported: Float, may: Boolean, flick: Float, onGone: () -> Unit) {
        if (leaving) return
        val velocity = heading.speed(reported)
        val back = velocity * x < 0f && abs(velocity) > flick
        if (may && !back && (past() || abs(velocity) > flick && velocity * x > 0f)) leave(velocity, onGone)
        else move(0f, velocity.takeIf { may } ?: 0f, spring(dampingRatio = 0.78f, stiffness = 500f, visibilityThreshold = 0.5f))
    }

    private fun leave(velocity: Float, onGone: () -> Unit) {
        leaving = true
        motion?.cancel()
        val side = if (x > 0f) 1f else -1f
        motion = scope.launch {
            var told = false
            fun tell() { if (!told) { told = true; onGone() } }
            // Told once it's off the edge, and told all the same if the list takes the card away first.
            try {
                animate(x, side * width * 1.15f, velocity, spring(stiffness = 900f, visibilityThreshold = 1f)) { value, _ -> x = value; if (abs(value) >= width) tell() }
            } finally { tell() }
            // Still here a moment later, it wasn't cleared after all (or it was undone): back in its place.
            delay(700)
            leaving = false
            move(0f, 0f, spring(stiffness = 500f, visibilityThreshold = 0.5f))
        }
    }

    private fun move(to: Float, velocity: Float, how: AnimationSpec<Float>) {
        motion?.cancel()
        motion = scope.launch { animate(x, to, velocity, how) { value, _ -> x = value } }
    }

    private companion object { const val PAST = 0.33f }
}

/** Swipes off either side with a spring; the finger needs a third of the way, or a flick. */
@Composable
private fun SwipeAway(enabled: Boolean, tune: ShadeTune, actions: ShadeActions, onGone: (Boolean) -> Unit, onClear: () -> Unit, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val slop = with(LocalDensity.current) { 6.dp.toPx() }
    val swipe = remember { Swipe(scope, slop) }
    val on by rememberUpdatedState(enabled)
    val set by rememberUpdatedState(tune)
    val gone by rememberUpdatedState(onGone)
    val flick = with(LocalDensity.current) { 420.dp.toPx() }
    var past by remember { mutableStateOf(false) }
    fun may(x: Float) = on && (if (x > 0) set.swipeRight else set.swipeLeft) != NoteSwipe.Nothing
    Box(
        Modifier
            .onSizeChanged { swipe.width = it.width.coerceAtLeast(1).toFloat() }
            .graphicsLayer {
                translationX = swipe.x
                alpha = 1f - (abs(swipe.x) / swipe.width).coerceIn(0f, 1f) * 0.7f
            }
            .semantics { if (enabled) customActions = listOf(CustomAccessibilityAction("Clear") { onClear(); true }) }
            .sideways(
                onStart = { swipe.grab() },
                onMove = { by ->
                    // What can't be cleared gives a little and comes back.
                    swipe.by(if (may(swipe.x + by)) by else by * 0.15f)
                    val over = may(swipe.x) && swipe.past()
                    if (over != past) { past = over; actions.haptic(ShadeHaptic.Tick) }
                },
                onEnd = { velocity -> past = false; val right = swipe.x > 0f; swipe.letGo(velocity, may(swipe.x), flick) { gone(right) } },
            ),
    ) { content() }
}

/** One notification. A tap opens it, the arrow (or a hold) shows the rest of it and what can be done with it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteRow(
    note: ShadeNote, model: ShadeModel, actions: ShadeActions, slots: ShadeSlots, first: Boolean, quiet: Boolean, more: Int = 0, onMore: () -> Unit = {},
) {
    val look = LocalShadeLook.current
    val tune = model.tune
    val pad = if (quiet) (tune.density.pad - 3).coerceAtLeast(4).dp else tune.density.pad.dp
    val icon = (if (quiet) 24 else 40) * tune.noteIcon / 100
    var wide by remember(note.key, tune.openOut) { mutableStateOf(tune.openOut && !quiet) }
    // Covered until the first tap, where the user wants that.
    var bare by remember(note.key, tune.private, tune.private && model.open) { mutableStateOf(!tune.private || note.ongoing) }
    var tools by remember(note.key) { mutableStateOf(false) }
    var replying by remember(note.key) { mutableStateOf<NoteAction?>(null) }
    val live = note.ongoing || note.progress != null
    val expanded = bare && (wide || (live && !quiet))
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .pressable(
                    if (bare) "${note.app}. ${note.title}. ${note.text}" else "${note.app}. Tap to show it", shrink = 0.985f,
                    onHold = { actions.haptic(ShadeHaptic.Long); tools = !tools },
                    onTap = { actions.haptic(ShadeHaptic.Tap); if (!bare) bare = true else if (more > 0) onMore() else actions.openNote(note) },
                )
                .padding(start = 14.dp, end = 8.dp, top = pad, bottom = pad),
            verticalAlignment = if (quiet && !expanded) Alignment.CenterVertically else Alignment.Top,
        ) {
            NoteIcon(note, slots, icon, face = bare)
            Gap(12.dp)
            Column(Modifier.weight(1f)) {
                if (!quiet && tune.shows(NoteBit.App)) Row(verticalAlignment = Alignment.CenterVertically) {
                    Words(if (first) note.app else "", Modifier.weight(1f, fill = false), size = 12.sp, color = look.inkSoft)
                    if (first) Words(" · ", size = 12.sp, color = look.inkFaint)
                    Age(note, model, slots)
                }
                if (note.hidden) Words("Android keeps this one's text to itself. Open it in the phone's own panel.", size = 14.sp, color = look.inkSoft, lines = 3)
                else if (!bare) Words("Tap to show it", size = 14.sp, color = look.inkSoft)
                else {
                    Words(note.title, size = 15.sp, weight = FontWeight.SemiBold, lines = if (expanded) 3 else 1)
                    val lines = note.messages.takeLast(if (expanded) 6 else 1)
                    if (lines.isNotEmpty()) lines.forEach { m ->
                        val who = m.sender?.takeIf { it != note.title && it.isNotBlank() } ?: if (m.mine) "You" else null
                        Words(if (who != null) "$who: ${m.text}" else m.text, size = 14.sp, weight = FontWeight.Normal, color = if (m.mine) look.inkSoft else look.ink.copy(alpha = 0.86f), lines = if (expanded) 8 else tune.noteLines, lineHeight = 19.sp)
                    } else {
                        val text = if (expanded && note.longText.isNotBlank()) note.longText else note.text
                        if (text.isNotBlank()) Words(text, size = 14.sp, weight = FontWeight.Normal, color = look.ink.copy(alpha = 0.86f), lines = if (expanded) 14 else if (quiet) 1 else tune.noteLines, lineHeight = 19.sp)
                    }
                }
                note.progress?.let { Progress(it) }
            }
            if (more > 0) Row(
                Modifier.padding(top = 2.dp).pressable("Show all $more", onTap = { actions.haptic(ShadeHaptic.Tick); onMore() })
                    .height(26.dp).background(look.ink.copy(alpha = 0.12f), RoundedCornerShape(13.dp)).padding(start = 9.dp, end = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Words("$more", size = 12.5.sp, weight = FontWeight.SemiBold)
                Glyph(Icons.Rounded.ExpandMore, look.ink, 17.dp)
            } else {
                val picture = if (bare && tune.shows(NoteBit.Pictures)) slots.notePicture(note) else null
                if (picture != null && !expanded) Image(picture, null, Modifier.padding(start = 8.dp).size(44.dp).clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                if (bare && !live && !quiet && (note.actions.isNotEmpty() || note.longText.length > 80 || note.picture || note.messages.size > 1)) Box(
                    Modifier.pressable(if (wide) "Show less" else "Show more", shrink = 0.85f) { actions.haptic(ShadeHaptic.Tick); wide = !wide }.size(34.dp),
                    contentAlignment = Alignment.Center,
                ) { Glyph(if (wide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, look.inkSoft, 20.dp) }
            }
        }
        if (expanded && note.picture && tune.shows(NoteBit.Pictures)) slots.notePicture(note)?.let {
            Image(it, null, Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp).fillMaxWidth().heightIn(max = 190.dp).clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.Crop)
        }
        // A code to copy and a reply are worth a tap without opening the notification out first.
        val shown = if (expanded) note.actions else if (tune.shows(NoteBit.Replies)) note.actions.filter { it.reply }.take(1) else emptyList()
        val code = note.code.takeIf { tune.shows(NoteBit.Codes) }
        if (bare && more == 0 && !quiet && (code != null || shown.isNotEmpty())) FlowRow(
            Modifier.padding(start = (26 + icon).dp, end = 12.dp, bottom = pad), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            code?.let { SmallPill("Copy $code", Icons.Rounded.ContentCopy, strong = true) { actions.haptic(ShadeHaptic.On); actions.copy(code) } }
            shown.forEach { a ->
                SmallPill(a.label, strong = false) {
                    actions.haptic(ShadeHaptic.Tap)
                    if (a.reply) replying = if (replying == null) a else null else actions.noteAction(note, a)
                }
            }
        }
        Unfolds(replying != null) {
            val action = replying ?: note.actions.firstOrNull { it.reply }
            if (action != null) Reply(action, actions) { text -> actions.noteAction(note, action, text); replying = null }
        }
        Unfolds(tools) {
            FlowRow(Modifier.padding(start = 14.dp, end = 12.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (note.clearable) {
                    SmallPill("15 min", Icons.Rounded.Snooze) { tools = false; actions.snooze(note, 15) }
                    SmallPill("1 h", Icons.Rounded.Snooze) { tools = false; actions.snooze(note, 60) }
                    SmallPill("Tomorrow", Icons.Rounded.Snooze) { tools = false; actions.snooze(note, 24 * 60) }
                }
                SmallPill(if (note.pkg in model.pinned) "No longer on top" else "Keep ${note.app} on top", Icons.Rounded.PushPin) { tools = false; actions.pinApp(note.pkg) }
                // One that's quiet by itself is Android's to change, behind Settings.
                val quieted = note.pkg in model.quieted
                if (quieted || !quiet) SmallPill(if (quieted) "Not quiet" else "Make quiet", if (quieted) Icons.Rounded.Notifications else Icons.Rounded.NotificationsOff) {
                    tools = false; actions.quietApp(note.pkg)
                }
                SmallPill("Settings", Icons.Rounded.Settings) { tools = false; actions.noteSettings(note) }
            }
        }
    }
}

/** Opens out under a note's words and folds up again. Hardly any note is ever asked for it, so there's nothing there until one is. */
@Composable
private fun Unfolds(open: Boolean, content: @Composable () -> Unit) {
    val state = remember { MutableTransitionState(false) }
    state.targetState = open
    if (open || !state.isIdle || state.currentState) AnimatedVisibility(state, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) { content() }
}

@Composable
private fun NoteIcon(note: ShadeNote, slots: ShadeSlots, size: Int, face: Boolean = true) {
    val look = LocalShadeLook.current
    val person = if (face) slots.noteIcon(note) else null
    val app = slots.appIcon(note.pkg)
    Box(Modifier.size(size.dp)) {
        val main = person ?: app
        if (main != null) Image(main, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Box(Modifier.fillMaxSize().background(look.ink.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(Icons.Rounded.Apps, look.inkSoft, (size * 0.55f).dp)
        }
        // Whose app a person's picture came through.
        if (person != null && app != null && size > 30) Image(app, null, Modifier.align(Alignment.BottomEnd).size((size * 0.45f).dp).clip(CircleShape), contentScale = ContentScale.Crop)
    }
}

/** How long ago, or a running clock for a call or a timer; it counts only while the panel is open. */
@Composable
private fun Age(note: ShadeNote, model: ShadeModel, slots: ShadeSlots) {
    val look = LocalShadeLook.current
    val from = note.chronometerMs
    fun words(): String {
        val now = slots.now()
        return when {
            from == null -> NoteAge.of(note.postedAtMs, now, slots.dayName)
            note.countsDown -> clock((from - now).coerceAtLeast(0))
            else -> clock(now - from)
        }
    }
    // There from the first, not a frame later: that would lay the card out twice.
    var text by remember(note.key, from, note.postedAtMs) { mutableStateOf(words()) }
    LaunchedEffect(note.key, from, note.postedAtMs) { model.ticking(if (from != null) 1000 else 30_000) { text = words(); true } }
    Words(text, size = 12.sp, color = if (from != null) look.ink else look.inkSoft, weight = if (from != null) FontWeight.SemiBold else FontWeight.Medium)
}

@Composable
private fun Progress(part: Float) {
    val look = LocalShadeLook.current
    Box(
        Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 3.dp, end = 10.dp).height(6.dp).drawBehind {
            val r = CornerRadius(size.height / 2)
            drawRoundRect(look.ink.copy(alpha = 0.16f), cornerRadius = r)
            // One that doesn't say how far it is shows a short bar in the middle.
            if (part < 0f) drawRoundRect(look.accent, Offset(size.width * 0.35f, 0f), Size(size.width * 0.3f, size.height), r)
            else if (part > 0f) drawRoundRect(look.accent, size = Size((size.width * part.coerceAtMost(1f)).coerceAtLeast(size.height), size.height), cornerRadius = r)
        },
    )
}

@Composable
private fun SmallPill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, strong: Boolean = false, onClick: () -> Unit) {
    val look = LocalShadeLook.current
    val ink = if (strong) look.onAccent else look.ink
    Row(
        Modifier.pressable(text, onTap = onClick).height(32.dp)
            .background(if (strong) look.accent else look.ink.copy(alpha = 0.11f), RoundedCornerShape(16.dp)).padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (icon != null) Glyph(icon, ink, 15.dp)
        Words(text, size = 13.sp, weight = FontWeight.SemiBold, color = ink)
    }
}

@Composable
private fun Reply(action: NoteAction, actions: ShadeActions, onSend: (String) -> Unit) {
    val look = LocalShadeLook.current
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    DisposableEffect(Unit) { actions.typing(true); onDispose { actions.typing(false) } }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(Modifier.padding(start = 14.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (action.choices.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            action.choices.forEach { SmallPill(it) { actions.haptic(ShadeHaptic.On); onSend(it) } }
        }
        Row(
            Modifier.fillMaxWidth().background(look.ink.copy(alpha = 0.10f), RoundedCornerShape(22.dp)).padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).padding(vertical = 12.dp)) {
                if (text.isEmpty()) Words(action.label, size = 15.sp, color = look.inkFaint)
                BasicTextField(
                    text, { text = it }, Modifier.fillMaxWidth().focusRequester(focus),
                    textStyle = TextStyle(color = look.ink, fontSize = 15.sp), cursorBrush = SolidColor(look.accent), maxLines = 4,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { if (text.isNotBlank()) onSend(text) }),
                )
            }
            RoundButton(Icons.Rounded.Send, "Send", size = 38.dp, glyph = 18.dp, bare = true, tint = if (text.isBlank()) look.inkFaint else look.ink) {
                if (text.isNotBlank()) { actions.haptic(ShadeHaptic.On); onSend(text) }
            }
        }
    }
}

/** No notifications, or not allowed to read them yet. */
@Composable
internal fun NoNotes(model: ShadeModel, actions: ShadeActions, modifier: Modifier = Modifier) {
    val look = LocalShadeLook.current
    if (model.notesAllowed) Box(modifier.fillMaxWidth().padding(vertical = 18.dp), contentAlignment = Alignment.Center) {
        Words("All caught up", size = 14.sp, color = look.inkFaint)
    } else Column(
        modifier.fillMaxWidth().shadeSurface(look, Surface.Card, look.cardRadius, look.card).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Words("To show your notifications here, let Spicy Lyrics read them.", size = 15.sp, lines = 3, lineHeight = 21.sp)
        Pill("Open the setting", on = true) { actions.allowNotes() }
    }
}

/** What was cleared lately. */
@Composable
internal fun HistoryCard(model: ShadeModel, slots: ShadeSlots, actions: ShadeActions, modifier: Modifier = Modifier) {
    val look = LocalShadeLook.current
    Column(modifier.fillMaxWidth().shadeSurface(look, Surface.Card, look.cardRadius, look.card).padding(vertical = 10.dp)) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(Icons.Rounded.History, look.inkSoft, 18.dp)
            Gap(8.dp)
            Words("Cleared lately", size = 14.sp, weight = FontWeight.SemiBold, color = look.inkSoft)
        }
        if (model.history.isEmpty()) Words("Nothing yet. What you clear shows here for a while.", Modifier.padding(16.dp), size = 14.sp, color = look.inkFaint, lines = 2)
        model.history.take(30).forEach { note ->
            Row(Modifier.fillMaxWidth().pressable("${note.app}. ${note.title}", shrink = 0.985f) { actions.openNote(note) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                NoteIcon(note, slots, 28)
                Gap(12.dp)
                Column(Modifier.weight(1f)) {
                    Words(note.title.ifBlank { note.app }, size = 14.sp, weight = FontWeight.SemiBold)
                    if (note.text.isNotBlank()) Words(note.text, size = 13.sp, weight = FontWeight.Normal, color = look.inkSoft)
                }
                Words(NoteAge.of(note.postedAtMs, slots.now(), slots.dayName), size = 12.sp, color = look.inkFaint)
            }
        }
    }
}
