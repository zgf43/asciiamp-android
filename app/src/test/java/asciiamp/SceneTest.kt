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
    private fun text(scene: Scene) = scene.chars.concatToString().chunked(scene.width).joinToString("\n")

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
        val spectrum = Spectrum(44100, Scene.BANDS)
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

    @Test fun catsSingWhenItIsLoudAndSleepWhenItIsQuiet() {
        for ((height, heads) in listOf(40 to 5, 26 to 3)) {
            val scene = Cats(44, height)
            fun faces(eyes: String) = text(scene).lines().sumOf { line -> Regex(Regex.escape(eyes)).findAll(line).count() }
            repeat(60) { scene.draw(FloatArray(Scene.BANDS) { 0.9f }, it % 15 == 0, it % 15 / 15f, 1 / 30f) }
            assertEquals(text(scene), heads, faces("O") + faces("w"))
            assertTrue(text(scene), "|\\" in text(scene)) // notes
            repeat(150) { scene.draw(FloatArray(Scene.BANDS), false, null, 1 / 30f) }
            assertEquals(text(scene), heads, faces("-   -"))
            assertTrue(text(scene), "z" in text(scene))
        }
    }

    /** The desktop player gives the same number for this song. */
    @Test fun measuresLoudnessLikeTheDesktopPlayer() {
        val song = testSong()
        val one = Meter(44100, 1).apply { song.forEach(::add) }.lufs()!!
        assertEquals(-19.97f, one, 0.1f)
        val both = Meter(44100, 2).apply { song.forEach { add(it); add(it) } }.lufs()!!
        assertEquals(one, both, 1e-3f) // one channel plays on both sides
        assertEquals(one - 6.02f, Meter(44100, 1).apply { song.forEach { add(it / 2) } }.lufs()!!, 0.05f)
        // What the standard says for a full tone on one side.
        val tone = Meter(48000, 2).apply { repeat(48000 * 3) { add(sin(2 * PI * 997 * it / 48000).toFloat()); add(0f) } }.lufs()!!
        assertEquals(-3.01f, tone, 0.05f)
        assertNull(Meter(44100, 2).apply { repeat(200_000) { add(0f) } }.lufs())
        assertEquals(0.5f, Leveler.gainFor(-7.98f), 0.01f)
        assertEquals(1f, Leveler.gainFor(-30f)) // it cannot get louder than it is
    }

    @Test fun everySizeFits() {
        for ((name, make) in SCENES) for ((w, h) in listOf(1 to 1, 44 to 26, 44 to 60, 130 to 26, 7 to 3, 3 to 50)) {
            val scene = make(w, h)
            for (level in listOf(1f, 0f)) repeat(60) {
                scene.draw(FloatArray(Scene.BANDS) { level }, it % 9 == 0, null, 0.05f)
                assertTrue("$name $w x $h", scene.chars.all { it in ' '..'~' } && scene.colors.all { it in 0..17 })
            }
        }
    }

    /** Nothing may flash: the picture as a whole hardly gets brighter or darker from one frame to the next. */
    @Test fun movesWithTheMusicButStaysCalm() {
        val song = testSong()
        val sound = FloatArray(Spectrum.SIZE)
        for ((name, make) in SCENES) {
            val spectrum = Spectrum(44100, Scene.BANDS)
            val scene = make(44, 40)
            val pictures = mutableSetOf<String>()
            var before = 0f
            var jump = 0f
            for (frame in 0 until 450) {
                for (i in sound.indices) sound[i] = song[(frame * 1470 + i - 2048).mod(song.size)]
                spectrum.update(sound, 1 / 30f)
                scene.draw(spectrum.levels, frame % 15 == 0, frame % 15 / 15f, 1 / 30f)
                pictures += text(scene)
                val full = scene.chars.count { it != ' ' } / 1760f
                if (frame > 60) jump = maxOf(jump, kotlin.math.abs(full - before))
                before = full
            }
            println("$name: ${pictures.size} pictures, biggest change $jump")
            assertTrue("$name stands still", pictures.size > 100)
            assertTrue("$name jumps by $jump", jump < 0.12f)
            // And it comes to rest when the music stops, so that it needs no battery.
            repeat(200) { spectrum.update(FloatArray(Spectrum.SIZE), 1 / 30f); scene.draw(spectrum.levels, false, null, 1 / 30f) }
            val still = text(scene)
            repeat(10) { spectrum.update(FloatArray(Spectrum.SIZE), 1 / 30f); scene.draw(spectrum.levels, false, null, 1 / 30f) }
            assertEquals(name, still, text(scene))
        }
    }
}
