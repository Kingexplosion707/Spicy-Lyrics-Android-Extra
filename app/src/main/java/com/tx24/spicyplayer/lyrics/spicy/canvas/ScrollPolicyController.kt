package com.tx24.spicyplayer.lyrics.spicy.canvas

import com.tx24.spicyplayer.lyrics.spicy.animation.LyricsAnimator
import com.tx24.spicyplayer.lyrics.spicy.models.Line
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

internal enum class ScrollMotion { NONE, SNAP, SMOOTH }

internal data class ScrollDecision(val targetIndex: Int?, val motion: ScrollMotion)

internal class ScrollPolicyController {
    private var initialized = false
    private var lastTimeMs = 0L
    private var lastTargetIndex: Int? = null

    fun reset() {
        initialized = false
        lastTimeMs = 0L
        lastTargetIndex = null
    }

    /**
     * @param leadMs Early Scroll: the line is picked as if the song were this far ahead, so the
     * view starts moving before the line lights up. Seeks are still judged on the real time.
     */
    fun decide(lines: List<Line>, timeMs: Long, explicitSeek: Boolean = false, leadMs: Long = 0L): ScrollDecision {
        val replayToZero = initialized && timeMs <= 100L && lastTimeMs > 1_000L
        val largeSeek = initialized && abs(timeMs - lastTimeMs) > 1_000L
        val jumped = !initialized || explicitSeek || replayToZero || largeSeek
        val scrollTimeMs = timeMs + leadMs.coerceAtLeast(0L)
        // Between lines the view stays on the last target; only a jump into
        // a gap needs somewhere to land.
        val target = selectTargetIndex(lines, scrollTimeMs)
            ?: if (jumped) lastStartedIndex(lines, scrollTimeMs) else lastTargetIndex
        val motion = when {
            target == null -> ScrollMotion.NONE
            jumped -> ScrollMotion.SNAP
            target != lastTargetIndex -> ScrollMotion.SMOOTH
            else -> ScrollMotion.NONE
        }
        initialized = true
        lastTimeMs = timeMs
        lastTargetIndex = target
        return ScrollDecision(target, motion)
    }

    companion object {
        /** Reference PIN_LOOKAHEAD: how many real lines ahead the anchor line is checked against. */
        private const val PIN_LOOKAHEAD = 2

        /**
         * The line to keep centred. Null when no line is active: the view then stays put.
         *
         * - Background lines belong to the lead line above them.
         * - A background line still active under a later active line is the tail of a line
         *   already passed, so it is ignored rather than dragging the view back up.
         * - The top active line keeps the view as long as it (and its background lines) ends
         *   before the line [PIN_LOOKAHEAD] real lines further down starts; otherwise the first
         *   active line if the active ones are adjacent, else the last.
         *
         * Two departures, both for background vocals: a line "starts" here when its own words do,
         * not when a background vocal sung ahead of them does (its group starts then, which made
         * the top line give up the view early); and lines are adjacent with no real line between
         * them, background lines not counting (they did, so the view skipped to the lower line).
         *
         * One addition: once an interlude's dots start closing, the line after it is the target,
         * so the scroll and the closing gap move together.
         */
        fun selectTargetIndex(lines: List<Line>, timeMs: Long): Int? {
            // Asked on every frame, so it walks the lines and builds no lists of them.
            fun isActive(i: Int) = timeMs >= lines[i].startMs && timeMs <= lines[i].endMs
            fun isBg(i: Int) = lines[i].role == LineRole.BACKGROUND
            fun leadOf(i: Int): Int {
                var j = i
                while (j > 0 && isBg(j)) j--
                return j
            }

            var firstActive = -1
            var lastActive = -1
            var interlude = -1
            for (i in lines.indices) {
                if (!isActive(i)) continue
                if (firstActive < 0) firstActive = i
                lastActive = i
                if (interlude < 0 && lines[i].role == LineRole.INTERLUDE) interlude = i
            }
            if (firstActive < 0) return null

            if (interlude >= 0 && timeMs > lines[interlude].endMs - LyricsAnimator.PRE_HIDDEN_DOT_LINE_MS) {
                for (i in interlude + 1 until lines.size) if (lines[i].role == LineRole.LEAD) return i
            }

            // The line furthest down that is being sung, and the first one, past the tails above it.
            val last = leadOf(lastActive)
            var anchor = last
            for (i in firstActive..lastActive) {
                if (!isActive(i) || isBg(i) && leadOf(i) < last) continue
                anchor = leadOf(i)
                break
            }

            var lookahead = -1
            var ahead = 0
            for (i in anchor + 1 until lines.size) {
                if (isBg(i)) continue
                if (++ahead == PIN_LOOKAHEAD) { lookahead = i; break }
            }
            var groupEnd = lines[anchor].endMs
            var k = anchor + 1
            while (k < lines.size && isBg(k)) groupEnd = maxOf(groupEnd, lines[k++].endMs)
            if (lookahead < 0 || groupEnd <= sungFrom(lines[lookahead])) return anchor

            for (i in anchor + 1 until last) if (!isBg(i)) return last
            return anchor
        }

        /** When [line]'s own words start: its group may start earlier, with a background vocal. */
        private fun sungFrom(line: Line): Long =
            line.words.firstOrNull { it.text.isNotBlank() }?.startMs?.coerceAtLeast(line.startMs) ?: line.startMs

        /** The last line that has started: where a seek into a gap between lines lands. */
        fun lastStartedIndex(lines: List<Line>, timeMs: Long): Int? =
            lines.indexOfLast { it.role != LineRole.BACKGROUND && it.startMs <= timeMs }.takeIf { it >= 0 }
                ?: lines.indexOfFirst { it.role != LineRole.BACKGROUND }.takeIf { it >= 0 }

        fun flingDecayMultiplier(deltaTimeSeconds: Float): Float =
            exp(ln(0.95f) * deltaTimeSeconds.coerceAtLeast(0f) * 60f)

        fun anchorY(viewportHeightPx: Float, focusFraction: Float): Float =
            viewportHeightPx * focusFraction.coerceIn(0f, 1f)
    }
}
