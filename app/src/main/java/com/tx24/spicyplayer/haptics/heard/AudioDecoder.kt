package com.tx24.spicyplayer.haptics.heard

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder

/**
 * Decodes an audio file to mono samples at about [TARGET_RATE] Hz: the phone's own decoders
 * (AAC, Opus), channels averaged, and every few samples averaged into one.
 */
object AudioDecoder {
    const val TARGET_RATE = 22_050
    /** Longer than this isn't a song: a mix, or a mistake. */
    private const val MAX_SECONDS = 12 * 60

    class Pcm(val samples: FloatArray, val sampleRate: Int)

    fun decode(file: File): Pcm? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floats = false
            var step = maxOf(1, Math.round(rate.toFloat() / TARGET_RATE))
            var out = FloatArray(TARGET_RATE * 60)
            var count = 0
            var acc = 0f
            var accN = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idle = 0
            while (!outputDone) {
                if (!inputDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val buffer = codec.getInputBuffer(i)!!
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone && ++idle > 300) break
                if (o >= 0) idle = 0
                when {
                    o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = codec.outputFormat
                        rate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floats = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        step = maxOf(1, Math.round(rate.toFloat() / TARGET_RATE))
                    }
                    o >= 0 -> {
                        val buffer = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder())
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val frames = info.size / (channels * if (floats) 4 else 2)
                        if (floats) {
                            val fb = buffer.asFloatBuffer()
                            for (n in 0 until frames) {
                                var sum = 0f
                                for (c in 0 until channels) sum += fb.get()
                                acc += sum / channels
                                if (++accN == step) {
                                    if (count == out.size) out = out.copyOf(out.size * 2)
                                    out[count++] = acc / step
                                    acc = 0f; accN = 0
                                }
                            }
                        } else {
                            val sb = buffer.asShortBuffer()
                            for (n in 0 until frames) {
                                var sum = 0
                                for (c in 0 until channels) sum += sb.get()
                                acc += sum / (channels * 32_768f)
                                if (++accN == step) {
                                    if (count == out.size) out = out.copyOf(out.size * 2)
                                    out[count++] = acc / step
                                    acc = 0f; accN = 0
                                }
                            }
                        }
                        codec.releaseOutputBuffer(o, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        if (count > MAX_SECONDS.toLong() * rate / step) return null
                    }
                }
            }
            if (count == 0) return null
            return Pcm(out.copyOf(count), rate / step)
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}
