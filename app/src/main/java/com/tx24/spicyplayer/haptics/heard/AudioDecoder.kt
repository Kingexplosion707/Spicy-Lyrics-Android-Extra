package com.tx24.spicyplayer.haptics.heard

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import androidx.annotation.RequiresApi
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.ArrayDeque
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Decodes an audio file to mono samples at about [TARGET_RATE] Hz: the phone's own decoders
 * (AAC, Opus), channels averaged, and every few samples averaged into one.
 *
 * Android's decoder runs in a process of its own, and handing it a frame and getting the sound back
 * costs far more than decoding does. From Android 15 many frames go in one hand-over: a minute of
 * AAC then takes a Pixel 10 0.8 s of processor time. One frame at a time takes 5 s when the decoder
 * calls back, as here on older phones, and 11 s when it's asked for each.
 */
object AudioDecoder {
    const val TARGET_RATE = 22_050
    /** Longer than this isn't a song: a mix, or a mistake. */
    private const val MAX_SECONDS = 12 * 60
    /** Nothing decoded for this long, and nothing more will come. */
    private const val MAX_IDLE_MS = 3_000L
    /** One hand-over of many frames: at most this much sound, from at most this much of the file. */
    private const val MANY_OUT_BYTES = 512 * 1024
    private const val MANY_IN_BYTES = 128 * 1024

    class Pcm(val samples: FloatArray, val sampleRate: Int)

    /** Blocks until it's done; the decoder calls back at the calling thread's priority. */
    fun decode(file: File): Pcm? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) decode(file, many = true)?.let { return it }
        return decode(file, many = false)
    }

    private fun decode(file: File, many: Boolean): Pcm? {
        val extractor = MediaExtractor()
        val thread = HandlerThread("song-decoder", Process.getThreadPriority(Process.myTid()))
        var codec: MediaCodec? = null
        val decoding: Decoding
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val seconds = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) / 1_000_000L else 0L
            if (seconds > MAX_SECONDS) return null
            codec = MediaCodec.createDecoderByType(mime)
            if (many) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM || !codec.takesMany(mime)) return null
                format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, MANY_IN_BYTES)
                format.setInteger(MediaFormat.KEY_BUFFER_BATCH_MAX_OUTPUT_SIZE, MANY_OUT_BYTES)
                format.setInteger(MediaFormat.KEY_BUFFER_BATCH_THRESHOLD_OUTPUT_SIZE, MANY_OUT_BYTES / 2)
            }
            decoding = Decoding(extractor, format, seconds, many)
            thread.start()
            codec.setCallback(decoding, Handler(thread.looper))
            codec.configure(format, null, null, 0)
            codec.start()
            decoding.await()
        } catch (e: Exception) {
            return null
        } finally {
            // The decoder first and then its thread, so nothing is still being gathered below.
            runCatching { codec?.release() }
            if (thread.quit()) runCatching { thread.join() }
            runCatching { extractor.release() }
        }
        return decoding.result()
    }

    @RequiresApi(Build.VERSION_CODES.VANILLA_ICE_CREAM)
    private fun MediaCodec.takesMany(mime: String): Boolean =
        codecInfo.getCapabilitiesForType(mime).isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_MultipleFrames)

    /** Feeds the decoder and gathers what it makes, on the decoder's thread. */
    private class Decoding(
        private val extractor: MediaExtractor,
        format: MediaFormat,
        seconds: Long,
        private val many: Boolean,
    ) : MediaCodec.Callback() {
        private val over = CountDownLatch(1)
        /** Counts the hand-overs, to notice a decoder that has stopped. */
        @Volatile private var handed = 0
        private var fed = false
        private var failed = false

        private var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        private var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        private var floats = false
        private var step = stepOf(rate)
        private val mix = Downmix(((if (seconds > 0L) seconds + 1L else 60L) * rate / step).toInt())
        private var shortBlock = ShortArray(0)
        private var floatBlock = FloatArray(0)

        /** Waits for the end of the song, or until the decoder has gone quiet: some never say it was the end. */
        fun await() {
            var before = -1
            while (!over.await(MAX_IDLE_MS, TimeUnit.MILLISECONDS)) {
                val now = handed
                if (now == before) return
                before = now
            }
        }

        /** What was decoded; only once the decoder and its thread have gone. */
        fun result(): Pcm? = if (failed || !fed || mix.count == 0) null else Pcm(mix.samples, rate / step)

        private inline fun orFail(block: () -> Unit) {
            try {
                block()
                handed++
            } catch (e: Exception) {
                failed = true
                over.countDown()
            }
        }

        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) = orFail {
            if (fed) return@orFail
            val buffer = codec.getInputBuffer(index)!!
            if (many && Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val frames = readMany(buffer)
                fed = frames.isEmpty()
                if (!fed) codec.queueInputBuffers(index, frames)
            } else {
                val size = extractor.readSampleData(buffer, 0)
                fed = size < 0
                if (!fed) {
                    codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }
            if (fed) codec.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }

        /** As many of the next frames as fit in [buffer], one after the other; none at the end of the file. */
        @RequiresApi(Build.VERSION_CODES.P)
        private fun readMany(buffer: ByteBuffer): ArrayDeque<MediaCodec.BufferInfo> {
            val frames = ArrayDeque<MediaCodec.BufferInfo>()
            var at = 0
            check(extractor.sampleSize <= buffer.capacity())
            while (at + extractor.sampleSize <= buffer.capacity()) {
                val size = extractor.readSampleData(buffer, at)
                if (size < 0) break
                frames.add(MediaCodec.BufferInfo().apply { set(at, size, extractor.sampleTime, 0) })
                at += size
                extractor.advance()
            }
            return frames
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) =
            gather(codec, index, info.offset, info.size, info.flags)

        override fun onOutputBuffersAvailable(codec: MediaCodec, index: Int, infos: ArrayDeque<MediaCodec.BufferInfo>) =
            gather(codec, index, infos.firstOrNull()?.offset ?: 0, infos.sumOf { it.size }, infos.fold(0) { flags, it -> flags or it.flags })

        private fun gather(codec: MediaCodec, index: Int, offset: Int, bytes: Int, flags: Int) = orFail {
            if (bytes > 0) {
                val buffer = codec.getOutputBuffer(index)!!.order(ByteOrder.nativeOrder())
                buffer.limit(offset + bytes)
                buffer.position(offset)
                if (floats) {
                    val size = bytes / 4
                    if (floatBlock.size < size) floatBlock = FloatArray(size)
                    buffer.asFloatBuffer().get(floatBlock, 0, size)
                    mix.add(floatBlock, size, channels, step)
                } else {
                    val size = bytes / 2
                    if (shortBlock.size < size) shortBlock = ShortArray(size)
                    buffer.asShortBuffer().get(shortBlock, 0, size)
                    mix.add(shortBlock, size, channels, step)
                }
            }
            codec.releaseOutputBuffer(index, false)
            check(mix.count <= MAX_SECONDS.toLong() * rate / step)
            if (flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) over.countDown()
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = orFail {
            rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            floats = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            step = stepOf(rate)
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            failed = true
            over.countDown()
        }

        private fun stepOf(rate: Int) = maxOf(1, Math.round(rate.toFloat() / TARGET_RATE))
    }
}
