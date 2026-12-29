package com.tx24.spicyplayer.overlay

import com.tx24.spicyplayer.lyrics.spicy.RenderConfig
import com.tx24.spicyplayer.lyrics.spicy.animation.BloomMotion
import com.tx24.spicyplayer.lyrics.spicy.animation.ElementState
import com.tx24.spicyplayer.lyrics.spicy.animation.LineAnimState
import com.tx24.spicyplayer.lyrics.spicy.animation.LineSweepGeometry
import com.tx24.spicyplayer.lyrics.spicy.animation.LyricsAnimator
import com.tx24.spicyplayer.lyrics.spicy.animation.WordAnimState
import com.tx24.spicyplayer.lyrics.spicy.models.Line
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.lyrics.spicy.models.Word
import com.tx24.spicyplayer.lyrics.spicy.parser.LetterSynthesizer
import kotlinx.coroutines.CoroutineScope
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A sung row of the status bar, moving as a line of the lyrics screen does: the same animator
 * ([LyricsAnimator]) works out how far each word has risen, swelled, lit up and filled, and cuts
 * held words into letters that go one after another. [text] is the row's text with its words as
 * that animates them (syllables merged where the lyrics screen merges them).
 *
 * [lift] multiplies how far words rise: small text moved by its own size would hardly seem to.
 */
internal class BarVoice(source: LineText, private val config: RenderConfig, scope: CoroutineScope, private val lift: Float = 1f) {
    val line: Line
    val text: LineText
    /** What Bloom's fill runs along; set once the words are measured. */
    var geometry: LineSweepGeometry? = null

    private val lines: List<Line>
    private val animator = LyricsAnimator(scope, config)
    /** The pose to draw. */
    var pose: LineAnimState? = null
        private set
    /** Each word as it stood when it last moved, and the frames it has been still since. */
    private var mark: Array<WordAnimState?> = emptyArray()
    private var quiet = IntArray(0)

    /** Something still moves: a word being sung, or one settling after it. */
    var moving = true
        private set
    /** Rises whenever a word comes to rest or starts to move. */
    var restChanges = 0
        private set

    /** Whether the row's word [index] stands still, so a picture of it will do. */
    fun rests(index: Int): Boolean = quiet.getOrElse(index) { 0 } >= QUIET_FRAMES

    init {
        val words = source.words.map { Word(source.text.substring(it.start, it.end), it.startMs, it.endMs, isPartOfWord = it.attached) }
        val whole = Line(
            words, startMs = words.minOfOrNull { it.startMs } ?: 0L,
            // Being sung for as long as it's up: the lyrics screen would dim it as it ends.
            endMs = (words.maxOfOrNull { it.endMs } ?: 0L) + UP_FOR_MS,
        )
        lines = LetterSynthesizer.apply(listOf(whole), config, romanized = false)
        line = lines.first()
        var at = 0
        text = LineText(source.text, line.words.map { word ->
            val parts = source.words.subList(at, at + word.syllables.size.coerceAtLeast(1))
            at += parts.size
            // The words' own times: a held one's were moved to its letters'.
            Span(parts.first().start, parts.last().end, parts.first().startMs, parts.maxOf { it.endMs }, parts.first().attached)
        })
    }

    /** Moves on to [now] in the song, [dt] seconds after the last time; true when it looks any different. */
    fun step(now: Long, dt: Float): Boolean {
        val next = raised(animator.animate(lines, now, dt, lyricsType = LyricsType.Syllable, lineGeometry = { geometry }).first())
        val words = next.wordStates
        if (mark.size != words.size) {
            mark = arrayOfNulls(words.size)
            quiet = IntArray(words.size)
        }
        moving = false
        for (i in words.indices) {
            // At rest once it has stayed as good as still for a while: a spring also slows as it turns.
            if (differs(mark[i], words[i])) {
                if (quiet[i] >= QUIET_FRAMES) restChanges++
                mark[i] = words[i]
                quiet[i] = 0
            } else if (quiet[i] < QUIET_FRAMES && ++quiet[i] == QUIET_FRAMES) restChanges++
            if (quiet[i] < QUIET_FRAMES) moving = true
        }
        val was = pose?.wordStates
        val changed = was == null || was.size != words.size || words.indices.any { differs(was[it], words[it]) }
        if (changed) pose = next
        return changed
    }

    /**
     * The line as if it were being sung, whatever the time: lit as far as its words are, at full
     * strength. Glows go in steps too fine to see on text this small: each is blurred anew.
     */
    private fun raised(state: LineAnimState) = state.copy(
        state = ElementState.Active, isActive = true, opacity = 1f, blur = 0f, scale = 1f, lit = 1f,
        wordStates = state.wordStates.map { word ->
            word.copy(
                yOffset = raise(word.yOffset), glow = step(word.glow),
                letterStates = word.letterStates.map { it.copy(yOffset = raise(it.yOffset), glow = step(it.glow)) },
            )
        },
    )

    private fun step(glow: Float) = (glow * GLOW_STEPS).roundToInt() / GLOW_STEPS
    private fun raise(y: Float) = if (y < 0f) y * lift else y

    companion object {
        private const val UP_FOR_MS = 3_600_000L
        private const val QUIET_FRAMES = 8
        private const val GLOW_STEPS = 12f
        /** The highest a word stands over its place, in em of the text at [lift] 1 and the desktop's motion. */
        fun peakEm(bloom: Boolean): Float = if (bloom) BloomMotion.LIFT_EM * 1.1f else 0.058f

        /** Whether a word at [w] would look any different from at [v]. */
        internal fun differs(v: WordAnimState?, w: WordAnimState): Boolean {
            if (v == null || abs(v.scale - w.scale) > 0.001f || abs(v.yOffset - w.yOffset) > 0.002f || abs(v.glow - w.glow) > 0.01f ||
                abs(v.gradientPosition - w.gradientPosition) > 0.4f || v.letterStates.size != w.letterStates.size
            ) return true
            for (j in v.letterStates.indices) {
                val l = v.letterStates[j]
                val m = w.letterStates[j]
                if (abs(l.scale - m.scale) > 0.001f || abs(l.yOffset - m.yOffset) > 0.002f || abs(l.glow - m.glow) > 0.01f ||
                    abs(l.gradientPosition - m.gradientPosition) > 0.4f || abs(l.xOffset - m.xOffset) > 0.001f
                ) return true
            }
            return false
        }
    }
}
