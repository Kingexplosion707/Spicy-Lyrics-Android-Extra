package com.tx24.spicyplayer.haptics.heard

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

class DownmixTest {
    private val random = Random(7)

    @Test fun `two channels are averaged and every two moments made one`() {
        val mix = Downmix(1)
        mix.add(shortArrayOf(16_384, 0, 16_384, 16_384, -32_768, -32_768, 0, 0), 8, channels = 2, step = 2)
        assertArrayEquals(floatArrayOf(0.375f, -0.5f), mix.samples, 0f)
    }

    @Test fun `pieces of any size make the same sound as one`() {
        val song = ShortArray(40_000) { random.nextInt(-32_768, 32_768).toShort() }
        val whole = Downmix(100).apply { add(song, song.size, channels = 2, step = 2) }.samples
        val pieces = Downmix(1)
        var at = 0
        while (at < song.size) {
            // Pieces hold whole moments, but not whole steps.
            val size = (random.nextInt(1, 900) * 2).coerceAtMost(song.size - at)
            val block = song.copyOfRange(at, at + size) + ShortArray(50) { 99 }
            pieces.add(block, size, channels = 2, step = 2)
            at += size
        }
        assertEquals(10_000, whole.size)
        assertArrayEquals(whole, pieces.samples, 0f)
    }

    @Test fun `samples as numbers between -1 and 1 come out as whole ones do`() {
        val song = ShortArray(6_000) { random.nextInt(-32_768, 32_768).toShort() }
        val floats = FloatArray(song.size) { song[it] / 32_768f }
        val a = Downmix(1).apply { add(song, song.size, channels = 1, step = 3) }.samples
        val b = Downmix(1).apply { add(floats, floats.size, channels = 1, step = 3) }.samples
        assertEquals(2_000, a.size)
        assertArrayEquals(a, b, 1e-6f)
    }
}
