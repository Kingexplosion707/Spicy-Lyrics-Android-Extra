package com.tx24.spicyplayer.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.os.SystemClock
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.smooth.SmoothCheck
import com.tx24.spicyplayer.smooth.SmoothReport
import com.tx24.spicyplayer.smooth.SmoothWindow
import com.tx24.spicyplayer.smooth.WindowResult
import com.tx24.spicyplayer.smooth.percent
import com.tx24.spicyplayer.ui.components.Searchable
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
import kotlinx.coroutines.delay

/** What the page's row on Settings → Device says. */
@Composable
internal fun smoothCheckSummary(): String = when (val state = SmoothCheck.state) {
    SmoothCheck.State.Off -> "Find out why the app feels slow"
    is SmoothCheck.State.Measuring -> "Measuring now"
    is SmoothCheck.State.Done -> "${state.report.verdict} the last time"
}

/** Settings → Device → Smoothness check: half a minute of the phone being used, measured ([SmoothCheck]), and what came out. */
@Composable
internal fun SmoothCheckContent(settings: AppSettings) {
    val context = LocalContext.current
    val state = SmoothCheck.state
    val measuring = state is SmoothCheck.State.Measuring
    SettingRow(
        label = "Check for ${SmoothCheck.SECONDS} seconds",
        description = if (measuring) {
            "Measuring. Now do what feels slow: go to the home screen, change the song, pull down the control centre. Come back here after."
        } else {
            "Press Start, then use your phone and do what feels slow: go to the home screen, change the song, pull down the control centre."
        },
        searchDescription = "Lag, laggy, slow, stutter, jank, frames, FPS, performance: measure how smoothly the app runs on this phone.",
        icon = Icons.Rounded.Speed,
    ) {
        if (state is SmoothCheck.State.Measuring) {
            SpicyButton("Stop (${secondsUntil(state.untilMs)})", onClick = SmoothCheck::cancel)
        } else {
            SpicyButton(if (state is SmoothCheck.State.Done) "Again" else "Start", onClick = { SmoothCheck.start(context) })
        }
    }
    val report = (state as? SmoothCheck.State.Done)?.report ?: return
    SettingsSection("Result") {
        SettingRow(
            label = report.verdict,
            description = report.summary,
            icon = if (report.isSmooth) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
        )
        CopyReportRow(report)
    }
    val reliefs = reliefs(report.windows, settings)
    if (reliefs.isNotEmpty()) SettingsSection("What helps") {
        val open = LocalOpenSettingsPage.current
        SubPageCard {
            reliefs.forEachIndexed { i, relief ->
                if (i > 0) GroupDivider()
                GroupRow(Icons.Rounded.Tune, relief.page.path, relief.what) { open(relief.page) }
            }
        }
    }
    if (report.windows.isNotEmpty()) SettingsSection("What it drew") {
        report.windows.forEach { window ->
            Searchable("Smoothness check", window.name) {
                RankRow(
                    place = null, name = window.name, detail = window.pace,
                    value = if (window.counted > 0) "${window.lateShare.percent()} late" else "", share = window.lateShare,
                )
            }
        }
    }
    val most = report.work.firstOrNull()?.second ?: return
    SettingsSection("What the processor was busy with") {
        report.work.forEach { (work, share) ->
            Searchable("Smoothness check", work.label) {
                RankRow(place = null, name = work.label, detail = null, value = "${share.percent()} of a core", share = share / most)
            }
        }
    }
}

/** An option that makes one of the app's windows lighter to draw: the [page] it's on, and [what] to choose there. */
internal data class Relief(val page: SettingsPage, val what: String)

/** What helps the [windows] that came late, the one with the most late frames first, and what changes the whole app's looks last. */
internal fun reliefs(windows: List<WindowResult>, settings: AppSettings): List<Relief> = windows
    .filter { it.lateShare >= SmoothReport.SMOOTH }
    .sortedByDescending { it.late }
    .mapNotNull { relief(it, settings) }
    .distinct()
    .sortedBy { it.page == SettingsPage.Advanced }

/** Null where [window] is as light as the settings make it. */
private fun relief(window: WindowResult, settings: AppSettings): Relief? {
    val simpler = Relief(SettingsPage.Advanced, "Low performance mode, in More options").takeIf { !settings.lowPerformance }
    return when (window.kind) {
        SmoothWindow.Wallpaper ->
            if (settings.wallpaperFrames != FrameLimit.Saver && window.perSecond > MANY) Relief(SettingsPage.Wallpaper, FEWER_FRAMES) else simpler
        SmoothWindow.Edge -> Relief(SettingsPage.ScreenEdge, FEWER_FRAMES).takeIf { settings.edgeFrames != FrameLimit.Saver && window.perSecond > MANY }
        SmoothWindow.Floating, SmoothWindow.StatusBar ->
            Relief(SettingsPage.Device, "Smoother motion off, for fewer frames").takeIf { settings.highRefreshRate && window.perSecond > AT_60_HZ }
        SmoothWindow.Shade -> {
            val bent = settings.shadeBend > 0 && (settings.shadeDuo || settings.shadeStyle == ShadeStyle.LiquidGlass)
            if (bent) Relief(SettingsPage.ShadeLook, "Bend off is the lightest to draw") else simpler
        }
        SmoothWindow.App, SmoothWindow.AlwaysOn, SmoothWindow.Lock -> simpler
    }
}

private const val FEWER_FRAMES = "Frames a second: 30 is the lightest"
/** Clearly more frames a second than 30, and than a 60 Hz screen has. */
private const val MANY = 35f
private const val AT_60_HZ = 65f

@Composable
private fun CopyReportRow(report: SmoothReport) {
    val context = LocalContext.current
    var copied by remember(report) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }
    SettingRow(
        label = "Copy the report",
        description = "All the numbers, your phone's model and which features are on, for a bug report. Nothing about you or your music.",
        icon = Icons.Rounded.ContentCopy,
    ) {
        SpicyButton(if (copied) "Copied" else "Copy", onClick = {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            clipboard?.setPrimaryClip(ClipData.newPlainText("Spicy Lyrics Plus smoothness", report.text()))
            copied = clipboard != null
        })
    }
}

/** Whole seconds until [untilMs], counting down. */
@Composable
private fun secondsUntil(untilMs: Long): Int {
    fun left() = ((untilMs - SystemClock.elapsedRealtime() + 999L) / 1_000L).toInt().coerceAtLeast(0)
    var left by remember(untilMs) { mutableIntStateOf(left()) }
    LaunchedEffect(untilMs) {
        while (left > 0) {
            delay((untilMs - SystemClock.elapsedRealtime()).mod(1_000L).coerceAtLeast(20L))
            left = left()
        }
    }
    return left
}
