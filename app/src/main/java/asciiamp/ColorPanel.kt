package io.github.zgf43.asciiamp

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar

private val BRIGHT = "ff5f5f ff8a5c ffa62b ffd166 f3e969 b8f05a 5af78e 2fd6a3 3fd0ff 4c9bff 7a7cff b98cff e07bff ff7ac0 ffffff d0d0d0 8a8a8a 2b2b2b"
private val DEEP = "000000 0d0d0d 3d3d3d 0b1f14 21452f 08111c 17406b 120c1c 432a70 1c0d16 662347 1a0e10 5e2a2c 120c02 533a08 f6f1e4 dccfae ffffff"

/** Themes and own colors. [changed] draws the app behind it again. */
class ColorPanel(private val context: Context, private val changed: () -> Unit) {
    private val dialog: Dialog = context.panel("", null, emptyList())

    init {
        dialog.window!!.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND) // the app shows what a color does
        overview()
    }

    private fun overview() {
        val all = context.column()
        for (row in THEMES.keys.chunked(5)) all.addView(context.bar(row.map(::tile), 58))
        all.addView(heading("Your own colors"))
        all.addView(context.bar(COLORS.take(5).map(::own), 72))
        all.addView(heading("Visualizers"))
        all.addView(context.bar(COLORS.drop(5).map(::own), 72))
        all.setPadding(context.dp(12), 0, context.dp(12), 0)
        val original = "original colors" to { Look.reset(COLORS); changed(); overview() }
        dialog.fill("Colors", all, (if (COLORS.any(Look::changed)) listOf(original) else emptyList()) + ("ok" to dialog::dismiss), stay = true)
    }

    private fun heading(words: String) = context.label(13f, DIM_TEXT).apply { text = words; setPadding(context.dp(8), context.dp(12), 0, 0) }

    /** The theme in its own colors. */
    private fun tile(theme: String): View {
        val name = shown(theme)
        val words = SpannableString("$name\n####")
        for ((i, part) in COLORS.drop(5).withIndex()) {
            val at = name.length + 1 + i
            words.setSpan(ForegroundColorSpan(Look.color(part, theme)), at, at + 1, 0)
        }
        val now = theme == Look.theme
        val back = Look.color("background", theme)
        val face = context.button("", "$name theme" + if (now) ", in use" else "") { Look.use(theme); changed(); overview() }.apply {
            text = words
            textSize = 13f
            setTextColor(readable(Look.color("text", theme), back))
            background = touchable(context.framed(back, if (now) MAIN else BORDER, if (now) 3 else 1))
        }
        return context.column().apply {
            setPadding(context.dp(3), context.dp(3), context.dp(3), context.dp(3))
            addView(face, LinearLayout.LayoutParams(-1, -1))
        }
    }

    private fun own(name: String): View = context.column().apply {
        gravity = Gravity.CENTER
        contentDescription = "${shown(name)} color"
        background = touchable(null)
        addView(View(context).apply { background = dot(Look.color(name)) }, LinearLayout.LayoutParams(context.dp(34), context.dp(34)))
        addView(context.label(11f, TEXT).apply { text = shown(name); setPadding(0, context.dp(4), 0, 0) }, LinearLayout.LayoutParams(-2, -2))
        setOnClickListener { pick(name) }
    }

    private fun dot(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(context.dp(1), DIM_TEXT)
    }

    private fun pick(name: String) {
        val hsv = FloatArray(3)
        val code = context.label(15f, TEXT)
        val sample = View(context)
        val sliders = listOf("Hue" to 360, "Strength" to 100, "Brightness" to 100).map { (what, most) ->
            SeekBar(context).apply { contentDescription = what; max = most; setPadding(context.dp(20), 0, context.dp(20), 0) }
        }
        val scales = floatArrayOf(1f, 100f, 100f)
        fun draw() {
            val color = Color.HSVToColor(hsv)
            code.text = "#%06X".format(color and 0xFFFFFF)
            sample.background = dot(color)
            fun with(part: Int, value: Float) = Color.HSVToColor(hsv.copyOf().also { it[part] = value })
            sliders.forEachIndexed { i, slider ->
                slider.progressDrawable = track(if (i == 0) IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) } else intArrayOf(with(i, 0f), with(i, 1f)))
                slider.thumbTintList = ColorStateList.valueOf(TEXT)
            }
        }
        fun start(color: Int) {
            Color.colorToHSV(color, hsv)
            sliders.forEachIndexed { i, slider -> slider.progress = Math.round(hsv[i] * scales[i]) }
            draw()
        }
        fun use() { Look.set(name, Color.HSVToColor(hsv)); changed() }
        sliders.forEachIndexed { i, slider ->
            slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                private var dragging = false
                override fun onProgressChanged(bar: SeekBar, at: Int, byUser: Boolean) {
                    if (!byUser) return
                    hsv[i] = at / scales[i]
                    draw()
                    if (!dragging) use() // from the keyboard or a screen reader
                }
                override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(bar: SeekBar) { dragging = false; use() }
            })
        }

        val all = context.column()
        val swatches = if (name == "background") DEEP else BRIGHT
        for (row in swatches.split(" ").chunked(6)) all.addView(context.bar(row.map { hex ->
            val color = Color.parseColor("#$hex")
            context.column().apply {
                gravity = Gravity.CENTER
                contentDescription = "Color #$hex"
                background = touchable(null)
                addView(View(context).apply { background = dot(color) }, LinearLayout.LayoutParams(context.dp(32), context.dp(32)))
                setOnClickListener { start(color); Look.set(name, color); changed() }
            }
        }, 48))
        all.addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(context.dp(20), context.dp(10), context.dp(20), context.dp(4))
            addView(sample, LinearLayout.LayoutParams(context.dp(28), context.dp(28)).apply { marginEnd = context.dp(12) })
            addView(code)
        })
        for (slider in sliders) {
            all.addView(context.label(12f, DIM_TEXT).apply { text = slider.contentDescription; setPadding(context.dp(20), context.dp(4), 0, 0) })
            all.addView(slider, LinearLayout.LayoutParams(-1, context.dp(40)))
        }
        start(Look.color(name))
        dialog.fill("${shown(name)} color", all, listOf(
            "original color" to { Look.reset(listOf(name)); changed(); start(Look.color(name)) },
            "ok" to ::overview,
        ), stay = true)
    }

    private fun track(colors: IntArray) = LayerDrawable(arrayOf(GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, colors).apply {
        cornerRadius = context.dp(5).toFloat()
        setStroke(1, DIM_TEXT)
    })).apply {
        setLayerGravity(0, Gravity.CENTER_VERTICAL or Gravity.FILL_HORIZONTAL)
        setLayerHeight(0, context.dp(10))
    }
}
