package io.github.zgf43.asciiamp

import org.junit.Assert.assertEquals
import org.junit.Test

class RhythmTest {
    /** beats.txt is what the desktop player hears in the same song. */
    @Test fun hearsTheSameBeatsAsTheDesktopPlayer() {
        val song = testSong()
        val rhythm = Rhythm().apply { lead = 3 }
        val sound = FloatArray(44100 / 5)
        javaClass.getResource("/beats.txt")!!.readText().trim().lines().forEachIndexed { i, line ->
            val (beat, period, trust, phase) = line.split(" ").map { it.toDouble() }
            val end = (i + 1) * 44100 / 30
            for (k in sound.indices) sound[k] = song.getOrElse(end - sound.size + k) { 0f }
            assertEquals("beat in frame $i", beat == 1.0, rhythm.update(sound, 44100, 1 / 30.0))
            assertEquals("period in frame $i", period, rhythm.period, 1e-3)
            assertEquals("trust in frame $i", trust, rhythm.trust, 1e-3)
            assertEquals("phase in frame $i", phase, rhythm.phase?.toDouble() ?: -1.0, 1e-3)
        }
    }
}
