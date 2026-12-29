package com.tx24.spicyplayer.ui.sleep

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.playback.SleepTimerService
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicyButtonStyle
import com.tx24.spicyplayer.ui.components.SpicyModal
import com.tx24.spicyplayer.ui.components.SpicyModalActions
import com.tx24.spicyplayer.ui.components.SpicyModalButton
import com.tx24.spicyplayer.ui.components.SpicyModalGap
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.ToggleRow
import com.tx24.spicyplayer.ui.components.outlinedCard
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.GroupDivider
import com.tx24.spicyplayer.ui.settings.SLEEP_MINUTES
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicyRadii
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.ui.theme.SpicyType
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.delay

/** The sleep timer: when to pause the music and how, and more time or turning it off while it runs. */
@Composable
internal fun SleepTimerModal(visible: Boolean, settings: AppSettings, backdrop: HazeState?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    SpicyModal(visible = visible, onDismissRequest = onDismiss, backdrop = backdrop, title = "Sleep timer") {
        val timer = SleepTimerService.state.value
        // The minutes left tick down while it's open.
        var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
        LaunchedEffect(timer) {
            now = SystemClock.elapsedRealtime()
            while (timer != null && !timer.bySongs) {
                delay(1_000L)
                withFrameMillis { }
                now = SystemClock.elapsedRealtime()
            }
        }
        fun start(begin: () -> Unit) {
            begin()
            onDismiss()
        }
        Text(
            when {
                timer == null -> "Pause the music after a while, or after a few songs."
                timer.songs == 1 -> "The music pauses when this song ends."
                timer.bySongs -> "The music pauses after ${timer.songs} songs, this one included."
                else -> "The music pauses in ${minutesText(timer.minutesLeft(now))}" +
                    if (timer.finishSong) ", once the song playing then has ended." else "."
            },
            style = SpicyType.Body.copy(color = SpicyColors.TextSecondary),
        )
        if (timer != null) {
            SpicyModalGap()
            SpicyModalActions {
                if (timer.bySongs) {
                    SpicyModalButton("One more song", { SleepTimerService.extend(context, 0) })
                } else {
                    MORE.forEach { minutes -> SpicyModalButton("+$minutes min", { SleepTimerService.extend(context, minutes) }) }
                }
                SpicyModalButton("Turn off", { start { SleepTimerService.cancel(context) } }, style = SpicyButtonStyle.Primary)
            }
        }
        SpicyModalGap()
        Choices("After a while", TIMES.map { minutesText(it, short = true) }) { i -> start { SleepTimerService.start(context, TIMES[i]) } }
        SpicyModalGap()
        Choices("After some songs", SONGS.map { if (it == 1) "This song" else "$it songs" }) { i ->
            start { SleepTimerService.startSongs(context, SONGS[i]) }
        }
        SpicyModalGap()
        Column(Modifier.outlinedCard()) {
            SettingRow(label = "Your own length", stacked = true) {
                Column {
                    SpicyBipolarSlider(
                        value = settings.sleepMinutes, range = SLEEP_MINUTES, step = 5, onValueChange = { settings.sleepMinutes = it },
                        default = SLEEP_MINUTES.first, showValue = false,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(minutesText(settings.sleepMinutes), style = SpicyType.Body.copy(color = SpicyColors.TextPrimary, fontWeight = FontWeight.SemiBold), modifier = Modifier.weight(1f))
                        SpicyButton("Start", { start { SleepTimerService.start(context, settings.sleepMinutes) } })
                    }
                }
            }
            GroupDivider()
            if (SleepTimerService.FADES) {
                SettingRow(label = "Fade out", description = "How long the music gets quieter before it pauses.") {
                    SpicySelect(
                        value = settings.sleepFade.toString(),
                        options = FADES.map { it.toString() },
                        labels = FADES.map(::fadeText),
                        onChange = { settings.sleepFade = it.toInt() },
                    )
                }
                GroupDivider()
            }
            ToggleRow(
                label = "Let the song finish",
                checked = settings.sleepFinishSong,
                onCheckedChange = { settings.sleepFinishSong = it },
                description = "When the time is up, the song playing then still plays to its end.",
            )
        }
        if (timer != null) {
            Text("Changes here count from the next timer you set.", style = SpicyType.Caption.copy(color = SpicyColors.TextTertiary))
        }
    }
}

/** A heading over a grid of [labels], three to a row. */
@Composable
private fun Choices(heading: String, labels: List<String>, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(SpicySpacing.S1)) {
        Text(heading, style = SpicyType.Caption.copy(color = SpicyColors.TextTertiary))
        labels.indices.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S1)) {
                row.forEach { i -> Choice(labels[i], Modifier.weight(1f)) { onPick(i) } }
            }
        }
    }
}

@Composable
private fun Choice(label: String, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(SpicyRadii.Sm)
    Text(
        label,
        style = SpicyType.Body.copy(color = SpicyColors.TextPrimary, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
        maxLines = 1,
        modifier = modifier
            .clip(shape)
            .background(SpicyColors.TintBg)
            .border(1.dp, SpicyColors.Hairline, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = SpicySpacing.S1, vertical = 12.dp),
    )
}

internal fun minutesText(minutes: Int, short: Boolean = false): String = when {
    minutes >= 60 && minutes % 60 == 0 -> if (minutes == 60) "1 hour" else "${minutes / 60} hours"
    minutes >= 60 -> "${minutes / 60} h ${minutes % 60} min"
    short -> "$minutes min"
    minutes == 1 -> "1 minute"
    else -> "$minutes minutes"
}

private fun fadeText(seconds: Int): String = when {
    seconds == 0 -> "No fade"
    seconds < 60 -> "$seconds seconds"
    else -> minutesText(seconds / 60)
}

private val TIMES = listOf(15, 30, 45, 60, 90, 120)
private val SONGS = listOf(1, 2, 3, 4, 5, 10)
private val FADES = listOf(0, 5, 15, 30, 60, 120, 300)
/** How many more minutes a running timer's buttons give. */
private val MORE = listOf(5, 15)
