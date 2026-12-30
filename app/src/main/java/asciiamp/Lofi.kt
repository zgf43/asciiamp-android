package io.github.zgf43.asciiamp

import kotlin.math.*
import kotlin.random.Random

/** The girl by the window, drawn for a tall screen. Knows nothing about Android. */
class Lofi(val width: Int, val height: Int) {
    val chars = CharArray(width * height)
    val colors = ByteArray(width * height)

    private val random = Random(21)
    private val stars = BooleanArray(width * height) { random.nextFloat() < 0.025f }
    private val curtain = FloatArray(width * height) { random.nextFloat() }
    private val wall = BooleanArray(width)
    private val pitch = IntArray(width)
    private val share = FloatArray(width)
    private val tall = FloatArray(BANDS)
    private var pace = 0f // 0 in silence, about 1 in loud music
    private var pulse = 0f // 1 on the beat, then fading
    private var time = 0f // goes on only while there is music

    init {
        var x = 0
        while (x < width) {
            val wide = random.nextInt(4, 8)
            val band = random.nextInt(BANDS)
            val part = 0.45f + 0.55f * random.nextFloat()
            for (at in x until min(width, x + wide)) { pitch[at] = band; share[at] = part }
            if (x + wide <= width) wall[x + wide - 1] = true
            x += wide
        }
    }

    /** [phase] is how far it is from one beat (0) to the next (1), null if there is no steady one. */
    fun draw(levels: FloatArray, beat: Boolean, phase: Float?, dt: Float) {
        for (i in tall.indices) tall[i] += (levels[i] - tall[i]) * (1 - exp(-dt / 0.12f))
        pace += (min(1f, 2.2f * levels.average().toFloat()) - pace) * (1 - exp(-dt / 0.5f))
        time += dt * pace
        pulse = if (beat) 1f else pulse * exp(-dt / 0.25f)

        chars.fill(' ')
        colors.fill(0)
        for (i in chars.indices) if (stars[i]) chars[i] = '.'
        val desk = height - 7 // the cat and the cup are in front of her
        val sill = desk - 2
        stamp(3, width - 12, MOON, HIGHLIGHT)
        city(sill)
        for (x in 0 until width) { set(0, x, '=', DIM); set(sill, x, '=', DIM) }
        for (post in intArrayOf(0, width / 2, width - 1))
            for (y in 1 until sill) set(y, post, '|', DIM)
        for (y in sill + 1 until height) for (x in 0 until width) set(y, x, ' ', DIM)
        for (x in 0 until width) set(desk, x, '_', 6)

        val nods = if (phase == null || pace < 0.05f) pulse > 0.45f else phase < 0.3f || phase > 0.88f
        girl(desk - GIRL.size + 1, (width - GIRL[0].length) / 2, if (nods) 1 else 0)

        stamp(desk + 2, 3, CAT, 9)
        val tail = if (pulse > 0.4f) "~~'" else "_~,"
        stamp(desk + 5, 16, arrayOf(tail), 9)
        val cup = width - 12
        stamp(desk + 3, cup, CUP, 6)
        for (step in 0 until 2) {
            val sway = sin(time * 1.7f - step * 1.1f)
            set(desk + 2 - step, (cup + 3 + sway * (0.5f + 0.4f * step)).roundToInt(), if (sway < 0) '(' else ')', DIM)
        }
    }

    private fun city(sill: Int) {
        for (x in 0 until width) {
            val level = tall[pitch[x]]
            val roof = sill - ((0.12f + 0.62f * level) * share[x] * sill).roundToInt()
            val paint = (2 + level * 7).toInt()
            if (!wall[x]) set(roof, x, '_', paint)
            for (y in roof + 1 until sill) {
                val lit = (x + y * 3) % 2 == 0 && curtain[y * width + x] < 0.12f + 0.55f * level
                if (wall[x]) set(y, x, '|', paint) else set(y, x, if (lit) '.' else ' ', 9)
            }
        }
    }

    private fun girl(top: Int, left: Int, nod: Int) {
        val awake = time % 9 > 5.2f && time % 1.9f > 0.12f // mostly she just listens
        val eyes = if (awake) OPEN else SHUT
        var seen = 0
        GIRL.forEachIndexed { number, art ->
            var line = art
            if ("EEEE" in line) line = line.replace("EEEE", eyes[seen++])
            line = line.replace("MM", if (nod > 0) "__" else "u`")
            val body = number >= GIRL.size - 4
            val row = top + number + if (body) 0 else nod
            stamp(row, left, arrayOf(line), if (body) 3 else 13)
            if (!body) for (part in listOf("[##]", "=========", "'''") + eyes) {
                if (part.isBlank() || part.all { it == '`' }) continue
                val paint = if (part in eyes) HIGHLIGHT else if (part == "'''") 16 else 5
                var at = line.indexOf(part)
                while (at >= 0) {
                    stamp(row, left + at, arrayOf(part), paint)
                    at = line.indexOf(part, at + 1)
                }
            }
        }
    }

    /** Spaces let through what is behind; "`" is an empty spot. */
    private fun stamp(top: Int, left: Int, lines: Array<String>, color: Int) {
        lines.forEachIndexed { y, line ->
            line.forEachIndexed { x, c -> if (c != ' ') set(top + y, left + x, if (c == '`') ' ' else c, color) }
        }
    }

    private fun set(y: Int, x: Int, char: Char, color: Int) {
        if (y !in 0 until height || x !in 0 until width) return
        chars[y * width + x] = char
        colors[y * width + x] = color.toByte()
    }

    companion object {
        const val BANDS = 24
        const val DIM = 0
        const val HIGHLIGHT = 17
        private val GIRL = arrayOf(
            "         .-=========-.         ",
            "       .'/`,-~~~~~-.`\\'.       ",
            "      //`/`````|````\\`\\\\      ",
            "     ||`/`/`/``|`\\``\\`\\`||     ",
            "    [##]|/``\\__|__/``\\|[##]    ",
            "    [##]|`EEEE```EEEE`|[##]    ",
            "    [##]|`EEEE```EEEE`|[##]    ",
            "     ||`\\`'''``.``'''`/`||     ",
            "     ||``'.````MM```.'``||     ",
            "     ||`|``'-.___.-'``|`||     ",
            "     |/`|```.-|`|-.```|`\\|     ",
            "     /``/.-'`\\\\`//`'-.\\``\\     ",
            "    (`.'``````\\V/``````'.`)    ",
            "     /`````````|`````````\\     ",
        )
        private val OPEN = listOf("/@@\\", "\\@'/")
        private val SHUT = listOf("````", "\\__/")
        private val CAT = arrayOf("  /\\_/\\       ", " (`-.-`)____  ", "  \\`'`/`````) ", "  (_(__)___.' ")
        private val MOON = arrayOf("  _..", ".' .'", "|  | ", "'. '.", "  '``")
        private val CUP = arrayOf("._____.", "|`````|)", "'-----'")
    }
}
