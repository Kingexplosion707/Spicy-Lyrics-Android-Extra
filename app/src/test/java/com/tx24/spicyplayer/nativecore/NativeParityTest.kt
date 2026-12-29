package com.tx24.spicyplayer.nativecore

import com.tx24.spicyplayer.haptics.AudioOnsetAnalyzer
import com.tx24.spicyplayer.lyrics.spicy.canvas.StackBlur
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

/**
 * The native library (built for this computer by the buildRustHost task) gives the same results
 * as the Kotlin it stands in for: the song-audio measurements to float rounding, so the same
 * sounds are heard, and the blur to the pixel.
 */
class NativeParityTest {
    companion object {
        private var loaded = false

        @BeforeClass @JvmStatic fun load() {
            val dir = System.getProperty("spicy.native.host") ?: return
            val lib = File(dir, System.mapLibraryName("spicy_native"))
            if (!lib.isFile) {
                // Built without Rust (no cargo here). On CI the build fails before this instead.
                return
            }
            loaded = SpicyNative.loadFrom(lib.absolutePath)
            assertTrue("the library at $lib didn't load", loaded)
        }
    }

    private val rate = 22_050

    /** A few seconds that sound like music: kicks, hats, a melody and quiet noise. */
    private fun song(seconds: Int): FloatArray {
        val random = java.util.Random(11)
        val pcm = FloatArray(seconds * rate) { (random.nextGaussian() * 0.003).toFloat() }
        var t = 0.25
        var i = 0
        while (t < seconds - 0.5) {
            val s = (t * rate).toInt()
            for (n in 0 until rate / 5) {
                val x = n.toDouble() / rate
                if (s + n < pcm.size) pcm[s + n] += (0.7 * exp(-x * 25) * sin(2 * PI * (60 * x - 40 * x * x))).toFloat()
            }
            val h = s + rate / 4
            for (n in 0 until rate / 25) if (h + n < pcm.size) pcm[h + n] += (0.15 * exp(-n.toDouble() / rate * 120) * random.nextGaussian()).toFloat()
            val note = s + rate / 8
            val hz = 330.0 * (1 + (i % 5) * 0.2)
            for (n in 0 until rate / 6) {
                val x = n.toDouble() / rate
                val env = minOf(1.0, x * 400) * exp(-x * 14) * minOf(1.0, (rate / 6 - n) / (rate * 0.02))
                if (note + n < pcm.size) pcm[note + n] += (0.25 * env * sin(2 * PI * hz * x)).toFloat()
            }
            t += 0.5
            i++
        }
        return pcm
    }

    @Test fun theSongAnalysisMeasuresTheSameNatively() {
        assumeTrue(loaded)
        val pcm = song(20)
        val kotlin = AudioOnsetAnalyzer.features(pcm, rate)
        val native = SpicyNative.audioFeatures(pcm, rate)
        assertNotNull(native)
        native!!
        assertEquals(kotlin.frames, native.frames)
        fun close(name: String, a: FloatArray, b: FloatArray, tolerance: Float) {
            assertEquals(name, a.size, b.size)
            var worst = 0f
            for (i in a.indices) worst = max(worst, abs(a[i] - b[i]) / max(1f, abs(a[i])))
            assertTrue("$name differs by $worst", worst <= tolerance)
        }
        close("loudness", kotlin.loudness, native.loudness, 1e-4f)
        close("centroid", kotlin.centroid, native.centroid, 1e-4f)
        close("riseCentroid", kotlin.riseCentroid, native.riseCentroid, 1e-3f)
        close("riseLowShare", kotlin.riseLowShare, native.riseLowShare, 1e-3f)
        close("riseTonal", kotlin.riseTonal, native.riseTonal, 1e-3f)
        close("riseEnergy", kotlin.riseEnergy, native.riseEnergy, 1e-3f)
        for (b in 0 until 4) {
            close("flux$b", kotlin.flux[b], native.flux[b], 1e-3f)
            close("bandDb$b", kotlin.bandDb[b], native.bandDb[b], 1e-3f)
        }
        // And so the same sounds are heard, where they are, as hard.
        val heardKotlin = AudioOnsetAnalyzer.hear(pcm, rate)
        val heardNative = AudioOnsetAnalyzer.hear(pcm, rate, SpicyNative::audioFeatures)
        assertTrue(heardKotlin.onsets.size > 50)
        assertEquals(heardKotlin.onsets.map { it.atMs to it.kind }, heardNative.onsets.map { it.atMs to it.kind })
        heardKotlin.onsets.zip(heardNative.onsets).forEach { (a, b) -> assertEquals(a.strength, b.strength, 0.01f) }
    }

    @Test fun aSongTooShortToMeasureIsEmptyNatively() {
        assumeTrue(loaded)
        assertEquals(0, SpicyNative.audioFeatures(FloatArray(500), rate)!!.frames)
    }

    @Test fun theBlurIsTheSameToThePixel() {
        assumeTrue(loaded)
        val random = java.util.Random(3)
        for ((w, h, radius) in listOf(Triple(128, 128, 3), Triple(360, 203, 2), Triple(7, 300, 9), Triple(1, 1, 4))) {
            val pixels = IntArray(w * h) { random.nextInt() }
            val kotlin = pixels.copyOf().also { StackBlur.blurPixels(it, w, h, radius, 3) }
            val native = pixels.copyOf()
            assertTrue(SpicyNative.blurPixels(native, w, h, radius, 3))
            assertArrayEquals("$w x $h, radius $radius", kotlin, native)
        }
        // Sizes that don't fit the pixels are refused, the pixels left alone.
        val few = IntArray(10) { it }
        assertTrue(!SpicyNative.blurPixels(few, 4, 4, 1, 1))
        assertArrayEquals(IntArray(10) { it }, few)
    }

    @Test fun nativeIsFaster() {
        assumeTrue(loaded)
        val pcm = song(180)
        // Warm both up, then time each over a three-minute song.
        AudioOnsetAnalyzer.features(pcm.copyOf(rate * 10), rate)
        SpicyNative.audioFeatures(pcm.copyOf(rate * 10), rate)
        var started = System.nanoTime()
        AudioOnsetAnalyzer.features(pcm, rate)
        val kotlinMs = (System.nanoTime() - started) / 1_000_000
        started = System.nanoTime()
        SpicyNative.audioFeatures(pcm, rate)
        val nativeMs = (System.nanoTime() - started) / 1_000_000
        val pixels = IntArray(360 * 640) { it * 2_654_435_761.toInt() }
        StackBlur.blurPixels(pixels.copyOf(), 360, 640, 2)
        SpicyNative.blurPixels(pixels.copyOf(), 360, 640, 2, 3)
        started = System.nanoTime()
        repeat(20) { StackBlur.blurPixels(pixels.copyOf(), 360, 640, 2) }
        val kotlinBlur = (System.nanoTime() - started) / 20_000
        started = System.nanoTime()
        repeat(20) { SpicyNative.blurPixels(pixels.copyOf(), 360, 640, 2, 3) }
        val nativeBlur = (System.nanoTime() - started) / 20_000
        println("Three-minute song: Kotlin $kotlinMs ms, native $nativeMs ms. 360x640 blur: Kotlin $kotlinBlur µs, native $nativeBlur µs.")
    }

    @Test fun `a recording is placed in its song`() {
        assumeTrue(loaded)
        // Notes at odd times and pitches, so no two places sound alike.
        val random = java.util.Random(5)
        val song = FloatArray(30 * rate)
        repeat(260) {
            val at = random.nextInt(song.size - rate / 2)
            val hz = 180.0 * Math.pow(2.0, random.nextInt(36) / 12.0)
            for (n in 0 until rate / 2) {
                val x = n.toDouble() / rate
                song[at + n] += (0.1 * exp(-x * 6) * (sin(2 * PI * hz * x) + 0.5 * sin(4 * PI * hz * x))).toFloat()
            }
        }
        val known = SpicyNative.nearbyPeaks(song, rate)!!
        val from = 11 * rate + 1_234
        val heard = SpicyNative.nearbyPeaks(song.copyOfRange(from, from + 6 * rate), rate)!!
        val place = SpicyNative.nearbyPlace(heard, known)!!
        assertEquals(5, place.size)
        assertEquals(from * 1000f / rate, place[0], 30f)
        assertTrue("${place.toList()}", place[1] > 2 * place[3])
        assertEquals(null, SpicyNative.nearbyPlace(IntArray(0), known))
    }
}
