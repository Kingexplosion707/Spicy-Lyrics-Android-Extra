package com.tx24.spicyplayer.haptics.heard

/**
 * Gathers decoded sound as one channel at a lower rate: a moment's channels are averaged, and then
 * every few moments into one. The pieces come in whatever size the decoder makes them.
 */
internal class Downmix(expected: Int) {
    private var out = FloatArray(expected.coerceAtLeast(1))
    private var sum = 0f
    private var summed = 0

    /** How many samples there are so far. */
    var count = 0
        private set

    val samples: FloatArray get() = out.copyOf(count)

    /** The first [size] of [block], [channels] side by side, every [step] moments averaged. */
    fun add(block: ShortArray, size: Int, channels: Int, step: Int) {
        val moments = size / channels
        makeRoom(moments / step + 1)
        val full = channels * 32_768f
        var at = 0
        var sum = sum
        var summed = summed
        var count = count
        for (n in 0 until moments) {
            var moment = 0
            for (c in 0 until channels) moment += block[at++]
            sum += moment / full
            if (++summed >= step) {
                out[count++] = sum / summed
                sum = 0f
                summed = 0
            }
        }
        this.sum = sum
        this.summed = summed
        this.count = count
    }

    fun add(block: FloatArray, size: Int, channels: Int, step: Int) {
        val moments = size / channels
        makeRoom(moments / step + 1)
        var at = 0
        var sum = sum
        var summed = summed
        var count = count
        for (n in 0 until moments) {
            var moment = 0f
            for (c in 0 until channels) moment += block[at++]
            sum += moment / channels
            if (++summed >= step) {
                out[count++] = sum / summed
                sum = 0f
                summed = 0
            }
        }
        this.sum = sum
        this.summed = summed
        this.count = count
    }

    private fun makeRoom(more: Int) {
        if (count + more > out.size) out = out.copyOf(maxOf(out.size * 2, count + more))
    }
}
