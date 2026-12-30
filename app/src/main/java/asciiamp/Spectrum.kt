package io.github.zgf43.asciiamp

import kotlin.math.*

/** Loudness of log-spaced pitches, 0..1. The same as Spectrum in the desktop player. */
class Spectrum(private val rate: Int, private val bands: Int) {
    val levels = FloatArray(bands)
    private var loudest = -20.0
    private val window = DoubleArray(SIZE) { 0.5 - 0.5 * cos(2 * PI * it / (SIZE - 1)) }
    private val scale = 2 / window.sum()
    private val edges = DoubleArray(bands + 1) { 40 * (min(16000.0, rate * 0.475) / 40).pow(it.toDouble() / bands) }
    private val fft = Fft(SIZE)

    /** [samples] are centred on what is heard now. */
    fun update(samples: FloatArray, dt: Float) {
        for (i in 0 until SIZE) { fft.re[i] = samples[i] * window[i]; fft.im[i] = 0.0 }
        fft.run()
        val db = DoubleArray(bands) { band ->
            val centre = sqrt(edges[band] * edges[band + 1])
            // Bass bands can be narrower than one step; those read between two steps.
            val at = centre * SIZE / rate
            val low = at.toInt()
            var most = size(low) + (size(low + 1) - size(low)) * (at - low)
            val from = ceil(edges[band] * SIZE / rate).toInt()
            val to = ceil(edges[band + 1] * SIZE / rate).toInt()
            for (bin in from until to) most = max(most, size(bin))
            20 * log10(most + 1e-9) + 3 * log2(centre / 1000)
        }
        val top = db.max()
        loudest = if (top > loudest) loudest + (top - loudest) * (1 - exp(-dt / 0.05))
        else max(-42.0, max(top, loudest - 3 * dt))
        for (band in 0 until bands) {
            val target = ((db[band] - loudest - 2) / 42 + 1).coerceIn(0.0, 1.0).toFloat()
            val now = levels[band]
            levels[band] = if (target > now) now + (target - now) * (1 - exp(-dt / 0.02f))
            else max(target, now - dt * (0.35f + 2.2f * now))
        }
    }

    private fun size(bin: Int) = hypot(fft.re[bin], fft.im[bin]) * scale

    companion object {
        const val SIZE = 4096
    }
}
