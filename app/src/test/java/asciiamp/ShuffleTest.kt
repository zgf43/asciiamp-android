package io.github.zgf43.asciiamp

import org.junit.Assert.assertEquals
import org.junit.Test

class ShuffleTest {
    /** shuffles.txt holds 400 orders that the desktop player made with the same dice. */
    @Test fun mixesLikeTheDesktopPlayer() {
        val cases = javaClass.getResource("/shuffles.txt")!!.readText().trim().lines()
        assertEquals(400, cases.size)
        for (case in cases) {
            val (seed, titles, artists, tracks, heard) = case.split("|")
            var dice = seed.toLong()
            val shuffle = Shuffle(titles.split(","), artists.split(",")) {
                dice = (dice * 1103515245 + 12345) % (1L shl 31)
                dice / (1L shl 31).toDouble()
            }
            fun numbers(text: String) = text.split(",").map { it.toInt() }
            assertEquals("case $seed", numbers(case.substringAfterLast("|")), shuffle.mix(numbers(tracks), numbers(heard)))
        }
    }
}
