package com.tx24.spicyplayer.nativecore

import com.tx24.spicyplayer.haptics.AudioOnsetAnalyzer
import timber.log.Timber

/**
 * The app's native library (Rust, in `native/`): the number crunching worth doing outside the
 * Java runtime. Every function here has a Kotlin twin giving the same results, so when the
 * library isn't in the APK or won't load (a build without Rust, an odd device), callers get
 * null or false and use the twin. Only what the lyrics for music nearby need ([nearbyPeaks],
 * [nearbyPlace]) has none: that option isn't offered without the library. [smallScreen] reads what
 * only a phone has; where it can't, Android's own copy and filter stand in.
 */
object SpicyNative {
    /** The library version these calls expect: `VERSION` in `native/src/lib.rs`. */
    private const val EXPECTED_VERSION = 3

    @Volatile private var state: Boolean? = null

    /** Whether the library loaded (tried once, on first use). */
    val available: Boolean
        get() = state ?: synchronized(this) { state ?: tryLoad(null).also { state = it } }

    /**
     * Loads the library from [path] instead of the APK: for tests on a computer, which build it
     * for themselves. Returns whether it loaded.
     */
    fun loadFrom(path: String): Boolean = synchronized(this) { tryLoad(path).also { state = it } }

    private fun tryLoad(path: String?): Boolean = try {
        if (path == null) System.loadLibrary("spicy_native") else System.load(path)
        val version = version()
        if (version != EXPECTED_VERSION) Timber.tag("SpicyNative").w("library is version %d, wanted %d", version, EXPECTED_VERSION)
        version == EXPECTED_VERSION
    } catch (e: Throwable) {
        // UnsatisfiedLinkError (no library for this phone) or a library from another build.
        Timber.tag("SpicyNative").i("native library not used: %s", e.message)
        false
    }

    /** [AudioOnsetAnalyzer.Features] of [pcm] at [sampleRate], natively; null to use the Kotlin. */
    fun audioFeatures(pcm: FloatArray, sampleRate: Int): AudioOnsetAnalyzer.Features? {
        if (!available) return null
        val packed = try {
            features(pcm, sampleRate)
        } catch (e: Throwable) {
            Timber.tag("SpicyNative").w(e, "features failed")
            null
        } ?: return null
        return AudioOnsetAnalyzer.Features.unpack(packed)
    }

    /** Blurs [pixels] (ARGB) in place as `StackBlur` does; false to use the Kotlin. */
    fun blurPixels(pixels: IntArray, width: Int, height: Int, radius: Int, iterations: Int): Boolean {
        if (!available) return false
        return try {
            boxBlur(pixels, width, height, radius, iterations)
        } catch (e: Throwable) {
            Timber.tag("SpicyNative").w(e, "boxBlur failed")
            false
        }
    }

    /** The spectral peaks of [pcm] (mono, -1..1) at [sampleRate], packed for [nearbyPlace]; null when it couldn't. */
    fun nearbyPeaks(pcm: FloatArray, sampleRate: Int): IntArray? =
        if (!available) null else runCatching { peaksOf(pcm, sampleRate) }.getOrNull()

    /**
     * Where in a song (its [nearbyPeaks]) a recording (its own) began: the place in ms and its
     * score, the best place elsewhere and its score, and the pairs compared; null with too little to say.
     */
    fun nearbyPlace(recording: IntArray, song: IntArray): FloatArray? =
        if (!available) null else runCatching { placeOf(recording, song) }.getOrNull()

    /**
     * What's in [picture] (an `android.hardware.HardwareBuffer`, such as a screenshot) made [width]
     * by [height], as `Bitmap.copyPixelsFromBuffer` takes it: read straight from its memory, where
     * copying the bitmap would hold up the thread that draws. Null where it can't be read that way.
     */
    fun smallScreen(picture: Any, width: Int, height: Int): IntArray? =
        if (!available) null else runCatching { shrinkScreen(picture, width, height) }.getOrNull()

    // The library's functions, named as `native/src/lib.rs` exports them.
    @JvmStatic private external fun version(): Int
    @JvmStatic private external fun features(pcm: FloatArray, sampleRate: Int): FloatArray?
    @JvmStatic private external fun peaksOf(pcm: FloatArray, sampleRate: Int): IntArray?
    @JvmStatic private external fun placeOf(recording: IntArray, song: IntArray): FloatArray?
    @JvmStatic private external fun shrinkScreen(picture: Any, width: Int, height: Int): IntArray?
    @JvmStatic private external fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, iterations: Int): Boolean
}
