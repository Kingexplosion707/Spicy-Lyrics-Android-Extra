package com.tx24.spicyplayer.edge

import com.tx24.spicyplayer.edge.LaptopWire.Message
import com.tx24.spicyplayer.edge.LaptopWire.Source
import com.tx24.spicyplayer.edge.LaptopWire.State
import com.tx24.spicyplayer.edge.LaptopWire.Way
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaptopWireTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun of(value: Int, n: Int) = ByteArray(n) { value.toByte() }

    /** The same file the laptop's own test (`wire.rs`) checks itself against. */
    @Test
    fun `both ends work out the same bytes`() {
        val expected = javaClass.getResource("/laptop-known-answers.txt")!!.readText().lines().filter(String::isNotBlank)
        val key = ByteArray(32) { it.toByte() }
        val nl = of(1, 16)
        val np = of(2, 16)
        val li = of(5, 8)
        val pi = of(6, 8)
        val laptop = LaptopWire.keysOf(of(7, 32), unhex(expected[8]), of(3, 16))
        val phone = LaptopWire.keysOf(of(9, 32), unhex(expected[9]), of(4, 16))
        val paired = LaptopWire.pair(phone, pi, li, laptop.public, laptop.nonce)!!
        val asLaptop = LaptopWire.pairAsLaptop(laptop, li, pi, phone.public, phone.nonce)!!
        assertArrayEquals(paired.key, asLaptop.key)
        val seal = LaptopWire.Seal(key, nl, np)
        val got = listOf(
            hex(LaptopWire.hello(key, nl)),
            hex(LaptopWire.answer(key, nl, np, Source.Everything)),
            hex(seal.frame(70_000, State.Playing, 200, 123_456, FloatArray(16) { it / 15f })),
            hex(seal.keep(9, Source.Spotifast)),
            hex(paired.key),
            paired.codeText,
            hex(LaptopWire.commit(li, laptop.public, laptop.nonce)),
            hex(LaptopWire.agreed(paired.key, Way.ToPhone)),
        )
        assertEquals(expected.take(8), got)
        val frame = seal.openFrame(LaptopWire.read(unhex(expected[2])) as Message.Frame)!!
        assertEquals(State.Playing, frame.state)
        assertEquals(200, frame.beats)
        assertEquals(123_456L, frame.timeMs)
        assertEquals(1f, frame.bands[15], 0f)
    }

    @Test
    fun `a seal opens only as it was made`() {
        val seal = LaptopWire.Seal(of(8, 32), of(1, 16), of(2, 16))
        val frame = LaptopWire.read(seal.frame(5, State.Quiet, 1, 2, FloatArray(16))) as Message.Frame
        assertNotNull(seal.openFrame(frame))
        assertNull(seal.openFrame(Message.Frame(6, frame.sealed)))
        assertNull(LaptopWire.Seal(of(8, 32), of(1, 16), of(3, 16)).openFrame(frame))
        assertNull(LaptopWire.Seal(of(9, 32), of(1, 16), of(2, 16)).openFrame(frame))
    }

    @Test
    fun `junk is nothing`() {
        assertNull(LaptopWire.read(ByteArray(0)))
        assertNull(LaptopWire.read("GET / HTTP/1.1".toByteArray()))
        val keys = LaptopWire.PairKeys.make()
        val good = listOf(
            LaptopWire.hello(of(0, 32), of(0, 16)), LaptopWire.offer(of(0, 8), of(0, 32), "ROG"),
            LaptopWire.take(of(0, 8), of(0, 32), keys, "Pixel"), LaptopWire.reveal(keys), LaptopWire.agreed(of(0, 32), Way.ToPhone),
        )
        for (message in good) {
            assertNotNull(LaptopWire.read(message))
            for (cut in message.indices) assertNull(LaptopWire.read(message, cut))
            for (i in message.indices) LaptopWire.read(message.copyOf().also { it[i] = (it[i].toInt() xor 0xFF).toByte() })
        }
    }

    @Test
    fun `a point off the curve is refused`() {
        val mine = LaptopWire.PairKeys.make()
        val bad = LaptopWire.PairKeys.make().public.also { it[64] = (it[64].toInt() xor 1).toByte() }
        assertNull(LaptopWire.pair(mine, of(1, 8), of(2, 8), bad, of(3, 16)))
    }

    @Test
    fun `names are tidied`() {
        assertEquals("Pixel10", LaptopWire.tidyName(" Pixel\n10\u202e "))
        assertTrue(LaptopWire.tidyName("é".repeat(60)).toByteArray().size <= 40)
    }
}
