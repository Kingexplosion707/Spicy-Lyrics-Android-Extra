package com.tx24.spicyplayer.haptics

import com.google.gson.JsonParser
import com.tx24.spicyplayer.network.data.spotify.AudioAnalysis
import com.tx24.spicyplayer.network.data.spotify.LocalTrackMetadata
import com.tx24.spicyplayer.network.data.spotify.Rhythm
import com.tx24.spicyplayer.network.data.spotify.SharedSpotify
import java.nio.file.Files
import java.util.Base64
import java.util.zip.Deflater
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class MusicHapticScoreTest {
    /** A `rhythmstring` for [bands] of onset times in seconds, as Spotify packs it. */
    private fun rhythmString(bands: List<List<Float>>): String {
        val text = StringBuilder("11025 32 ${bands.size}")
        bands.forEach { onsets ->
            text.append(' ').append(onsets.size)
            var last = 0L
            onsets.forEach { t ->
                val step = Math.round(t * 11025.0 / 32)
                text.append(' ').append(step - last)
                last = step
            }
        }
        val deflater = Deflater().apply { setInput(text.toString().toByteArray()); finish() }
        val buffer = ByteArray(64 * 1024)
        val packed = buffer.copyOf(deflater.deflate(buffer))
        return Base64.getUrlEncoder().encodeToString(packed)
    }

    private val analysis = AudioAnalysis(
        tempo = 120f,
        loudness = -10f,
        sections = listOf(
            AudioAnalysis.Section(start = 0f, duration = 4f, loudness = -30f, tempo = 120f),
            AudioAnalysis.Section(start = 4f, duration = 4f, loudness = -8f, tempo = 120f),
        ),
        beats = (0 until 16).map { AudioAnalysis.Beat(start = it * 0.5f, duration = 0.5f, confidence = 0.8f) },
        bars = listOf(0f, 2f, 4f, 6f),
        segments = (0 until 16).map {
            val t = it * 0.5f
            // Near-silent first half, loud second half.
            val peak = if (t < 4f) -40f else -6f
            AudioAnalysis.Segment(start = t, loudnessStart = peak - 5f, loudnessMax = peak, peakAt = t + 0.02f)
        },
    )

    @Test fun silenceIsStillAndTheDropSwellsIn() {
        val score = MusicHapticScore.build(analysis, MusicHapticsStyle.Beat)
        // The 22 dB jump at 4 s swells in from 3.5 s; nothing plays in the silence before.
        val drop = score.first()
        assertEquals(MusicPulse.Drop, drop.pulse)
        assertEquals(4_000L - DROP_RISE_MS, drop.atMs)
        assertTrue(score.drop(1).all { it.atMs >= 4_000 + 90 })
    }

    @Test fun barsStartOnDownbeats() {
        val score = MusicHapticScore.build(analysis, MusicHapticsStyle.Beat).associateBy { it.atMs }
        assertEquals(MusicPulse.Downbeat, score[6_000L]?.pulse)
        assertEquals(MusicPulse.Beat, score[6_500L]?.pulse)
        assertTrue(score.getValue(6_000L).strength > score.getValue(6_500L).strength)
    }

    /**
     * Eight bars of a kick on 1 and 3 and a brighter snare on 2 and 4, every band starting a sound
     * at each, with a hi-hat (the top band alone) between them. Bar 6 has an extra loud hit on the
     * "and" of 4, across every band, and bar 4's kick on 3 only reaches the lower half of the bands.
     */
    private val drumLoop = AudioAnalysis(
        tempo = 120f,
        loudness = -8f,
        sections = listOf(AudioAnalysis.Section(start = 0f, duration = 16f, loudness = -8f, tempo = 120f)),
        beats = (0 until 32).map { AudioAnalysis.Beat(start = it * 0.5f, duration = 0.5f, confidence = 0.9f) },
        bars = (0 until 8).map { it * 2f },
        segments = (0 until 32).flatMap {
            val t = it * 0.5f
            val snare = it % 2 == 1
            listOf(
                AudioAnalysis.Segment(t, -30f, -6f, t + 0.02f, brightness = if (snare) 40f else -20f, timbre4 = if (snare) 10f else -10f, timbre9 = if (snare) -10f else 10f),
                // The hi-hat over a quiet pad between the hits; the fill is loud.
                if (t + 0.25f == SYNCOPATED) AudioAnalysis.Segment(t + 0.25f, -30f, -6f, t + 0.27f)
                else AudioAnalysis.Segment(t + 0.25f, -20f, -18f, t + 0.3f),
            )
        },
        rhythm = Rhythm.parse(
            rhythmString(
                List(8) { band ->
                    val hits = (0 until 32).map { it * 0.5f }.filter { band < 4 || it != WEAK_KICK } + SYNCOPATED
                    (if (band == 7) hits + (0 until 32).map { it * 0.5f + 0.25f } else hits).sorted()
                },
            ),
        ),
    )

    @Test fun rhythmReadsBackItsOnsets() {
        val rhythm = Rhythm.parse(rhythmString(listOf(listOf(0.5f, 1f), listOf(1f), listOf(2f))))!!
        assertEquals(3, rhythm.bands.size)
        assertEquals(1f, rhythm.bands[0][1], 0.003f)
        // The two onsets at 1 s are one hit across the two lower bands.
        assertEquals(listOf(1, 2, 1), rhythm.hits.map { it.bandCount })
        assertEquals(0b011, rhythm.hits[1].bands)
    }

    @Test fun kicksAndSnaresComeFromTheSound() {
        val score = MusicHapticScore.build(drumLoop)
        // The rhythm's onsets sit on a ~3 ms grid.
        fun at(ms: Long) = score.firstOrNull { kotlin.math.abs(it.atMs - ms) <= 3 }?.pulse
        assertEquals(MusicPulse.Kick, at(4_000L))
        assertEquals(MusicPulse.Snare, at(4_500L))
        assertEquals(MusicPulse.Kick, at(5_000L))
        assertEquals(MusicPulse.Snare, at(5_500L))
        // The hi-hat alone isn't a drum hit; a hit across every band off the beat is.
        assertEquals(null, at(4_250L))
        assertEquals(MusicPulse.Kick, at((SYNCOPATED * 1000).toLong()))
    }

    @Test fun theGroovePlaysInEveryBar() {
        // Bar 4's kick on 3 is too thin to be a drum on its own, but the groove has a kick there
        // and the audio a sound: it plays like every other bar's.
        val score = MusicHapticScore.build(drumLoop)
        val kick = score.firstOrNull { kotlin.math.abs(it.atMs - (WEAK_KICK * 1000).toLong()) <= 3 }
        assertEquals(MusicPulse.Kick, kick?.pulse)
        assertEquals(score.first { kotlin.math.abs(it.atMs - 5_000L) <= 3 }.strength, kick!!.strength, 1e-6f)
    }

    @Test fun withoutDrumsTheNotesPlayLightly() {
        // The fixture's quiet half has no hits, its loud half rises only 5 dB a segment: no drums.
        val score = MusicHapticScore.build(analysis)
        assertTrue(score.none { it.pulse == MusicPulse.Kick || it.pulse == MusicPulse.Snare })
    }

    @Test fun aFastMelodyIsFeltNoteByNote() {
        // A synth arpeggio, a note every 125 ms climbing and falling, no drums: each note is felt,
        // and the climb is felt sharper than the fall's bottom.
        val notes = (0 until 32).map { it * 0.125f }
        val climb = notes.indices.map { i -> listOf(0f, 10f, 20f, 30f, 20f, 10f, 0f, -10f)[i % 8] }
        val melody = AudioAnalysis(
            tempo = 120f,
            loudness = -12f,
            sections = listOf(AudioAnalysis.Section(start = 0f, duration = 4f, loudness = -12f, tempo = 120f)),
            beats = (0 until 8).map { AudioAnalysis.Beat(start = it * 0.5f, duration = 0.5f, confidence = 0.8f) },
            bars = listOf(0f, 2f),
            segments = notes.mapIndexed { i, t ->
                AudioAnalysis.Segment(t, -16f, -10f, t + 0.01f, brightness = climb[i])
            },
            // Only the odd loud one reaches a rhythm band.
            rhythm = Rhythm.parse(rhythmString(listOf(listOf(0f, 1f), emptyList(), emptyList())))!!,
        )
        val score = MusicHapticScore.build(melody, detail = 0.5f)
        assertEquals(notes.size, score.count { it.pulse == MusicPulse.Note })
        val top = score.first { it.atMs == 375L }
        val bottom = score.first { it.atMs == 875L }
        assertTrue(top.sharpness > bottom.sharpness + 0.3f)
    }

    @Test fun theSongsOwnAudioDrivesTheScoreWhenHeard() {
        // What was heard: a kick, a hat, a note, each where it really was, as hard as it was.
        val heard = HeardTrack(listOf(
            HeardOnset(4_000, HeardOnset.Kind.Kick, 0.9f, 0.1f),
            HeardOnset(4_250, HeardOnset.Kind.Hat, 0.3f, 0.9f),
            HeardOnset(4_500, HeardOnset.Kind.Note, 0.5f, 0.7f),
            HeardOnset(4_750, HeardOnset.Kind.Snare, 0.8f, 0.6f),
        ))
        val score = MusicHapticScore.buildWithBeat(drumLoop, options = HapticBeatOptions(sensitivity = 50), heard = heard)
        fun at(ms: Long) = score.firstOrNull { kotlin.math.abs(it.atMs - ms) <= 3 }
        assertEquals(MusicPulse.Kick, at(4_000)?.pulse)
        assertEquals(MusicPulse.Hat, at(4_250)?.pulse)
        assertEquals(MusicPulse.Note, at(4_500)?.pulse)
        assertEquals(MusicPulse.Snare, at(4_750)?.pulse)
        // Each as bright as it sounded.
        assertEquals(0.9f, at(4_250)!!.sharpness, 1e-6f)
        // The analysis's own guesses are left out: nothing at 5 s, where nothing was heard.
        assertEquals(null, at(5_000))
        // The heard track survives the disk cache.
        val back = HeardTrack.decode(heard.encode())!!
        assertEquals(heard.onsets.map { it.atMs to it.kind }, back.onsets.map { it.atMs to it.kind })
    }

    /** [drumLoop] with its hi-hats rising clearly out of the mix (12 dB). */
    private val loudHats = AudioAnalysis(
        tempo = drumLoop.tempo,
        loudness = drumLoop.loudness,
        sections = drumLoop.sections,
        beats = drumLoop.beats,
        bars = drumLoop.bars,
        segments = drumLoop.segments.map {
            if (it.loudnessMax == -18f) AudioAnalysis.Segment(it.start, -26f, -14f, it.peakAt) else it
        },
        rhythm = drumLoop.rhythm,
    )

    @Test fun detailAddsTheSmallerSoundsLightly() {
        fun at(score: List<MusicHaptic>, ms: Long) = score.firstOrNull { kotlin.math.abs(it.atMs - ms) <= 3 }
        // Without detail, the hi-hat isn't felt; with it, it's a light tick under the drums.
        assertEquals(null, at(MusicHapticScore.build(loudHats, detail = 0f), 4_250L))
        val detailed = MusicHapticScore.build(loudHats, detail = 0.5f)
        val hat = at(detailed, 4_250L)
        assertEquals(MusicPulse.Hat, hat?.pulse)
        assertTrue(hat!!.strength < at(detailed, 4_000L)!!.strength)
        // The drums stay what they were.
        assertEquals(MusicPulse.Kick, at(detailed, 4_000L)?.pulse)
        assertEquals(MusicPulse.Snare, at(detailed, 4_500L)?.pulse)
    }

    @Test fun sungWordsAreTheirOwnKind() {
        val score = MusicHapticScore.buildWithBeat(analysis, MusicHapticsStyle.Beat, HapticBeatOptions(), wordTimes = listOf(6_250L))
        val word = score.firstOrNull { kotlin.math.abs(it.atMs - 6_250L) <= 40 }
        assertEquals(MusicPulse.Word, word?.pulse)
    }

    @Test fun onlyTheBigHitsRingOn() {
        val textured = MusicHapticScore.buildWithBeat(analysis, MusicHapticsStyle.Beat, HapticBeatOptions(texture = 100))
        assertTrue(textured.filter { it.body.isNotEmpty() }.all { it.pulse == MusicPulse.Downbeat || it.pulse == MusicPulse.Kick || it.pulse == MusicPulse.Accent })
        // A body fades as it goes.
        textured.firstOrNull { it.body.size >= 2 }?.let { assertTrue(it.body.last().intensity <= it.body.first().intensity) }
    }

    @Test fun textureFeelsTheMusicBetweenTheHits() {
        val textured = MusicHapticScore.buildWithBeat(analysis, MusicHapticsStyle.Beat, HapticBeatOptions(texture = 100))
        assertTrue(textured.any { it.body.isNotEmpty() })
        textured.forEach { pulse ->
            if (pulse.body.isEmpty()) return@forEach
            // It never runs into the next pulse, and its points go forward in time.
            assertTrue(pulse.body.last().atMs < pulse.roomMs)
            pulse.body.zipWithNext { a, b -> assertTrue(b.atMs > a.atMs) }
            assertTrue(pulse.body.all { it.intensity in 0f..1f && it.sharpness in 0f..1f })
        }
        // In the near-silent half there's nothing to feel.
        assertTrue(textured.filter { it.atMs < 3_000L }.all { it.body.all { p -> p.intensity == 0f } })
        val plain = MusicHapticScore.buildWithBeat(analysis, MusicHapticsStyle.Beat, HapticBeatOptions(texture = 0))
        assertTrue(plain.all { it.body.isEmpty() })
    }

    @Test fun eachPulseKnowsItsRoom() {
        val score = MusicHapticScore.build(drumLoop)
        score.zipWithNext { a, b -> assertEquals(b.atMs - a.atMs, a.roomMs) }
    }

    @Test fun levelRunsFrom15dBUnderToThreeOver() {
        assertEquals(0f, MusicHapticScore.level(-25f, -10f), 1e-6f)
        assertEquals(1f, MusicHapticScore.level(-7f, -10f), 1e-6f)
    }

    @Test fun compactCopyKeepsBarsAndSegments() {
        val copy = AudioAnalysis.fromJson(JsonParser.parseString(analysis.toJson().toString()).asJsonObject)
        assertNotNull(copy)
        assertEquals(4, copy!!.bars.size)
        assertEquals(16, copy.segments.size)
        assertEquals(MusicHapticScore.build(analysis).size, MusicHapticScore.build(copy).size)
        // Timbre too: the drums read the same from the copy.
        val loop = AudioAnalysis.fromJson(JsonParser.parseString(drumLoop.toJson().toString()).asJsonObject)!!
        assertEquals(MusicHapticScore.build(drumLoop).map { it.pulse }, MusicHapticScore.build(loop).map { it.pulse })
    }

    /** Saves a few real songs' analyses (compact form) to HAPTICS_DUMP_DIR, for tuning outside the app. */
    @Test fun dumpRealSongs() = runBlocking {
        val dir = System.getenv("HAPTICS_DUMP_DIR") ?: return@runBlocking
        val extras = SharedSpotify.extras(Files.createTempDirectory("analysis").toFile())
        songs.forEach { track ->
            val a = extras.trackIds(track, null).firstOrNull()?.let { extras.audioAnalysis(it) } ?: return@forEach
            java.io.File(dir, track.title.replace(Regex("[^A-Za-z0-9]+"), "_") + ".json").writeText(a.toJson().toString())
        }
    }

    private companion object {
        /** The off-beat hit in [drumLoop]: the "and" of 4 in bar 6. */
        const val SYNCOPATED = 11.75f
        /** The kick in [drumLoop] reaching only the lower bands: 3 in bar 4. */
        const val WEAK_KICK = 7f
    }

    private val songs = listOf(
        LocalTrackMetadata("Blinding Lights", "The Weeknd", "After Hours", 200_000),
        LocalTrackMetadata("bad guy", "Billie Eilish", "WHEN WE ALL FALL ASLEEP, WHERE DO WE GO?", 194_000),
        LocalTrackMetadata("Bohemian Rhapsody", "Queen", "A Night At The Opera", 354_000),
        LocalTrackMetadata("Levels", "Avicii", "Levels", 199_000),
        LocalTrackMetadata("Someone Like You", "Adele", "21", 285_000),
        LocalTrackMetadata("Billie Jean", "Michael Jackson", "Thriller", 294_000),
        LocalTrackMetadata("Smells Like Teen Spirit", "Nirvana", "Nevermind", 301_000),
        LocalTrackMetadata("HUMBLE.", "Kendrick Lamar", "DAMN.", 177_000),
        LocalTrackMetadata("Uptown Funk", "Mark Ronson", "Uptown Special", 270_000),
        LocalTrackMetadata("Clair de Lune", "Claude Debussy", "Suite bergamasque", 300_000),
    )

    /** Prints how busy each style is for a few real songs, and where the snares fall; RUN_HAPTICS_TEST=1, with --info. */
    @Test fun realSongs() = runBlocking {
        assumeTrue(System.getenv("RUN_HAPTICS_TEST") == "1")
        val extras = SharedSpotify.extras(Files.createTempDirectory("analysis").toFile())
        songs.forEach { track ->
            val a = extras.trackIds(track, null).firstOrNull()?.let { extras.audioAnalysis(it) }
            if (a == null) { println("${track.title}: no analysis"); return@forEach }
            val minutes = (a.segments.lastOrNull()?.start ?: 1f) / 60f
            val drums = MusicHapticScore.build(a)
            val beat = MusicHapticScore.build(a, MusicHapticsStyle.Beat)
            val counts = MusicPulse.entries.mapNotNull { p -> drums.count { it.pulse == p }.takeIf { it > 0 }?.let { "$p $it" } }
            // Beat in the bar (0-based) of each on-beat snare: pop's backbeat is 1 and 3.
            val bars = a.bars.sorted()
            val snareAt = drums.filter { it.pulse == MusicPulse.Snare }.mapNotNull { s ->
                val t = s.atMs / 1000f
                val bar = bars.lastOrNull { it <= t + 0.03f } ?: return@mapNotNull null
                a.beats.count { it.start >= bar - 0.03f && it.start < t - 0.03f }
            }.groupingBy { it }.eachCount().toSortedMap()
            val kickAt = drums.filter { it.pulse == MusicPulse.Kick }.mapNotNull { k ->
                val t = k.atMs / 1000f
                val bar = bars.lastOrNull { it <= t + 0.03f } ?: return@mapNotNull null
                a.beats.count { it.start >= bar - 0.03f && it.start < t - 0.03f }
            }.groupingBy { it }.eachCount().toSortedMap()
            println(
                "${track.title}: drums ${"%.0f".format(drums.size / minutes)}/min (${counts.joinToString()}), " +
                    "beat ${"%.0f".format(beat.size / minutes)}/min; snares by beat $snareAt; kicks by beat $kickAt",
            )
        }
    }
}
