package com.tx24.spicyplayer.haptics

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.annotation.RequiresApi

/**
 * Plays vibrations straight on the phone's motor: the music haptics. Touch feedback on buttons goes through the view instead (Compose's
 * `LocalHapticFeedback`), which follows the system's touch-feedback setting.
 *
 * Music vibrations are marked as media, so Android's "Media vibration" setting mutes them.
 */
/**
 * What can quiet the music haptics for a while, whatever plays them: the Android app quiets them
 * while the phone lies on its screen. Nothing does by default.
 */
object HapticGate {
    @Volatile var quiet: () -> Boolean = { false }
    /** Starts and stops following what [quiet] goes by, around music haptics playing. */
    @Volatile var watch: () -> Unit = {}
    @Volatile var unwatch: () -> Unit = {}
}

class HapticPlayer(context: Context) {
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }?.takeIf { it.hasVibrator() }

    /** Music haptics need amplitude control (Android 8) at the least. */
    val canPlayMusic get() = vibrator != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    /**
     * Which rendering the pulses use: HapticBeat's engine choice. Auto takes the best the phone
     * has: Android 16's envelopes (strength and sharpness shaped over time, as on Pixel 9 and
     * later), else composed primitives, else a one-shot or waveform; Envelope keeps only the
     * envelopes (falling back to Auto's next choice on a phone without them);
     * Apple keeps only the composed primitives (a pulse the phone cannot compose stays silent);
     * Waveform keeps only the one-shot and waveform fallbacks.
     */
    var renderEngine: HapticBeatEngine = HapticBeatEngine.Auto

    fun isSupported(primitive: Primitive): Boolean =
        vibrator != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            vibrator.areAllPrimitivesSupported(primitive.id)

    /**
     * One music pulse, [strength] 0..1, with [roomMs] before the next. Each kind has its own
     * strength range and shape, so they can be told apart by feel alone:
     * - kick: the strongest, a deep, long boom;
     * - snare: medium, a bright crack with a second smaller one after it;
     * - hat (hi-hats, percussion): faint, a tiny sharp tick;
     * - note: light and rounded; word (a sung word): a soft swell with no click;
     * - beat: a short fall; downbeat: a firmer, deeper one;
     * - accent: a hit into a thud; drop: a slow swell into a thud.
     *
     * The strength moves a pulse within its kind's range ([range]): a quiet kick is still firmer
     * than a loud hi-hat. The composed building blocks can't be felt below about a third of their
     * scale, so there no pulse goes under that.
     *
     * [body] is the music felt after the hit until the next pulse, scaled by [bodyScale] (the
     * strength setting): the hit falls into it instead of to nothing, and it rises and falls with
     * the music. Envelopes and waveforms carry it; the composed building blocks can't.
     */
    fun play(
        pulse: MusicPulse,
        strength: Float,
        roomMs: Long = Long.MAX_VALUE,
        sharpness: Float = Float.NaN,
        body: List<BodyPoint> = emptyList(),
        bodyScale: Float = 1f,
    ) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (strength <= 0f || HapticGate.quiet()) return
        val (lo, hi) = range(pulse)
        // The envelope's own intensity (felt down to near nothing)...
        val e = lo + (hi - lo) * strength.coerceIn(0f, 1f)
        // ...and the building blocks' scale, which fades out of feel below FELT.
        val s = e.coerceAtLeast(FELT)
        val scale = bodyScale.coerceIn(0f, MAX_BODY_SCALE)
        if ((renderEngine == HapticBeatEngine.Auto || renderEngine == HapticBeatEngine.Envelope) && envelopesSupported) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                envelope(pulse, e, roomMs, sharpness, body, scale)?.let {
                    vibrate(v, it, media = true)
                    return
                }
            }
        }
        // The composed form first, then the one-shot or waveform it falls back to; the engine
        // picks which of the two actually plays.
        val composedEffect = when (pulse) {
            MusicPulse.Kick -> (if (roomMs >= KICK_BODY_ROOM_MS && strength >= KICK_BODY_STRENGTH) {
                composed(Part(s, Primitive.QuickFall), Part(s * 0.7f, Primitive.Thud))
            } else null)
                ?: composed(Part(s, Primitive.QuickFall)) ?: composed(Part(s, Primitive.LowTick))
            MusicPulse.Snare -> (if (roomMs >= SNARE_RATTLE_ROOM_MS) {
                composed(Part(s, Primitive.Click), Part(s * 0.5f, Primitive.Tick, RATTLE_GAP_MS), Part(s * 0.3f, Primitive.Tick, RATTLE_GAP_MS))
            } else null)
                ?: composed(Part(s, Primitive.Click))
            MusicPulse.Note -> composed(Part(s, Primitive.LowTick)) ?: composed(Part(s, Primitive.Tick))
            MusicPulse.Hat -> composed(Part(s, Primitive.Tick))
            MusicPulse.Word -> composed(Part(s, Primitive.QuickRise)) ?: composed(Part(s, Primitive.LowTick))
            MusicPulse.Beat -> composed(Part(s * 0.8f, Primitive.QuickFall)) ?: composed(Part(s, Primitive.LowTick))
            MusicPulse.Downbeat -> composed(Part(s, Primitive.Click))
            MusicPulse.Accent -> composed(Part(s, Primitive.Click), Part(s, Primitive.Thud)) ?: composed(Part(s, Primitive.Click))
            // The thud lands DROP_RISE_MS after the start, where the score put the drop: the
            // swell's own length differs by phone, so it waits out the difference first.
            MusicPulse.Drop -> composed(
                Part(s * 0.5f, Primitive.SlowRise, (DROP_RISE_MS - primitiveMs(Primitive.SlowRise)).coerceIn(0L, DROP_RISE_MS).toInt()),
                Part(s, Primitive.Thud),
            )
        }
        val waveformEffect = when (pulse) {
            MusicPulse.Kick -> VibrationEffect.createWaveform(longArrayOf(0, 30, 30), intArrayOf(0, amplitude(e), amplitude(e * 0.4f)), -1)
            MusicPulse.Snare -> VibrationEffect.createWaveform(longArrayOf(0, 8, 10, 8), intArrayOf(0, amplitude(e), 0, amplitude(e * 0.55f)), -1)
            MusicPulse.Note -> VibrationEffect.createOneShot(10, amplitude(e))
            MusicPulse.Hat -> VibrationEffect.createOneShot(5, amplitude(e))
            MusicPulse.Word -> VibrationEffect.createWaveform(longArrayOf(0, 12, 14, 30), intArrayOf(0, amplitude(e * 0.5f), amplitude(e), amplitude(e * 0.3f)), -1)
            MusicPulse.Beat -> VibrationEffect.createOneShot(16, amplitude(e))
            MusicPulse.Downbeat -> VibrationEffect.createOneShot(24, amplitude(e))
            MusicPulse.Accent -> VibrationEffect.createOneShot(40, amplitude(e))
            MusicPulse.Drop -> VibrationEffect.createWaveform(
                longArrayOf(0, 100, 100, 100, 100, 100, 60),
                intArrayOf(0, amplitude(s * 0.1f), amplitude(s * 0.2f), amplitude(s * 0.3f), amplitude(s * 0.4f), amplitude(s * 0.5f), amplitude(s)),
                -1,
            )
        }
        val effect = when (renderEngine) {
            HapticBeatEngine.Apple -> composedEffect ?: return
            HapticBeatEngine.Waveform -> withBody(pulse, s, waveformEffect, body, scale, roomMs)
            HapticBeatEngine.Auto, HapticBeatEngine.Envelope -> composedEffect ?: withBody(pulse, s, waveformEffect, body, scale, roomMs)
        }
        vibrate(v, effect, media = true)
    }

    /** Whether the motor takes Android 16's envelopes (strength and sharpness over time). */
    private val envelopesSupported: Boolean by lazy {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
            runCatching { vibrator?.areEnvelopeEffectsSupported() == true }.getOrDefault(false)
    }

    /** The shortest step between an envelope's points this motor takes. */
    private val envelopeMinStepMs: Long by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            runCatching { vibrator?.envelopeEffectInfo?.minControlPointDurationMillis }.getOrNull()?.takeIf { it > 0L } ?: DEFAULT_MIN_STEP_MS
        } else DEFAULT_MIN_STEP_MS
    }

    /** The longest step between two points, the most points and the longest envelope this motor takes (no limit: 0). */
    private val envelopeMaxStepMs: Long by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            runCatching { vibrator?.envelopeEffectInfo?.maxControlPointDurationMillis }.getOrNull() ?: 0L
        } else 0L
    }
    private val envelopeMaxPoints: Int by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            runCatching { vibrator?.envelopeEffectInfo?.maxSize }.getOrNull() ?: 0
        } else 0
    }
    private val envelopeMaxMs: Long by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            runCatching { vibrator?.envelopeEffectInfo?.maxDurationMillis }.getOrNull() ?: 0L
        } else 0L
    }

    /**
     * A pulse as an envelope: a fast attack to its strength, then a fall shaped for its sound,
     * at a sharpness from the music ([sharpness], the sound's brightness) leaning toward the
     * pulse's own (a kick deep and round, a snare crisp, a word in between). The fall is cut
     * short to fit [roomMs], so a hit never smears into the next.
     */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun envelope(
        pulse: MusicPulse,
        s: Float,
        roomMs: Long,
        sharpness: Float,
        body: List<BodyPoint> = emptyList(),
        bodyScale: Float = 1f,
    ): VibrationEffect? = runCatching {
        // The music's brightness only leans the softer kinds; the drums keep their own feel.
        fun lean(own: Float, weight: Float) = if (sharpness.isNaN()) own else own * (1f - weight) + sharpness * weight
        val sharp = when (pulse) {
            MusicPulse.Kick -> 0.08f
            MusicPulse.Snare -> 0.92f
            MusicPulse.Hat -> 1f
            MusicPulse.Note -> lean(0.5f, 0.8f)
            MusicPulse.Word -> lean(0.45f, 0.25f)
            MusicPulse.Beat -> lean(0.4f, 0.3f)
            MusicPulse.Downbeat -> 0.25f
            MusicPulse.Accent -> 0.45f
            MusicPulse.Drop -> 0.3f
        }.coerceIn(0f, 1f)
        // (intensity, sharpness, ms to reach it) after the start at nothing.
        val points: List<Triple<Float, Float, Long>> = when (pulse) {
            // A boom: up fast, held, then a long deep fall.
            MusicPulse.Kick -> listOf(Triple(s, sharp, 6L), Triple(s * 0.8f, 0.05f, 22L), Triple(s * 0.35f, 0.05f, 30L), Triple(0f, 0.05f, 45L))
            // Crack, crack: a bright hit and a second smaller one.
            MusicPulse.Snare -> listOf(Triple(s, sharp, 2L), Triple(s * 0.2f, sharp, 9L), Triple(s * 0.55f, sharp, 8L), Triple(0f, sharp, 14L))
            // A tick, over almost at once.
            MusicPulse.Hat -> listOf(Triple(s, sharp, 2L), Triple(0f, sharp, 6L))
            MusicPulse.Note -> listOf(Triple(s, sharp, 6L), Triple(s * 0.4f, sharp, 18L), Triple(0f, sharp, 24L))
            // A soft swell, no click: up over a few tens of ms and away.
            MusicPulse.Word -> listOf(Triple(s * 0.5f, sharp, 12L), Triple(s, sharp, 14L), Triple(0f, sharp, 40L))
            MusicPulse.Beat -> listOf(Triple(s, sharp, 4L), Triple(0f, sharp, 34L))
            MusicPulse.Downbeat -> listOf(Triple(s, sharp, 4L), Triple(s * 0.45f, sharp, 24L), Triple(0f, sharp * 0.8f, 44L))
            MusicPulse.Accent -> listOf(Triple(s, sharp, 4L), Triple(s * 0.65f, sharp * 0.8f, 36L), Triple(0f, sharp * 0.6f, 90L))
            // The swell builds for DROP_RISE_MS and lands where the score put the drop.
            MusicPulse.Drop -> listOf(
                Triple(s * 0.15f, 0.1f, 60L), Triple(s * 0.6f, 0.5f, DROP_RISE_MS - 60L),
                Triple(s, sharp, 5L), Triple(0f, sharp * 0.7f, 150L),
            )
        }
        if (body.isNotEmpty() && bodyScale > 0f && pulse != MusicPulse.Drop) {
            withBodyEnvelope(points, sharp, body, bodyScale)?.let { return@runCatching it }
        }
        // Fits before the next pulse: the fall is shortened, never the attack.
        val budget = (roomMs - ROOM_MARGIN_MS).coerceAtLeast(points.first().third + envelopeMinStepMs)
        val builder = VibrationEffect.BasicEnvelopeBuilder().setInitialSharpness(sharp.coerceIn(0f, 1f))
        var used = 0L
        for ((i, point) in points.withIndex()) {
            val last = i == points.lastIndex
            var step = point.third.coerceAtLeast(envelopeMinStepMs)
            if (pulse != MusicPulse.Drop && used + step > budget) step = (budget - used).coerceAtLeast(envelopeMinStepMs)
            builder.addControlPoint(
                if (last || used + step >= budget) 0f else point.first.coerceIn(0f, 1f),
                point.second.coerceIn(0f, 1f),
                step,
            )
            used += step
            if (pulse != MusicPulse.Drop && used >= budget) break
        }
        builder.build()
    }.getOrNull()

    /**
     * A pulse's hit ([hit]: its points but the last, which falls to nothing) falling into its
     * [body] instead, then fading out: within this motor's limits on points, steps and length.
     * Null when it can't be made, and the plain pulse plays.
     */
    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun withBodyEnvelope(hit: List<Triple<Float, Float, Long>>, sharp: Float, body: List<BodyPoint>, bodyScale: Float): VibrationEffect? {
        val minStep = envelopeMinStepMs
        // (intensity, sharpness, at ms from the start)
        val timeline = ArrayList<Triple<Float, Float, Long>>()
        var at = 0L
        for (point in hit.dropLast(1)) {
            at += point.third.coerceAtLeast(minStep)
            timeline += Triple(point.first, point.second, at)
        }
        for (point in body) {
            if (point.atMs <= at) continue
            timeline += Triple((point.intensity * bodyScale).coerceIn(0f, 1f), point.sharpness, point.atMs.toLong())
            at = point.atMs.toLong()
        }
        if (timeline.size <= hit.size - 1) return null
        // The most points the motor takes, counting the fade at the end: the body thinned evenly.
        val maxPoints = envelopeMaxPoints.takeIf { it > 0 } ?: Int.MAX_VALUE
        var points: List<Triple<Float, Float, Long>> = timeline
        val head = hit.size - 1
        if (points.size + 1 > maxPoints) {
            val room = maxPoints - 1 - head
            if (room < 1) return null
            val tail = points.subList(head, points.size)
            val step = tail.size.toFloat() / room
            points = points.subList(0, head) + List(room) { i -> tail[minOf(tail.lastIndex, ((i + 1) * step).toInt() - 1).coerceAtLeast(0)] }
        }
        val maxMs = envelopeMaxMs.takeIf { it > 0L }
        val maxStep = envelopeMaxStepMs.takeIf { it > 0L }
        val builder = VibrationEffect.BasicEnvelopeBuilder().setInitialSharpness(sharp.coerceIn(0f, 1f))
        var last = 0L
        var count = 0
        for ((intensity, pointSharpness, pointAt) in points) {
            var step = (pointAt - last).coerceAtLeast(minStep)
            if (maxStep != null) step = step.coerceAtMost(maxStep)
            if (maxMs != null && last + step + FADE_OUT_MS > maxMs) break
            builder.addControlPoint(intensity.coerceIn(0f, 1f), pointSharpness.coerceIn(0f, 1f), step)
            last += step
            count++
        }
        if (count == 0) return null
        builder.addControlPoint(0f, (points.getOrNull(count - 1)?.second ?: sharp).coerceIn(0f, 1f), FADE_OUT_MS.coerceAtLeast(minStep))
        return builder.build()
    }

    /**
     * [plain] (a waveform pulse) followed by its [body] as amplitude steps, for motors without
     * envelopes; [plain] itself when there's no body.
     */
    @RequiresApi(Build.VERSION_CODES.O)
    private fun withBody(pulse: MusicPulse, s: Float, plain: VibrationEffect, body: List<BodyPoint>, bodyScale: Float, roomMs: Long): VibrationEffect {
        if (body.isEmpty() || bodyScale <= 0f || pulse == MusicPulse.Drop || vibrator?.hasAmplitudeControl() != true) return plain
        val hitMs = when (pulse) {
            MusicPulse.Kick -> 30L
            MusicPulse.Snare -> 12L
            MusicPulse.Note -> 10L
            MusicPulse.Hat -> 5L
            MusicPulse.Word -> 40L
            MusicPulse.Beat -> 16L
            MusicPulse.Downbeat -> 20L
            MusicPulse.Accent -> 40L
            MusicPulse.Drop -> return plain
        }
        val hitAmp = s
        val timings = ArrayList<Long>()
        val amps = ArrayList<Int>()
        timings += hitMs
        amps += amplitude(hitAmp)
        var at = hitMs
        val end = (body.last().atMs.toLong()).coerceAtMost(roomMs - ROOM_MARGIN_MS)
        while (at + WAVEFORM_STEP_MS <= end) {
            val mid = at + WAVEFORM_STEP_MS / 2
            val intensity = bodyIntensityAt(body, mid) * bodyScale
            timings += WAVEFORM_STEP_MS
            amps += if (intensity < 0.02f) 0 else amplitude(intensity.coerceAtMost(1f))
            at += WAVEFORM_STEP_MS
        }
        if (timings.size == 1) return plain
        return VibrationEffect.createWaveform(timings.toLongArray(), amps.toIntArray(), -1)
    }

    /** The body's intensity [atMs] after its pulse, between its points. */
    private fun bodyIntensityAt(body: List<BodyPoint>, atMs: Long): Float {
        val after = body.indexOfFirst { it.atMs >= atMs }
        if (after < 0) return body.last().intensity
        if (after == 0) return body.first().intensity * (atMs.toFloat() / body.first().atMs.coerceAtLeast(1))
        val a = body[after - 1]
        val b = body[after]
        val f = (atMs - a.atMs).toFloat() / (b.atMs - a.atMs).coerceAtLeast(1)
        return a.intensity + (b.intensity - a.intensity) * f
    }

    /** How strong [pulse] is felt, from its quietest to its loudest, on the motor's 0..1 scale. */
    private fun range(pulse: MusicPulse): Pair<Float, Float> = when (pulse) {
        MusicPulse.Kick -> 0.62f to 1f
        MusicPulse.Accent -> 0.7f to 1f
        MusicPulse.Drop -> 0.6f to 1f
        MusicPulse.Downbeat -> 0.55f to 0.9f
        MusicPulse.Snare -> 0.45f to 0.8f
        MusicPulse.Beat -> 0.4f to 0.7f
        MusicPulse.Note -> 0.3f to 0.55f
        MusicPulse.Word -> 0.3f to 0.55f
        MusicPulse.Hat -> 0.16f to 0.34f
    }

    /** A steady low rumble for the Continuous style: one short burst, re-issued by the loop. */
    fun playRumble(strength: Float) {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        if (strength <= 0f || HapticGate.quiet()) return
        val s = FELT + (1f - FELT) * strength.coerceIn(0f, 1f)
        vibrate(v, VibrationEffect.createOneShot(50, amplitude(s * 0.6f)), media = true)
    }

    fun stop() {
        vibrator?.cancel()
    }

    /** How long [primitive] plays on this phone (Android 12+), else a typical length. */
    private fun primitiveMs(primitive: Primitive): Long {
        primitiveLengths[primitive]?.let { return it }
        val v = vibrator
        val measured = if (v != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { v.getPrimitiveDurations(primitive.id).firstOrNull()?.toLong() }.getOrNull()
                ?.takeIf { it > 0L }
        } else null
        return (measured ?: TYPICAL_SLOW_RISE_MS).also { primitiveLengths[primitive] = it }
    }

    private val primitiveLengths = java.util.concurrent.ConcurrentHashMap<Primitive, Long>()

    /** A building block at [scale], [delayMs] after the one before. */
    private class Part(val scale: Float, val primitive: Primitive, val delayMs: Int = 0)

    /** [parts] played one after another, or null when the phone lacks any of them. */
    private fun composed(vararg parts: Part): VibrationEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        if (parts.any { !isSupported(it.primitive) }) return null
        return VibrationEffect.startComposition().apply {
            parts.forEach { addPrimitive(it.primitive.id, it.scale.coerceIn(0f, 1f), it.delayMs) }
        }.compose()
    }

    private fun amplitude(strength: Float) = (strength * 255).toInt().coerceIn(1, 255)

    @RequiresApi(Build.VERSION_CODES.O)
    private fun vibrate(v: Vibrator, effect: VibrationEffect, media: Boolean) {
        runCatching {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> v.vibrate(
                    effect,
                    VibrationAttributes.createForUsage(if (media) VibrationAttributes.USAGE_MEDIA else VibrationAttributes.USAGE_TOUCH),
                )
                else -> @Suppress("DEPRECATION") v.vibrate(
                    effect,
                    AudioAttributes.Builder()
                        .setUsage(if (media) AudioAttributes.USAGE_MEDIA else AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .build(),
                )
            }
        }
    }

    // Plain int constants, inlined; each is only played where the phone says it has it.
    /** Android's vibration building blocks (`VibrationEffect.Composition`), . */
    @SuppressLint("InlinedApi")
    enum class Primitive(val id: Int) {
        Tick(VibrationEffect.Composition.PRIMITIVE_TICK),
        LowTick(VibrationEffect.Composition.PRIMITIVE_LOW_TICK),
        Click(VibrationEffect.Composition.PRIMITIVE_CLICK),
        Thud(VibrationEffect.Composition.PRIMITIVE_THUD),
        Spin(VibrationEffect.Composition.PRIMITIVE_SPIN),
        QuickRise(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE),
        SlowRise(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE),
        QuickFall(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL),
    }

    private companion object {
        /** The lowest scale a pulse plays at: the building blocks fade out of feel below it. */
        const val FELT = 0.35f
        /** A kick gets a thud's body only this strong and with this much quiet after it. */
        const val KICK_BODY_STRENGTH = 0.6f
        const val KICK_BODY_ROOM_MS = 350L
        /** A snare rattles only with this much quiet after it, its ticks this far apart. */
        const val SNARE_RATTLE_ROOM_MS = 120L
        const val RATTLE_GAP_MS = 18
        /** An envelope's shortest step where the motor doesn't say. */
        const val DEFAULT_MIN_STEP_MS = 1L
        /** An envelope ends this long before the next pulse. */
        const val ROOM_MARGIN_MS = 12L
        /** A body fades out over this long at its end. */
        const val FADE_OUT_MS = 24L
        /** A waveform body's amplitude steps. */
        const val WAVEFORM_STEP_MS = 30L
        /** The strength setting scales the body at most this much. */
        const val MAX_BODY_SCALE = 1.5f
        /** A slow rise's length where the phone can't say (Android 11): about what Pixels report. */
        const val TYPICAL_SLOW_RISE_MS = 300L
    }
}
