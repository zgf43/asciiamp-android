package io.github.zgf43.asciiamp

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

fun testSong(): FloatArray {
    val wav = object {}.javaClass.getResource("/song.wav")!!.readBytes()
    val shorts = ByteBuffer.wrap(wav, 44, wav.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
    return FloatArray(shorts.remaining()) { shorts[it] / 32768f }
}

class SceneTest {
    private fun text(scene: Lofi) = scene.chars.concatToString().chunked(scene.width).joinToString("\n")

    @Test fun aToneLightsUpItsOwnBand() {
        val spectrum = Spectrum(44100, 24)
        val tone = FloatArray(Spectrum.SIZE) { (0.5 * sin(2 * PI * 440 * it / 44100)).toFloat() }
        repeat(10) { spectrum.update(tone, 1 / 30f) }
        val loudest = spectrum.levels.indices.maxBy { spectrum.levels[it] }
        assertEquals(9, loudest) // 24 bands from 40 to 16000 Hz
        assertTrue(spectrum.levels[loudest] > 0.8f)
    }

    @Test fun sheNodsOnTheBeatAndRestsInSilence() {
        val song = testSong()
        val spectrum = Spectrum(44100, Lofi.BANDS)
        val scene = Lofi(44, 40)
        val sound = FloatArray(Spectrum.SIZE)
        fun step(frame: Int, loud: Boolean) {
            val at = frame * 1470
            for (i in sound.indices) sound[i] = if (loud) song[(at + i - 2048).mod(song.size)] else 0f
            spectrum.update(sound, 1 / 30f)
            scene.draw(spectrum.levels, false, at / 44100f / 0.5f % 1, 1 / 30f)
        }
        fun head() = text(scene).lines().indexOfFirst { "=========" in it && "===========" !in it }
        val heads = (0 until 150).associateWith { step(it, true); head() }
        val onBeat = heads.filterKeys { it > 60 && it % 15 == 0 }.values.toSet()
        val between = heads.filterKeys { it > 60 && it % 15 == 8 }.values.toSet()
        assertEquals(1, onBeat.size)
        assertEquals(setOf(onBeat.first() - 1), between)

        repeat(150) { step(it, false) }
        val still = text(scene)
        repeat(30) { step(it, false); assertEquals(still, text(scene)) }
    }

    @Test fun everySizeFits() {
        for ((w, h) in listOf(1 to 1, 44 to 26, 44 to 60, 130 to 26, 7 to 3)) {
            val scene = Lofi(w, h)
            repeat(20) { scene.draw(FloatArray(Lofi.BANDS) { 1f }, it % 9 == 0, null, 0.05f) }
            assertTrue(scene.chars.all { it in ' '..'~' } && scene.colors.all { it in 0..17 })
        }
    }
}
