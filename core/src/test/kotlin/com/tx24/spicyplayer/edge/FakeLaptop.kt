package com.tx24.spicyplayer.edge

import com.tx24.spicyplayer.edge.LaptopWire.Message
import com.tx24.spicyplayer.edge.LaptopWire.State
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.SocketAddress
import java.net.SocketTimeoutException
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Emulator only: a laptop that offers itself, says yes, and plays for 20 s, rests for 8 s, over and over. */
class FakeLaptop {
    @Test fun run() {
        val seconds = System.getenv("FAKE_LAPTOP")?.toLongOrNull()
        assumeTrue(seconds != null)
        val log = java.io.File(System.getenv("FAKE_LAPTOP_LOG"))
        val began = System.currentTimeMillis()
        fun now() = System.currentTimeMillis() - began
        fun say(s: String) = log.appendText("%6.2f %s\n".format(now() / 1000.0, s))
        val socket = DatagramSocket().apply { soTimeout = 5 }
        val phone = InetSocketAddress("127.0.0.1", LaptopWire.PORT)
        fun send(b: ByteArray, to: SocketAddress = phone) = runCatching { socket.send(DatagramPacket(b, b.size, to)) }
        val id = ByteArray(8) { 1 }
        val keys = LaptopWire.PairKeys.make()
        var paired: LaptopWire.Paired? = null
        var key: ByteArray? = null
        var nonce = LaptopWire.random(16)
        var seal: LaptopWire.Seal? = null
        var at: SocketAddress = phone
        var want = 0; var count = 0L; var heard = -1L; var heardAt = 0L; var talkAt = 0L; var saidAt = -9_999L; var frameAt = 0L; var agreedTo: SocketAddress? = null
        val buffer = ByteArray(512)
        say("start")
        while (now() < seconds!! * 1000) {
            val p = DatagramPacket(buffer, buffer.size)
            try {
                socket.receive(p)
                when (val m = LaptopWire.read(buffer, p.length)) {
                    is Message.Take -> {
                        if (paired == null) { paired = LaptopWire.pairAsLaptop(keys, id, m.phone, m.public, m.nonce); say("taken by ${m.name} from ${p.socketAddress}, code ${paired!!.codeText}") }
                        send(LaptopWire.reveal(keys), p.socketAddress); agreedTo = p.socketAddress
                    }
                    is Message.Agreed -> if (paired != null && m.fits(paired!!.key, LaptopWire.Way.ToLaptop)) { if (key == null) say("the phone agreed"); key = paired!!.key }
                    is Message.Answer -> if (key != null && m.hello.contentEquals(nonce) && m.from(key!!)) {
                        seal = LaptopWire.Seal(key!!, nonce, m.nonce); nonce = LaptopWire.random(16); at = p.socketAddress; want = m.want!!.ordinal + 1; count = 0; heard = -1; heardAt = now(); talkAt = now()
                        say("answered from $at, wants $want")
                    }
                    is Message.Keep -> if (seal != null && m.count > heard) { val w = seal!!.openKeep(m); if (w >= 0) { heard = m.count; heardAt = now(); at = p.socketAddress; if (w != want) say("wants $w"); want = w } }
                    else -> Unit
                }
            } catch (_: SocketTimeoutException) {}
            if (want > 0 && now() - heardAt > 4000) { say("lost"); seal = null; want = 0 }
            if (now() - saidAt > 1000) {
                if (key == null) { saidAt = now(); send(LaptopWire.offer(id, LaptopWire.commit(id, keys.public, keys.nonce), "TEST-LAPTOP")); }
                else if (want == 0 && now() - saidAt > 3000) { saidAt = now(); send(LaptopWire.hello(key!!, nonce)) }
                if (paired != null && now() < 90_000) agreedTo?.let { send(LaptopWire.agreed(paired!!.key, LaptopWire.Way.ToPhone), it) }
            }
            val s = seal
            val t = now() - talkAt
            val playing = (now() / 1000) % 28 < 20
            if (s != null && want > 0 && now() - frameAt >= if (playing) 22 else 1000) {
                frameAt = now()
                val hit = Math.exp(-(now() % 500) / 120.0).toFloat()
                send(s.frame(++count, if (playing) State.Playing else State.Quiet, ((now() / 500) % 256).toInt(), t, FloatArray(16) { if (!playing) 0f else if (it < 5) hit else 0.35f * hit + 0.2f }), at)
            }
        }
        say("end")
    }
}
