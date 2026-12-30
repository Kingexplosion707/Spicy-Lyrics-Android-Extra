package com.tx24.spicyplayer.smooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothReportTest {
    private fun tally(vararg ms: Long) = FrameTally().apply { ms.forEachIndexed { i, it -> drew(i * 16L); took(it) } }
    private fun judged(vararg marks: Int) = Judged().apply { marks.forEach(::took) }
    private fun window(kind: SmoothWindow, tally: FrameTally, judged: Judged = Judged(), windows: Int = 1) = WindowResult(kind, windows, tally, judged, FrameParts())
    private fun report(windows: List<WindowResult>, threads: List<ThreadTime> = emptyList(), seconds: Float = 10f) =
        SmoothReport(seconds, windows, threads.sumOf { it.ranMs.toDouble() }.toFloat(), threads, emptyList(), emptyList(), listOf("App" to "1.0"))

    @Test
    fun `frames a second leave out the seconds without any`() {
        val tally = FrameTally()
        for (i in 0 until 60) tally.drew(i * 16L)
        // Hidden for eight seconds, then back.
        for (i in 0 until 60) tally.drew(9_000L + i * 16L)
        assertEquals(60f, tally.perSecond, 0f)
    }

    @Test
    fun `how long the usual frame takes, and the slow ones`() {
        val tally = FrameTally()
        repeat(95) { tally.took(8) }
        repeat(4) { tally.took(20) }
        tally.took(900)
        assertEquals(8, tally.within(0.5f))
        assertEquals(8, tally.within(0.95f))
        assertEquals(20, tally.within(0.99f))
        assertEquals(5, tally.late)
        assertEquals(900L, tally.worstMs)
        assertEquals(0, FrameTally().within(0.5f))
    }

    @Test
    fun `a frame is late from 17 ms on`() {
        assertEquals(1, tally(16, 17).late)
    }

    @Test
    fun `windows of a kind count together`() {
        val all = tally(5, 5).apply { add(tally(30, 5)) }
        assertEquals(4, all.timed)
        assertEquals(1, all.late)
        assertEquals(30L, all.worstMs)
        assertEquals(4f, all.perSecond, 0f)
        assertEquals(2f, window(SmoothWindow.Edge, all, windows = 2).perSecond, 0f)
    }

    @Test
    fun `Android's own word goes first, and the app only answers for itself`() {
        // On time, late by the app, late after it, both at once.
        val said = judged(0, 2, 1, 6)
        assertEquals(4, said.frames)
        assertEquals(2, said.byApp)
        assertEquals(1, said.byOthers)
        val window = window(SmoothWindow.Wallpaper, tally(5, 5, 5, 5), said)
        assertEquals(0.5f, window.lateShare, 0f)
        assertEquals(0f, window(SmoothWindow.Wallpaper, tally(5, 5, 5, 5)).lateShare, 0f)
    }

    @Test
    fun `a thread's time, exact or by the clock's ticks`() {
        val stat = "4242 (Weird) (name)) S 1 1 1 0 -1 4194368 10 0 0 0 250 50 0 0 20 0 90 0 1000 0 0"
        assertEquals(ThreadTime("Weird) (name)", 3_000f, 0f), threadTime(stat, null))
        assertEquals(ThreadTime("Weird) (name)", 12.5f, 2f), threadTime(stat, "12500000 2000000 77\n"))
        assertEquals(3_000f, threadTime(stat, "")!!.ranMs, 0f)
        assertNull(threadTime("", null))
        assertNull(threadTime("12 (short) S 1", null))
    }

    @Test
    fun `threads by what they do`() {
        assertEquals(Work.Main, Work.of(MAIN_THREAD))
        assertEquals(Work.Drawing, Work.of("RenderThread"))
        assertEquals(Work.Shapes, Work.of("hwuiTask1"))
        assertEquals(Work.Calls, Work.of("binder:4242_3"))
        assertEquals(Work.Videos, Work.of("MediaCodec_loop"))
        assertEquals(Work.Compiling, Work.of("Jit thread pool"))
        assertEquals(Work.Background, Work.of("DefaultDispatch"))
    }

    @Test
    fun `what the main thread does, without what changes each time`() {
        val frame = ">>>>> Dispatching to Handler (android.view.Choreographer\$FrameHandler) {e4c2b1f} android.view.Choreographer\$FrameDisplayEventReceiver@5a2c0b8: 0"
        assertEquals("android.view.Choreographer\$FrameHandler › android.view.Choreographer\$FrameDisplayEventReceiver", workName(frame))
        assertEquals("android.app.ActivityThread\$H 159", workName(">>>>> Dispatching to Handler (android.app.ActivityThread\$H) {a1b2c3d} null: 159"))
        assertEquals(
            "android.os.Handler › DispatchedContinuation[Dispatchers.Main, Continuation at a.b.c(SourceFile:12)]",
            workName(">>>>> Dispatching to Handler (android.os.Handler) {1f} DispatchedContinuation[Dispatchers.Main, Continuation at a.b.c(SourceFile:12)@9c1]: 0"),
        )
        // Android's wording may change one day.
        assertEquals("Running a.b.C", workName("Running a.b.C@4f2a"))
    }

    @Test
    fun `how much of the app is compiled`() {
        val maps = sequenceOf(
            "7a000000-7a100000 r--p 00000000 fe:2b 1 /data/app/~~a==/com.x-b==/oat/arm64/base.odex",
            "7a100000-7a900000 r-xp 00100000 fe:2b 1 /data/app/~~a==/com.x-b==/oat/arm64/base.odex",
            "7b000000-7b100000 r-xp 00000000 fe:2b 1 /apex/com.android.art/lib64/libart.so",
        )
        assertEquals(0x800000L, compiledCode(maps))
        assertEquals(0L, compiledCode(maps.filter { "odex" !in it }))
    }

    @Test
    fun `the verdict goes by all the frames`() {
        fun late(of: Int) = window(SmoothWindow.App, FrameTally().apply { repeat(100) { drew(it * 16L); took(if (it < of) 40 else 8) } })
        assertEquals("Smooth", report(listOf(late(2))).verdict)
        assertTrue(report(listOf(late(2))).isSmooth)
        assertEquals("Mostly smooth", report(listOf(late(9))).verdict)
        assertEquals("Not smooth", report(listOf(late(10))).verdict)
        assertFalse(report(listOf(late(10))).isSmooth)
        assertEquals("Mostly smooth", report(listOf(late(10), late(0))).verdict)
        assertEquals("Nothing was drawn", report(emptyList()).verdict)
        // Before Android 10 nothing says how long a frame took.
        assertEquals("Measured", report(listOf(window(SmoothWindow.Edge, FrameTally().apply { drew(0) }))).verdict)
    }

    @Test
    fun `the processor's work, the most first, without what hardly counts`() {
        val report = report(emptyList(), listOf(ThreadTime("RenderThread", 5_000f, 0f), ThreadTime("hwuiTask0", 1_500f, 0f), ThreadTime("hwuiTask1", 1_500f, 0f), ThreadTime(MAIN_THREAD, 4_000f, 0f), ThreadTime("Signal Catcher", 1f, 0f)))
        assertEquals(listOf(Work.Drawing to 0.5f, Work.Main to 0.4f, Work.Shapes to 0.3f), report.work)
        assertEquals("The app had nothing on screen. The app kept 120% of one processor core busy.", report.summary)
    }

    @Test
    fun `what slowed the whole phone down is said beside the numbers`() {
        val report = SmoothReport(10f, emptyList(), 1_000f, emptyList(), emptyList(), emptyList(), emptyList(), notes = listOf("The phone was hot."))
        assertEquals("The app had nothing on screen. The app kept 10% of one processor core busy. The phone was hot.", report.summary)
    }

    @Test
    fun `the report as text`() {
        val hidden = LongWork("android.os.Handler › a.b").apply { took(20f); took(12f) }
        val text = SmoothReport(
            30f, listOf(window(SmoothWindow.Edge, tally(5, 30), judged(0, 2), windows = 4)), 9_000f, listOf(ThreadTime("RenderThread", 9_000f, 300f)),
            listOf(hidden), listOf(Holdup(20f, hidden.name, listOf("a.b.c:12", "a.b.d:9"))), listOf("Phone" to "Somebody One, Android 17"),
        ).text()
        for (line in listOf(
            "Smoothness check, 30 s: Not smooth. 50% of 2 frames came late. The app kept 30% of one processor core busy.",
            "Phone: Somebody One, Android 17",
            "  Edge light (4 windows): 2 frames, 0.5 a second. A usual one took 5 ms, one in twenty over 30, the longest 30. 50% came late.",
            "    Android counted 2: 1 late by the app, 0 by what comes after it.",
            "  Drawing: 30",
            "  RenderThread: 30 (1.0)",
            "  20 (2, 32): android.os.Handler › a.b",
            "20 ms: android.os.Handler › a.b",
            "  a.b.c:12",
        )) assertTrue("missing: $line\n$text", text.lines().contains(line))
    }
}
