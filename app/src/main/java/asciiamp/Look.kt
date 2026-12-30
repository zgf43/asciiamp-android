package io.github.zgf43.asciiamp

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

/** What can have a color of its own; the last four are the visualizers, from quiet to loud. */
val COLORS = listOf("main", "accent", "background", "text", "quiet text", "low", "middle", "high", "peaks")

/** The themes of the PC version, in the order of COLORS. */
val THEMES = mapOf(
    "green" to "5af78e f3c969 0b0f0c d5e5d9 7c8c80 5af78e f3e969 ff5f5f f4fff7",
    "ocean" to "4cc2ff 7df0d0 08111c d3e4f5 7189a3 2f7bff 3fd0ff 9dffe6 f2fbff",
    "purple" to "b98cff ff9de2 120c1c e6dcf7 8f80a8 7a5cff c77dff ff8fd8 fff2ff",
    "candy" to "ff7ac0 7de8ff 1c0d16 fbe0ee a9839a ff5fae ffa3d7 8ff0ff ffffff",
    "sunset" to "ff8a5c ffd166 1a0e10 f8e3d6 a5857d c94b8c ff7a59 ffd76a fff6e0",
    "amber" to "ffb000 ffe0a0 120c02 ffcf7a a67d35 b87400 ffb000 ffe08a fff4d6",
    "fire" to "ff5a36 ffc23d 140807 f7ddd0 a17a6d c81e1e ff7a1a ffe14d fffbe0",
    "neon" to "00f0ff ff4fd8 07060f e4e6ff 8080ad 00f0ff 9a5cff ff2fc4 f7ff5c",
    "mono" to "f2f2f2 ffffff 0d0d0d dedede 858585 7a7a7a b5b5b5 ededed ffffff",
    "paper" to "2f6b4f a34a12 f6f1e4 2f2b25 7a7264 2f7d5b b07a10 b8321f 2f2b25",
).mapValues { (_, colors) -> COLORS.zip(colors.split(" ").map { it.toInt(16) or OPAQUE }).toMap() }

private const val OPAQUE = 0xFF000000.toInt()

/**
 * The theme, and the user's own colors on top of it. Those belong to the theme they were made in,
 * so trying another one never loses them.
 */
object Look {
    private lateinit var saved: SharedPreferences
    var theme = "green"
        private set
    internal var shown = Shown(THEMES.getValue(theme)::getValue)
        private set

    fun load(context: Context) {
        saved = context.getSharedPreferences("look", Context.MODE_PRIVATE)
        theme = saved.getString("theme", null)?.takeIf { it in THEMES } ?: "green"
        refresh()
    }

    /** As it was chosen, which is not always how it is shown: see [readable]. */
    fun color(name: String, theme: String = this.theme) = saved.getInt("$theme $name", THEMES.getValue(theme).getValue(name))

    fun changed(name: String) = color(name) != THEMES.getValue(theme)[name]

    fun use(theme: String) {
        this.theme = theme
        saved.edit().putString("theme", theme).apply()
        refresh()
    }

    fun set(name: String, color: Int) {
        saved.edit().putInt("$theme $name", color).apply()
        refresh()
    }

    /** Back to how the theme came. */
    fun reset(names: List<String>) {
        saved.edit().apply { for (name in names) remove("$theme $name") }.apply()
        refresh()
    }

    private fun refresh() { shown = Shown { color(it) } }

    /** Every color as it is drawn. */
    internal class Shown(color: (String) -> Int) {
        val background = color("background")
        val text = readable(color("text"), background)
        val quiet = readable(color("quiet text"), background)
        val main = readable(color("main"), background)
        val accent = readable(color("accent"), background)
        val raised = mix(background, text, 0.05f)
        val border = mix(background, main, 0.25f)

        /** Dim, then 16 steps from low over middle to high, then the peaks. */
        val scene = IntArray(18) { i ->
            val way = (i - 1) / 15f * 2
            when {
                i == 0 -> mix(background, text, 0.32f)
                i == 17 -> color("peaks")
                way < 1 -> mix(color("low"), color("middle"), way)
                else -> mix(color("middle"), color("high"), way - 1)
            }
        }
    }
}

val BACKGROUND get() = Look.shown.background
val RAISED get() = Look.shown.raised
val BORDER get() = Look.shown.border
val TEXT get() = Look.shown.text
val DIM_TEXT get() = Look.shown.quiet
val MAIN get() = Look.shown.main
val ACCENT get() = Look.shown.accent

fun isLight(color: Int) = Color.luminance(color) > 0.4f

fun mix(a: Int, b: Int, part: Float) = Color.rgb(
    (Color.red(a) + (Color.red(b) - Color.red(a)) * part).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * part).toInt(),
    (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * part).toInt(),
)

/** From 1 (the same) to 21 (black on white), as defined for web pages. */
fun contrast(a: Int, b: Int): Float {
    val (dark, bright) = listOf(Color.luminance(a), Color.luminance(b)).sorted()
    return (bright + 0.05f) / (dark + 0.05f)
}

/** The color itself, or black or white where it could not be read: nobody should lose the way back to this menu. */
fun readable(color: Int, under: Int) = if (contrast(color, under) >= 2) color
else listOf(Color.BLACK, Color.WHITE).maxBy { contrast(it, under) }

/** [color], [much] of 255 of it. */
fun veil(color: Int, much: Int) = color and 0xFFFFFF or (much shl 24)
