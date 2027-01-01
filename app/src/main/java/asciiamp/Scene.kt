package io.github.zgf43.asciiamp

import kotlin.math.exp
import kotlin.math.min
import kotlin.math.roundToInt

/** A moving picture made of letters. What all of them share: the music, a clock set by it, and a pencil. */
abstract class Scene(val width: Int, val height: Int) {
    val chars = CharArray(width * height)
    val colors = ByteArray(width * height)

    protected var levels = FloatArray(BANDS)
        private set
    protected val glow = FloatArray(BANDS) // the levels, but slower: calm for the eyes
    protected var beat = false
        private set
    protected var phase: Float? = null
        private set
    protected var pace = 0f // 0 in silence, about 1 in loud music
        private set
    protected var pulse = 0f // 1 on the beat, then fading
        private set
    protected var time = 0f // goes on only while there is music
        private set

    /** [phase] is how far it is from one beat (0) to the next (1), null if there is no steady one. */
    fun draw(levels: FloatArray, beat: Boolean, phase: Float?, dt: Float) {
        this.levels = levels
        this.beat = beat
        this.phase = phase
        pace += (min(1f, 2.2f * levels.average().toFloat()) - pace) * (1 - exp(-dt / 0.5f))
        time += dt * pace
        pulse = if (beat) 1f else pulse * exp(-dt / 0.25f)
        for (i in glow.indices) glow[i] += (levels[i] - glow[i]) * (1 - exp(-dt / 0.35f))
        chars.fill(' ')
        colors.fill(0)
        paint(dt)
    }

    protected abstract fun paint(dt: Float)

    /** Points outside the picture are left out. */
    protected fun set(y: Int, x: Int, char: Char, color: Int) {
        if (y !in 0 until height || x !in 0 until width) return
        chars[y * width + x] = char
        colors[y * width + x] = color.toByte()
    }

    protected fun set(y: Float, x: Float, char: Char, color: Int) = set(y.roundToInt(), x.roundToInt(), char, color)

    /** Spaces let through what is behind; "`" is an empty spot. */
    protected fun stamp(top: Int, left: Int, lines: List<String>, color: Int) {
        lines.forEachIndexed { y, line ->
            line.forEachIndexed { x, c -> if (c != ' ') set(top + y, left + x, if (c == '`') ' ' else c, color) }
        }
    }

    protected fun shade(shades: String, light: Float) = shades[(light.coerceIn(0f, 0.999f) * shades.length).toInt()]

    /** The colour for 0 (low) to 1 (high). */
    protected fun warmth(part: Float) = (1 + part.coerceIn(0f, 1f) * (STEPS - 1)).toInt()

    companion object {
        const val BANDS = 24
        const val DIM = 0
        const val STEPS = 16
        const val HIGHLIGHT = STEPS + 1
    }
}

val SCENES: Map<String, (Int, Int) -> Scene> = linkedMapOf(
    "lofi" to ::Lofi, "sakura" to ::Sakura, "lanterns" to ::Lanterns, "jellyfish" to ::Jellyfish,
    "cats" to ::Cats, "vinyl" to ::Vinyl, "donut" to ::Donut, "bars" to ::Bars,
)
