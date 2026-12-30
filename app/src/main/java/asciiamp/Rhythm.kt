package io.github.zgf43.asciiamp

import kotlin.math.*

/**
 * Finds the beat. The same as rhythm.py in the desktop player (which explains the why),
 * without the hits between the beats: no scene here shows those.
 */
class Rhythm {
    /** Show a beat this many steps before it is due. */
    var lead = 0
    var period = 0.0 // steps per beat, 0 while unknown
        private set
    var trust = 0.0 // 0..1: how regular the music is
        private set

    private var left = 0.0
    private var now = 0
    private var loudest = 1e-3
    private var older = DoubleArray(0) // the last two spectra
    private var old = DoubleArray(0)
    private var rate = 0
    private var size = 0
    private var hop = 0.0
    private var window = DoubleArray(0)
    private var bins = emptyList<IntRange>()
    private lateinit var fft: Fft
    private val long = Fft(2048)
    private val rises = Array(BANDS.size) { DoubleArray(MEMORY) } // newest last
    private val starts = DoubleArray(MEMORY)
    private var pulse = DoubleArray(MEMORY)
    private val last = IntArray(2) { -1000 }
    private var lastBeat = -1000
    private var next = 0.0

    /** How far it is from one beat (0) to the next (1). Null without a steady beat. */
    val phase: Float?
        get() = if (trust <= 0.3 || period == 0.0) null
        else (1 - ((next - now - lead) / period).mod(1.0)).toFloat()

    private fun prepare(rate: Int) {
        this.rate = rate
        old = DoubleArray(0)
        size = 1 shl round(log2(rate * 0.023)).toInt()
        hop = rate * STEP
        window = DoubleArray(size) { 0.5 - 0.5 * cos(2 * PI * it / (size - 1)) }
        fft = Fft(size)
        fun bin(hz: Int) = ceil(hz.toDouble() * size / rate).toInt()
        bins = BANDS.map { (low, high) -> max(1, bin(low))..min(size / 2, bin(high)) }
    }

    /** Whether a beat came in the last [dt] seconds. [samples] end at this moment. */
    fun update(samples: FloatArray, rate: Int, dt: Double): Boolean {
        if (rate != this.rate) prepare(rate)
        left += dt / STEP
        val whole = left.toInt()
        left -= whole
        var beat = false
        for (back in min(whole, ((samples.size - size) / hop).toInt() + 1) - 1 downTo 0) {
            val start = max(0, samples.size - round((back + left) * hop).toInt() - size)
            var most = 0f
            for (i in 0 until size) {
                most = max(most, abs(samples[start + i]))
                fft.re[i] = samples[start + i] * window[i]
                fft.im[i] = 0.0
            }
            fft.run()
            if (step(most > 1e-3)) beat = true
        }
        return beat
    }

    private fun step(audible: Boolean): Boolean {
        now++
        val scale = 2 / window.sum()
        val level = DoubleArray(size / 2 + 1) { hypot(fft.re[it], fft.im[it]) * scale }
        loudest = max(max(1e-3, level.max()), loudest * 0.998)
        for (i in level.indices) level[i] = ln(1 + 60 * level[i] / loudest)
        if (old.isEmpty()) { old = level; older = level }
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
        starts.copyInto(starts, 0, 1)
        starts[MEMORY - 1] = 0.0
        if (now % 20 == 0) findTempo()
        if (!audible) { skipBeats(); return false }
        return hit()
    }

    private fun findTempo() {
        var sum = DoubleArray(MEMORY)
        for ((band, weight) in doubleArrayOf(1.0, 0.8, 0.4).withIndex()) {
            val row = rises[band]
            val spread = spread(row, 0) + 0.02
            for (i in sum.indices) sum[i] += weight * row[i] / spread
        }
        sum = DoubleArray(MEMORY) { 0.25 * sum.at(it - 1) + 0.5 * sum[it] + 0.25 * sum.at(it + 1) }
        val flat = DoubleArray(MEMORY) { i ->
            var near = 0.0
            for (k in i - 20..i + 19) near += sum.at(k)
            max(0.0, sum[i] - near / 40) * recent(i)
        }
        val top = flat.max() + 1e-9
        pulse = DoubleArray(MEMORY) { i ->
            fun begin(k: Int) = if (k in 0 until MEMORY) starts[k] * recent(k) else 0.0
            0.4 * (begin(i - 2) + begin(i + 2)) + 0.8 * (begin(i - 1) + begin(i + 1)) + begin(i) + 2 * flat[i] / top
        }
        val mean = flat.average()
        for (i in 0 until long.size) { long.re[i] = if (i < MEMORY) flat[i] - mean else 0.0; long.im[i] = 0.0 }
        long.run()
        for (i in 0 until long.size) { long.re[i] = long.re[i].pow(2) + long.im[i].pow(2); long.im[i] = 0.0 }
        long.run() // the power is symmetric, so forwards and backwards are the same
        val zero = long.re[0]
        if (zero / long.size <= 1e-9) { trust = 0.0; period = 0.0; return }
        val same = DoubleArray(4 * SLOWEST + 3) { long.re[it] / zero * MEMORY / (MEMORY - it) }
        var best = 0
        var most = Double.NEGATIVE_INFINITY
        for (lag in FASTEST..SLOWEST) {
            var score = (same[lag] + (-1..1).maxOf { same[2 * lag + it] } + (-2..2).maxOf { same[4 * lag + it] }) / 3
            score *= exp(-0.5 * (log2(lag * STEP / 0.5) / 0.9).pow(2))
            if (period > 0 && abs(lag - period) < 2) score *= 1.2
            if (score > most) { most = score; best = lag }
        }
        trust = (most * 1.6).coerceIn(0.0, 1.0)
        period = (4 * best - 3..min(4 * best + 3, same.size - 1)).maxBy { same[it] } / 4.0
        findBeat()
    }

    private fun findBeat() {
        val count = min(12, floor(MEMORY / period).toInt() - 1)
        var shift = 0.0
        var best = 0.0
        var most = Double.NEGATIVE_INFINITY
        while (shift < period) {
            var score = 0.0
            var weight = 1.0
            for (k in 0 until count) {
                val at = max(0.0, MEMORY - 1 - shift - k * period)
                val low = at.toInt()
                score += weight * (pulse[low] + (pulse.at(low + 1) - pulse[low]) * (at - low))
                weight *= 0.9
            }
            if (score > most) { most = score; best = shift }
            shift += 0.5
        }
        var due = now - best + period
        if (due < next - period / 2 && due <= now) due += period
        next = due
        if (next - lastBeat < 0.5 * period) next += period
    }

    private fun skipBeats() { while (period > 0 && next <= now) next += period }

    private fun hit(): Boolean {
        val struck = DoubleArray(2) // low and mid
        for (band in 0..1) {
            val row = rises[band]
            var usual = 0.0
            for (i in MEMORY - 150 until MEMORY) usual += row[i] / 150
            val limit = max(0.10, usual + 2 * spread(row, MEMORY - 150))
            val rise = row[MEMORY - 1]
            if (rise > limit && now - last[band] > 16) {
                struck[band] = (0.35 + 0.35 * (rise / limit - 1)).coerceIn(0.0, 1.0)
                last[band] = now
            }
        }
        starts[MEMORY - 1] = struck[0] + 0.8 * struck[1]
        val drum = struck.max() > 0
        if (trust > 0.3 && period > 0) {
            val away = next - now - lead
            if (away > 0 && !(drum && away <= 0.15 * period)) return false
            next += period
            skipBeats()
        } else if (!drum) return false
        lastBeat = now
        return true
    }

    private fun recent(i: Int) = 0.5 + 0.5 * i / (MEMORY - 1)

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
