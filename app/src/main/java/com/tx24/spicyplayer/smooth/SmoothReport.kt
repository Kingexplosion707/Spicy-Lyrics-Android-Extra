package com.tx24.spicyplayer.smooth

import java.util.BitSet
import java.util.Locale
import kotlin.math.ceil

/** A frame that takes longer than this comes late on any screen. */
internal const val LATE_MS = 17

/** The frames of one window (or of several drawn alike): how many, and how long each took to the millisecond. */
internal class FrameTally {
    private val counts = IntArray(LONGEST_MS + 1)
    private val seconds = BitSet()
    /** How many were drawn, timed or not. */
    var drawn = 0
        private set
    var timed = 0
        private set
    var worstMs = 0L
        private set

    /** One was drawn, [sinceStartMs] after the check began. */
    fun drew(sinceStartMs: Long) {
        drawn++
        seconds.set((sinceStartMs / 1_000L).toInt().coerceAtLeast(0))
    }

    /** One was handed over [ms] after the screen asked for it. */
    fun took(ms: Long) {
        timed++
        counts[ms.coerceIn(0L, LONGEST_MS.toLong()).toInt()]++
        worstMs = maxOf(worstMs, ms)
    }

    /** The same kind of window beside this one. */
    fun add(other: FrameTally) {
        drawn += other.drawn
        timed += other.timed
        worstMs = maxOf(worstMs, other.worstMs)
        seconds.or(other.seconds)
        for (ms in counts.indices) counts[ms] += other.counts[ms]
    }

    /** How many a second, of the seconds in which it drew at all. */
    val perSecond: Float get() = drawn / seconds.cardinality().coerceAtLeast(1).toFloat()

    /** How long [share] of them took at most, in ms. */
    fun within(share: Float): Int {
        val wanted = ceil(timed * share).toInt().coerceAtLeast(1)
        var seen = 0
        for (ms in counts.indices) {
            seen += counts[ms]
            if (seen >= wanted) return ms
        }
        return 0
    }

    val late: Int get() = (LATE_MS..LONGEST_MS).sumOf { counts[it] }

    private companion object {
        const val LONGEST_MS = 500
    }
}

/** What Android itself made of a window's frames, where it says (Android 16 and later). */
internal class Judged {
    var frames = 0
        private set
    /** Late because the app took too long. */
    var byApp = 0
        private set
    /** Late for what comes after the app, while Android put the screen together. */
    var byOthers = 0
        private set

    /** One frame and Android's marks for it: none on time, 2 for the app, 1 and 4 for what comes after. */
    fun took(marks: Int) {
        frames++
        if (marks and LATE_BY_APP != 0) byApp++ else if (marks != 0) byOthers++
    }

    fun add(other: Judged) {
        frames += other.frames
        byApp += other.byApp
        byOthers += other.byOthers
    }

    private companion object {
        const val LATE_BY_APP = 2
    }
}

/** Where the time of a window's frames went, where Android says so. In ns, all of them added up. */
internal class FrameParts {
    var frames = 0
        private set
    private var waited = 0L
    private var main = 0L
    private var drawing = 0L
    private var chip = 0L
    private var chipFrames = 0

    /** One frame: [waited] for the app's own thread to be free, then [main] on it, [drawing] on the one that draws, and [chip] on the graphics chip (0 unsaid). */
    fun took(waited: Long, main: Long, drawing: Long, chip: Long) {
        frames++
        this.waited += waited
        this.main += main
        this.drawing += drawing
        if (chip > 0L) {
            this.chip += chip
            chipFrames++
        }
    }

    fun add(other: FrameParts) {
        frames += other.frames
        waited += other.waited
        main += other.main
        drawing += other.drawing
        chip += other.chip
        chipFrames += other.chipFrames
    }

    /** A frame's on average, in words. */
    val summary: String get() = buildString {
        fun ms(total: Long, of: Int) = (total / 1e6f / of.coerceAtLeast(1)).short()
        append("On average ${ms(waited, frames)} ms waiting, ${ms(main, frames)} on the app's own thread, ${ms(drawing, frames)} drawing")
        if (chipFrames > 0) append(", ${ms(chip, chipFrames)} on the graphics chip")
        append('.')
    }
}

/** What one of the app's threads has had of the processor, and how long it stood ready without getting any. */
internal data class ThreadTime(val name: String, val ranMs: Float, val waitedMs: Float)

/** From what Linux keeps on a thread: its [stat] line, and the finer [schedstat] where the phone has it. */
internal fun threadTime(stat: String, schedstat: String?): ThreadTime? {
    val name = stat.substringAfter('(', "").substringBeforeLast(')', "")
    if (name.isEmpty()) return null
    val exact = schedstat?.trim()?.split(' ')?.mapNotNull { it.toLongOrNull() }
    if (exact != null && exact.size >= 2) return ThreadTime(name, exact[0] / 1e6f, exact[1] / 1e6f)
    // Its own time and the time Android worked for it, in hundredths of a second.
    val fields = stat.substringAfterLast(')').trim().split(' ')
    val ticks = (fields.getOrNull(11)?.toLongOrNull() ?: return null) + (fields.getOrNull(12)?.toLongOrNull() ?: return null)
    return ThreadTime(name, ticks * 10f, 0f)
}

/** What a thread is for, going by its name. */
internal enum class Work(val label: String, private vararg val threads: String) {
    Main("The app's own thread", MAIN_THREAD),
    Drawing("Drawing", "RenderThread"),
    Shapes("Painting what the graphics chip can't", "hwuiTask"),
    Videos("Videos and sound", "MediaCodec", "CodecLooper", "ExoPlayer", "Exo", "Loader:", "Audio", "AAudio"),
    Web("Web pages", "Chrome", "Cr", "ThreadPoolForeg", "Compositor", "VizWebView"),
    Calls("Answering Android and other apps", "binder:", "HwBinder:"),
    Memory("Clearing up memory", "HeapTaskDaemon", "FinalizerDaemon", "FinalizerWatchd", "ReferenceQueueD"),
    Compiling("Compiling its own code", "Jit thread pool", "Profile Saver"),
    Background("Work in the background"),
    ;

    companion object {
        fun of(thread: String): Work = entries.firstOrNull { work -> work.threads.any(thread::startsWith) } ?: Background
    }
}

/** What [threadTime]s call the main thread, whose own name is a piece of the app's. */
internal const val MAIN_THREAD = "main"

/** Something the main thread did that took long, each time it did. */
internal class LongWork(val name: String) {
    var times = 0
        private set
    var totalMs = 0f
        private set
    var worstMs = 0f
        private set

    fun took(ms: Float) {
        times++
        totalMs += ms
        worstMs = maxOf(worstMs, ms)
    }
}

/** One time the main thread was held up, and [where] it was in the code meanwhile (the innermost first). */
internal class Holdup(val ms: Float, val name: String, val where: List<String>)

/** What the main thread is about to do, out of the line Android logs for it, without what differs from one time to the next. */
internal fun workName(line: String): String {
    val handler = line.substringAfter('(', "").substringBefore(')')
    // Worded some other way: as it is.
    if (handler.isEmpty() || '}' !in line) return line.replace(OBJECT_ID, "").take(LONGEST_NAME)
    val rest = line.substringAfter('}').trim()
    val callback = rest.substringBeforeLast(": ", rest)
    val what = if (callback == "null") rest.substringAfterLast(": ", "").let { if (it.isEmpty()) "" else " $it" } else " › $callback"
    return (handler + what).replace(OBJECT_ID, "").take(LONGEST_NAME)
}

private val OBJECT_ID = Regex("@[0-9a-f]+")
private const val LONGEST_NAME = 200

/** How much of the app's code Android has compiled and has in use, in bytes, from the list of what's in the app's memory. */
internal fun compiledCode(maps: Sequence<String>): Long = maps
    .filter { it.endsWith("/base.odex") && it.substringAfter(' ').startsWith("r-x") }
    .sumOf { line ->
        val (from, to) = line.substringBefore(' ').split('-')
        to.toLong(16) - from.toLong(16)
    }

/** The kinds of window the app has. */
internal enum class SmoothWindow(val label: String) {
    App("The app itself"),
    Floating("Floating lyrics"),
    StatusBar("Status bar lyrics"),
    Edge("Edge light"),
    Wallpaper("Live wallpaper"),
    AlwaysOn("Always-on display"),
    Shade("Control centre"),
    Lock("Lock screen"),
}

/** One kind of window, [windows] of them at most at a time: its frames, and what Android says of them where it does. */
internal class WindowResult(val kind: SmoothWindow, val windows: Int, val tally: FrameTally, val judged: Judged, val parts: FrameParts) {
    val name: String get() = kind.label
    val perSecond: Float get() = tally.perSecond / windows.coerceAtLeast(1)

    /** Of how many frames is known whether they were late: Android's word for it, else what was timed here. */
    val counted: Int get() = if (judged.frames > 0) judged.frames else tally.timed
    /** The app's own doing. */
    val late: Int get() = if (judged.frames > 0) judged.byApp else tally.late
    val lateShare: Float get() = if (counted == 0) 0f else late / counted.toFloat()

    /** How often it drew and how long that took, in a few words. */
    val pace: String get() = "${perSecond.short()} frames a second" + if (tally.timed > 0) ", a usual one in ${tally.within(0.5f)} ms" else ""

    /** In words. */
    val summary: String get() = buildString {
        append("${tally.drawn.thousands()} frames, ${perSecond.short()} a second.")
        if (tally.timed > 0) append(" A usual one took ${tally.within(0.5f)} ms, one in twenty over ${tally.within(0.95f)}, the longest ${tally.worstMs}.")
        if (counted > 0) append(" ${lateShare.percent().sentence()} came late.")
    }
}

/** What a check found in [seconds]. */
internal class SmoothReport(
    val seconds: Float,
    /** The busiest first. */
    val windows: List<WindowResult>,
    /** All the processor time the app had, in ms: threads that have ended since are in this alone. */
    val ranMs: Float,
    val threads: List<ThreadTime>,
    /** What held the main thread up the longest, first. */
    val long: List<LongWork>,
    /** The worst of those, one by one. */
    val holdups: List<Holdup>,
    /** The app, the phone, and what was switched on. */
    val facts: List<Pair<String, String>>,
    /** What else slowed it down, each a sentence. */
    val notes: List<String> = emptyList(),
) {
    /** Of one core. */
    val processor: Float get() = share(ranMs)
    fun share(ms: Float): Float = ms / (seconds * 1_000f)

    /** What the processor was busy with, the most first; what's too little to matter is left out. */
    val work: List<Pair<Work, Float>> = threads.groupBy { Work.of(it.name) }
        .map { (work, of) -> work to share(of.sumOf { it.ranMs.toDouble() }.toFloat()) }
        .filter { it.second >= 0.005f }
        .sortedByDescending { it.second }

    private val counted = windows.sumOf { it.counted }
    val lateShare: Float = if (counted == 0) 0f else windows.sumOf { it.late } / counted.toFloat()

    /** Nothing to put right: next to no frame came late, or none could be told to have. */
    val isSmooth: Boolean = lateShare < SMOOTH

    val verdict: String = when {
        windows.isEmpty() -> "Nothing was drawn"
        counted == 0 -> "Measured"
        isSmooth -> "Smooth"
        lateShare < 0.10f -> "Mostly smooth"
        else -> "Not smooth"
    }

    val summary: String get() = buildString {
        if (windows.isEmpty()) append("The app had nothing on screen. ")
        else if (counted > 0) append("${lateShare.percent().sentence()} of ${counted.thousands()} frames came late. ")
        append("The app kept ${processor.percent()} of one processor core busy.")
        notes.forEach { append(" $it") }
    }

    /** All of it as text, to be sent to whoever looks into it. */
    fun text(): String = buildString {
        appendLine("Smoothness check, ${seconds.short()} s: $verdict. $summary")
        facts.forEach { (name, value) -> appendLine("$name: $value") }
        appendLine()
        appendLine("Windows")
        if (windows.isEmpty()) appendLine("  none")
        windows.forEach { window ->
            append("  ${window.name}")
            if (window.windows > 1) append(" (${window.windows} windows)")
            appendLine(": ${window.summary}")
            window.judged.takeIf { it.frames > 0 }?.let {
                appendLine("    Android counted ${it.frames.thousands()}: ${it.byApp} late by the app, ${it.byOthers} by what comes after it.")
            }
            window.parts.takeIf { it.frames > 0 }?.let { appendLine("    ${it.summary}") }
        }
        appendLine()
        appendLine("Processor, % of one core")
        work.forEach { (work, share) -> appendLine("  ${work.label}: ${(share * 100f).short()}") }
        appendLine("Threads, % of one core (and ready but waiting for one)")
        threads.filter { share(it.ranMs) >= 0.002f || share(it.waitedMs) >= 0.005f }.take(MOST_THREADS).forEach {
            appendLine("  ${it.name}: ${(share(it.ranMs) * 100f).short()} (${(share(it.waitedMs) * 100f).short()})")
        }
        appendLine()
        appendLine("Longest on the app's own thread, ms (times, in all)")
        if (long.isEmpty()) appendLine("  nothing over ${LONG_MS.short()}")
        long.take(MOST_LONG).forEach { appendLine("  ${it.worstMs.short()} (${it.times}, ${it.totalMs.short()}): ${it.name}") }
        holdups.filter { it.where.isNotEmpty() }.forEach { holdup ->
            appendLine()
            appendLine("${holdup.ms.short()} ms: ${holdup.name}")
            holdup.where.take(DEEPEST).forEach { appendLine("  $it") }
        }
    }.trimEnd()

    companion object {
        /** From how long on something the main thread does counts as holding it up: about a frame at 120 Hz. */
        const val LONG_MS = 8f
        /** From this share of late frames on, it shows. */
        const val SMOOTH = 0.03f
        private const val MOST_THREADS = 16
        private const val MOST_LONG = 12
        private const val DEEPEST = 40
    }
}

private fun Float.short(): String = if (this >= 10f) "%.0f".format(Locale.ENGLISH, this) else "%.1f".format(Locale.ENGLISH, this)
private fun Int.thousands(): String = "%,d".format(Locale.ENGLISH, this)
internal fun Float.percent(): String = (this * 100f).let { if (it > 0f && it < 1f) "under 1%" else "%.0f%%".format(Locale.ENGLISH, it) }
private fun String.sentence(): String = replaceFirstChar { it.uppercase() }
