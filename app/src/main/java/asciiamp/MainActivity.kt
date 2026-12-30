package io.github.zgf43.asciiamp

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** Tabs with lists above a small player, and a page with the scene. */
class MainActivity : Activity() {
    private class Row(
        val title: String, val detail: String, val playing: Boolean = false,
        val options: List<Pair<String, () -> Unit>>, val open: () -> Unit,
    )

    private val names = listOf("queue", "folders", "albums", "artists", "songs", "lists")
    private var tracks = emptyList<Track>()
    private var hollow = 0
    private var tab = 4
    private lateinit var playlists: Playlists
    private var playlist: String? = null // the name, if the open group is one
    private var group: Group? = null
        set(value) { field = value; if (value == null) playlist = null }
    private var rows = emptyList<Row>()
    internal var player: Player? = null
        private set
    private var connection: ListenableFuture<MediaController>? = null
    private var dragging = false
    private val clock = Handler(Looper.getMainLooper())

    private lateinit var tabs: List<Button>
    private lateinit var search: EditText
    private lateinit var searching: View
    private lateinit var heading: TextView
    private lateinit var list: ListView
    private lateinit var empty: Button
    private lateinit var trouble: Button
    private lateinit var lists: View
    private lateinit var page: View
    private lateinit var small: View
    private lateinit var scene: SceneView
    private lateinit var picture: Button
    private lateinit var line: SeekLine
    private lateinit var titles: List<TextView>
    private lateinit var details: List<TextView>
    private lateinit var starts: List<Button>
    private lateinit var shuffle: Button
    private lateinit var repeat: Button

    private val adapter = object : BaseAdapter() {
        override fun getCount() = rows.size
        override fun getItem(at: Int) = rows[at]
        override fun getItemId(at: Int) = at.toLong()
        override fun getView(at: Int, old: View?, parent: ViewGroup): View {
            val view = old as? LinearLayout ?: column(label(16f, TEXT), label(12f, DIM_TEXT)).apply { setPadding(dp(16), dp(9), dp(16), dp(9)) }
            val row = rows[at]
            (view.getChildAt(0) as TextView).apply {
                text = if (row.playing) "> ${row.title}" else row.title
                setTextColor(if (row.playing) ACCENT else TEXT)
            }
            (view.getChildAt(1) as TextView).text = row.detail
            return view
        }
    }

    private val changes = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            show()
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION)) fill()
        }
    }

    // ---------------------------------------------------------------- life

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        playlists = Playlists(File(filesDir, "playlists.json"))
        setContentView(build())
        choose(tab)
        show()
        if (!mayRead(this)) requestPermissions(arrayOf(MUSIC_PERMISSION), 0)
    }

    override fun onStart() {
        super.onStart()
        load()
        val token = SessionToken(this, ComponentName(this, PlayerService::class.java))
        val asked = MediaController.Builder(this, token).buildAsync()
        connection = asked
        asked.addListener({ if (connection === asked && !asked.isCancelled) runCatching { asked.get() }.onSuccess(::connect) }, ::runOnUiThread)
    }

    private fun connect(player: Player) {
        this.player = player
        player.addListener(changes)
        show()
        fill()
    }

    override fun onStop() {
        super.onStop()
        player?.removeListener(changes)
        player = null
        connection?.let(MediaController::releaseFuture)
        connection = null
        clock.removeCallbacksAndMessages(null)
        scene.playing = false
        scene.sleep()
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) = load()

    private fun load() {
        thread {
            val found = loadLibrary(this)
            runOnUiThread { tracks = found.tracks; hollow = found.empty; fill() }
        }
    }

    @Deprecated("The replacement needs Android 13")
    override fun onBackPressed() {
        when {
            page.visibility == View.VISIBLE -> turn(false)
            group != null -> { group = null; fill() }
            tab != 0 && search.length() > 0 -> search.text.clear()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // --------------------------------------------------------------- lists

    private fun choose(which: Int) {
        tab = which
        group = null
        tabs.forEachIndexed { i, button -> button.setTextColor(if (i == which) ACCENT else DIM_TEXT); button.isSelected = i == which }
        fill()
        list.setSelection(0)
    }

    private fun fill() {
        playlist?.let { group = groupOf(it) }
        val group = group
        val now = player?.currentMediaItem?.mediaId
        val words = search.text.trim().toString()
        rows = when {
            group != null -> songs(group.tracks, now)
            tab == 0 -> queue()
            tab == 1 -> groups(folders(tracks).filter { matches(plain(it.name), words) })
            tab == 2 -> groups(albums(tracks).filter { matches(plain("${it.name} ${it.detail}"), words) })
            tab == 3 -> groups(artists(tracks).filter { matches(plain(it.name), words) })
            tab == 5 -> playlists.names.filter { matches(plain(it), words) }.map(::playlistRow)
            words.isNotEmpty() -> songs(tracks.filter { matches(it.plain, words) }, now)
            hollow == 0 -> songs(tracks, now)
            else -> songs(tracks, now) + Row(if (hollow == 1) "1 empty file left out" else "$hollow empty files left out", "0 bytes: there is no sound in them", options = emptyList()) {}
        }
        adapter.notifyDataSetChanged()
        searching.visibility = if (group == null && tab != 0) View.VISIBLE else View.GONE
        heading.visibility = if (group == null) View.GONE else View.VISIBLE
        heading.text = "< ${group?.name}"
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            !mayRead(this) -> "asciiamp needs to see your music.\n\n[ allow ]"
            tab == 0 -> "The queue is empty.\nTap a song to start."
            words.isNotEmpty() -> "Nothing found for \"$words\"."
            tab == 5 && group == null -> "No playlists yet.\nPress and hold a song to start one."
            group != null -> "This playlist is empty."
            else -> "No music found on this phone."
        }
    }

    private fun songs(from: List<Track>, now: String?) = from.mapIndexed { i, track ->
        Row(track.title, "${track.artist} - ${track.album}", "${track.id}" == now, adding(listOf(track)) + taking(track)) { play(from, i) }
    }

    private fun groups(from: List<Group>) = from.map {
        Row(it.name, it.detail, options = listOf("play" to { play(it.tracks, 0) }) + adding(it.tracks)) {
            group = it
            fill()
            list.setSelection(0)
        }
    }

    // ----------------------------------------------------------- playlists

    private fun groupOf(name: String): Group {
        val known = tracks.associateBy { it.path }
        val paths = playlists[name]
        val found = paths.mapNotNull { known[it] }
        val missing = paths.size - found.size
        return Group(name, count(found.size) + if (missing > 0) ", $missing not on the phone now" else "", found)
    }

    private fun playlistRow(name: String): Row {
        val about = groupOf(name)
        val options = listOf("play" to { play(about.tracks, 0) }) + adding(about.tracks) + listOf(
            "rename" to { askName("Rename $name", name) { new ->
                if (new != name && !new.equals(name, true) && new in playlists) say("There already is a playlist called $new")
                else keep { playlists.rename(name, new) }
            } },
            "delete playlist" to {
                AlertDialog.Builder(this).setTitle("Delete $name?").setMessage("The songs themselves stay on the phone.")
                    .setPositiveButton("delete") { _, _ -> keep { playlists.delete(name) } }
                    .setNegativeButton("cancel", null).show()
                Unit
            },
        )
        return Row(name, about.detail, options = options) {
            playlist = name
            fill()
            list.setSelection(0)
        }
    }

    private fun taking(track: Track): List<Pair<String, () -> Unit>> {
        val name = playlist ?: return emptyList()
        return listOf("remove from playlist" to { keep { playlists.remove(name, track.path) } })
    }

    private fun choosePlaylist(what: List<Track>) {
        fun add(name: String) = keep {
            val added = playlists.add(name, what.map { it.path })
            say(if (added == 0) "Already in $name" else "Added ${count(added)} to $name")
        }
        val names = playlists.names
        if (names.isEmpty()) return askName("New playlist", "", ::add)
        AlertDialog.Builder(this).setTitle("Add to playlist")
            .setItems((listOf("+ new playlist") + names).toTypedArray()) { _, which ->
                if (which == 0) askName("New playlist", "", ::add) else add(names[which - 1])
            }.show()
    }

    private fun askName(title: String, old: String, then: (String) -> Unit) {
        val field = EditText(this).apply {
            setText(old)
            hint = "name"
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val dialog = AlertDialog.Builder(this).setTitle(title).setView(field)
            .setPositiveButton("ok") { _, _ -> field.text.trim().toString().takeIf { it.isNotEmpty() }?.let(then) }
            .setNegativeButton("cancel", null).create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        dialog.show()
        field.requestFocus()
    }

    /** Changes the playlists, or says that it did not work. */
    private fun keep(change: () -> Unit) {
        try { change() } catch (e: IOException) { say("Could not save the playlist: ${e.message}") }
        fill()
    }

    private fun say(words: String) = Toast.makeText(this, words, Toast.LENGTH_SHORT).show()

    // --------------------------------------------------------------- queue

    private fun queue(): List<Row> {
        val player = player ?: return emptyList()
        val known = tracks.associateBy { "${it.id}" }
        return List(player.mediaItemCount) { i ->
            val about = player.getMediaItemAt(i).mediaMetadata
            Row("${about.title}", "${about.artist}", i == player.currentMediaItemIndex,
                listOf("remove from queue" to { player.removeMediaItem(i) }) +
                    listOfNotNull(known[player.getMediaItemAt(i).mediaId]).map { "add to playlist" to { choosePlaylist(listOf(it)) } }) {
                player.seekToDefaultPosition(i)
                start(player)
            }
        }
    }

    private fun adding(what: List<Track>) = listOf(
        "play next" to { add(what, (player?.currentMediaItemIndex ?: 0) + 1) },
        "add to queue" to { add(what, Int.MAX_VALUE) },
        "add to playlist" to { choosePlaylist(what) },
    )

    private fun add(what: List<Track>, at: Int) {
        val player = player ?: return
        player.addMediaItems(at.coerceAtMost(player.mediaItemCount), what.map { it.toItem() })
        player.prepare()
    }

    private fun play(what: List<Track>, at: Int) {
        val player = player ?: return
        player.setMediaItems(what.map { it.toItem() }, at, C.TIME_UNSET)
        start(player)
    }

    private fun start(player: Player) {
        if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
        player.prepare() // does nothing unless the last song failed or this is the first
        player.play()
    }

    // -------------------------------------------------------------- player

    private fun turn(toPlayer: Boolean) {
        page.visibility = if (toPlayer) View.VISIBLE else View.GONE
        lists.visibility = if (toPlayer) View.GONE else View.VISIBLE
        show()
    }

    private fun show(kind: String) {
        scene.kind = kind
        picture.text = "[ $kind ]"
        picture.contentDescription = "Visualizer: $kind. Choose another."
        getPreferences(MODE_PRIVATE).edit().putString("scene", kind).apply()
    }

    /** Shows what the player is doing. */
    private fun show() {
        val player = player
        val about = player?.currentMediaItem?.mediaMetadata
        val playing = player?.isPlaying == true
        trouble.visibility = if (Trouble.reports.isEmpty()) View.GONE else View.VISIBLE
        small.visibility = if (about == null) View.GONE else View.VISIBLE
        for (title in titles) title.text = about?.title ?: "Nothing is playing"
        for (detail in details) detail.text = about?.artist ?: ""
        for (button in starts) {
            button.text = if (playing) "||" else "|>"
            button.contentDescription = if (playing) "Pause" else "Play"
        }
        val mixed = player?.shuffleModeEnabled == true
        shuffle.setTextColor(if (mixed) ACCENT else DIM_TEXT)
        shuffle.contentDescription = if (mixed) "Shuffle is on" else "Shuffle is off"
        val mode = player?.repeatMode ?: Player.REPEAT_MODE_OFF
        repeat.setTextColor(if (mode == Player.REPEAT_MODE_OFF) DIM_TEXT else ACCENT)
        repeat.text = if (mode == Player.REPEAT_MODE_ONE) "rep1" else "rep"
        repeat.contentDescription = arrayOf("Repeat is off", "Repeats this song", "Repeats the queue")[mode]

        val watching = playing && page.visibility == View.VISIBLE
        scene.playing = watching
        if (page.visibility != View.VISIBLE) scene.sleep()
        val awake = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (watching) window.addFlags(awake) else window.clearFlags(awake)
        clock.removeCallbacksAndMessages(null)
        tick()
    }

    private fun tick() {
        val player = player ?: return
        if (!dragging) {
            line.max = (player.duration.coerceAtLeast(0) / 1000).toInt()
            line.progress = (player.currentPosition / 1000).toInt()
        }
        if (scene.playing) clock.postDelayed(::tick, 500)
    }

    // --------------------------------------------------------------- looks

    private fun build(): View {
        tabs = names.mapIndexed { i, name -> button(name, name) { choose(i) }.apply { textSize = 13f } }
        heading = label(16f, MAIN).apply {
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { group = null; fill() }
        }
        search = EditText(this).apply {
            hint = "search"
            contentDescription = "Search"
            textSize = 16f
            typeface = Typeface.MONOSPACE
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = null
            setTextColor(TEXT)
            setHintTextColor(DIM_TEXT)
            setPadding(dp(16), 0, 0, 0)
            setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
        }
        val clear = button("x", "Clear the search") { search.text.clear() }.apply { visibility = View.INVISIBLE }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(text: Editable) {
                clear.visibility = if (text.isEmpty()) View.INVISIBLE else View.VISIBLE
                fill()
                list.setSelection(0)
            }
        })
        searching = LinearLayout(this).apply {
            setBackgroundColor(0xFF141B16.toInt())
            addView(search, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(clear, LinearLayout.LayoutParams(dp(56), dp(48)))
        }
        list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            isFastScrollEnabled = true
            divider = null
            setOnItemClickListener { _, _, at, _ -> hideKeyboard(); rows[at].open() }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScroll(view: AbsListView, first: Int, shown: Int, all: Int) = Unit
                override fun onScrollStateChanged(view: AbsListView, state: Int) {
                    if (state == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) hideKeyboard()
                }
            })
            setOnItemLongClickListener { _, _, at, _ ->
                val row = rows[at]
                if (row.options.isNotEmpty()) AlertDialog.Builder(this@MainActivity).setTitle(row.title)
                    .setItems(row.options.map { it.first }.toTypedArray()) { _, which -> row.options[which].second() }.show()
                true
            }
        }
        empty = button("", null) { if (!mayRead(this)) allow() }
        trouble = button("some songs did not play  [ why? ]", null) { explain() }.apply { textSize = 13f; setTextColor(ACCENT) }
        titles = listOf(label(15f, ACCENT), label(20f, ACCENT).apply { gravity = Gravity.CENTER })
        details = listOf(label(12f, TEXT), label(14f, TEXT).apply { gravity = Gravity.CENTER })
        starts = List(2) { button("|>", "Play") { player?.let { if (it.isPlaying) it.pause() else start(it) } } }
        small = LinearLayout(this).apply {
            setBackgroundColor(0xFF141B16.toInt())
            gravity = Gravity.CENTER_VERTICAL
            addView(column(titles[0], details[0]).apply {
                setPadding(dp(16), dp(10), 0, dp(10))
                contentDescription = "Open the player"
                setOnClickListener { hideKeyboard(); turn(true) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(starts[0], LinearLayout.LayoutParams(dp(72), dp(56)))
        }
        lists = column(bar(tabs, 48), searching, heading).apply {
            addView(FrameLayout(this@MainActivity).apply { addView(list); addView(empty) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(trouble, LinearLayout.LayoutParams(-1, dp(48)))
            addView(small)
        }

        scene = SceneView(this).apply {
            setOnClickListener { SCENES.keys.toList().let { all -> show(all[(all.indexOf(kind) + 1) % all.size]) } }
        }
        picture = button("", null) {
            val all = SCENES.keys.toTypedArray()
            AlertDialog.Builder(this).setTitle("Visualizer").setItems(all) { _, which -> show(all[which]) }.show()
        }.apply { textSize = 13f; setTextColor(DIM_TEXT) }
        show(getPreferences(MODE_PRIVATE).getString("scene", null)?.takeIf { it in SCENES } ?: "lofi")
        line = SeekLine(this).apply {
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, at: Int, byUser: Boolean) {
                    if (byUser && !dragging) player?.seekTo(at * 1000L) // from the keyboard or a screen reader
                }
                override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(bar: SeekBar) { dragging = false; player?.seekTo(bar.progress * 1000L) }
            })
        }
        shuffle = button("mix", null) { player?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
        repeat = button("rep", null) {
            player?.let { it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            } }
        }
        val keys = listOf(shuffle, button("|<", "Previous") { player?.seekToPrevious() }, starts[1],
            button(">|", "Next") { player?.seekToNext() }, repeat)
        for (key in keys.subList(1, 4)) key.textSize = 22f
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(picture, LinearLayout.LayoutParams(-1, dp(48)))
            addView(scene, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(titles[1])
            addView(details[1])
            addView(line, LinearLayout.LayoutParams(-1, dp(48)))
            addView(bar(keys, 64))
        }

        return FrameLayout(this).apply {
            setBackgroundColor(BACKGROUND)
            addView(lists)
            addView(page)
            isFocusableInTouchMode = true // or the search would have the cursor from the start
            // Keep clear of the status bar, the camera, the navigation bar and the keyboard.
            setOnApplyWindowInsetsListener { view, insets ->
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT >= 30) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                } else view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
                insets
            }
        }
    }

    /** Asks again, or opens the settings where Android no longer lets the app ask. */
    private fun allow() {
        if (shouldShowRequestPermissionRationale(MUSIC_PERMISSION)) requestPermissions(arrayOf(MUSIC_PERMISSION), 0)
        else startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun explain() {
        val text = Trouble.text()
        AlertDialog.Builder(this).setTitle("Why songs did not play").setMessage(text)
            .setPositiveButton("copy") { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("asciiamp", text))
            }
            .setNegativeButton("clear") { _, _ -> Trouble.reports.clear(); show() }
            .show()
    }

    private fun label(size: Float, color: Int) = TextView(this).apply {
        textSize = size
        typeface = Typeface.MONOSPACE
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(color)
    }

    private fun button(words: String, spoken: String?, act: () -> Unit) = Button(this).apply {
        text = words
        textSize = 16f
        contentDescription = spoken
        typeface = Typeface.MONOSPACE
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setPadding(0, 0, 0, 0)
        setTextColor(MAIN)
        setBackgroundColor(0)
        setOnClickListener { act() }
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        for (view in views) addView(view)
    }

    private fun bar(views: List<View>, high: Int) = LinearLayout(this).apply {
        for (view in views) addView(view, LinearLayout.LayoutParams(0, dp(high), 1f))
    }

    private fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()
}
