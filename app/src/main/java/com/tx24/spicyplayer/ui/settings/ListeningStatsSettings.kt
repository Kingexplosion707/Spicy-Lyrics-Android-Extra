package com.tx24.spicyplayer.ui.settings

import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Leaderboard
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.tx24.spicyplayer.stats.ListenBrainz
import com.tx24.spicyplayer.stats.ListeningLog
import com.tx24.spicyplayer.stats.ListeningTracker
import com.tx24.spicyplayer.stats.Scrobbler
import com.tx24.spicyplayer.ui.components.LocalSettingsQuery
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.SpicyTextField
import com.tx24.spicyplayer.ui.components.ToggleRow
import com.tx24.spicyplayer.ui.share.CardLine
import com.tx24.spicyplayer.ui.share.shareCard
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The periods the listening stats can show, as days back from today. */
internal enum class StatsPeriod(val label: String, val days: Long) {
    Week("Last 7 days", 7),
    Month("Last 30 days", 30),
    Year("Last 365 days", 365),
    All("All time", 100_000),
}

/** What the page shows of the history for one period. */
private class StatsView(
    val summary: ListeningLog.Summary,
    val step: ListeningLog.Step,
    val bars: List<ListeningLog.Bar>,
    val hours: LongArray,
    /** The days the period really covers: none from before the history began. */
    val days: Long,
    val streak: Int,
    val longest: Int,
)

/**
 * Listening stats: how much you listened to, when, and your top songs and artists, counted on
 * this phone from whatever plays, in any player. Off until switched on here; nothing is sent
 * anywhere.
 */
@Composable
internal fun ListeningStatsContent(settings: AppSettings) {
    val context = LocalContext.current
    // Rises when the history changes under the page, so it's read again.
    var version by remember { mutableIntStateOf(0) }
    ToggleRow(
        label = "Count what I listen to",
        checked = settings.listeningStats,
        onCheckedChange = {
            settings.listeningStats = it
            ListeningTracker.sync(context)
        },
        description = "Keeps your top songs and artists on this phone, from any player. The stats never leave the phone.",
        icon = Icons.Rounded.Insights,
    )
    ScrobbleRows(settings)
    val period = settings.statsPeriod
    SettingRow(
        label = "Period",
        description = "Which days the stats below cover.",
        icon = Icons.Rounded.CalendarMonth,
    ) {
        SpicySelect(
            value = period.name,
            options = StatsPeriod.entries.map { it.name },
            labels = StatsPeriod.entries.map { it.label },
            onChange = { settings.statsPeriod = StatsPeriod.valueOf(it) },
        )
    }
    SettingRow(
        label = "Rank by",
        description = "What puts a song or an artist on top.",
        icon = Icons.Rounded.Leaderboard,
    ) {
        SpicySelect(
            value = settings.statsRank.name,
            options = ListeningLog.Rank.entries.map { it.name },
            labels = listOf("Time", "Plays"),
            onChange = { settings.statsRank = ListeningLog.Rank.valueOf(it) },
        )
    }
    // A search through the settings has no use for the numbers.
    if (LocalSettingsQuery.current.isBlank()) {
        StatsNumbers(settings, version) { version++ }
    } else {
        HistoryRows(hasHistory = true) { version++ }
    }
}

@Composable
private fun StatsNumbers(settings: AppSettings, version: Int, onChanged: () -> Unit) {
    val context = LocalContext.current
    val period = settings.statsPeriod
    val rank = settings.statsRank
    var top by remember { mutableIntStateOf(TOP_FEW) }
    val log by produceState<ListeningLog?>(null, version) {
        ListeningTracker.countUpToNow(context)
        value = withContext(Dispatchers.IO) { ListeningTracker.log(context) }
    }
    val view by produceState<StatsView?>(null, log, period, rank) {
        val history = log ?: return@produceState
        value = withContext(Dispatchers.Default) { statsView(history, period, rank, ListeningTracker.today()) }
    }
    val stats = view ?: return
    val summary = stats.summary
    if (summary.songs == 0) {
        SettingRow(
            label = "Nothing counted yet",
            description = if (settings.listeningStats) "Play some music and come back."
                else "Switch it on above, and your listening is counted from then on.",
        )
    } else {
        StatTiles(
            listOf(
                ListeningLog.duration(summary.ms) to "listened",
                ListeningLog.duration(summary.ms / stats.days.coerceAtLeast(1)) to "a day",
                countOf(stats.streak, "day") to if (stats.longest > stats.streak) "in a row (most ${stats.longest})" else "in a row",
                "%,d".format(summary.plays) to if (summary.plays == 1) "play" else "plays",
                "%,d".format(summary.songs) to if (summary.songs == 1) "song" else "songs",
                "%,d".format(summary.artists) to (if (summary.artists == 1) "artist" else "artists") + summary.newArtists?.takeIf { it > 0 }?.let { " ($it new)" }.orEmpty(),
            ),
        )
        val bars = remember(stats) { timeBars(stats.bars, stats.step) }
        if (bars.size > 1) {
            val best = remember(stats) { bars.maxBy { it.ms } }
            TimeChart(
                title = when (stats.step) { ListeningLog.Step.Day -> "Each day"; ListeningLog.Step.Week -> "Each week"; ListeningLog.Step.Month -> "Each month" },
                summary = "Most: ${best.name}, ${ListeningLog.duration(best.ms)}",
                bars = bars,
            )
        }
        if (stats.hours.any { it > 0 }) {
            val clock24 = remember { DateFormat.is24HourFormat(context) }
            val hours = remember(stats, clock24) { hourBars(stats.hours, clock24) }
            TimeChart(title = "Time of day", summary = "Mostly ${hours.maxBy { it.ms }.name}", bars = hours)
        }
        val byPlays = rank == ListeningLog.Rank.Plays
        fun amount(row: ListeningLog.Row) = if (byPlays) row.plays.toLong() else row.ms
        fun value(row: ListeningLog.Row) = if (byPlays) countOf(row.plays, "play") else ListeningLog.duration(row.ms)
        fun other(row: ListeningLog.Row) = if (byPlays) ListeningLog.duration(row.ms) else countOf(row.plays, "play")
        SettingsSection("Top artists") {
            Column {
                val most = amount(summary.topArtists.first()).coerceAtLeast(1)
                summary.topArtists.take(top).forEachIndexed { index, row ->
                    RankRow(index + 1, row.name, other(row), value(row), amount(row) / most.toFloat())
                }
            }
        }
        SettingsSection("Top songs") {
            Column {
                val most = amount(summary.topSongs.first()).coerceAtLeast(1)
                summary.topSongs.take(top).forEachIndexed { index, row ->
                    RankRow(index + 1, row.name, "${row.detail} · ${other(row)}", value(row), amount(row) / most.toFloat())
                }
            }
        }
        if (top < TOP_MANY && maxOf(summary.songs, summary.artists) > top) {
            SettingRow(label = "Longer lists", description = "Up to $TOP_MANY artists and songs.") {
                SpicyButton("Show more", onClick = { top = TOP_MANY })
            }
        }
        val scope = rememberCoroutineScope()
        fun share(title: String, rows: List<ListeningLog.Row>, songs: Boolean) {
            val lines = rows.take(SHARED).mapIndexed { i, row -> CardLine("${i + 1}. ${row.name}", if (songs) "${row.detail} · ${value(row)}" else value(row)) }
            scope.launch {
                val shared = shareCard(context, settings, lines, title, "${period.label} · ${ListeningLog.duration(summary.ms)}", cover = null)
                if (!shared) Toast.makeText(context, "Couldn't make the picture", Toast.LENGTH_SHORT).show()
            }
        }
        SettingRow(
            label = "Share as a picture",
            description = "Your top $SHARED of this period on a card, in the shape last picked in Share lyrics.",
            icon = Icons.Rounded.Share,
            stacked = true,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
                SpicyButton("Top songs", onClick = { share("My top songs", summary.topSongs, songs = true) })
                SpicyButton("Top artists", onClick = { share("My top artists", summary.topArtists, songs = false) })
            }
        }
    }
    HistoryRows(hasHistory = log?.isEmpty == false, onChanged)
}

/** Keeping a copy of the history as a file, bringing one back, and forgetting it all. */
@Composable
private fun HistoryRows(hasHistory: Boolean, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    fun say(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val text = ListeningTracker.log(context).toJson()
                    context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
                }.getOrDefault(false)
            }
            say(if (done) "Copy saved" else "Couldn't save the copy")
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val text = context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }.orEmpty()
                    ListeningTracker.restore(context, text)
                }.getOrDefault(false)
            }
            say(if (done) "Brought back" else "That file isn't a listening history")
            if (done) onChanged()
        }
    }
    // Cleared with a second tap only, soon after the first.
    var sure by remember { mutableStateOf(false) }
    LaunchedEffect(sure) {
        if (sure) {
            delay(4_000)
            sure = false
        }
    }
    SettingsSection("History") {
        SettingRow(
            label = "Keep a copy",
            description = "Saves the history as a file, for a new phone. Settings exports don't have it. Bringing a copy back adds what's missing here.",
            icon = Icons.Rounded.SaveAlt,
            stacked = true,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
                SpicyButton("Save a copy", enabled = hasHistory, onClick = { runCatching { export.launch("spicy-lyrics-listening.json") } })
                SpicyButton("Bring one back", onClick = { runCatching { import.launch(arrayOf("application/json", "text/*", "application/octet-stream")) } })
            }
        }
        if (hasHistory) {
            SettingRow(
                label = "Clear listening history",
                description = "Forgets everything counted so far.",
                icon = Icons.Rounded.DeleteSweep,
            ) {
                SpicyButton(if (sure) "Tap again to clear" else "Clear", onClick = {
                    if (!sure) {
                        sure = true
                    } else {
                        sure = false
                        scope.launch {
                            withContext(Dispatchers.IO) { runCatching { ListeningTracker.clear(context) } }
                            onChanged()
                        }
                    }
                })
            }
        }
    }
}

private fun statsView(log: ListeningLog, period: StatsPeriod, rank: ListeningLog.Rank, today: Long): StatsView {
    val from = maxOf(today - period.days + 1, log.firstDay ?: today)
    val days = today - from + 1
    // A short period keeps its empty days, so the bars stay where they are as it fills up.
    val chartFrom = if (period.days <= 31) today - period.days + 1 else minOf(from, today - 6)
    val step = when {
        today - chartFrom < 35 -> ListeningLog.Step.Day
        today - chartFrom < 182 -> ListeningLog.Step.Week
        else -> ListeningLog.Step.Month
    }
    return StatsView(
        summary = log.summary(today - period.days + 1, today, TOP_MANY, rank),
        step = step,
        bars = log.bars(chartFrom, today, step),
        hours = log.hours(from, today),
        days = days,
        streak = log.streak(today),
        longest = log.longestStreak(),
    )
}

/** The bars with their names: a short one under some of them, a full one for reading a bar out. */
internal fun timeBars(bars: List<ListeningLog.Bar>, step: ListeningLog.Step, locale: Locale = Locale.getDefault()): List<TimeBar> {
    val medium = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    return bars.mapIndexed { i, bar ->
        val first = LocalDate.ofEpochDay(bar.first)
        val fromEnd = bars.lastIndex - i
        val label = when (step) {
            // A week has room for every day's name; a month for one a week.
            ListeningLog.Step.Day -> when {
                bars.size <= 8 -> first.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                fromEnd % 7 == 0 -> "${first.dayOfMonth} ${first.month.getDisplayName(TextStyle.SHORT, locale)}"
                else -> ""
            }
            ListeningLog.Step.Week -> if (fromEnd % (bars.size / 5 + 1) == 0) "${first.dayOfMonth} ${first.month.getDisplayName(TextStyle.SHORT, locale)}" else ""
            ListeningLog.Step.Month -> if (fromEnd % (bars.size / 7 + 1) == 0) first.month.getDisplayName(TextStyle.SHORT, locale) else ""
        }
        val name = when (step) {
            ListeningLog.Step.Day -> "${first.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)} ${medium.format(first)}"
            ListeningLog.Step.Week -> "Week of ${medium.format(first)}"
            ListeningLog.Step.Month -> "${first.month.getDisplayName(TextStyle.FULL, locale)} ${first.year}"
        }
        TimeBar(bar.ms, label, name)
    }
}

/** The day's hours as bars: a name under every sixth. */
internal fun hourBars(hours: LongArray, clock24: Boolean): List<TimeBar> = hours.mapIndexed { hour, ms ->
    TimeBar(ms, if (hour % 6 == 0) hourName(hour, clock24) else "", "${hourName(hour, clock24)} to ${hourName((hour + 1) % 24, clock24)}")
}

private fun hourName(hour: Int, clock24: Boolean): String =
    if (clock24) "%02d:00".format(hour) else "${(hour + 11) % 12 + 1} ${if (hour < 12) "am" else "pm"}"

private fun countOf(count: Int, what: String) = if (count == 1) "1 $what" else "%,d ${what}s".format(count)

private const val TOP_FEW = 10
private const val TOP_MANY = 50
/** Places on a shared card. */
private const val SHARED = 5

/**
 * Scrobbling to ListenBrainz ([Scrobbler]): the switch, and the user's own token with a check that
 * ListenBrainz knows it.
 */
@Composable
private fun ScrobbleRows(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(Scrobbler.token(context)) }
    var checking by remember { mutableStateOf(false) }
    ToggleRow(
        label = "Scrobble to ListenBrainz",
        checked = settings.scrobbleListenBrainz,
        onCheckedChange = {
            settings.scrobbleListenBrainz = it
            ListeningTracker.sync(context)
        },
        description = "Sends each song you've heard half of (or four minutes of) to your ListenBrainz account: its title, " +
            "artist, album, length and when you heard it. From any player, with or without the stats above.",
        icon = Icons.Rounded.Publish,
    )
    if (!settings.scrobbleListenBrainz) return
    SettingRow(
        label = "User token",
        description = "From your ListenBrainz settings page. Kept on this phone, out of settings exports.",
        icon = Icons.Rounded.Key,
        stacked = true,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            SpicyTextField(
                token,
                {
                    token = it.trim()
                    Scrobbler.setToken(context, token)
                    ListeningTracker.sync(context)
                },
                placeholder = "Token",
                modifier = Modifier.weight(1f),
            )
            if (token.isBlank()) {
                SpicyButton("Get one", external = true, onClick = { openUrl(context, ListenBrainz.TOKEN_URL) })
            } else {
                SpicyButton(if (checking) "Checking" else "Check", enabled = !checking, onClick = {
                    checking = true
                    scope.launch {
                        val user = Scrobbler.validate(token)
                        checking = false
                        Toast.makeText(
                            context,
                            if (user != null) "ListenBrainz knows this token: $user" else "ListenBrainz didn't accept this token (or can't be reached)",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                })
            }
        }
    }
}
