package io.github.zgf43.asciiamp

import kotlin.math.*
import kotlin.random.Random

/** A choir on a fence. Every cat sings its own pitches, and sleeps without them. Knows nothing about Android. */
class Cats(width: Int, height: Int) : Scene(width, height) {
    /** [left] and [top] of the whole cat. */
    private class Cat(val left: Int, val top: Int, val small: Boolean) {
        var mood = 0 // an index of FACES
        var calm = 0f // seconds that it has been too quiet for this mood
        var sung = -9f // when the last note left
        var level = 0f
        var peak = 0.5f // treble is never as loud as bass
    }

    private class Note(var up: Float, val top: Int, val left: Int)

    private val random = Random(5)
    private val stars = BooleanArray(width * height) { random.nextFloat() < 0.014f }
    private val legs = if (height >= 20) 4 else if (height >= 12) 2 else 0
    private val rail = height - 1 - legs
    private val two = height >= 30 && width >= 2 * WIDE // a tall picture has room for a second row, on a wall
    private val wall = rail - 11
    private val cats = row(maxOf(1, (width + 2) / WIDE), rail) +
        if (two) row((width + 2) / WIDE - 1, wall) else emptyList()
    private val roofs = IntArray(width)
    private val notes = mutableListOf<Note>()
    private var side = 1
    private var swing = 0f

    init {
        var x = 0
        while (x < width) {
            val wide = random.nextInt(6, 13)
            val low = random.nextInt(-2, 3)
            for (at in x until min(width, x + wide)) roofs[at] = low
            x += wide
        }
    }

    private fun row(count: Int, rail: Int): List<Cat> {
        val small = height < 12
        val apart = width.toFloat() / maxOf(1, (width + 2) / WIDE)
        val first = (width - apart * count) / 2
        return List(count) { Cat((first + (it + 0.5f) * apart - WIDE / 2f).roundToInt(), rail - if (small) 7 else 9, small) }
    }

    override fun paint(dt: Float) {
        if (beat) side = -side
        swing += ((if (pace > 0.05f) side else 0) - swing) * (1 - exp(-dt / 0.16f))
        for (i in chars.indices) if (stars[i]) chars[i] = '.'
        val highest = cats.minOf { it.top }
        if (highest >= 4 && width >= 40) stamp(1, width - 9, MOON, HIGHLIGHT)
        if (highest >= 4) houses(highest)

        val phase = phase
        val nod = if (if (phase == null || pace < 0.05f) pulse > 0.45f else phase < 0.3f || phase > 0.88f) 1 else 0
        if (two) {
            bricks()
            for (i in cats.indices) if (cats[i].top < rail - 9) cat(i, nod, dt)
            tails(wall, cats.filter { it.top < rail - 9 })
        }
        fence()
        for (i in cats.indices) if (cats[i].top >= rail - 9) cat(i, nod, dt)
        tails(rail, cats.filter { it.top >= rail - 9 })
        sing(dt)
    }

    private fun houses(top: Int) {
        for (x in 0 until width) {
            val roof = top + 1 + roofs[x]
            for (y in roof + 1 until height) set(y, x, ' ', DIM)
            set(roof, x, '_', DIM)
            if (x > 0 && roofs[x] != roofs[x - 1]) {
                val high = min(roofs[x], roofs[x - 1])
                val at = if (roofs[x] == high) x else x - 1 // a wall, from one roof to the next
                for (y in high + 1..max(roofs[x], roofs[x - 1])) set(top + 1 + y, at, '|', DIM)
            }
        }
    }

    private fun bricks() {
        for (y in wall until rail) for (x in 0 until width) {
            val brick = y > wall && (x + (y - wall) % 2 * 4) % 8 == 0
            if (y == wall) set(y, x, '=', 5) else set(y, x, if (brick) '|' else if ((y - wall) % 2 == 0) '_' else ' ', DIM)
        }
    }

    private fun fence() {
        for (y in rail until height) for (x in 0 until width)
            if (y == rail) set(y, x, '=', 6) else set(y, x, if (x % 5 == 2) '|' else ' ', DIM)
    }

    private fun tails(rail: Int, cats: List<Cat>) {
        val way = swing.roundToInt() + 1
        for (cat in cats) for (y in 0 until min(3, if (rail == wall && two) 3 else legs)) {
            for (x in cat.left + 10 until cat.left + 15) set(rail + 1 + y, x, ' ', DIM) // room for the tail
            stamp(rail + 1 + y, cat.left + 12 + HANGS[way][y], listOf(TAILS[way][y]), 9)
        }
    }

    /** Louder wakes a cat at once. It calms down slowly, and one after the other. */
    private fun feel(cat: Cat, which: Int, level: Float, dt: Float) {
        if (cat.mood < 3 && level > LOUD[cat.mood]) { cat.mood++; cat.calm = 0f }
        else if (cat.mood > 0 && level < LOUD[cat.mood - 1] - 0.04f) {
            cat.calm += dt
            if (cat.calm > if (cat.mood > 1) 0.2f else 0.6f + 0.25f * which) { cat.mood--; cat.calm = 0f }
        } else cat.calm = 0f
    }

    private fun cat(which: Int, nods: Int, dt: Float) {
        val cat = cats[which]
        val from = which * BANDS / cats.size
        val heard = (from until maxOf(from + 1, (which + 1) * BANDS / cats.size)).maxOf { levels[it] }
        cat.level += (heard - cat.level) * (1 - exp(-dt / 0.2f))
        cat.peak = maxOf(cat.level, 0.5f + (cat.peak - 0.5f) * exp(-dt * pace / 20))
        val level = cat.level / cat.peak
        feel(cat, which, level, dt)

        val color = 4 + (7 * level).roundToInt() // not up to the last ones, often an angry red
        val shade = maxOf(1, color - 3)
        val coat = COATS[which % COATS.size]
        val nod = if (cat.mood == 0) 1 else nods // asleep, the head hangs
        val high = if (cat.small) 3 else 5
        stamp(cat.top + high + 1, cat.left, BODY, color)
        stamp(cat.top + high + 1, cat.left, coat.drop(6), shade)
        val top = cat.top + nod
        val chin = top + high
        stamp(top, cat.left, if (cat.small) EARS + HEAD.drop(3) else HEAD, color)
        if (!cat.small) stamp(top + 1, cat.left, coat.subList(1, 3), shade)
        stamp(chin, cat.left + 6, listOf(if (which % 2 == 1) ">o<" else "(*)"), STEPS) // a bow or a bell
        val now = time + 2.3f * which
        if (cat.mood > 0 && now % 7 < 0.3f) set(top, cat.left + 3, '|', color) // an ear twitches
        val face = FACES[cat.mood]
        val eye = if (now % 4.3f < 0.13f) '-' else face[0]
        val glance = if (cat.mood == 1 && now % 11 < 1.5f) 1 else 0
        val paint = if (cat.mood > 0) HIGHLIGHT else color
        for (x in intArrayOf(5, 9)) set(chin - 2, cat.left + x + glance, eye, paint)
        set(chin - 1, cat.left + 7, face[1], paint)
        if (cat.mood > 1) stamp(chin - 1, cat.left + 4, listOf("\"     \""), STEPS) // rosy cheeks

        if (cat.mood == 0) for (step in 0 until 3) {
            val age = (time * 0.22f + which * 0.37f + step / 3f) % 1
            set(cat.top - 1 - age * min(4, cat.top - 1), cat.left + 3 + 1.4f * sin(age * 6), 'z', DIM)
        } else if (cat.mood > 1 && time - cat.sung > 3.4f - 0.7f * cat.mood) {
            cat.sung = time
            notes += Note(0f, cats.minOf { it.top }, cat.left + 9) // above everyone, not across the faces of the second row
        }
    }

    private fun sing(dt: Float) {
        for (note in notes) note.up += dt * pace * 2.2f
        notes.removeAll { it.up >= min(9, it.top + 1) }
        for (note in notes) {
            val color = STEPS - 2 - note.up.roundToInt() // they fade away
            stamp((note.top - 2 - note.up).roundToInt(), (note.left + 1.5f * sin(note.up * 0.7f)).roundToInt(), NOTE, color)
        }
    }

    private companion object {
        const val WIDE = 15

        // Large round heads with small faces, set low, on small bodies: that makes them cute.
        val HEAD = listOf(
            "   /\\     /\\   ",
            "  /``\\___/``\\  ",
            " (```````````) ",
            " (```````````) ",
            " (=`````````=) ",
            "  '-._____.-'  ",
        )
        val EARS = listOf("   /\\_____/\\   ") // where there is no room for the first three rows
        val BODY = listOf(
            "   /```````\\   ",
            "  (`````````)  ",
            "  (_(\")_(\")_)  ",
        )

        // What they wear, on the same rows: head and body, 9 in all.
        val COATS = listOf(
            listOf("", "   ::     ::   ", "  ::       ::  ", "", "", "", "", "   ::     ::   ", ""),
            listOf("", "", "      |||      ", "", "", "", "", "   ==     ==   ", ""),
            List(9) { "" },
            listOf("", "          ##   ", "         ###   ", "", "", "", "    ##         ", "   ###         ", ""),
            listOf("", "   %%     %%   ", "  %%%%%%%%%%%  ", "", "", "", "    %%   %%    ", "   %%%% %%%%   ", ""),
        )
        val FACES = listOf("-w", "ow", "^w", "^O") // eyes and mouth: asleep, listening, humming, singing
        val LOUD = floatArrayOf(0.3f, 0.78f, 0.94f) // what it takes for the next one, of the loudest it has been
        val TAILS = listOf(listOf("/", "(", "~'"), listOf(")", "(", "'~"), listOf("\\", ")", "'~")) // to the left, down, right
        val HANGS = listOf(listOf(0, -1, -2), listOf(0, -1, 0), listOf(0, 1, 1))
        val NOTE = listOf("|\\", "o'")
        val MOON = listOf("  _..", ".' .'", "|  | ", "'. '.", "  '``")
    }
}
