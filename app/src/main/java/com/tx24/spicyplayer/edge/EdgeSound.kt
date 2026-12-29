package com.tx24.spicyplayer.edge

import android.content.Context
import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import com.tx24.spicyplayer.haptics.LiveHapticsService

/**
 * The sound the phone plays, for the screen edge visualizer: Android's output visualizer, read
 * about 30 times a second on a thread of its own into a waveform nobody keeps. It needs the
 * microphone permission (Android files this under it), and Android may still refuse it or hand
 * over silence while the app isn't in front; [latest] is null then, and the visualizer goes by
 * the lyrics' timing instead.
 *
 * It runs only while [latest] is being asked for: a second after the last call it lets go.
 */
internal class EdgeSound(context: Context) {
    class Block(val samples: FloatArray, val sampleRate: Int, val atMs: Long)

    private val app = context.applicationContext
    private val thread = HandlerThread("edge-visualizer").apply { start() }
    private val worker = Handler(thread.looper)
    @Volatile private var block: Block? = null
    @Volatile private var askedAtMs = 0L
    @Volatile private var running = false
    @Volatile private var closed = false
    /** Android wouldn't let the app hear, last time it asked (or the permission isn't there). */
    @Volatile var refused = false
        private set
    /** Read as often as a moving light needs; else only often enough to notice something playing. */
    @Volatile var eager = true
    private var visualizer: Visualizer? = null
    private var bytes = ByteArray(0)
    private var openedAtMs = 0L
    /** Android wouldn't, or it stopped answering: not asked again before this. */
    private var notBeforeMs = 0L

    /** The sound now, or null while there's none to hear. */
    fun latest(): Block? {
        val now = SystemClock.uptimeMillis()
        askedAtMs = now
        if (!running && !closed) {
            running = true
            worker.post(read)
        }
        return block?.takeIf { now - it.atMs < STALE_MS }
    }

    fun close() {
        closed = true
        worker.post { release() }
        thread.quitSafely()
    }

    private val read = object : Runnable {
        override fun run() {
            val now = SystemClock.uptimeMillis()
            if (closed || now - askedAtMs > UNASKED_MS) {
                release()
                running = false
                return
            }
            val active = visualizer ?: open(now)
            if (active == null) {
                worker.postDelayed(this, RETRY_CHECK_MS)
                return
            }
            if (runCatching { active.getWaveForm(bytes) == Visualizer.SUCCESS }.getOrDefault(false)) {
                var loud = false
                // Unsigned 8-bit, centred on 128.
                val samples = FloatArray(bytes.size) { i ->
                    val s = ((bytes[i].toInt() and 0xFF) - 128) / 128f
                    if (s != 0f) loud = true
                    s
                }
                if (loud) block = Block(samples, active.samplingRate / 1000, now)
            } else {
                // It stopped answering: opened again, but not over and over.
                release()
                notBeforeMs = openedAtMs + RETRY_MS
            }
            worker.postDelayed(this, if (eager) READ_MS else IDLE_READ_MS)
        }
    }

    private fun open(now: Long): Visualizer? {
        if (now < notBeforeMs) return null
        openedAtMs = now
        return start().also {
            refused = it == null
            if (it == null) notBeforeMs = now + RETRY_MS
        }
    }

    private fun start(): Visualizer? {
        if (!LiveHapticsService.hasPermission(app)) return null
        // Session 0: everything the phone plays.
        val created = runCatching { Visualizer(0) }.getOrNull() ?: return null
        return runCatching {
            created.enabled = false
            created.captureSize = Visualizer.getCaptureSizeRange().let { BLOCK.coerceIn(it[0], it[1]) }
            // The same at any volume.
            created.scalingMode = Visualizer.SCALING_MODE_NORMALIZED
            created.enabled = true
            bytes = ByteArray(created.captureSize)
            visualizer = created
            created
        }.onFailure { runCatching { created.release() } }.getOrNull()
    }

    private fun release() {
        runCatching { visualizer?.enabled = false }
        runCatching { visualizer?.release() }
        visualizer = null
        block = null
    }

    private companion object {
        const val BLOCK = 1024
        const val READ_MS = 33L
        const val IDLE_READ_MS = 150L
        /** With no sound for this long, the lyrics' timing takes over. */
        const val STALE_MS = 1_500L
        const val UNASKED_MS = 1_000L
        const val RETRY_CHECK_MS = 500L
        const val RETRY_MS = 8_000L
    }
}
