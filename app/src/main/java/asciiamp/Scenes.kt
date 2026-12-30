package io.github.zgf43.asciiamp

import kotlin.math.*
import kotlin.random.Random

/** A cherry tree in bloom at night. Every beat shakes some petals loose. */
class Sakura(width: Int, height: Int) : Scene(width, height) {
    private class Petal(var y: Float, var x: Float, var flutter: Float)

    private val random = Random(4)
    private val petals = ArrayDeque<Petal>()
    private val stars = BooleanArray(width * height) { random.nextFloat() < 0.012f }
    private val grain = FloatArray(width * height) { random.nextFloat() }
    private val bloom = BooleanArray(width * height)
    private val dark = FloatArray(width * height)
    private val ground = IntArray(width) { (height - 1.5f - height * 0.045f * (1 + sin(it.toFloat() / width * 5.5f + 3.6f))).roundToInt() }
    private val size = max(1f, min(height * 0.3f, width / 9f))
    private val tall = size * (height * 0.21f / size).coerceIn(1f, 1.8f) // on a tall screen the tree is taller
    private val root = 0.70f * width
    private val middle = min(root - 0.6f * size, width - 4.1f * size)
    private val top = 0.40f * height
    private val twigs = mutableListOf<Int>()

    init {
        for (y in 0 until height) for (x in 0 until width) {
            var far = Float.MAX_VALUE
            var lower = 0f
            for ((bx, by, share) in BLOBS) {
                val down = (y - top) * 1.15f / tall - by
                val d = hypot((x - middle) / 2.1f / size - bx, down) / share
                if (d < far) { far = d; lower = down / share }
            }
            val at = y * width + x
            bloom[at] = far + random.nextFloat() * 0.32f - 0.16f < 1
            // Every cloud of blossoms is lit by the moon from above, on the left.
            dark[at] = 0.34f * (lower + 0.25f * (x - middle) / (4 * size)).coerceIn(-1f, 1f)
            if (bloom[at] && y > top - 0.2f * tall) twigs += at
        }
    }

    override fun paint(dt: Float) {
        if (beat && twigs.isNotEmpty()) repeat((5 + 6 * pace).toInt()) {
            val at = twigs.random(random)
            petals += Petal((at / width).toFloat(), (at % width).toFloat(), random.nextFloat() * 6.28f)
            if (petals.size > 160) petals.removeFirst()
        }
        for (at in chars.indices) if (stars[at]) chars[at] = '.'
        val moon = max(0.6f, min(height * 0.15f, width / 14f))
        for (y in 0 until height) for (x in 0 until width) {
            val far = hypot((x - 0.2f * width) / 2.1f, y - 0.11f * height) / moon
            if (far < 1) set(y, x, if (far < 0.72f) ':' else 'o', if (far < 0.72f) STEPS / 2 else HIGHLIGHT)
        }
        for (x in 0 until width) {
            for (y in max(0, ground[x]) until height) set(y, x, ' ', DIM)
            set(ground[x], x, if (x % 7 == 3) ',' else '_', 2)
        }
        if (height >= 24 && width >= 40) {
            val floor = (5 until 20).minOf { ground[it] }
            stamp(floor - GATE.size + 1, 1, GATE, STEPS - 1)
        }
        val base = ground[min(width - 1, root.toInt())]
        for (y in top.toInt()..base) {
            val share = ((y - top) / max(1f, base - top)).coerceIn(0f, 1f)
            val center = middle + (root - middle) * share.pow(0.6f)
            val half = size * (0.16f + 0.22f * share.pow(3))
            val left = (center - half).roundToInt()
            val wide = max(1, (2 * half).roundToInt())
            for (i in 0 until wide) set(y, left + i, if (i == wide - 1) ')' else if (i == 0) '(' else if (i % 2 == 1) '|' else ':', 5)
        }
        for (at in chars.indices) if (bloom[at]) {
            // Low sounds light up the lower branches, high ones the top.
            val up = ((top + tall - at / width) / (2.1f * tall)).coerceIn(0f, 0.999f)
            val light = (0.42f + 0.42f * glow[(up * BANDS).toInt()] + 0.05f * pulse + 0.3f * (grain[at] - 0.5f) - dark[at]).coerceIn(0f, 0.999f)
            chars[at] = shade(".:*o%&@", light)
            colors[at] = (if (light > 0.9f) HIGHLIGHT else 10 + (light * 1.1f).coerceAtMost(1f) * (STEPS - 10)).toInt().toByte()
        }
        val gust = 0.6f + 1.4f * pulse // every beat is a breath of wind
        for (petal in petals) {
            val landed = petal.y >= ground[petal.x.toInt().coerceIn(0, width - 1)]
            if (!landed) {
                petal.y += dt * pace * gust * height * (0.10f + 0.03f * sin(petal.flutter))
                petal.x -= dt * pace * gust * width * (0.055f + 0.05f * sin(time * 1.3f + petal.flutter).pow(2))
                petal.flutter += dt * pace * 3
            }
            val turn = (petal.flutter * 0.8f).toInt() % 3
            set(min(petal.y, height - 1f), petal.x, if (landed) '.' else "*',"[turn], if (landed) 11 else STEPS - turn)
        }
    }

    private companion object {
        val BLOBS = listOf(Triple(0f, 0f, 1f), Triple(-1f, 0.25f, 0.65f), Triple(1f, 0.2f, 0.7f), Triple(-0.4f, -0.45f, 0.65f),
            Triple(0.5f, -0.45f, 0.7f), Triple(-1.65f, 0.6f, 0.42f), Triple(1.6f, 0.6f, 0.45f))
        val GATE = listOf(".___________________.", "'==================='", "    ||`````|`````||  ", "  ==++=====+=====++==") +
            List(5) { "    ||           ||  " }
    }
}

/** Paper lanterns rise over a lake. A new one leaves on every beat. */
class Lanterns(width: Int, height: Int) : Scene(width, height) {
    private class Lantern(val across: Float, var up: Float, val kind: Int, val band: Int)

    private val sky = mutableListOf(Lantern(0.12f, 0.5f, 1, 3), Lantern(0.3f, 0.85f, 0, 9), Lantern(0.52f, 0.68f, 0, 15),
        Lantern(0.7f, 0.4f, 0, 6), Lantern(0.86f, 0.75f, 1, 12), Lantern(0.42f, 0.2f, 0, 20))
    private var count = 0
    private val shore = max(1, (height * 0.76f).roundToInt())
    private val stars = Random(8).let { random -> BooleanArray(width * height) { random.nextFloat() < 0.02f } }
    private val high = min(height * 0.52f, width * 0.36f)
    private val slope = FloatArray(width) { x ->
        val away = max(0f, abs(x - 0.58f * width) - 0.035f * width) / width
        shore - (exp(-away * 6.5f) - exp(-0.58f * 6.5f)) * high
    }

    override fun paint(dt: Float) {
        if (beat) {
            count++
            sky += Lantern(0.04f + 0.92f * (count * 0.618f) % 0.92f, 0f, intArrayOf(2, 0, 1, 0, 1)[count % 5], count * 7 % BANDS)
        }
        // Large ones are nearer, so they seem faster.
        for (one in sky) one.up += dt * pace * (0.6f + 1.4f * pulse) * (0.075f + 0.03f * one.kind)
        sky.removeAll { it.up > 1.35f }
        while (sky.size > 28) sky.removeAt(0)

        for (at in 0 until shore * width) if (stars[at]) chars[at] = '.'
        for (x in 0 until width) {
            val top = slope[x].roundToInt()
            val snow = shore - high * (0.64f + 0.07f * abs(x % 6 - 3) / 3)
            for (y in top + 1 until shore) if (y < snow) set(y, x, if ((x + y) % 3 != 0) ':' else '\'', HIGHLIGHT) else set(y, x, ' ', DIM)
            val tilt = (slope[min(width - 1, x + 1)] - slope[max(0, x - 1)]) / 2
            set(top, x, if (tilt < -0.3f) '/' else if (tilt > 0.3f) '\\' else '_', if (top < snow) HIGHLIGHT else 4)
            // The lake: ripples that drift.
            for (y in shore until height) {
                val wave = sin(x * 0.55f + y * 2.1f + time * 1.6f) + sin(x * 0.23f - y - time)
                set(y, x, if (wave > 0.9f) '~' else if (wave > 0.2f) '-' else ' ', 2)
            }
            set(shore, x, if (x % 9 == 4) '.' else '_', 4)
        }
        val arts = if (height < 16 || width < 30) listOf(SMALL, SMALL, MIDDLE) else listOf(SMALL, MIDDLE, LARGE)
        for (one in sky.sortedBy { it.kind }) {
            val art = arts[one.kind]
            val level = glow[one.band]
            val flare = pulse * max(0f, 1 - 5 * one.up) // only those that just left
            val sway = sin(time * 0.9f + one.across * 40) * (0.6f + 0.5f * one.kind)
            val left = (one.across * (width - 1) + sway - art[0].length / 2f).roundToInt()
            val row = (shore - 1 - one.up * shore).roundToInt() - art.size + 1
            val warm = 9 + (6 * min(1f, 0.25f + 0.6f * level + 0.5f * flare)).roundToInt()
            val shine = if (level + flare > 0.75f) '%' else if (level > 0.25f) ':' else '.'
            stamp(row, left, art.map { it.replace('`', shine) }, warm)
            val flame = left + art.last().indexOf('*')
            set(row + art.size - 1, flame, '*', HIGHLIGHT)
            // Its light on the water, longer the lower it hangs.
            for (step in 0 until ((height - shore - 1) * (1 - 1.3f * one.up) * (one.kind + 1) / 3).roundToInt()) {
                val half = if (step % 2 == 1) one.kind else max(0, one.kind - 1)
                for (x in -half..half) set(shore + 1 + step, flame + x, "=~"[step % 2], warm - 2)
            }
        }
    }

    private companion object {
        val LARGE = listOf(" .---. ", "/`````\\", "|`````|", " \\```/ ", "  '*'  ")
        val MIDDLE = listOf(" .-. ", "(```)", " '*' ")
        val SMALL = listOf("(*)")
    }
}

/** It swims with the beat, and every tentacle waves to its own pitch. */
class Jellyfish(width: Int, height: Int) : Scene(width, height) {
    private val specks = Random(5).let { random -> List((width * height / 45).coerceIn(1, 400)) { random.nextFloat() to random.nextFloat() } }
    private var swum = 0f
    private var wave = 0f
    private var lift = 0f

    override fun paint(dt: Float) {
        val bass = levels.average(0, 5)
        val loud = levels.average(0, BANDS)
        lift += (pulse - lift) * (1 - exp(-dt / 0.25f))
        wave += dt * (3 * loud + 3 * bass)
        swum += dt * (0.10f * loud + 0.25f * bass * bass)
        specks.forEachIndexed { i, (x, y) -> set((y + swum) % 1 * height - 0.5f, x * width - 0.5f, if (i % 5 == 0) 'o' else '.', DIM) }
        if (height > 0.7f * width) { // room for two smaller ones, further away
            one(0.2f * width, 0.14f * height, 0.32f, 2f)
            one(0.76f * width, 0.22f * height, 0.36f, 4f)
        }
        one((width - 1) / 2f, 0.68f * height, 1f, 0f)
    }

    private fun one(across: Float, rim: Float, share: Float, late: Float) {
        val size = max(1f, min(height * 0.42f, width / 5f) * share) // height of the bell
        val wide = size * (1.25f - 0.3f * pulse) // on the beat it closes, which pushes it up
        val center = across + sin(wave * 0.2f + late) * size * 0.5f
        val floor = rim - lift * size * 0.45f
        val loud = levels.average(0, BANDS)
        val arms = if (share < 1) 4 else 7

        // Tentacles first, so that the bell covers where they begin.
        val long = max(2, (size * 2.1f).toInt())
        for (arm in 0 until arms) {
            val level = levels.average(arm * 3, arm * 3 + 3)
            val side = (arm - (arms - 1) / 2f) / (arms / 2f)
            fun column(down: Int): Float {
                val reach = down / (long - 1f)
                return center + 2.1f * side * wide * 0.85f * (1 - 0.25f * reach) +
                    sin(wave - down * 0.9f + arm * 1.3f) * (0.12f + 0.55f * level) * size * max(0f, reach).pow(0.7f)
            }
            for (down in 0 until long) {
                if (down / (long - 1f) > 0.7f + 0.3f * (arm % 2)) break // every other one is shorter
                val slope = (column(down + 1) - column(max(0, down - 1))) / 2
                set(floor + 1 + down, column(down), if (slope > 0.35f) '\\' else if (slope < -0.35f) '/' else '|',
                    if (level > 0.05f) warmth(level) else DIM)
            }
        }
        for (row in (floor - size).toInt() - 1..floor.roundToInt()) for (col in 0 until width) {
            val y = floor - row
            val x = (col - center) / 2.1f
            val out = hypot(x / wide, max(y, 0f) / size)
            if (out > 1 || y <= -0.5f) continue
            val light = (0.25f + 0.75f * out.pow(3) + 0.5f * pulse * (1 - out)).coerceIn(0f, 1f) * (0.45f + 0.75f * loud)
            when {
                y <= 0.5f -> set(row, col, if (col % 2 == 1) '~' else '-', warmth(0.3f * out + loud))
                out < 0.75f && (x * 2).roundToInt() % 5 == 0 && y.roundToInt() % 2 == 0 -> set(row, col, '*', HIGHLIGHT)
                else -> set(row, col, shade(".:-=+*#%@", light), warmth(0.3f * out + loud))
            }
        }
    }
}

/** A record. The needle cuts the music into it, bass near the label. */
class Vinyl(width: Int, height: Int) : Scene(width, height) {
    private val groove = Array(BANDS) { FloatArray(SLOTS) }
    private var turn = 0f // in slots
    private var speed = 0f
    private var nod = 0f

    override fun paint(dt: Float) {
        val playing = levels.any { it > 0 }
        speed += ((if (playing) 1f else 0f) - speed) * (1 - exp(-dt / 0.25f))
        if (!playing && speed < 0.02f) speed = 0f
        val before = turn.toInt()
        turn += dt * speed * SLOTS / 2.4f
        nod = if (beat) 1f else nod * exp(-dt / 0.12f)
        // The needle stands still at slot 0 while the record passes under it.
        for (passed in before..turn.toInt()) for (band in 0 until BANDS) groove[band][(-passed).mod(SLOTS)] = levels[band]

        val size = max(0.5f, min(height / 2f, width / 5.0f))
        val middle = (height - 1) / 2f
        val center = (width - 1) / 2f - size * 0.3f
        for (row in 0 until height) for (col in 0 until width) {
            val y = row - middle
            val x = (col - center) / 2.1f
            val far = hypot(x, y) / size
            if (far > 1) continue
            val place = floor(atan2(y, x) / (2 * PI.toFloat()) * SLOTS - turn).toInt().mod(SLOTS)
            if (far < LABEL) { // two halves, so that it is seen turning
                val half = place < SLOTS / 2
                set(row, col, if (half) '#' else '=', if (half) HIGHLIGHT else STEPS)
            } else {
                val level = groove[((far - LABEL) / (1 - LABEL) * BANDS).toInt().coerceIn(0, BANDS - 1)][place]
                set(row, col, shade(" .:-=+*#%@", 0.12f + 0.85f * level), if (level < 0.08f) DIM else warmth(level))
            }
        }
        set(middle, center, 'o', DIM)
        // The arm: from its base beside the record down to the needle.
        val baseY = middle - 1.05f * size
        val baseX = center + 2.1f * 1.12f * size
        val needle = center + 2.1f * (0.72f - 0.12f * nod) * size
        for (i in 0..2 * height) {
            val way = i / (2f * height)
            set(baseY + (middle - baseY) * way, baseX + (needle - baseX) * way, '/', HIGHLIGHT)
        }
        for (i in 0..2) set(baseY, baseX + i - 1, "(@)"[i], HIGHLIGHT)
        for (i in -1..0) set(middle, needle + i, '#', HIGHLIGHT)
    }

    private companion object {
        const val SLOTS = 120 // around the record
        const val LABEL = 0.3f
    }
}

/** A donut in 3D. Every beat gives it a push, and it bulges where the music is loud. */
class Donut(width: Int, height: Int) : Scene(width, height) {
    private var tilt = 0.9f
    private var roll = 0.4f
    private val near = FloatArray(width * height)

    override fun paint(dt: Float) {
        val bass = levels.average(0, 5)
        val loud = levels.average(0, BANDS)
        tilt += dt * pace * (0.3f + 2.2f * pulse)
        roll += dt * pace * (0.2f + 1.1f * pulse)
        near.fill(Float.MAX_VALUE)
        val size = min(height / 2f, width / 4.5f) * (0.94f + 0.06f * pulse) // in rows; a row is as high as two columns
        val around = (16 * size).toInt().coerceIn(40, 240)
        val tube = (9 * size).toInt().coerceIn(24, 120)
        val a = cos(tilt); val b = sin(tilt); val c = cos(roll); val d = sin(roll)
        for (i in 0 until around) {
            val angle = 2 * PI.toFloat() * i / around
            // Bass on one side of the ring, treble on the other.
            val place = (1 - abs(PI.toFloat() - angle) / PI.toFloat()) * (BANDS - 1)
            val low = place.toInt().coerceIn(0, BANDS - 2)
            val level = levels[low] + (levels[low + 1] - levels[low]) * (place - low)
            val thick = 0.30f + 0.04f * bass + 0.16f * level
            for (k in 0 until tube) {
                val turn = 2 * PI.toFloat() * k / tube
                val fx = cos(turn) * cos(angle)
                val fy = cos(turn) * sin(angle)
                val fz = sin(turn)
                val px = fx * thick + cos(angle)
                val py = fy * thick + sin(angle)
                val pz = fz * thick
                val x = c * px - d * (a * py - b * pz)
                val y = d * px + c * (a * py - b * pz)
                val z = b * py + a * pz
                val zoom = size * 5 / 1.5f / (5 + z)
                val col = ((width - 1) / 2f + 2.1f * x * zoom).roundToInt()
                val row = ((height - 1) / 2f - y * zoom).roundToInt()
                if (col !in 0 until width || row !in 0 until height || z >= near[row * width + col]) continue
                near[row * width + col] = z
                val light = 0.35f * (c * fx - d * (a * fy - b * fz)) + 0.65f * (d * fx + c * (a * fy - b * fz)) - 0.67f * (b * fy + a * fz)
                set(row, col, shade(".,-~:;=!*#$@", light), warmth(0.55f * light.coerceIn(0f, 1f) + 0.45f * level))
            }
        }
    }
}

/** The classic: one bar for every pitch, with a mark that hangs where it was. */
class Bars(width: Int, height: Int) : Scene(width, height) {
    private val step = max(3, ceil((width + 1f) / BANDS).toInt())
    private val count = max(1, (width + 1) / step)
    private val tall = FloatArray(count)
    private val peaks = FloatArray(count)
    private val falls = FloatArray(count)

    override fun paint(dt: Float) {
        val left = (width - min(width, count * step - 1)) / 2
        for (bar in 0 until count) {
            val from = bar * BANDS / count
            val now = (from until max(from + 1, (bar + 1) * BANDS / count)).maxOf { levels[it] }
            // All bars leaping up at once is a flash on a small screen, so they take a moment.
            tall[bar] = if (now > tall[bar]) tall[bar] + (now - tall[bar]) * (1 - exp(-dt / 0.07f)) else now
            val level = tall[bar]
            // The marks hang for a moment, then drop faster and faster.
            falls[bar] += 1.4f * dt
            peaks[bar] -= falls[bar] * dt
            if (level >= peaks[bar]) { peaks[bar] = level; falls[bar] = 0f }
            val whole = (level * height).toInt()
            val cap = min((peaks[bar] * height).toInt(), height - 1)
            for (up in 0 until height) {
                var char = if (up < whole) '#' else if (up == whole) shade(" .:-=+*", level * height - whole) else ' '
                var color = warmth(up / max(1f, height - 1f))
                if (char == ' ' && up == cap && peaks[bar] > 0.02f) { char = '-'; color = HIGHLIGHT }
                if (char == ' ' && up == 0) { char = '_'; color = DIM }
                for (x in 0 until step - 1) set(height - 1 - up, left + bar * step + x, char, color)
            }
        }
    }
}

private fun FloatArray.average(from: Int, to: Int): Float {
    var sum = 0f
    for (i in from until to) sum += this[i]
    return sum / (to - from)
}
