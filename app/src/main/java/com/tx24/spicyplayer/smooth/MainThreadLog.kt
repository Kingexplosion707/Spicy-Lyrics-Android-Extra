package com.tx24.spicyplayer.smooth

import android.util.Printer
import kotlin.concurrent.thread

/**
 * Hears from Android what the [main] thread starts on and when it's done, and keeps what took
 * long. A thread of its own looks where in the code the main one is each time it's held up.
 */
internal class MainThreadLog(main: Thread, private val clockNs: () -> Long = System::nanoTime) : Printer {
    private class Caught(val beganAt: Long, val where: Array<StackTraceElement>)

    private val found = HashMap<String, LongWork>()
    private val worst = ArrayList<Holdup>()
    private var what = ""
    /** When what it's doing now began, 0 between two. */
    @Volatile private var beganAt = 0L
    @Volatile private var caught: Caught? = null
    @Volatile private var over = false

    init {
        thread(name = WATCHER, isDaemon = true) { look(main) }
    }

    private fun look(main: Thread) {
        var seen = 0L
        var again = 0L
        while (!over) {
            Thread.sleep(LOOK_MS)
            val since = beganAt
            if (since == 0L) continue
            val ran = clockNs() - since
            // Looked at once it's long, then each time it has taken twice as long.
            if (ran < if (since == seen) again else LONG_NS) continue
            val where = main.stackTrace
            if (beganAt != since) continue
            caught = Caught(since, where)
            seen = since
            again = ran * 2
        }
    }

    /** Android's line before each thing the main thread does, and the one after it. */
    override fun println(line: String) {
        val now = clockNs()
        if (line.startsWith('>')) {
            what = line
            beganAt = now
            return
        }
        val since = beganAt
        beganAt = 0L
        val ms = (now - since) / 1e6f
        if (since == 0L || ms < SmoothReport.LONG_MS) return
        val name = workName(what)
        found.getOrPut(name) { LongWork(name) }.took(ms)
        if (worst.size == WORST && ms <= worst.last().ms) return
        val where = caught?.takeIf { it.beganAt == since }?.where.orEmpty()
        worst += Holdup(ms, name, where.map { "${it.className}.${it.methodName}:${if (it.isNativeMethod) "native" else it.lineNumber}" })
        worst.sortByDescending { it.ms }
        if (worst.size > WORST) worst.removeAt(WORST)
    }

    fun stop() { over = true }

    /** What held it up the longest in all, first. */
    fun longest(): List<LongWork> = found.values.sortedByDescending { it.totalMs }

    /** The worst single times, first. */
    fun holdups(): List<Holdup> = worst.toList()

    companion object {
        /** Its own thread, which the report leaves out. */
        const val WATCHER = "SmoothCheck"
        private const val LOOK_MS = 4L
        private const val LONG_NS = (SmoothReport.LONG_MS * 1e6f).toLong()
        private const val WORST = 5
    }
}
