package io.github.zgf43.asciiamp

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

typealias Options = List<Pair<String, () -> Unit>>

/** How a word of the app itself is written on the screen; names of the user stay as they are. */
fun shown(words: String) = words.replaceFirstChar { it.uppercase() }

fun Context.dp(size: Int) = (size * resources.displayMetrics.density).toInt()

fun Context.label(size: Float, color: Int) = TextView(this).apply {
    textSize = size
    isSingleLine = true
    ellipsize = TextUtils.TruncateAt.END
    setTextColor(color)
}

fun Context.button(words: String, spoken: String?, act: () -> Unit) = Button(this, null, 0, 0).apply {
    text = words
    textSize = 16f
    contentDescription = spoken
    gravity = Gravity.CENTER
    isClickable = true
    isFocusable = true
    setTextColor(MAIN)
    background = touchable(null)
    setOnClickListener { act() }
}

fun ImageView.tint(color: Int) { imageTintList = ColorStateList.valueOf(color) }

fun Context.icon(picture: Int, spoken: String?, act: () -> Unit) = ImageButton(this).apply {
    setImageResource(picture)
    scaleType = ImageView.ScaleType.CENTER
    contentDescription = spoken
    tint(TEXT)
    background = RippleDrawable(ColorStateList.valueOf(veil(MAIN, 0x33)), null, null) // glows round the finger
    setOnClickListener { act() }
}

fun Context.cover() = ImageView(this).apply {
    background = framed(RAISED, 0)
    clipToOutline = true
    scaleType = ImageView.ScaleType.CENTER_CROP
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
}

private val MENU_ICONS = mapOf(
    "play" to R.drawable.ic_play, "play next" to R.drawable.ic_queue, "add to queue" to R.drawable.ic_add,
    "play in new queue" to R.drawable.ic_queue, "+ new queue" to R.drawable.ic_add, "rename queue" to R.drawable.ic_edit,
    "delete queue" to R.drawable.ic_delete, "to the top" to R.drawable.ic_move, "up" to R.drawable.ic_move, "down" to R.drawable.ic_move,
    "to the bottom" to R.drawable.ic_move, "back up playlists" to R.drawable.ic_playlist, "restore a backup" to R.drawable.ic_folder,
    "adjust the timing" to R.drawable.ic_edit, "change the colors" to R.drawable.ic_colors, "check for updates" to R.drawable.ic_down,
    "original colors" to R.drawable.ic_close, "original color" to R.drawable.ic_close, "reset" to R.drawable.ic_close,
    "add to playlist" to R.drawable.ic_playlist, "+ new playlist" to R.drawable.ic_add, "go to album" to R.drawable.ic_album,
    "go to artist" to R.drawable.ic_artist, "rename" to R.drawable.ic_edit,
    "delete from phone" to R.drawable.ic_delete, "delete playlist" to R.drawable.ic_delete, "yes, delete it" to R.drawable.ic_delete, "cancel" to R.drawable.ic_close,
    "full screen" to R.drawable.ic_full, "even loudness" to R.drawable.ic_volume, "turn it on" to R.drawable.ic_check, "turn it off" to R.drawable.ic_close,
    "ok" to R.drawable.ic_check, "remove from queue" to R.drawable.ic_close, "remove from playlist" to R.drawable.ic_close,
)

fun Context.column(vararg views: View) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    for (view in views) addView(view)
}

fun Context.bar(views: List<View>, high: Int) = LinearLayout(this).apply {
    for (view in views) addView(view, LinearLayout.LayoutParams(0, dp(high), 1f))
}

/** [under], with a glow where it is touched. */
fun touchable(under: Drawable?): Drawable = RippleDrawable(ColorStateList.valueOf(veil(MAIN, 0x33)), under, ColorDrawable(-1))

fun Context.framed(fill: Int, line: Int, wide: Int = 1) = GradientDrawable().apply {
    setColor(fill)
    if (line != 0) setStroke(dp(wide), line)
    cornerRadius = dp(12).toFloat()
}

/** A line below whatever is selected. */
fun Context.underline() = LayerDrawable(arrayOf(ColorDrawable(ACCENT))).apply {
    setLayerGravity(0, Gravity.BOTTOM or Gravity.FILL_HORIZONTAL)
    setLayerHeight(0, dp(2))
    setLayerInset(0, dp(8), 0, dp(8), 0)
}

/** A framed panel at the bottom, near the thumb; in the middle if there is something to type. */
fun Context.panel(title: String, body: View?, options: Options, typing: Boolean = false, icon: Int = 0): Dialog {
    val dialog = Dialog(this, R.style.Panel)
    dialog.fill(title, body, options, icon)
    dialog.window!!.apply {
        setGravity(if (typing) Gravity.CENTER else Gravity.BOTTOM)
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    dialog.show()
    return dialog
}

/** What is in a panel. With [stay] the options do not close it. */
fun Dialog.fill(title: String, body: View?, options: Options, icon: Int = 0, stay: Boolean = false) = with(context) {
    val all = column(label(17f, ACCENT).apply { text = title; setPadding(dp(20), dp(16), dp(20), dp(10)) })
    if (body != null) all.addView(body)
    for ((words, act) in options) {
        all.addView(button(if (words in MENU_ICONS) shown(words) else words, null) { if (!stay) dismiss(); act() }.apply {
            gravity = Gravity.CENTER_VERTICAL
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(TEXT)
            setPadding(dp(20), 0, dp(20), 0)
            val picture = MENU_ICONS[words] ?: icon
            if (picture != 0) {
                compoundDrawablePadding = dp(20)
                setCompoundDrawablesRelative(getDrawable(picture)!!.mutate().apply { setTint(MAIN); setBounds(0, 0, dp(22), dp(22)) }, null, null, null)
            }
        }, LinearLayout.LayoutParams(-1, dp(52)))
    }
    setContentView(ScrollView(this).apply {
        background = framed(RAISED, MAIN)
        setPadding(dp(1), dp(1), dp(1), dp(8))
        clipToOutline = true
        addView(all)
    })
}
