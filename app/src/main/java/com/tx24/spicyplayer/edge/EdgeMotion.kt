package com.tx24.spicyplayer.edge

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin

/**
 * What the visualizer moves by: how loud each part of the sound is now ([bands], bass first), how
 * loud it all is ([level]) and the last beat, fading ([beat]), each 0 to 1. Fed either with the
 * sound itself ([hear]) or, where that can't be heard, with the lyrics' timing ([follow]).
 *
 * A band is measured against its own recent loudest, so quiet songs and quiet volumes move as
 * much as loud ones. The laptop does the same sums for its own sound and sends what comes of them
 * ([take]).
 */
class EdgeMotion {
    val bands = FloatArray(BANDS)
    var level = 0f
        private set
    var beat = 0f
        private set
    /** Rises with each beat. */
    var beats = 0
        private set

    /** How slowly a part settles once it has swelled: 1 as normal, more is softer, less is snappier. */
    var softness = 1f

    private val peak = FloatArray(BANDS) { FLOOR }
    private val now = FloatArray(BANDS)
    private var bassAverage = 0f
    private var sinceBeat = 1f
    private var re = FloatArray(0)
    private var im = FloatArray(0)
    /** A block's fade in and out ([hear]), worked out once for its length. */
    private var window = FloatArray(0)
    private var lastWord = -1
    private var lastBlock: FloatArray? = null
    private var sinceBlock = 0f
    /** The laptop's beat count at its last levels; -1 before the first. */
    private var lastBeats = -1

    /**
     * Takes in a block of sound (-1 to 1) heard [dt] seconds after the last. False if it was
     * silent. The same block again, drawn faster than sound comes in, only moves on: working out
     * what's in it costs far more than the rest.
     */
    fun hear(samples: FloatArray, sampleRate: Int, dt: Float): Boolean {
        sinceBlock += dt
        if (samples === lastBlock) {
            settle(dt, struck = false)
            return true
        }
        var n = 1
        while (n * 2 <= samples.size) n *= 2
        if (re.size != n) {
            re = FloatArray(n)
            im = FloatArray(n)
            window = FloatArray(n) { 0.5f - 0.5f * cos(2 * PI * it / n).toFloat() }
        }
        var energy = 0f
        for (i in 0 until n) {
            energy += samples[i] * samples[i]
            re[i] = samples[i] * window[i]
            im[i] = 0f
        }
        if (energy / n < SILENT) return false
        lastBlock = samples
        val passed = sinceBlock
        sinceBlock = 0f
        fft(re, im)
        val binHz = sampleRate.toFloat() / n
        for (b in 0 until BANDS) {
            val from = (BAND_HZ[b] / binHz).toInt().coerceIn(1, n / 2 - 1)
            val to = (BAND_HZ[b + 1] / binHz).toInt().coerceIn(from + 1, n / 2)
            var sum = 0f
            for (k in from until to) sum += re[k] * re[k] + im[k] * im[k]
            val loud = kotlin.math.sqrt(sum / (to - from))
            now[b] = loud
            peak[b] = maxOf(loud, peak[b] * exp(-passed / PEAK_FALL_S), FLOOR)
        }
        // A part of the sound far under the loudest one is noise, not music: it stays low.
        val least = peak.max() * NOISE_SHARE
        for (b in 0 until BANDS) now[b] = (now[b] / maxOf(peak[b], least)).coerceIn(0f, 1f).pow(CURVE)
        val bass = (now[0] + now[1] + now[2]) / 3f
        val struck = bass > bassAverage + BEAT_OVER && sinceBeat > BEAT_GAP_S
        bassAverage += (bass - bassAverage) * (1f - exp(-passed / BASS_AVERAGE_S))
        settle(dt, struck)
        return true
    }

    /** Takes what the laptop heard: how loud each part is ([loud]), and its count of beats so far. */
    fun take(loud: FloatArray, count: Int, dt: Float) {
        lastBlock = null
        for (b in 0 until BANDS) now[b] = loud[b]
        val struck = lastBeats >= 0 && count != lastBeats
        lastBeats = count
        settle(dt, struck)
    }

    /**
     * Moves with the song at [positionMs] by when its words start ([times], sorted): each word is
     * a small swell in parts of the sound picked by the word, over a slow breath.
     */
    fun follow(positionMs: Long, times: LongArray, dt: Float) {
        lastBlock = null
        val word = lastAtOrBefore(times, positionMs)
        val since = if (word < 0) Float.MAX_VALUE else (positionMs - times[word]) / 1000f
        val swell = if (word < 0) 0f else exp(-since / WORD_FALL_S)
        val breath = 0.22f + 0.1f * sin(positionMs / 1000f * 2.1f)
        for (b in 0 until BANDS) {
            val share = 0.35f + 0.65f * scatter(word, b)
            now[b] = (breath + swell * share).coerceIn(0f, 1f)
        }
        val struck = word != lastWord && word >= 0 && since < 0.25f && sinceBeat > WORD_BEAT_GAP_S
        lastWord = word
        settle(dt, struck)
    }

    /** Everything back to rest. */
    fun rest(dt: Float) {
        lastBlock = null
        lastBeats = -1
        now.fill(0f)
        settle(dt, struck = false)
    }

    private fun settle(dt: Float, struck: Boolean) {
        // Softened, it falls that much slower, and rises a little slower with it.
        val up = 1f - exp(-dt / (RISE_S * maxOf(softness, 1f)))
        val down = 1f - exp(-dt / (FALL_S * softness))
        var sum = 0f
        for (b in 0 until BANDS) {
            bands[b] += (now[b] - bands[b]) * if (now[b] > bands[b]) up else down
            // The bass moves a room more than the highs do.
            sum += bands[b] * if (b < BANDS / 3) 2f else 1f
        }
        level = (sum / (BANDS + BANDS / 3)).coerceIn(0f, 1f)
        sinceBeat += dt
        beat *= exp(-dt / (BEAT_FALL_S * softness))
        if (struck) {
            sinceBeat = 0f
            beat = 1f
            beats++
        }
    }

    /** The band at [at] (0 bass to 1 highs), eased from one band to the next. */
    fun band(at: Float): Float {
        val f = at.coerceIn(0f, 1f) * (BANDS - 1)
        val i = f.toInt().coerceAtMost(BANDS - 2)
        val s = (f - i).let { it * it * (3 - 2 * it) }
        return bands[i] + (bands[i + 1] - bands[i]) * s
    }

    companion object {
        const val BANDS = 16
        private const val LOW_HZ = 45f
        private const val HIGH_HZ = 12_000f
        /** A block this quiet (mean square) is silence. */
        private const val SILENT = 1e-7f
        private const val FLOOR = 1e-3f
        private const val PEAK_FALL_S = 6f
        private const val NOISE_SHARE = 0.012f
        private const val CURVE = 1.4f
        private const val RISE_S = 0.035f
        private const val FALL_S = 0.19f
        private const val BEAT_FALL_S = 0.28f
        private const val BEAT_GAP_S = 0.24f
        private const val BEAT_OVER = 0.16f
        private const val BASS_AVERAGE_S = 0.45f
        private const val WORD_FALL_S = 0.26f
        private const val WORD_BEAT_GAP_S = 0.4f

        /** Where each band starts and the last one ends, in Hz: evenly spaced by pitch. */
        private val BAND_HZ = FloatArray(BANDS + 1) { LOW_HZ * exp(ln(HIGH_HZ / LOW_HZ) * it / BANDS) }

        /** A steady made-up 0..1 for a word and a band. */
        private fun scatter(word: Int, band: Int): Float {
            var h = word * 374_761_393 + band / 2 * 668_265_263
            h = (h xor (h ushr 13)) * 1_274_126_177
            return ((h xor (h ushr 16)) and 0xFFFF) / 65_535f
        }

        internal fun lastAtOrBefore(times: LongArray, at: Long): Int {
            var low = 0
            var high = times.size
            while (low < high) {
                val mid = (low + high) ushr 1
                if (times[mid] <= at) low = mid + 1 else high = mid
            }
            return low - 1
        }

        /** In-place radix-2 FFT; [re].size is a power of two. */
        private fun fft(re: FloatArray, im: FloatArray) {
            val n = re.size
            var j = 0
            for (i in 1 until n) {
                var bit = n shr 1
                while (j and bit != 0) {
                    j = j xor bit
                    bit = bit shr 1
                }
                j = j xor bit
                if (i < j) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var len = 2
            while (len <= n) {
                val angle = -2 * PI / len
                val wr = cos(angle).toFloat()
                val wi = sin(angle).toFloat()
                var i = 0
                while (i < n) {
                    var cr = 1f
                    var ci = 0f
                    for (k in 0 until len / 2) {
                        val a = i + k
                        val b = a + len / 2
                        val xr = re[b] * cr - im[b] * ci
                        val xi = re[b] * ci + im[b] * cr
                        re[b] = re[a] - xr
                        im[b] = im[a] - xi
                        re[a] += xr
                        im[a] += xi
                        val nr = cr * wr - ci * wi
                        ci = cr * wi + ci * wr
                        cr = nr
                    }
                    i += len
                }
                len = len shl 1
            }
        }
    }
}
