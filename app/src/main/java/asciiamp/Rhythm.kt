package io.github.zgf43.asciiamp

import kotlin.math.*

/**
 * Finds the beats. The player hands over sound well before it is heard, so unlike rhythm.py in the
 * desktop player this one looks ahead: a beat is put where the drum is, not where one was expected.
 * Places are counted in samples; [read] fills an array with the sound that starts at a place.
 */
class Rhythm(private val rate: Int, private val read: (FloatArray, Long) -> Unit) {
    var period = 0.0 // steps per beat, 0 while unknown
        private set
    var trust = 0.0 // 0..1: how regular the music is
        private set

    /** How far it is from one beat (0) to the next (1). Null without a steady beat. */
    var phase: Float? = null
        private set

    private val size = 1 shl round(log2(rate * 0.023)).toInt()
    private val hop = rate * STEP
    // From where a piece begins to where its beat is. A drum is loudest a moment after it starts.
    private val middle = size / 2 - 0.007 * rate
    private val window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / (size - 1)) }
    private val scale = 2 / window.sum()
    private val piece = FloatArray(size)
    private val fft = Fft(size)
    private val long = Fft(2048)
    private val bins = BANDS.map { (low, high) ->
        fun bin(hz: Int) = ceil(hz.toDouble() * size / rate).toInt()
        max(1, bin(low))..min(size / 2, bin(high))
    }
    private var next = -1.0 // where the next piece begins
    private var start = 0.0 // where this song began, or where listening did
    private var steps = 0 // since then
    private var tempoAt = 0
    private var loudest = 1e-3
    private var older = DoubleArray(0) // the last two spectra
    private var old = DoubleArray(0)
    private val rises = Array(BANDS.size) { DoubleArray(MEMORY) } // newest last
    private val audible = BooleanArray(MEMORY)
    private val struck = IntArray(2)
    private val drums = ArrayDeque<Double>()
    private var beats = emptyList<Double>()
    private var last = Double.NEGATIVE_INFINITY // the beat that was shown

    /** Whether a beat is due at [at]. There is sound from [oldest], where a song may begin, to [end]. */
    fun update(at: Double, oldest: Long, end: Long): Boolean {
        if (next < oldest) forget(oldest.toDouble())
        var left = 100 // at most a second in one go: there is some to catch up with when the page opens
        while (next + size <= end && left-- > 0) step()
        if (left > 0 && steps >= tempoAt) { tempoAt = steps + 20; findBeats() }

        val apart = period * hop
        val due = beats.lastOrNull { it <= at }
        val beat = due != null && due > at - 0.1 * rate && due > last + 0.5 * apart
        if (beat) last = due
        phase = if (!steady()) null else {
            val to = beats.firstOrNull { it > at } ?: (last + apart)
            val from = if (last < to && last > to - 1.9 * apart) last else to - apart
            ((at - from) / (to - from)).mod(1.0).toFloat()
        }
        return beat
    }

    private fun steady() = trust > 0.3 && period > 0

    /** What the last song was like says nothing about this one. Its beats may still have to be shown. */
    private fun forget(from: Double) {
        next = from
        start = from
        steps = 0
        tempoAt = 20
        period = 0.0
        loudest = 1e-3
        old = DoubleArray(0)
        for (row in rises) row.fill(0.0)
        audible.fill(false)
        struck.fill(-1000)
        drums.clear()
    }

    private fun step() {
        read(piece, next.toLong())
        var most = 0f
        for (i in 0 until size) {
            most = max(most, abs(piece[i]))
            fft.re[i] = piece[i] * window[i]
            fft.im[i] = 0.0
        }
        fft.run()
        val level = DoubleArray(size / 2 + 1) { hypot(fft.re[it], fft.im[it]) * scale }
        loudest = max(max(1e-3, level.max()), loudest * 0.998)
        for (i in level.indices) level[i] = ln(1 + 60 * level[i] / loudest)
        if (old.isEmpty()) { old = level; older = level }
        audible.copyInto(audible, 0, 1)
        audible[MEMORY - 1] = most > 1e-3
        // How much louder every pitch is than two steps ago. How a drum fades says nothing.
        for ((band, range) in bins.withIndex()) {
            val row = rises[band]
            row.copyInto(row, 0, 1)
            var sum = 0.0
            for (i in range) sum += max(0.0, level[i] - older[i])
            // Recordings with a low sample rate have no high sounds at all.
            row[MEMORY - 1] = if (range.isEmpty()) 0.0 else sum / (range.last - range.first + 1)
        }
        older = old
        old = level
        if (audible[MEMORY - 1]) findDrum()
        next += hop
        steps++
    }

    /** Without a steady beat, the drums are shown as they come. */
    private fun findDrum() {
        var drum = false
        for (band in 0..1) {
            val row = rises[band]
            var usual = 0.0
            for (i in MEMORY - 150 until MEMORY) usual += row[i] / 150
            if (row[MEMORY - 1] <= max(0.10, usual + 2 * spread(row, MEMORY - 150)) || steps - struck[band] <= 16) continue
            struck[band] = steps
            drum = true
        }
        if (!drum || next + middle < (drums.lastOrNull() ?: 0.0) + 0.16 * rate) return
        drums += next + middle
        if (drums.size > 50) drums.removeFirst()
    }

    private fun findBeats() {
        var sum = DoubleArray(MEMORY)
        for ((band, weight) in doubleArrayOf(1.0, 0.8, 0.4).withIndex()) {
            val row = rises[band]
            val spread = spread(row, 0) + 0.02
            for (i in sum.indices) sum[i] += weight * row[i] / spread
        }
        sum = DoubleArray(MEMORY) { 0.25 * sum.at(it - 1) + 0.5 * sum[it] + 0.25 * sum.at(it + 1) }
        val pulse = DoubleArray(MEMORY) { i ->
            var near = 0.0
            for (k in i - 20..i + 19) near += sum.at(k)
            // What was heard last counts most.
            max(0.0, sum[i] - near / 40) * (0.5 + 0.5 * i / (MEMORY - 1))
        }
        findTempo(pulse)
        val found = if (steady()) follow(pulse) else drums
        beats = (beats.filter { it < start } + found.filter { it >= start }).takeLast(50)
    }

    private fun findTempo(pulse: DoubleArray) {
        val mean = pulse.average()
        for (i in 0 until long.size) { long.re[i] = if (i < MEMORY) pulse[i] - mean else 0.0; long.im[i] = 0.0 }
        long.run()
        for (i in 0 until long.size) { long.re[i] = long.re[i].pow(2) + long.im[i].pow(2); long.im[i] = 0.0 }
        long.run() // the power is symmetric, so forwards and backwards are the same
        val zero = long.re[0]
        if (zero / long.size <= 1e-9) { trust = 0.0; period = 0.0; return }
        val same = DoubleArray(4 * SLOWEST + 3) { long.re[it] / zero * MEMORY / (MEMORY - it) }
        var best = 0
        var most = Double.NEGATIVE_INFINITY
        for (lag in FASTEST..SLOWEST) {
            // A beat also repeats after two and four beats, a random match does not.
            var score = (same[lag] + (-1..1).maxOf { same[2 * lag + it] } + (-2..2).maxOf { same[4 * lag + it] }) / 3
            score *= exp(-0.5 * (log2(lag * STEP / 0.5) / 0.9).pow(2))
            if (period > 0 && abs(lag - period) < 2) score *= 1.2
            if (score > most) { most = score; best = lag }
        }
        trust = (most * 1.6).coerceIn(0.0, 1.0)
        period = (4 * best - 3..min(4 * best + 3, same.size - 1)).maxBy { same[it] } / 4.0
    }

    /** The chain of beats that meets the most drums while its steps stay near the tempo (Ellis, 2007). */
    private fun follow(pulse: DoubleArray): List<Double> {
        val spread = spread(pulse, 0) + 1e-9
        val score = DoubleArray(MEMORY) { pulse[it] / spread }
        val before = IntArray(MEMORY) { -1 }
        val low = round(period * 0.75).toInt()
        val cost = DoubleArray(round(period * 1.35).toInt() - low + 1) { 300 * ln((low + it) / period).pow(2) }
        for (i in low until MEMORY) {
            var most = 0.0
            for (k in 0..min(cost.size - 1, i - low)) {
                val here = score[i - low - k] - cost[k]
                if (here > most) { most = here; before[i] = i - low - k }
            }
            score[i] += most
        }
        var at = (MEMORY - period.toInt() until MEMORY).maxBy { score[it] }
        val chain = mutableListOf<Double>()
        while (at >= 0) {
            if (audible[at]) chain += next - (MEMORY - at) * hop + middle
            at = before[at]
        }
        return chain.reversed()
    }

    private fun spread(row: DoubleArray, from: Int): Double {
        var mean = 0.0
        for (i in from until MEMORY) mean += row[i]
        mean /= MEMORY - from
        var sum = 0.0
        for (i in from until MEMORY) sum += (row[i] - mean).pow(2)
        return sqrt(sum / (MEMORY - from))
    }

    private fun DoubleArray.at(i: Int) = if (i in indices) this[i] else 0.0

    private companion object {
        const val STEP = 0.01 // seconds between two looks at the sound
        const val MEMORY = 800
        const val SLOWEST = 90 // steps per beat
        const val FASTEST = 32
        val BANDS = listOf(30 to 160, 160 to 3000, 5000 to 15000) // Hz
    }
}
