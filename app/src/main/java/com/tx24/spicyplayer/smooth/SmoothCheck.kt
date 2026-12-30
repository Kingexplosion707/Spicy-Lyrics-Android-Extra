package com.tx24.spicyplayer.smooth

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.FrameMetrics
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tx24.spicyplayer.SpicyLyricsApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The smoothness check (Settings → Device): for [SECONDS] seconds of the phone being used, how long
 * every window of the app takes for its frames, what the processor is busy with, and what holds up
 * the app's own thread ([SmoothReport]). Between checks it only keeps a list of the windows there
 * are ([watch]). Main thread only.
 */
internal object SmoothCheck {
    const val SECONDS = 30

    sealed interface State {
        data object Off : State
        /** Until [untilMs] ([SystemClock.elapsedRealtime]). */
        class Measuring(val untilMs: Long) : State
        class Done(val report: SmoothReport) : State
    }

    var state by mutableStateOf<State>(State.Off)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val attached = ArrayList<Watched>()
    /** Those of this check, the ones that have gone again included. */
    private var measured: ArrayList<Watched>? = null
    private var startedAt = 0L
    private var job: Job? = null

    /** [view] is all of one of the app's windows ([window], where it is one with a frame of its own), for as long as it's up. */
    fun watch(kind: SmoothWindow, view: View, window: Window? = null) {
        val watched = Watched(kind, view, window)
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                attached += watched
                measured?.let { it += watched; watched.begin() }
            }

            override fun onViewDetachedFromWindow(v: View) {
                watched.end()
                attached -= watched
            }
        })
        if (view.isAttachedToWindow) attached += watched
    }

    fun start(context: Context) {
        if (state is State.Measuring) return
        val app = context.applicationContext
        state = State.Measuring(SystemClock.elapsedRealtime() + SECONDS * 1_000L)
        job = scope.launch {
            val before = withContext(Dispatchers.IO) { threadTimes() }
            val ranBefore = Process.getElapsedCpuTime()
            startedAt = SystemClock.uptimeMillis()
            val log = MainThreadLog(Looper.getMainLooper().thread)
            measured = ArrayList(attached)
            attached.forEach { it.begin() }
            Looper.getMainLooper().setMessageLogging(log)
            try {
                repeat(SECONDS) {
                    delay(1_000L)
                    measured?.forEach(Watched::flush)
                }
                val seconds = (SystemClock.uptimeMillis() - startedAt) / 1_000f
                val ran = (Process.getElapsedCpuTime() - ranBefore).toFloat()
                val after = withContext(Dispatchers.IO) { threadTimes() }
                // What Android says of the last frames takes a moment to arrive.
                delay(LAST_WORD_MS)
                val threads = after.map { (id, now) ->
                    val then = before[id]
                    if (then == null) now else now.copy(ranMs = now.ranMs - then.ranMs, waitedMs = now.waitedMs - then.waitedMs)
                }.sortedByDescending { it.ranMs }
                val (checking, others) = threads.partition { it.name == MainThreadLog.WATCHER }
                val (facts, notes) = withContext(Dispatchers.IO) { smoothFacts(app) to slowedBy(app) }
                state = State.Done(
                    SmoothReport(
                        seconds, results(), (ran - checking.sumOf { it.ranMs.toDouble() }.toFloat()).coerceAtLeast(0f), others,
                        log.longest(), log.holdups(), facts, notes,
                    ),
                )
                if (!SpicyLyricsApplication.visible) {
                    Toast.makeText(app, "The smoothness check is done. The result is in the settings, under Device.", Toast.LENGTH_LONG).show()
                }
            } finally {
                Looper.getMainLooper().setMessageLogging(null)
                log.stop()
                measured?.forEach(Watched::end)
                measured = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
        state = State.Off
    }

    private fun results(): List<WindowResult> = measured.orEmpty().groupBy { it.kind }.mapNotNull { (kind, all) ->
        val tally = FrameTally()
        val judged = Judged()
        val parts = FrameParts()
        all.forEach {
            tally.add(it.tally)
            judged.add(it.judged)
            parts.add(it.parts)
        }
        WindowResult(kind, attached.count { it.kind == kind }.coerceAtLeast(1), tally, judged, parts).takeIf { tally.drawn > 0 }
    }.sortedByDescending { it.tally.drawn }

    /** By thread; the main one under [MAIN_THREAD]. */
    private fun threadTimes(): Map<Int, ThreadTime> = File("/proc/self/task").listFiles().orEmpty().mapNotNull { dir ->
        val id = dir.name.toIntOrNull() ?: return@mapNotNull null
        // A thread can end while its files are being read.
        val time = runCatching {
            threadTime(File(dir, "stat").readText(), runCatching { File(dir, "schedstat").readText() }.getOrNull())
        }.getOrNull() ?: return@mapNotNull null
        id to if (id == Process.myPid()) time.copy(name = MAIN_THREAD) else time
    }.toMap()

    /** One window, and its frames while a check runs. */
    private class Watched(val kind: SmoothWindow, private val view: View, private val window: Window?) : ViewTreeObserver.OnDrawListener {
        var tally = FrameTally()
            private set
        var judged = Judged()
            private set
        var parts = FrameParts()
            private set
        private var measuring = false
        private var drawnAt = 0L
        /** Android tells of the frame after the one it's asked in, so the asking is always one ahead. */
        private var next: Handover? = null
        private var clock: FrameClock? = null
        private val judges = ArrayList<Judge>()

        fun begin() {
            if (measuring) return
            measuring = true
            tally = FrameTally()
            judged = Judged()
            parts = FrameParts()
            drawnAt = 0L
            view.viewTreeObserver.addOnDrawListener(this)
            ask()
            if (window != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) clock = FrameClock(window, parts)
        }

        fun end() {
            if (!measuring) return
            measuring = false
            next = null
            view.viewTreeObserver.takeIf { it.isAlive }?.removeOnDrawListener(this)
            clock?.let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) it.stop() }
            clock = null
            judges.forEach { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) it.stop() }
            judges.clear()
        }

        /** Android keeps what it makes of the frames to itself for a while, unless it's asked for it. */
        fun flush() = judges.forEach { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) it.flush() }

        override fun onDraw() {
            val now = SystemClock.uptimeMillis()
            tally.drew(now - startedAt)
            // A window that was hidden comes back with a surface of its own, judged by itself.
            if (now - drawnAt > REST_MS && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) judges += Judge(view, judged)
            drawnAt = now
            // While a frame is made, the time the screen asked for it.
            next?.askedAt = AnimationUtils.currentAnimationTimeMillis()
            ask()
        }

        private fun ask() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) Handover().let { next = it; view.viewTreeObserver.registerFrameCommitCallback(it) }
        }

        /** Runs once a frame has been handed over to the screen. */
        private inner class Handover : Runnable {
            var askedAt = 0L

            override fun run() {
                if (!measuring) return
                if (askedAt != 0L) tally.took(SystemClock.uptimeMillis() - askedAt)
                // Spent on a frame that was never drawn: ask for the next.
                else if (this === next) ask()
            }
        }
    }

    /** Where the time of a frame goes, which Android only says of a [Window]'s. */
    @RequiresApi(Build.VERSION_CODES.O)
    private class FrameClock(private val window: Window, private val parts: FrameParts) : Window.OnFrameMetricsAvailableListener {
        init {
            runCatching { window.addOnFrameMetricsAvailableListener(this, main) }
        }

        override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropped: Int) {
            fun of(vararg parts: Int) = parts.sumOf { metrics.getMetric(it).coerceAtLeast(0L) }
            parts.took(
                waited = of(FrameMetrics.UNKNOWN_DELAY_DURATION),
                main = of(FrameMetrics.INPUT_HANDLING_DURATION, FrameMetrics.ANIMATION_DURATION, FrameMetrics.LAYOUT_MEASURE_DURATION, FrameMetrics.DRAW_DURATION),
                drawing = of(FrameMetrics.SYNC_DURATION, FrameMetrics.COMMAND_ISSUE_DURATION, FrameMetrics.SWAP_BUFFERS_DURATION),
                chip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) of(FrameMetrics.GPU_DURATION) else 0L,
            )
        }

        fun stop() { runCatching { window.removeOnFrameMetricsAvailableListener(this) } }
    }

    /** What Android itself makes of a window's frames once they've been on the screen. */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private class Judge(view: View, judged: Judged) {
        private val registration = runCatching {
            view.rootSurfaceControl?.registerOnJankDataListener({ main.post(it) }) { frames -> frames.forEach { judged.took(it.jankType) } }
        }.getOrNull()

        fun flush() { runCatching { registration?.flush() } }
        fun stop() { runCatching { registration?.removeAfter(0L) } }
    }

    /** Without a frame for this long, a window may have been hidden in between. */
    private const val REST_MS = 300L
    private const val LAST_WORD_MS = 250L
}
