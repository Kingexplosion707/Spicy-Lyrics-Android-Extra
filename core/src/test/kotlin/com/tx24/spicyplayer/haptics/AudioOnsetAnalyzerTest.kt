package com.tx24.spicyplayer.haptics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioOnsetAnalyzerTest {
    private val rate = 22_050
    private val random = java.util.Random(7)

    /** [seconds] of quiet noise, to add sounds onto. */
    private fun bed(seconds: Float) = FloatArray((seconds * rate).toInt()) { (random.nextGaussian() * 0.002).toFloat() }

    private fun kick(pcm: FloatArray, at: Float, gain: Float = 0.8f) {
        val s = (at * rate).toInt()
        for (i in 0 until rate / 5) {
            val t = i.toFloat() / rate
            // A falling 60 Hz thump.
            if (s + i < pcm.size) pcm[s + i] += gain * exp(-t * 25f) * sin(2 * PI * (60.0 * t - 40.0 * t * t)).toFloat()
        }
    }

    private fun hat(pcm: FloatArray, at: Float, gain: Float = 0.25f) {
        val s = (at * rate).toInt()
        var last = 0f
        for (i in 0 until rate / 25) {
            val t = i.toFloat() / rate
            val white = random.nextGaussian().toFloat()
            // High-passed noise: the difference of successive samples.
            val high = white - last
            last = white
            if (s + i < pcm.size) pcm[s + i] += gain * exp(-t * 120f) * high
        }
    }

    private fun note(pcm: FloatArray, at: Float, hz: Float, gain: Float = 0.3f) {
        val s = (at * rate).toInt()
        val length = rate / 8
        for (i in 0 until length) {
            val t = i.toFloat() / rate
            // A quick attack, a decay, and a smooth end (a cut would click).
            val end = minOf(1f, (length - i) / (rate * 0.02f))
            val env = minOf(1f, t * 400f) * exp(-t * 18f) * end
            if (s + i < pcm.size) pcm[s + i] += gain * env * (sin(2 * PI * hz * t) + 0.3 * sin(4 * PI * hz * t)).toFloat()
        }
    }

    @Test fun kicksHatsAndNotesAreHeardWhereTheyStart() {
        val pcm = bed(6f)
        val kicks = listOf(0.5f, 1.5f, 2.5f, 3.5f)
        val hats = listOf(1.0f, 2.0f, 3.0f)
        val notes = (0 until 12).map { 4.0f + it * 0.15f }
        kicks.forEach { kick(pcm, it) }
        hats.forEach { hat(pcm, it) }
        notes.forEachIndexed { i, t -> note(pcm, t, 440f * (1 + (i % 4) * 0.25f)) }
        val heard = AudioOnsetAnalyzer.hear(pcm, rate).onsets
        fun found(at: Float) = heard.firstOrNull { abs(it.atMs - at * 1000) <= 12 }
        
        kicks.forEach { assertEquals("kick at $it", HeardOnset.Kind.Kick, found(it)?.kind) }
        hats.forEach { assertEquals("hat at $it", HeardOnset.Kind.Hat, found(it)?.kind) }
        notes.forEach { assertEquals("note at $it", HeardOnset.Kind.Note, found(it)?.kind) }
        // Nothing heard that wasn't played.
        assertEquals(kicks.size + hats.size + notes.size, heard.size)
        // The kicks hit harder than the hats.
        assertTrue(found(0.5f)!!.strength > found(1.0f)!!.strength)
    }

    @Test fun theAudioIsLinedUpWithTheAnalysisOrRejected() {
        // A song with a shape: a quiet intro, a loud body, a break, a loud end.
        val pcm = bed(30f)
        var t = 0.3f
        while (t < 29.5f) {
            val loud = if (t < 6f || (t > 15f && t < 19f)) 0.15f else 0.8f
            kick(pcm, t, loud)
            hat(pcm, t + 0.25f, loud * 0.3f)
            t += 0.5f + 0.07f * ((t * 7).toInt() % 3)
        }
        val heard = AudioOnsetAnalyzer.hear(pcm, rate)
        // The analysis's loudness every 10 ms: the same audio, starting 420 ms later.
        val shiftMs = 420
        val audioCurve = AudioOnsetAnalyzer.hear(pcm, rate)
        val fps = audioCurve.framesPerSecond
        val reference = FloatArray(3_000) { i ->
            val audioMs = i * 10 - shiftMs - audioCurve.loudnessAtMs
            val f = (audioMs / 1000f * fps).toInt()
            audioCurve.loudness.getOrNull(f) ?: -90f
        }
        val offset = AudioOnsetAnalyzer.align(heard, reference)
        assertNotNull(offset)
        assertTrue("offset $offset", abs(offset!! - shiftMs) <= 20)
        // A different song altogether: no fit.
        val other = FloatArray(3_000) { i -> if ((i / 137) % 2 == 0) -10f else -40f }
        assertNull(AudioOnsetAnalyzer.align(heard, other))
    }
}
