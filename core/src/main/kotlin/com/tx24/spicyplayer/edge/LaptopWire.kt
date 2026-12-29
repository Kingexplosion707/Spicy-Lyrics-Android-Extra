package com.tx24.spicyplayer.edge

import java.math.BigInteger
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * What goes between the phone and the laptop for the edge visualizer to follow the laptop's sound,
 * and how it's kept to the two of them. The other end is `wire.rs` in the laptop's `edge-link`,
 * which also describes every message: change both together, and [VERSION] with them.
 *
 * Only how the sound moves is ever sent ([Message.Frame]: 16 loudnesses and a beat count), never
 * the sound. A pairing is a P-256 exchange whose six digits the person compares on both screens;
 * after it, every talk has a fresh AES-GCM key.
 */
object LaptopWire {
    const val VERSION = 1
    /** The phone listens here. */
    const val PORT = 47_873
    const val BANDS = 16
    const val ID = 8
    const val NONCE = 16
    /** No message is longer. */
    const val LONGEST = 512
    private const val HEAD = 6
    private const val TAG = 16
    private const val PUBLIC = 65
    private const val NAME_MAX = 40
    private const val FRAME_PLAIN = 6 + BANDS

    private const val HELLO = 1
    private const val ANSWER = 2
    private const val FRAME = 3
    private const val KEEP = 4
    private const val OFFER = 16
    private const val TAKE = 17
    private const val REVEAL = 18
    private const val AGREED = 19

    /** What to follow on the laptop. */
    enum class Source(internal val wire: Int) { Spotifast(1), Everything(2) }

    /** How that is doing. */
    enum class State(internal val wire: Int) {
        /** The program isn't open. */
        Closed(0),
        /** Nothing to hear. */
        Quiet(1),
        Playing(2),
        /** Windows won't let it be heard. */
        Deaf(3),
    }

    enum class Way(internal val wire: Int) { ToPhone(1), ToLaptop(2) }

    sealed interface Message {
        class Hello(val nonce: ByteArray, internal val body: ByteArray, internal val mac: ByteArray) : Message {
            fun from(key: ByteArray): Boolean = same(hmac(key, body).copyOf(TAG), mac)
        }
        class Answer(val hello: ByteArray, val nonce: ByteArray, val want: Source?, internal val body: ByteArray, internal val mac: ByteArray) : Message {
            fun from(key: ByteArray): Boolean = same(hmac(key, body).copyOf(TAG), mac)
        }
        class Frame(val count: Long, val sealed: ByteArray) : Message
        class Keep(val count: Long, val sealed: ByteArray) : Message
        class Offer(val laptop: ByteArray, val commit: ByteArray, val name: String) : Message
        class Take(val phone: ByteArray, val commit: ByteArray, val public: ByteArray, val nonce: ByteArray, val name: String) : Message
        class Reveal(val public: ByteArray, val nonce: ByteArray) : Message
        class Agreed(internal val mac: ByteArray) : Message {
            fun fits(key: ByteArray, way: Way): Boolean = same(agreedMac(key, way), mac)
        }
    }

    /** What a frame says. */
    class Heard(val state: State, val beats: Int, val timeMs: Long, val bands: FloatArray)

    /** Takes a message apart; null when it isn't one. */
    fun read(bytes: ByteArray, length: Int = bytes.size): Message? {
        if (length < HEAD || length > bytes.size) return null
        if (bytes[0] != 'S'.code.toByte() || bytes[1] != 'L'.code.toByte() || bytes[2] != 'E'.code.toByte() || bytes[3] != 'L'.code.toByte()) return null
        if (bytes[4].toInt() != VERSION) return null
        val size = length - HEAD
        fun part(at: Int, n: Int) = bytes.copyOfRange(HEAD + at, HEAD + at + n)
        fun count(at: Int) = ByteBuffer.wrap(bytes, HEAD + at, 4).int.toLong() and 0xFFFF_FFFFL
        fun name(at: Int): String? {
            val n = bytes[HEAD + at].toInt() and 0xFF
            if (size != at + 1 + n) return null
            return tidyName(String(bytes, HEAD + at + 1, n, Charsets.UTF_8))
        }
        fun body() = bytes.copyOf(length - TAG)
        fun mac() = bytes.copyOfRange(length - TAG, length)
        return when (bytes[5].toInt()) {
            HELLO -> if (size == 32) Message.Hello(part(0, NONCE), body(), mac()) else null
            ANSWER -> if (size == 49) {
                val want = bytes[HEAD + 32].toInt()
                Message.Answer(part(0, NONCE), part(16, NONCE), Source.entries.find { it.wire == want }, body(), mac())
            } else null
            FRAME -> if (size == 4 + FRAME_PLAIN + TAG) Message.Frame(count(0), part(4, FRAME_PLAIN + TAG)) else null
            KEEP -> if (size == 4 + 1 + TAG) Message.Keep(count(0), part(4, 1 + TAG)) else null
            OFFER -> if (size > 40) name(40)?.let { Message.Offer(part(0, ID), part(8, 32), it) } else null
            TAKE -> if (size > 121) name(121)?.let { Message.Take(part(0, ID), part(8, 32), part(40, PUBLIC), part(105, NONCE), it) } else null
            REVEAL -> if (size == 81) Message.Reveal(part(0, PUBLIC), part(65, NONCE)) else null
            AGREED -> if (size == TAG) Message.Agreed(part(0, TAG)) else null
            else -> null
        }
    }

    /** A device's name as it may be shown: no control characters, no longer than fits. */
    fun tidyName(name: String): String {
        val out = StringBuilder()
        var bytes = 0
        var i = 0
        while (i < name.length) {
            val c = name.codePointAt(i)
            i += Character.charCount(c)
            if (Character.isISOControl(c) || Character.getType(c) == Character.FORMAT.toInt()) continue
            val one = String(Character.toChars(c))
            bytes += one.toByteArray(Charsets.UTF_8).size
            if (bytes > NAME_MAX) break
            out.append(one)
        }
        return out.toString().trim()
    }

    private fun head(kind: Int) = byteArrayOf('S'.code.toByte(), 'L'.code.toByte(), 'E'.code.toByte(), 'L'.code.toByte(), VERSION.toByte(), kind.toByte())

    private fun withMac(body: ByteArray, key: ByteArray): ByteArray = body + hmac(key, body).copyOf(TAG)

    fun hello(key: ByteArray, nonce: ByteArray): ByteArray = withMac(head(HELLO) + nonce, key)

    fun answer(key: ByteArray, hello: ByteArray, nonce: ByteArray, want: Source?): ByteArray =
        withMac(head(ANSWER) + hello + nonce + byteArrayOf((want?.wire ?: 0).toByte()), key)

    fun offer(laptop: ByteArray, commit: ByteArray, name: String): ByteArray = head(OFFER) + laptop + commit + named(name)

    fun take(phone: ByteArray, commit: ByteArray, keys: PairKeys, name: String): ByteArray =
        head(TAKE) + phone + commit + keys.public + keys.nonce + named(name)

    fun reveal(keys: PairKeys): ByteArray = head(REVEAL) + keys.public + keys.nonce

    fun agreed(key: ByteArray, way: Way): ByteArray = head(AGREED) + agreedMac(key, way)

    private fun agreedMac(key: ByteArray, way: Way) = hmac(key, ascii("agreed"), byteArrayOf(way.wire.toByte())).copyOf(TAG)

    private fun named(name: String): ByteArray = tidyName(name).toByteArray(Charsets.UTF_8).let { byteArrayOf(it.size.toByte()) + it }

    /** The key one talk between the two uses, from both their nonces. */
    class Seal(key: ByteArray, laptop: ByteArray, phone: ByteArray) {
        private val talk = SecretKeySpec(hmac(key, ascii("frames"), laptop, phone).copyOf(16), "AES")

        private fun cipher(mode: Int, way: Way, kind: Int, count: Long) = Cipher.getInstance("AES/GCM/NoPadding").apply {
            val nonce = ByteBuffer.allocate(12).put(way.wire.toByte()).putInt(8, count.toInt()).array()
            init(mode, talk, GCMParameterSpec(TAG * 8, nonce))
            updateAAD(head(kind))
        }

        private fun seal(way: Way, kind: Int, count: Long, plain: ByteArray): ByteArray =
            head(kind) + ByteBuffer.allocate(4).putInt(count.toInt()).array() + cipher(Cipher.ENCRYPT_MODE, way, kind, count).doFinal(plain)

        private fun open(way: Way, kind: Int, count: Long, sealed: ByteArray): ByteArray? =
            runCatching { cipher(Cipher.DECRYPT_MODE, way, kind, count).doFinal(sealed) }.getOrNull()

        fun keep(count: Long, want: Source?): ByteArray = seal(Way.ToLaptop, KEEP, count, byteArrayOf((want?.wire ?: 0).toByte()))

        /** What the phone wants (0, 1 or 2), as the laptop reads it; -1 when it isn't from the phone. */
        fun openKeep(message: Message.Keep): Int = open(Way.ToLaptop, KEEP, message.count, message.sealed)?.get(0)?.toInt() ?: -1

        fun frame(count: Long, state: State, beats: Int, timeMs: Long, bands: FloatArray): ByteArray {
            val plain = ByteBuffer.allocate(FRAME_PLAIN).put(state.wire.toByte()).put(beats.toByte()).putInt(timeMs.toInt())
            for (b in 0 until BANDS) plain.put(Math.round(bands[b].coerceIn(0f, 1f) * 255f).toByte())
            return seal(Way.ToPhone, FRAME, count, plain.array())
        }

        fun openFrame(message: Message.Frame): Heard? {
            val plain = open(Way.ToPhone, FRAME, message.count, message.sealed) ?: return null
            val state = State.entries.find { it.wire == plain[0].toInt() } ?: return null
            return Heard(
                state, plain[1].toInt() and 0xFF, ByteBuffer.wrap(plain, 2, 4).int.toLong() and 0xFFFF_FFFFL,
                FloatArray(BANDS) { (plain[6 + it].toInt() and 0xFF) / 255f },
            )
        }
    }

    /** A key pair and nonce for one go at pairing. */
    class PairKeys internal constructor(private val secret: PrivateKey, val public: ByteArray, val nonce: ByteArray) {
        internal fun shared(theirs: ByteArray): ByteArray? = runCatching {
            KeyAgreement.getInstance("ECDH").run {
                init(secret)
                doPhase(publicKey(theirs), true)
                generateSecret()
            }
        }.getOrNull()

        companion object {
            fun make(): PairKeys {
                val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
                val at = (pair.public as ECPublicKey).w
                return PairKeys(pair.private, byteArrayOf(4) + bytes32(at.affineX) + bytes32(at.affineY), random(NONCE))
            }
        }
    }

    /** What a pairing comes to: the pair's key, and the digits both screens show. */
    class Paired(val key: ByteArray, val code: Int) {
        val codeText: String get() = "%03d %03d".format(java.util.Locale.ROOT, code / 1000, code % 1000)
    }

    fun commit(laptop: ByteArray, public: ByteArray, nonce: ByteArray): ByteArray = sha(ascii("commit"), laptop, public, nonce)

    /** The pairing as the phone works it out: [mine], and the laptop's id, key and nonce. Null for a key that isn't one. */
    fun pair(mine: PairKeys, phone: ByteArray, laptop: ByteArray, theirs: ByteArray, theirNonce: ByteArray): Paired? =
        paired(mine.shared(theirs), laptop, phone, theirs, mine.public, theirNonce, mine.nonce)

    /** The same as the laptop does, for the tests. */
    internal fun pairAsLaptop(mine: PairKeys, laptop: ByteArray, phone: ByteArray, theirs: ByteArray, theirNonce: ByteArray): Paired? =
        paired(mine.shared(theirs), laptop, phone, mine.public, theirs, mine.nonce, theirNonce)

    private fun paired(
        shared: ByteArray?, laptop: ByteArray, phone: ByteArray,
        laptopKey: ByteArray, phoneKey: ByteArray, laptopNonce: ByteArray, phoneNonce: ByteArray,
    ): Paired? {
        if (shared == null) return null
        val all = sha(ascii("pair"), laptop, phone, laptopKey, phoneKey, laptopNonce, phoneNonce)
        val digits = ByteBuffer.wrap(sha(ascii("code"), all)).int.toLong() and 0xFFFF_FFFFL
        return Paired(hmac(shared, ascii("key"), all), (digits % 1_000_000).toInt())
    }

    fun random(n: Int): ByteArray = ByteArray(n).also(SecureRandom()::nextBytes)

    /** Compares in the same time wherever they differ. */
    fun same(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    private fun ascii(text: String) = text.toByteArray(Charsets.US_ASCII)

    private fun sha(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run {
        parts.forEach(::update)
        digest()
    }

    private fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach(::update)
        doFinal()
    }

    private fun bytes32(n: BigInteger): ByteArray {
        val raw = n.toByteArray()
        return ByteArray(32).also { out ->
            val from = maxOf(0, raw.size - 32)
            raw.copyInto(out, 32 - (raw.size - from), from)
        }
    }

    private val curve: ECParameterSpec by lazy {
        // As every key pair of this kind carries it.
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        (pair.public as ECPublicKey).params
    }

    /** The key in an uncompressed point; throws for one that isn't on the curve. */
    private fun publicKey(bytes: ByteArray): java.security.PublicKey {
        require(bytes.size == PUBLIC && bytes[0].toInt() == 4)
        val x = BigInteger(1, bytes.copyOfRange(1, 33))
        val y = BigInteger(1, bytes.copyOfRange(33, 65))
        val p = (curve.curve.field as java.security.spec.ECFieldFp).p
        require(x < p && y < p)
        require(y.multiply(y).mod(p) == x.pow(3).add(curve.curve.a.multiply(x)).add(curve.curve.b).mod(p))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(x, y), curve))
    }

    /** Fixed keys, for the test that both ends work out the same. */
    internal fun keysOf(secret: ByteArray, public: ByteArray, nonce: ByteArray): PairKeys =
        PairKeys(KeyFactory.getInstance("EC").generatePrivate(java.security.spec.ECPrivateKeySpec(BigInteger(1, secret), curve)), public, nonce)
}
