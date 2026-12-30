package io.github.zgf43.asciiamp

import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class RhythmTest {
    private val rate = 44100

    /** Plays [song] at 30 frames a second, with [ahead] seconds known early. Gives the seconds of the beats. */
    private fun beats(song: FloatArray, ahead: Double, starts: List<Long> = listOf(0), each: (Double, Rhythm) -> Unit = { _, _ -> }): List<Double> {
        val rhythm = Rhythm(rate) { piece, start -> for (i in piece.indices) piece[i] = song.getOrElse(start.toInt() + i) { 0f } }
        return (0 until song.size * 30L / rate).filter {
            val at = it * rate / 30
            val end = minOf(song.size.toLong(), at + (ahead * rate).toLong())
            rhythm.update(at.toDouble(), starts.last { from -> from <= end }, end).also { _ -> each(at / rate.toDouble(), rhythm) }
        }.map { it / 30.0 }
    }

    private fun assertOnTheBeat(beats: List<Double>, from: Double, to: Double, period: Double) {
        val some = beats.filter { it in from..to }
        assertEquals("$some", (to - from) / period, some.size.toDouble(), 1.0)
        // The test counts a frame from when it appears; it is meant to be seen half a frame later.
        for (beat in some) assertTrue("$beat is off", abs(beat - (beat / period).roundToInt() * period - 1 / 60.0) < 0.03)
    }

    /** The test song has a beat every half second. */
    @Test fun showsBeatsWhenTheyAreHeard() {
        for (ahead in listOf(0.2, 0.5, 1.0)) {
            val phases = mutableMapOf<Double, Float?>()
            val beats = beats(testSong(), ahead) { at, rhythm -> phases[at] = rhythm.phase }
            assertOnTheBeat(beats, 3.0, 28.0, 0.5)
            for ((at, phase) in phases) if (at in 5.0..25.0) {
                val off = abs(phase!! - at / 0.5 % 1)
                assertTrue("phase at $at", minOf(off, 1 - off) < 0.08)
            }
        }
    }

    @Test fun followsTheNextSongQuickly() {
        val song = testSong().copyOf(12 * rate)
        val slow = FloatArray(12 * rate * 5 / 4) { song[it * 4 / 5] } // the same with a beat every 0.625 s
        val beats = beats(song + slow, 0.5, listOf(0L, song.size.toLong()))
        assertOnTheBeat(beats, 5.0, 11.9, 0.5) // to the end, although the next one is known already
        assertOnTheBeat(beats.map { it - 12 }, 3.0, 14.0, 0.625)
    }

    @Test fun showsNoBeatsInSilence() {
        val song = testSong().copyOf(10 * rate)
        assertTrue(beats(song + FloatArray(6 * rate), 0.5).none { it > 10.2 })
        assertEquals(emptyList<Double>(), beats(FloatArray(5 * rate), 0.5))
    }
}
