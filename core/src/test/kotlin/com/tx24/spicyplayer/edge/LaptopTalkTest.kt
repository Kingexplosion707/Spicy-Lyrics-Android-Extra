package com.tx24.spicyplayer.edge

import com.tx24.spicyplayer.edge.LaptopTalk.Pairing
import com.tx24.spicyplayer.edge.LaptopWire.Message
import com.tx24.spicyplayer.edge.LaptopWire.Source
import com.tx24.spicyplayer.edge.LaptopWire.State
import com.tx24.spicyplayer.edge.LaptopWire.Way
import java.net.InetSocketAddress
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LaptopTalkTest {
    private val phoneId = ByteArray(8) { 2 }
    private val laptop = PairedLaptop(ByteArray(8) { 1 }, ByteArray(32) { 9 }, "ROG")
    private fun at(last: Int) = InetSocketAddress("10.0.0.$last", 50_000)
    private fun talk(vararg laptops: PairedLaptop = arrayOf(laptop)) = LaptopTalk(phoneId, "Pixel 10", laptops.toList())

    /** The laptop's side of a talk. */
    private class Peer(val seal: LaptopWire.Seal, val beganAt: Long) {
        var count = 0L
        fun frame(now: Long, state: State = State.Playing, beats: Int = 0) =
            seal.frame(++count, state, beats, now - beganAt, FloatArray(16) { 0.5f })
        fun want(out: LaptopTalk.Out): Int = seal.openKeep(LaptopWire.read(out.bytes) as Message.Keep)
    }

    private fun LaptopTalk.hear(from: InetSocketAddress, bytes: ByteArray, now: Long) = heard(from, bytes, bytes.size, now)

    private fun connect(talk: LaptopTalk, now: Long, nonce: ByteArray = LaptopWire.random(16), from: InetSocketAddress = at(23)): Peer {
        val out = talk.hear(from, LaptopWire.hello(laptop.key, nonce), now).single()
        assertEquals(from, out.to)
        val answer = LaptopWire.read(out.bytes) as Message.Answer
        assertTrue(answer.from(laptop.key))
        val peer = Peer(LaptopWire.Seal(laptop.key, nonce, answer.nonce), now)
        talk.hear(from, peer.frame(now, State.Quiet), now)
        return peer
    }

    @Test
    fun `it follows the laptop and rests when nothing plays`() {
        val talk = talk()
        talk.follow(Source.Spotifast, 0)
        assertNull(talk.connected(0))
        val peer = connect(talk, 1_000)
        assertEquals("ROG", talk.connected(1_000)?.name)
        assertEquals(State.Quiet, talk.state(1_000))
        assertFalse(talk.sounding(1_000))
        talk.hear(at(23), peer.frame(1_100, beats = 3), 1_100)
        assertEquals(3, talk.latest(1_100)?.beats)
        assertTrue(talk.sounding(1_100))
        assertNull("the light settles", talk.latest(1_300))
        assertTrue("a short gap", talk.sounding(2_000))
        talk.hear(at(23), peer.frame(2_000, State.Quiet), 2_000)
        assertFalse(talk.sounding(2_700))
        // Nothing more comes: the laptop went off.
        assertNotNull(talk.connected(5_000))
        assertNull(talk.connected(5_600))
    }

    @Test
    fun `strangers and old messages are ignored`() {
        val talk = talk()
        talk.follow(Source.Everything, 0)
        assertTrue(talk.hear(at(66), LaptopWire.hello(ByteArray(32), ByteArray(16)), 0).isEmpty())
        val peer = connect(talk, 0)
        val old = peer.frame(100, beats = 1)
        talk.hear(at(23), old, 100)
        talk.hear(at(23), peer.frame(120, beats = 2), 120)
        talk.hear(at(66), old, 140)
        assertEquals(2, talk.latest(140)?.beats)
        assertTrue("another laptop's key", talk.hear(at(66), LaptopWire.Seal(ByteArray(32), ByteArray(16), ByteArray(16)).frame(99, State.Playing, 9, 0, FloatArray(16)), 150).isEmpty())
        assertEquals(2, talk.latest(150)?.beats)
    }

    @Test
    fun `it answers nobody while it isn't looking`() {
        val talk = talk()
        assertTrue(talk.hear(at(23), LaptopWire.hello(laptop.key, ByteArray(16)), 0).isEmpty())
        assertTrue(talk.tick(5_000).isEmpty())
    }

    @Test
    fun `it says it's there each second, says when it stops, and goes on where it left`() {
        val talk = talk()
        talk.follow(Source.Spotifast, 0)
        val peer = connect(talk, 0)
        assertTrue(talk.tick(500).isEmpty())
        assertEquals(1, peer.want(talk.tick(1_000).single()))
        assertEquals(2, peer.want(talk.follow(Source.Everything, 1_100).single()))
        assertEquals(listOf(0, 0), talk.follow(null, 1_200).map(peer::want))
        assertTrue(talk.tick(60_000).isEmpty())
        assertEquals(1, peer.want(talk.follow(Source.Spotifast, 60_000).single()))
        talk.hear(at(23), peer.frame(60_010, beats = 7), 60_010)
        assertEquals(7, talk.latest(60_010)?.beats)
    }

    @Test
    fun `a laptop that starts over is followed again, and a repeated hello gets the same answer`() {
        val talk = talk()
        talk.follow(Source.Spotifast, 0)
        val first = connect(talk, 0)
        val nonce = LaptopWire.random(16)
        val a = talk.hear(at(24), LaptopWire.hello(laptop.key, nonce), 5_000).single()
        assertTrue("from its other address at once", talk.hear(at(25), LaptopWire.hello(laptop.key, nonce), 5_001).isEmpty())
        val b = talk.hear(at(24), LaptopWire.hello(laptop.key, nonce), 8_000).single()
        assertArrayEquals(a.bytes, b.bytes)
        // Until the new talk says something, the old one still counts.
        talk.hear(at(23), first.frame(8_100, beats = 1), 8_100)
        assertEquals(1, talk.latest(8_100)?.beats)
        val second = Peer(LaptopWire.Seal(laptop.key, nonce, (LaptopWire.read(b.bytes) as Message.Answer).nonce), 8_000)
        talk.hear(at(24), second.frame(8_200, beats = 2), 8_200)
        assertEquals(2, talk.latest(8_200)?.beats)
        assertEquals(at(24), talk.tick(9_300).single().to)
    }

    @Test
    fun `a delay evens out and shifts what's shown`() {
        val talk = talk()
        talk.delayMs = 200
        talk.follow(Source.Spotifast, 0)
        val peer = connect(talk, 0)
        // Sent every 20 ms, arriving in clumps of five.
        for (n in 1..20) {
            val sent = n * 20L
            talk.hear(at(23), peer.frame(sent, beats = n), ((n + 4) / 5) * 100L)
        }
        assertNull(talk.latest(210))
        assertEquals(5, talk.latest(305)?.beats)
        assertEquals(10, talk.latest(405)?.beats)
        assertEquals(20, talk.latest(610)?.beats)
    }

    private class LaptopHalf(val id: ByteArray) {
        val keys = LaptopWire.PairKeys.make()
        val offer = LaptopWire.offer(id, LaptopWire.commit(id, keys.public, keys.nonce), "ROG")
        fun paired(take: Message.Take) = LaptopWire.pairAsLaptop(keys, id, take.phone, take.public, take.nonce)!!
    }

    @Test
    fun `pairing shows the same digits and needs a yes on both`() {
        val talk = talk(*emptyArray())
        val other = LaptopHalf(ByteArray(8) { 3 })
        talk.hear(at(23), other.offer, 0)
        assertEquals(Pairing.Off, talk.pairing(0))
        talk.startPairing(0)
        talk.hear(at(23), other.offer, 10)
        val offer = (talk.pairing(20) as Pairing.Looking).offers.single()
        val take = LaptopWire.read(talk.pick(offer, 20).single().bytes) as Message.Take
        assertEquals("Pixel 10", take.name)
        assertEquals("asked again until answered", 1, talk.tick(600).size)
        // Somebody else's key in its place isn't what was promised.
        talk.hear(at(66), LaptopWire.reveal(LaptopWire.PairKeys.make()), 610)
        assertTrue(talk.pairing(620) is Pairing.Asking)
        talk.hear(at(23), LaptopWire.reveal(other.keys), 630)
        val paired = other.paired(take)
        assertEquals(paired.codeText, (talk.pairing(640) as Pairing.Compare).code)
        val said = LaptopWire.read(talk.digitsMatch(true, 700).single().bytes) as Message.Agreed
        assertTrue(said.fits(paired.key, Way.ToLaptop))
        assertTrue(talk.laptops.isEmpty())
        talk.hear(at(23), LaptopWire.agreed(paired.key, Way.ToPhone), 800)
        assertTrue(talk.pairing(800) is Pairing.Done)
        assertArrayEquals(paired.key, talk.laptops.single().key)
        assertTrue(talk.pairingBusy)
        talk.tick(6_000)
        assertFalse(talk.pairingBusy)
        talk.forget(other.id)
        assertTrue(talk.laptops.isEmpty())
    }

    @Test
    fun `a no or too long pairs nothing`() {
        val talk = talk(*emptyArray())
        val other = LaptopHalf(ByteArray(8) { 3 })
        talk.startPairing(0)
        talk.hear(at(23), other.offer, 10)
        talk.pick((talk.pairing(20) as Pairing.Looking).offers.single(), 20)
        talk.hear(at(23), LaptopWire.reveal(other.keys), 30)
        talk.digitsMatch(false, 40)
        assertTrue((talk.pairing(50) as Pairing.Looking).offers.isEmpty())
        talk.tick(120_001)
        assertEquals(Pairing.Failed, talk.pairing(120_001))
        assertTrue(talk.laptops.isEmpty())
    }
}
