package com.tx24.spicyplayer.edge

import com.tx24.spicyplayer.edge.LaptopWire.Message
import com.tx24.spicyplayer.edge.LaptopWire.Source
import com.tx24.spicyplayer.edge.LaptopWire.State
import com.tx24.spicyplayer.edge.LaptopWire.Way
import java.net.InetSocketAddress

/** A laptop this phone is paired with. */
class PairedLaptop(val id: ByteArray, val key: ByteArray, val name: String)

/** How the laptop's sound moves, at one moment. [beats] counts beats and goes round at 256. */
class LaptopLevels(val bands: FloatArray, val beats: Int, val atMs: Long)

/**
 * The phone's side of following a laptop's sound: whom to answer, what to say and when. It has no
 * socket, thread or clock of its own, so it's told what came in and the time (any steady one), and
 * says what to send. Not safe from two threads at once.
 *
 * The laptop speaks first, with a hello every few seconds that only a paired phone can tell from
 * noise; nobody else is ever answered. While the light may show ([follow]) the phone answers and
 * the laptop sends its frames; the phone says each second that it's still there, and says so when
 * it stops looking, which leaves the talk ready to go on.
 */
class LaptopTalk(val me: ByteArray, private val name: String, laptops: List<PairedLaptop>) {
    class Out(val to: InetSocketAddress, val bytes: ByteArray)

    var laptops: List<PairedLaptop> = laptops
        private set

    /** Shows what's heard this much later, for speakers that play later than the laptop sends (Bluetooth). */
    var delayMs = 0L

    private class Talk(val laptop: PairedLaptop, val at: InetSocketAddress, val hello: ByteArray, val mine: ByteArray, now: Long) {
        val seal = LaptopWire.Seal(laptop.key, hello, mine)
        var sent = 0L
        var heard = -1L
        var heardAt = now
        var keptAt = now
        var state = State.Closed
        /** The laptop's clock against this one: the least the two have been apart, which is the quickest message. */
        var apart = Double.NaN
    }

    private var following: Source? = null
    private var talk: Talk? = null
    /** Answered, but nothing has come of it yet: the old talk goes on until something does. */
    private var next: Talk? = null
    private val queue = ArrayDeque<LaptopLevels>()
    private var shown: LaptopLevels? = null

    // ---- Following ----

    /** The laptop it hears from now, while following. */
    fun connected(now: Long): PairedLaptop? = live(now)?.laptop

    /** How the followed sound is doing, as the laptop last said; null without one. */
    fun state(now: Long): State? = live(now)?.state

    private fun live(now: Long): Talk? = talk?.takeIf { following != null && it.heard >= 0 && now - it.heardAt < LOST_MS }

    /** Follows [source], or stops looking (null). */
    fun follow(source: Source?, now: Long): List<Out> {
        if (source == following) return emptyList()
        val was = following
        following = source
        clear()
        val on = talk ?: return emptyList()
        if (was == null) on.heardAt = now
        val said = keep(on, now)
        // The word that it stopped matters more than the rest, and nothing repeats it later.
        return if (source == null) listOf(said, keep(on, now)) else listOf(said)
    }

    /** What to show now: the newest that's due, or null when nothing has played for a moment. */
    fun latest(now: Long): LaptopLevels? {
        while (queue.isNotEmpty() && queue.first().atMs <= now) shown = queue.removeFirst()
        return shown?.takeIf { now - it.atMs < FRESH_MS }
    }

    /** Whether the followed sound is playing, a short gap included. */
    fun sounding(now: Long): Boolean {
        latest(now)
        return shown?.let { now - it.atMs < HOLD_MS } == true
    }

    private fun clear() {
        queue.clear()
        shown = null
    }

    private fun keep(on: Talk, now: Long): Out {
        on.keptAt = now
        return Out(on.at, on.seal.keep(++on.sent, following))
    }

    fun heard(from: InetSocketAddress, bytes: ByteArray, length: Int, now: Long): List<Out> {
        when (val message = LaptopWire.read(bytes, length)) {
            is Message.Hello -> return hello(from, message, now)
            is Message.Frame -> frame(message, now)
            is Message.Offer -> offered(from, message, now)
            is Message.Reveal -> return revealed(message)
            is Message.Agreed -> return agreed(message, now)
            else -> Unit
        }
        return emptyList()
    }

    private fun hello(from: InetSocketAddress, message: Message.Hello, now: Long): List<Out> {
        val source = following ?: return emptyList()
        val laptop = laptops.find { message.from(it.key) } ?: return emptyList()
        // One laptop at a time: another has to wait until this one is gone.
        live(now)?.let { if (it.laptop !== laptop) return emptyList() }
        if (talk?.hello.contentEquals(message.nonce)) return emptyList()
        val answer = next?.takeIf { it.hello.contentEquals(message.nonce) && it.at == from }
            // The same hello from two of its addresses: the first will do, until it's asked again.
            ?: next?.takeIf { it.hello.contentEquals(message.nonce) && now - it.keptAt < SAME_HELLO_MS }?.let { return emptyList() }
            ?: Talk(laptop, from, message.nonce, next?.takeIf { it.hello.contentEquals(message.nonce) }?.mine ?: LaptopWire.random(LaptopWire.NONCE), now)
        answer.keptAt = now
        next = answer
        return listOf(Out(from, LaptopWire.answer(laptop.key, message.nonce, answer.mine, source)))
    }

    private fun frame(message: Message.Frame, now: Long) {
        for (on in listOfNotNull(talk, next)) {
            if (message.count <= on.heard) continue
            val heard = on.seal.openFrame(message) ?: continue
            if (on === next) {
                talk = on
                next = null
                clear()
            }
            on.heard = message.count
            on.heardAt = now
            on.state = heard.state
            if (following == null) return
            val apart = (now - heard.timeMs).toDouble()
            // The two clocks drift a little, so the least is let go slowly.
            on.apart = if (on.apart.isNaN() || apart < on.apart) apart else on.apart + minOf(apart - on.apart, 1.0) * 0.02
            if (heard.state == State.Playing) {
                val due = if (delayMs <= 0L) now else maxOf(now, (heard.timeMs + on.apart).toLong() + delayMs)
                queue.addLast(LaptopLevels(heard.bands, heard.beats, due))
                while (queue.size > QUEUE_MAX) queue.removeFirst()
            }
            return
        }
    }

    /** To be called a few times a second. */
    fun tick(now: Long): List<Out> {
        val out = ArrayList<Out>()
        talk?.takeIf { following != null }?.let { on ->
            if (now - on.heardAt > GIVE_UP_MS) talk = null
            else if (now - on.keptAt >= KEEP_MS) out += keep(on, now)
        }
        tickPairing(now, out)
        return out
    }

    fun forget(id: ByteArray) {
        laptops = laptops.filterNot { it.id.contentEquals(id) }
        if (talk?.laptop?.id.contentEquals(id)) talk = null
        if (next?.laptop?.id.contentEquals(id)) next = null
        clear()
    }

    // ---- Pairing ----

    /** A laptop that's offering to pair. */
    class Offer(val id: ByteArray, val name: String, internal val commit: ByteArray, internal val at: InetSocketAddress, internal val seenAt: Long)

    sealed interface Pairing {
        data object Off : Pairing
        /** Pick one of these; none yet means the laptop isn't offering. */
        class Looking(val offers: List<Offer>) : Pairing
        /** Picked: the laptop's half is on its way. */
        class Asking(val name: String) : Pairing
        /** Both screens show [code]: ask whether they match. */
        class Compare(val name: String, val code: String) : Pairing
        /** Yes here; the laptop hasn't said so yet. */
        class Waiting(val name: String, val code: String) : Pairing
        class Done(val name: String) : Pairing
        /** Time ran out. */
        data object Failed : Pairing
    }

    private class Go(val until: Long) {
        val offers = LinkedHashMap<String, Offer>()
        var picked: Offer? = null
        var keys: LaptopWire.PairKeys? = null
        var paired: LaptopWire.Paired? = null
        var yes = false
        var theirs = false
        var saidAt = 0L
    }

    private var go: Go? = null
    private var outcome: Pairing = Pairing.Off
    /** The yes still being repeated after a pairing, in case it was missed. */
    private var echo: Out? = null
    private var echoUntil = 0L
    private var echoAt = 0L

    /** Whether it has to go on listening for a pairing. */
    val pairingBusy: Boolean get() = go != null || echo != null

    fun pairing(now: Long): Pairing {
        val go = go ?: return outcome
        val picked = go.picked ?: return Pairing.Looking(go.offers.values.filter { now - it.seenAt < OFFER_GONE_MS })
        val paired = go.paired ?: return Pairing.Asking(picked.name)
        return if (go.yes) Pairing.Waiting(picked.name, paired.codeText) else Pairing.Compare(picked.name, paired.codeText)
    }

    fun startPairing(now: Long) {
        outcome = Pairing.Off
        go = Go(now + PAIRING_MS)
    }

    fun stopPairing() {
        go = null
        outcome = Pairing.Off
    }

    fun pick(offer: Offer, now: Long): List<Out> {
        val go = go ?: return emptyList()
        go.picked = offer
        go.keys = LaptopWire.PairKeys.make()
        go.paired = null
        go.saidAt = now
        return listOf(taking(go))
    }

    /** The person's answer to [Pairing.Compare]. A no starts over: the laptop offers a fresh key. */
    fun digitsMatch(yes: Boolean, now: Long): List<Out> {
        val go = go ?: return emptyList()
        val paired = go.paired ?: return emptyList()
        if (!yes) {
            this.go = Go(go.until)
            return emptyList()
        }
        go.yes = true
        go.saidAt = now
        return settle(go, paired, now)
    }

    private fun taking(go: Go): Out = go.picked!!.let { Out(it.at, LaptopWire.take(me, it.commit, go.keys!!, name)) }

    private fun offered(from: InetSocketAddress, message: Message.Offer, now: Long) {
        val go = go ?: return
        val id = message.laptop.joinToString("") { "%02x".format(it) }
        if (go.picked == null && (id in go.offers || go.offers.size < OFFERS_MAX)) {
            go.offers[id] = Offer(message.laptop, message.name.ifEmpty { "Laptop" }, message.commit, from, now)
        }
    }

    private fun revealed(message: Message.Reveal): List<Out> {
        val go = go ?: return emptyList()
        val picked = go.picked ?: return emptyList()
        if (go.paired != null) return emptyList()
        // The key it promised before it saw this phone's, or it's somebody else's.
        if (!LaptopWire.same(LaptopWire.commit(picked.id, message.public, message.nonce), picked.commit)) return emptyList()
        go.paired = LaptopWire.pair(go.keys!!, me, picked.id, message.public, message.nonce)
        return emptyList()
    }

    private fun agreed(message: Message.Agreed, now: Long): List<Out> {
        val go = go ?: return emptyList()
        val paired = go.paired ?: return emptyList()
        if (!message.fits(paired.key, Way.ToPhone)) return emptyList()
        go.theirs = true
        return if (go.yes) settle(go, paired, now) else emptyList()
    }

    /** Yes from both: the laptop is kept. */
    private fun settle(go: Go, paired: LaptopWire.Paired, now: Long): List<Out> {
        val picked = go.picked ?: return emptyList()
        val said = Out(picked.at, LaptopWire.agreed(paired.key, Way.ToLaptop))
        if (go.theirs) {
            forget(picked.id)
            laptops = (laptops + PairedLaptop(picked.id, paired.key, picked.name)).takeLast(LAPTOPS_MAX)
            outcome = Pairing.Done(picked.name)
            this.go = null
            echo = said
            echoUntil = now + ECHO_MS
            echoAt = now
        }
        return listOf(said)
    }

    private fun tickPairing(now: Long, out: MutableList<Out>) {
        echo?.let {
            if (now > echoUntil) echo = null
            else if (now - echoAt >= SAY_AGAIN_MS) {
                echoAt = now
                out += it
            }
        }
        val go = go ?: return
        if (now > go.until) {
            this.go = null
            outcome = Pairing.Failed
            return
        }
        if (go.picked == null || now - go.saidAt < SAY_AGAIN_MS) return
        val paired = go.paired
        if (paired == null) {
            go.saidAt = now
            out += taking(go)
        } else if (go.yes) {
            go.saidAt = now
            out += settle(go, paired, now)
        }
    }

    companion object {
        private const val KEEP_MS = 1_000L
        /** The laptop says something at least once a second; silent this long, it's gone. */
        private const val LOST_MS = 3_500L
        private const val GIVE_UP_MS = 10_000L
        private const val SAME_HELLO_MS = 500L
        /** Levels older than this are over: the light settles instead of holding them. */
        private const val FRESH_MS = 160L
        /** A gap in the sound shorter than this is still playing. */
        private const val HOLD_MS = 1_500L
        private const val QUEUE_MAX = 60
        private const val PAIRING_MS = 120_000L
        private const val SAY_AGAIN_MS = 500L
        private const val ECHO_MS = 5_000L
        private const val OFFER_GONE_MS = 4_000L
        private const val OFFERS_MAX = 8
        private const val LAPTOPS_MAX = 8
    }
}
