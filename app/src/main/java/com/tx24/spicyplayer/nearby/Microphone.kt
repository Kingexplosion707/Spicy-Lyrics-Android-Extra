package com.tx24.spicyplayer.nearby

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/** A stretch of what's heard: mono samples and when the first of them was in the air (elapsed clock). */
internal class Heard(val samples: FloatArray, val rate: Int, val fromMs: Double) {
    val toMs: Double get() = fromMs + samples.size * 1000.0 / rate

    /** How loud it is, 0..1. */
    val level: Float by lazy {
        var sum = 0.0
        for (s in samples) sum += s * s
        sqrt(sum / samples.size.coerceAtLeast(1)).toFloat()
    }

    /** Nothing at all, not even a hiss: Android is keeping the microphone from the app (a call, its privacy switch). */
    val kept: Boolean get() = level == 0f

    /** This and [next], which carries straight on from it. */
    operator fun plus(next: Heard) = Heard(samples + next.samples, rate, fromMs)
}

/** Something to listen with: the microphone, or a stand-in for it. */
internal fun interface Ear {
    /**
     * Listens in stretches of [stretchMs], one straight after the other, handing each to [take]
     * until it returns false. The ear is open only as long as this runs. Returns false when it
     * couldn't be opened.
     */
    suspend fun listen(stretchMs: Int, take: suspend (Heard) -> Boolean): Boolean
}

/** The phone's microphone. What it hears is kept only in memory, a few seconds at a time, and never leaves the phone. */
internal object Microphone : Ear {
    private const val RATE = 16_000
    /** The first moment after opening, which phones fade in or fill with a click. */
    private const val SETTLE = RATE / 5
    private const val BLOCK = RATE / 10

    @SuppressLint("MissingPermission")
    override suspend fun listen(stretchMs: Int, take: suspend (Heard) -> Boolean): Boolean = withContext(Dispatchers.IO) {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        // Meant for recognizing: no noise suppression or automatic gain to bend the music. Two
        // seconds of room, for the work done between stretches.
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(min, RATE * 2 * 2),
            )
        }.getOrNull() ?: return@withContext false
        try {
            if (record.state != AudioRecord.STATE_INITIALIZED) return@withContext false
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) return@withContext false
            val block = ShortArray(BLOCK)
            var frames = 0L
            suspend fun fill(out: FloatArray): Boolean {
                var at = 0
                while (at < out.size) {
                    coroutineContext.ensureActive()
                    val read = record.read(block, 0, minOf(BLOCK, out.size - at))
                    if (read <= 0) return false
                    for (i in 0 until read) out[at + i] = block[i] / 32_768f
                    at += read
                    frames += read
                }
                return true
            }
            if (!fill(FloatArray(SETTLE))) return@withContext false
            val stamp = AudioTimestamp()
            while (true) {
                val first = frames
                val samples = FloatArray(RATE * stretchMs / 1000)
                if (!fill(samples)) return@withContext false
                val from = heardAt(record, stamp, first) ?: (SystemClock.elapsedRealtime() - (frames - first) * 1000.0 / RATE)
                if (!take(Heard(samples, RATE, from))) break
            }
            true
        } finally {
            runCatching { record.stop() }
            record.release()
        }
    }

    /** When [frame] was in the air, on the elapsed clock, as the audio system itself says. */
    private fun heardAt(record: AudioRecord, stamp: AudioTimestamp, frame: Long): Double? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        if (record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_BOOTTIME) != AudioRecord.SUCCESS || stamp.nanoTime <= 0) return null
        val at = stamp.nanoTime / 1e6 - (stamp.framePosition - frame) * 1000.0 / RATE
        // A phone with odd timestamps: the plain clock is closer.
        return at.takeIf { kotlin.math.abs(SystemClock.elapsedRealtime() - at) < 60_000 }
    }
}
