package com.tx24.spicyplayer.haptics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One sound heard in a song's real audio: when it starts (ms, on the Spotify analysis's
 * timeline once aligned), what it is, how hard it hits (0..1), and how bright it sounds against
 * the rest of the song (0..1, 0.5 average).
 */
class HeardOnset(val atMs: Long, val kind: Kind, val strength: Float, val brightness: Float) {
    enum class Kind { Kick, Snare, Hat, Note }
}

/** What was heard in a song's audio, on the Spotify analysis's timeline. */
class HeardTrack(val onsets: List<HeardOnset>) {
    /** One line per onset, for the disk cache: `ms kind strength brightness`. */
    fun encode(): String = buildString {
        append(VERSION).append('\n')
        for (o in onsets) {
            append(o.atMs).append(' ').append(o.kind.ordinal).append(' ')
                .append(Math.round(o.strength * 1000)).append(' ')
                .append(Math.round(o.brightness * 1000)).append('\n')
        }
    }

    companion object {
        /** Bumped whenever the analysis changes, so stale cached copies are heard again. */
        const val VERSION = "heard-1"

        fun decode(text: String): HeardTrack? = runCatching {
            val lines = text.lineSequence().iterator()
            if (!lines.hasNext() || lines.next() != VERSION) return null
            val kinds = HeardOnset.Kind.entries
            val out = ArrayList<HeardOnset>()
            for (line in lines) {
                if (line.isBlank()) continue
                val p = line.split(' ')
                out += HeardOnset(p[0].toLong(), kinds[p[1].toInt()], p[2].toInt() / 1000f, p[3].toInt() / 1000f)
            }
            HeardTrack(out)
        }.getOrNull()
    }
}

/**
 * Hears a song's own audio: every drum hit, hi-hat and note, and how loud it is moment to moment,
 * so the haptics can follow the real recording rather than an analysis's summary of it.
 *
 * The audio (mono, at about 22 kHz) is cut into overlapping 46 ms frames every [HOP] samples
 * (about 11.6 ms). Each frame's spectrum is split into four bands (lows, low mids, mids, highs);
 * a band's rise in log energy over the frame before (its spectral flux) is how much new sound
 * starts there. A peak in a band's flux that stands clearly over its own surroundings is a sound
 * starting: in the lows a kick, in the highs alone a hi-hat, in the mids with the highs and a noisy
 * spectrum a snare, in the mids and low mids with a tonal one a note.
 */
object AudioOnsetAnalyzer {
    private const val FRAME = 1024
    const val HOP = 256
    /** Band edges in Hz: lows, low mids, mids, highs. */
    private val BAND_HZ = floatArrayOf(25f, 150f, 600f, 3_000f, 5_000f, 11_000f)
    /** A band's flux peak counts when it is this many times its surroundings' average... */
    private const val PEAK_OVER_MEAN = 1.6f
    /** ...and over this share of the band's loud flux (its 95th percentile) at all. */
    private const val PEAK_FLOOR = 0.12f
    /** The surroundings a peak is judged against, in frames either side (about 0.35 s). */
    private const val MEAN_FRAMES = 30
    /** A peak is the highest flux within this many frames either side (about 35 ms). */
    private const val PEAK_FRAMES = 3
    /** Two sounds this close (ms) are one, the more important kind kept. */
    private const val MERGE_MS = 35L
    /** Notes and hats this close (ms) after a kept one are left out: the motor can't part them. */
    private const val MIN_GAP_MS = 60L
    /** A sound's rise shows most in the frame it starts about this many samples into. */
    private const val ONSET_LAG = FRAME * 17 / 32
    /** A band's sound counts only within this many dB of its loud level (its 95th percentile). */
    private const val BAND_RANGE_DB = 30f
    /** A sound with this share of its new energy in the lows is a kick... */
    private const val KICK_LOW_SHARE = 0.3f
    /** ...one whose new energy centres this high (Hz) a hi-hat... */
    private const val HAT_HZ = 4_500f
    /** ...this high and spread out a snare, and one with this share in its top few bins a note. */
    private const val SNARE_HZ = 1_200f
    private const val TONAL_SHARE = 0.5f
    /** The quietest frame that still sounds, under the song's loud level, in dB. */
    private const val QUIET_DB = 32f

    /** The frame rate of [hear]'s loudness curve for [sampleRate], in frames a second. */
    fun framesPerSecond(sampleRate: Int) = sampleRate.toFloat() / HOP

    /**
     * The per-frame measurements [hear] decides from, every [HOP] samples: loudness (dB), spectral
     * centroid (Hz), and of the rise since the frame before its centroid (Hz), share in the lows,
     * share in its top few bins (tonal) and total energy; and per band its flux and level (dB).
     * The number crunching, done here in Kotlin or (on Android) natively, to the same values.
     */
    class Features(
        val frames: Int,
        val loudness: FloatArray,
        val centroid: FloatArray,
        val riseCentroid: FloatArray,
        val riseLowShare: FloatArray,
        val riseTonal: FloatArray,
        val riseEnergy: FloatArray,
        val flux: Array<FloatArray>,
        val bandDb: Array<FloatArray>,
    ) {
        /** All of it in one array, [ARRAYS] runs of [frames] values, in the order above. */
        fun packed(): FloatArray {
            val out = FloatArray(ARRAYS * frames)
            val all = listOf(loudness, centroid, riseCentroid, riseLowShare, riseTonal, riseEnergy) + flux + bandDb
            for ((i, a) in all.withIndex()) a.copyInto(out, i * frames)
            return out
        }

        companion object {
            /** How many arrays [packed] holds: six, then four bands' flux and four bands' level. */
            const val ARRAYS = 14

            /** [packed]'s arrays back, or null when it isn't [ARRAYS] runs of the same length. */
            fun unpack(packed: FloatArray): Features? {
                if (packed.size % ARRAYS != 0) return null
                val n = packed.size / ARRAYS
                fun run(i: Int) = packed.copyOfRange(i * n, (i + 1) * n)
                return Features(n, run(0), run(1), run(2), run(3), run(4), run(5), Array(4) { run(6 + it) }, Array(4) { run(10 + it) })
            }
        }
    }

    /** The frames [features] measures in [samples] samples. */
    fun frameCount(samples: Int): Int = if (samples < FRAME) 0 else (samples - FRAME) / HOP + 1

    /**
     * What [pcm] (mono, -1..1, at [sampleRate]) holds: its onsets, times in ms from the audio's
     * own start, and its loudness every [HOP] samples, in dB. [engine] measures the frames when
     * given (the Android app's native one); otherwise, or when it can't, [features] does.
     */
    fun hear(pcm: FloatArray, sampleRate: Int, engine: ((FloatArray, Int) -> Features?)? = null): Heard {
        val measured = engine?.let { runCatching { it(pcm, sampleRate) }.getOrNull() }
            ?.takeIf { it.frames == frameCount(pcm.size) }
            ?: features(pcm, sampleRate)
        return decide(measured, sampleRate)
    }

    /** [Features] of [pcm] at [sampleRate], in Kotlin. */
    fun features(pcm: FloatArray, sampleRate: Int): Features {
        val frames = frameCount(pcm.size)
        val window = FloatArray(FRAME) { (0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1))).toFloat() }
        val binHz = sampleRate.toFloat() / FRAME
        val bandBins = bandBins(sampleRate)
        val bands = bandRanges(bandBins)
        val flux = Array(bands.size) { FloatArray(frames) }
        val bandDb = Array(bands.size) { FloatArray(frames) }
        val loudness = FloatArray(frames)
        val centroid = FloatArray(frames)
        val riseCentroid = FloatArray(frames)
        val riseLowShare = FloatArray(frames)
        val riseTonal = FloatArray(frames)
        val riseEnergy = FloatArray(frames)
        val rises = FloatArray(FRAME / 2)
        val windowed = FloatArray(FRAME)
        val re = FloatArray(FRAME / 2)
        val im = FloatArray(FRAME / 2)
        // Each bin's log magnitude, and its magnitude, now and in the frame before.
        var last = FloatArray(FRAME / 2)
        var now = FloatArray(FRAME / 2)
        var lastMag = FloatArray(FRAME / 2)
        var nowMag = FloatArray(FRAME / 2)
        val fft = RealFft(FRAME)
        for (f in 0 until frames) {
            val start = f * HOP
            var energy = 0.0
            for (i in 0 until FRAME) {
                val x = pcm[start + i]
                energy += x * x
                windowed[i] = x * window[i]
            }
            loudness[f] = (10 * log10(energy / FRAME + 1e-10)).toFloat()
            fft.transform(windowed, re, im)
            var weighted = 0.0
            var total = 0.0
            for (k in 0 until FRAME / 2) {
                val power = re[k] * re[k] + im[k] * im[k]
                val mag = sqrt(power)
                nowMag[k] = mag
                now[k] = ln(1f + 100f * mag)
                weighted += k * power
                total += power
            }
            centroid[f] = if (total > 0) (weighted / total * binHz).toFloat() else 0f
            // What the sound starting here is like, from how the spectrum rose since the frame before:
            // where its new energy sits, how much of it is in the lows, and how much in a few bins
            // (a tone's harmonics) rather than spread (noise).
            if (f > 0) {
                var riseTotal = 0.0
                var riseWeighted = 0.0
                var riseLow = 0.0
                var upper = 0
                for (k in 1 until FRAME / 2) {
                    val r = max(0f, nowMag[k] - lastMag[k])
                    val p = (r * r).toDouble()
                    riseTotal += p
                    riseWeighted += k * p
                    if (k < bandBins[1]) riseLow += p else rises[upper++] = p.toFloat()
                }
                riseEnergy[f] = riseTotal.toFloat()
                if (riseTotal > 0) {
                    riseCentroid[f] = (riseWeighted / riseTotal * binHz).toFloat()
                    riseLowShare[f] = (riseLow / riseTotal).toFloat()
                    var upperSum = 0.0
                    for (k in 0 until upper) upperSum += rises[k]
                    val topSum = sumOfLargest(rises, upper, max(1, upper / 20))
                    riseTonal[f] = if (upperSum > 0) (topSum / upperSum).toFloat() else 0f
                }
            }
            for ((b, range) in bands.withIndex()) {
                var power = 0.0
                for (k in range) power += re[k] * re[k] + im[k] * im[k]
                bandDb[b][f] = (10 * log10(power + 1e-12)).toFloat()
            }
            if (f > 0) {
                for ((b, range) in bands.withIndex()) {
                    var rise = 0f
                    for (k in range) rise += max(0f, now[k] - last[k])
                    flux[b][f] = rise / max(1, range.last - range.first + 1)
                }
            }
            var t = last; last = now; now = t
            t = lastMag; lastMag = nowMag; nowMag = t
        }
        return Features(frames, loudness, centroid, riseCentroid, riseLowShare, riseTonal, riseEnergy, flux, bandDb)
    }

    /** The FFT bins at [BAND_HZ]'s edges for [sampleRate]. */
    fun bandBins(sampleRate: Int): IntArray {
        val binHz = sampleRate.toFloat() / FRAME
        return IntArray(BAND_HZ.size) { (BAND_HZ[it] / binHz).toInt().coerceIn(1, FRAME / 2) }
    }

    // Lows, low mids, mids, highs: [BAND_HZ] 0-1, 1-2, 2-3, 4-5 (3-4 is left out between snares and hats).
    private fun bandRanges(bandBins: IntArray): List<IntRange> =
        arrayOf(0 to 1, 1 to 2, 2 to 3, 4 to 5).map { (a, b) -> bandBins[a] until bandBins[b] }

    /** The sum of the [k] largest of [a]'s first [n] values (which it reorders), by selection, not a sort. */
    private fun sumOfLargest(a: FloatArray, n: Int, k: Int): Double {
        if (n <= 0) return 0.0
        val want = (n - k).coerceIn(0, n - 1)
        var lo = 0
        var hi = n - 1
        // Quickselect: afterwards a[want] is where a sort would put it, the larger ones after it.
        while (lo < hi) {
            val pivot = a[(lo + hi) ushr 1]
            var i = lo
            var j = hi
            while (i <= j) {
                while (a[i] < pivot) i++
                while (a[j] > pivot) j--
                if (i <= j) {
                    val t = a[i]; a[i] = a[j]; a[j] = t
                    i++; j--
                }
            }
            if (want <= j) hi = j else if (want >= i) lo = i else break
        }
        var sum = 0.0
        for (x in want until n) sum += a[x]
        return sum
    }

    /** The onsets in [m]'s measurements of audio at [sampleRate]. */
    private fun decide(m: Features, sampleRate: Int): Heard {
        val frames = m.frames
        val loudness = m.loudness
        val riseCentroid = m.riseCentroid
        val riseLowShare = m.riseLowShare
        val riseTonal = m.riseTonal
        val riseEnergy = m.riseEnergy
        val bands = m.flux.indices
        // A frame's loudness is measured at its middle: its start plus half a frame.
        val offsetMs = 1000f * FRAME / 2 / sampleRate
        val loud = percentile(loudness, 0.95f)
        val brightZ = standardised(m.centroid)
        val peaks = Array(bands.count()) { b -> peaks(m.flux[b], m.bandDb[b]) }
        val marks = ArrayList<Pair<Int, HeardOnset.Kind>>()
        fun level(f: Int) = ((loudness[f] - (loud - QUIET_DB)) / QUIET_DB).coerceIn(0f, 1f)
        // Every frame some band starts a sound in, sorted; one a frame after another is the same sound.
        val starts = peaks.flatMap { it.frames }.toSortedSet().toList()
        for ((i, f) in starts.withIndex()) {
            if (i > 0 && f - starts[i - 1] <= 2) continue
            val low = peaks[0].strength(f)
            val any = max(max(low, peaks[1].strength(f)), max(peaks[2].strength(f), peaks[3].strength(f)))
            if (any <= 0f) continue
            // The frame of this sound where its spectrum rose the most.
            val g = (f - 1..f + 1).filter { it in 0 until frames }.maxBy { riseEnergy[it] }
            val kind = when {
                low > 0f && riseLowShare[g] >= KICK_LOW_SHARE -> HeardOnset.Kind.Kick
                riseCentroid[g] >= HAT_HZ -> HeardOnset.Kind.Hat
                riseCentroid[g] >= SNARE_HZ && riseTonal[g] < TONAL_SHARE -> HeardOnset.Kind.Snare
                riseTonal[g] >= TONAL_SHARE || riseCentroid[g] < SNARE_HZ -> HeardOnset.Kind.Note
                else -> HeardOnset.Kind.Snare
            }
            marks += g to kind
        }
        marks.sortWith(compareBy({ it.first }, { it.second.ordinal }))

        val msPerFrame = 1000f * HOP / sampleRate
        val onsetLagMs = ONSET_LAG * 1000f / sampleRate
        val onsets = ArrayList<HeardOnset>()
        for ((f, kind) in marks) {
            val atMs = (f * msPerFrame + onsetLagMs).toLong()
            val bandStrength = when (kind) {
                HeardOnset.Kind.Kick -> peaks[0].strength(f)
                HeardOnset.Kind.Snare -> max(peaks[2].strength(f), peaks[3].strength(f))
                HeardOnset.Kind.Note -> max(peaks[1].strength(f), peaks[2].strength(f))
                HeardOnset.Kind.Hat -> peaks[3].strength(f)
            }
            val strength = (0.35f * bandStrength + 0.65f * level(min(f + 2, frames - 1)) * (0.5f + 0.5f * bandStrength)).coerceIn(0f, 1f)
            if (strength < 0.08f) continue
            val brightness = (0.5f + 0.22f * brightZ[min(f + 1, frames - 1)]).coerceIn(0.05f, 0.95f)
            val prev = onsets.lastOrNull()
            if (prev != null && atMs - prev.atMs < MERGE_MS) {
                // The kick before the snare before the note before the hat; a stronger one of the same kind wins.
                if (kind.ordinal < prev.kind.ordinal || (kind == prev.kind && strength > prev.strength)) {
                    onsets[onsets.lastIndex] = HeardOnset(prev.atMs, kind, max(strength, prev.strength), brightness)
                }
                continue
            }
            if (prev != null && atMs - prev.atMs < MIN_GAP_MS && (kind == HeardOnset.Kind.Hat || kind == HeardOnset.Kind.Note) &&
                prev.kind.ordinal <= kind.ordinal
            ) continue
            onsets += HeardOnset(atMs, kind, strength, brightness)
        }
        return Heard(onsets, loudness, framesPerSecond(sampleRate), offsetMs)
    }

    /** What [hear] found: onsets in ms from the audio's start, and its loudness in dB per frame. */
    class Heard(
        val onsets: List<HeardOnset>,
        val loudness: FloatArray,
        val framesPerSecond: Float,
        /** Where frame 0's loudness is measured: the middle of the frame, in ms. */
        val loudnessAtMs: Float,
    )

    /**
     * The audio's offset against [reference] (the analysis's loudness, dB, every 10 ms), in ms
     * to add to the audio's times: the shift within [maxShiftMs] where the two loudness curves
     * line up best. Null when even the best fit is poor (a different recording, a cut or a music
     * video's added scenes), so the audio isn't used.
     */
    fun align(heard: Heard, reference: FloatArray, maxShiftMs: Int = 6_000, minCorrelation: Float = 0.6f): Long? {
        val audio = resample(heard.loudness, heard.framesPerSecond, 100f)
        if (audio.size < 500 || reference.size < 500) return null
        val a = standardised(clampFloor(audio))
        val r = standardised(clampFloor(reference))
        val maxShift = maxShiftMs / 10
        var best = -2f
        var bestShift = 0
        // audio[i] lines up with reference[i + shift].
        for (shift in -maxShift..maxShift) {
            var sum = 0.0
            var n = 0
            val from = max(0, -shift)
            val to = min(a.size, r.size - shift)
            var i = from
            while (i < to) { sum += a[i] * r[i + shift]; n++; i++ }
            if (n < 500) continue
            val c = (sum / n).toFloat()
            if (c > best) { best = c; bestShift = shift }
        }
        if (best < minCorrelation) return null
        // Each loudness frame is measured at its middle, so the audio's time there is that much later.
        return bestShift * 10L - Math.round(heard.loudnessAtMs)
    }

    /** [heard]'s onsets moved by [offsetMs] onto the reference timeline, those before it dropped. */
    fun aligned(heard: Heard, offsetMs: Long): HeardTrack =
        HeardTrack(heard.onsets.mapNotNull { o ->
            val at = o.atMs + offsetMs
            if (at < 0) null else HeardOnset(at, o.kind, o.strength, o.brightness)
        })

    /** Loudness under the song's quiet floor all count as that floor, so silence doesn't dominate. */
    private fun clampFloor(dB: FloatArray): FloatArray {
        val loud = percentile(dB, 0.95f)
        val floor = loud - 40f
        return FloatArray(dB.size) { max(dB[it], floor) }
    }

    private fun resample(x: FloatArray, fromRate: Float, toRate: Float): FloatArray {
        val n = (x.size * toRate / fromRate).toInt()
        return FloatArray(n) { i ->
            val p = i * fromRate / toRate
            val j = p.toInt().coerceAtMost(x.size - 1)
            val k = min(j + 1, x.size - 1)
            x[j] + (x[k] - x[j]) * (p - j)
        }
    }

    /** A band's flux peaks: the frames, and each one's height against the band's loud flux. */
    private class Peaks(val frames: List<Int>, private val heights: Map<Int, Float>) {
        private val sorted = frames.toIntArray()
        /** The height of this band's peak at [f] or a frame either side, 0 with none. */
        fun strength(f: Int): Float {
            var best = 0f
            for (d in -1..2) heights[f + d]?.let { best = max(best, it) }
            return best
        }
        fun hasNear(f: Int, window: Int): Boolean {
            var lo = 0
            var hi = sorted.size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val d = sorted[mid] - f
                if (abs(d) <= window) return true
                if (d < 0) lo = mid + 1 else hi = mid - 1
            }
            return false
        }
    }

    private fun peaks(flux: FloatArray, bandDb: FloatArray): Peaks {
        val n = flux.size
        // Only where the band sounds at all: within [BAND_RANGE_DB] of its loud level.
        val audible = percentile(bandDb, 0.95f) - BAND_RANGE_DB
        val sounding = FloatArray(n) { i ->
            val loudest = max(bandDb[i], max(bandDb.getOrElse(i + 1) { bandDb[i] }, bandDb.getOrElse(i + 2) { bandDb[i] }))
            if (loudest >= audible) flux[i] else 0f
        }
        return peaksOf(sounding)
    }

    private fun peaksOf(flux: FloatArray): Peaks {
        val n = flux.size
        val top = percentile(flux.filter { it > 0f }.toFloatArray(), 0.95f).takeIf { it > 1e-6f } ?: return Peaks(emptyList(), emptyMap())
        // A running mean over the surroundings, by prefix sums.
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + flux[i]
        val frames = ArrayList<Int>()
        val heights = HashMap<Int, Float>()
        for (i in 0 until n) {
            val v = flux[i]
            if (v < PEAK_FLOOR * top) continue
            val a = max(0, i - MEAN_FRAMES)
            val b = min(n, i + MEAN_FRAMES + 1)
            val mean = ((prefix[b] - prefix[a]) / (b - a)).toFloat()
            if (v < PEAK_OVER_MEAN * mean) continue
            var isPeak = true
            for (j in max(0, i - PEAK_FRAMES)..min(n - 1, i + PEAK_FRAMES)) {
                if (flux[j] > v || (flux[j] == v && j < i)) { isPeak = false; break }
            }
            if (!isPeak) continue
            frames += i
            heights[i] = (v / top).coerceIn(0f, 1f)
        }
        return Peaks(frames, heights)
    }

    private fun percentile(x: FloatArray, p: Float): Float {
        if (x.isEmpty()) return 0f
        val sorted = x.copyOf().also { it.sort() }
        return sorted[((sorted.size - 1) * p).toInt()]
    }

    private fun standardised(x: FloatArray): FloatArray {
        if (x.isEmpty()) return x
        val mean = x.average()
        var v = 0.0
        for (e in x) v += (e - mean) * (e - mean)
        val sd = sqrt(v / x.size).takeIf { it > 1e-9 } ?: 1.0
        return FloatArray(x.size) { ((x[it] - mean) / sd).toFloat() }
    }

    /**
     * The spectrum of [n] real samples from a complex FFT half the size: the samples packed two to
     * a point (even ones real, odd ones imaginary), transformed, then unpacked into the first
     * `n / 2` bins. The same bins a full complex FFT gives, for half the work.
     */
    private class RealFft(n: Int) {
        private val m = n / 2
        private val half = Fft(m)
        private val wr = FloatArray(m) { cos(2 * PI * it / n).toFloat() }
        private val wi = FloatArray(m) { sin(2 * PI * it / n).toFloat() }
        private val zr = FloatArray(m)
        private val zi = FloatArray(m)

        /** Bins `0 until n / 2` of [x]'s spectrum into [re] and [im]. */
        fun transform(x: FloatArray, re: FloatArray, im: FloatArray) {
            for (i in 0 until m) {
                zr[i] = x[2 * i]
                zi[i] = x[2 * i + 1]
            }
            half.transform(zr, zi)
            for (k in 0 until m) {
                val j = if (k == 0) 0 else m - k
                // The even samples' spectrum, and the odd ones', from the packed one.
                val er = 0.5f * (zr[k] + zr[j])
                val ei = 0.5f * (zi[k] - zi[j])
                val or = 0.5f * (zi[k] + zi[j])
                val oi = -0.5f * (zr[k] - zr[j])
                re[k] = er + wr[k] * or + wi[k] * oi
                im[k] = ei + wr[k] * oi - wi[k] * or
            }
        }
    }

    /** An in-place radix-2 FFT of a fixed power-of-two size. */
    private class Fft(private val n: Int) {
        private val cosT = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
        private val sinT = FloatArray(n / 2) { sin(2 * PI * it / n).toFloat() }
        private val levels = Integer.numberOfTrailingZeros(n)

        fun transform(re: FloatArray, im: FloatArray) {
            for (i in 0 until n) {
                val j = Integer.reverse(i) ushr (32 - levels)
                if (j > i) {
                    var t = re[i]; re[i] = re[j]; re[j] = t
                    t = im[i]; im[i] = im[j]; im[j] = t
                }
            }
            var size = 2
            while (size <= n) {
                val half = size / 2
                val step = n / size
                var i = 0
                while (i < n) {
                    var k = 0
                    for (j in i until i + half) {
                        val l = j + half
                        val tr = re[l] * cosT[k] + im[l] * sinT[k]
                        val ti = -re[l] * sinT[k] + im[l] * cosT[k]
                        re[l] = re[j] - tr
                        im[l] = im[j] - ti
                        re[j] += tr
                        im[j] += ti
                        k += step
                    }
                    i += size
                }
                size *= 2
            }
        }
    }
}

/** A song to hear: its names and length, and its Spotify ID when known. */
class HeardWant(val meta: com.tx24.spicyplayer.network.data.spotify.LocalTrackMetadata, val spotifyId: String?)

/**
 * Where the shared screens find what was heard of songs' own audio: the Android app plugs in its
 * downloader and cache; elsewhere there is none, and the haptics follow the analysis alone.
 */
object HeardAudioSource {
    interface Store {
        /** What was heard of [trackId], if it's in memory; never touches the disk or the network. */
        fun cached(trackId: String?): HeardTrack?
        /** [trackId]'s heard audio from memory or disk; off the main thread. */
        fun load(trackId: String?): HeardTrack?
        /** Hears [current], then [next], when they haven't been, as its limits allow. */
        fun want(current: HeardWant, next: HeardWant?)
    }

    @Volatile var store: Store? = null
}
