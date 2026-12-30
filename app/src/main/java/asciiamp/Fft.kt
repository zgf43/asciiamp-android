package io.github.zgf43.asciiamp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Fourier transform in place; [size] is a power of two. */
class Fft(val size: Int) {
    val re = DoubleArray(size)
    val im = DoubleArray(size)
    private val cosine = DoubleArray(size / 2) { cos(-2 * PI * it / size) }
    private val sine = DoubleArray(size / 2) { sin(-2 * PI * it / size) }

    fun run() {
        var j = 0
        for (i in 1 until size) {
            var bit = size shr 1
            while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
            j = j xor bit
            if (i < j) {
                re[i] = re[j].also { re[j] = re[i] }
                im[i] = im[j].also { im[j] = im[i] }
            }
        }
        var length = 2
        while (length <= size) {
            val half = length / 2
            val skip = size / length
            for (start in 0 until size step length) for (k in 0 until half) {
                val a = start + k
                val b = a + half
                val c = cosine[k * skip]
                val s = sine[k * skip]
                val x = re[b] * c - im[b] * s
                val y = re[b] * s + im[b] * c
                re[b] = re[a] - x; im[b] = im[a] - y
                re[a] += x; im[a] += y
            }
            length *= 2
        }
    }
}
