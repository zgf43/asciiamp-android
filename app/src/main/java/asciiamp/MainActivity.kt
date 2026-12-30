package io.github.zgf43.asciiamp

import android.app.Activity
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
import android.os.Parcelable
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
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
import android.widget.SectionIndexer
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.abs

/**
 * Tabs with lists above a small player, and a page with the scene.
 * Swiping sideways goes to the next tab, or back out of an album; up and down opens and closes the page.
 */
class MainActivity : Activity() {
    private class Row(
        val title: String, val detail: String, val playing: Boolean = false,
        val options: Options, val track: Track? = null, val open: () -> Unit,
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
    private var sections = emptyList<Pair<String, Int>>() // letters, and the row where each begins
    private var place: Parcelable? = null // where the list was before a group was opened
    private val picked = linkedSetOf<Track>() // while there are any, a tap on a song picks it
    private var paged = false // whether the page with the scene is open
    internal var player: Player? = null
        private set
    private var connection: ListenableFuture<MediaController>? = null
    private var dragging = false
    private val clock = Handler(Looper.getMainLooper())

    private lateinit var tabs: List<Button>
    private lateinit var search: EditText
    private lateinit var searching: View
    private lateinit var heading: View
    private lateinit var headline: TextView
    private lateinit var note: TextView
    private lateinit var list: ListView
    private lateinit var empty: Button
    private lateinit var trouble: Button
    private lateinit var picking: View
    private lateinit var amount: TextView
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

    private val adapter = object : BaseAdapter(), SectionIndexer {
        override fun getSections(): Array<Any> = this@MainActivity.sections.map { it.first }.toTypedArray()
        override fun getPositionForSection(section: Int) = this@MainActivity.sections.getOrNull(section)?.second ?: 0
        override fun getSectionForPosition(at: Int) = this@MainActivity.sections.indexOfLast { it.second <= at }.coerceAtLeast(0)
        override fun getCount() = rows.size
        override fun getItem(at: Int) = rows[at]
        override fun getItemId(at: Int) = at.toLong()
        override fun getView(at: Int, old: View?, parent: ViewGroup): View {
            val view = old as? LinearLayout ?: rowView()
            val row = rows[at]
            val chosen = row.track in picked
            val choosing = picked.isNotEmpty() && row.track != null
            view.setBackgroundColor(if (chosen) 0x26F3C969 else if (row.playing) 0x1A5AF78E else 0)
            view.isActivated = chosen
            view.getChildAt(1).apply {
                visibility = if (row.options.isEmpty() || choosing) View.INVISIBLE else View.VISIBLE
                contentDescription = "More for ${row.title}"
                setOnClickListener { more(row) }
            }
            val words = view.getChildAt(0) as LinearLayout
            (words.getChildAt(0) as TextView).apply {
                text = (if (chosen) "[x] " else if (choosing) "[ ] " else "") + (if (row.playing) "> " else "") + row.title
                contentDescription = if (choosing) "${row.title}, ${if (chosen) "selected" else "not selected"}" else null
                setTextColor(if (row.playing) ACCENT else TEXT)
            }
            (words.getChildAt(1) as TextView).text = row.detail
            return view
        }
    }

    private fun rowView() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS // or the row itself could not be tapped
        addView(column(label(16f, TEXT), label(12f, DIM_TEXT)).apply { setPadding(dp(16), dp(10), 0, dp(10)) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(button("...", null) {}.apply { setTextColor(DIM_TEXT); isFocusable = false }, LinearLayout.LayoutParams(dp(56), dp(56)))
    }

    private fun more(row: Row) {
        hideKeyboard()
        if (row.options.isNotEmpty()) panel(row.title, null, row.options)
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
            paged -> turn(false)
            picked.isNotEmpty() -> unpick()
            group != null -> leave()
            tab != 0 && search.length() > 0 -> search.text.clear()
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // -------------------------------------------------------------- swipes

    private val swipes by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(from: MotionEvent?, to: MotionEvent, across: Float, down: Float): Boolean {
                if (from == null) return false
                val x = to.x - from.x
                val y = to.y - from.y
                val far = dp(64)
                val sideways = abs(x) > far && abs(x) > 2 * abs(y)
                val upright = abs(y) > far && abs(y) > 2 * abs(x)
                when {
                    paged -> if (upright && y > 0 && inside(scene, from)) turn(false) else return false
                    upright && y < 0 && inside(small, from) -> turn(true)
                    !sideways || !inside(list.parent as View, from) -> return false
                    group != null -> if (x > 0) leave() else return false
                    else -> choose((tab + if (x < 0) 1 else -1).coerceIn(names.indices))
                }
                return true
            }
        }).apply { setIsLongpressEnabled(false) }
    }

    private fun inside(view: View, touch: MotionEvent): Boolean {
        val at = IntArray(2).also(view::getLocationInWindow)
        return view.isShown && touch.x.toInt() in at[0]..at[0] + view.width && touch.y.toInt() in at[1]..at[1] + view.height
    }

    override fun dispatchTouchEvent(touch: MotionEvent): Boolean {
        if (!swipes.onTouchEvent(touch)) return super.dispatchTouchEvent(touch)
        // The row below the finger must not take the swipe for a tap.
        val end = MotionEvent.obtain(touch).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(end)
        end.recycle()
        return true
    }

    // --------------------------------------------------------------- lists

    private fun choose(which: Int) {
        tab = which
        group = null
        tabs.forEachIndexed { i, button -> 
            button.setTextColor(if (i == which) ACCENT else DIM_TEXT)
            button.foreground = if (i == which) underline() else null
            button.isSelected = i == which
        }
        fill()
        // The queue opens where the music is.
        list.setSelection(if (which == 0) ((player?.currentMediaItemIndex ?: 0) - 2).coerceAtLeast(0) else 0)
    }

    private fun enter(which: Group, name: String? = null) {
        place = list.onSaveInstanceState()
        group = which
        playlist = name
        fill()
        list.setSelection(0)
    }

    /** Back to where the list was. */
    private fun leave() {
        group = null
        fill()
        place?.let(list::onRestoreInstanceState)
        place = null
    }

    /** Shows an album or an artist from wherever the user is. */
    private fun visit(which: Int, group: Group) {
        search.text.clear()
        choose(which)
        enter(group)
        if (paged) turn(false)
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
        val letters = if (group != null || tab == 0) emptyList() else rows.map { row ->
            plain(row.title).firstOrNull()?.takeIf { it.isLetter() }?.uppercase() ?: "#"
        }
        sections = letters.withIndex().filter { (i, letter) -> i == 0 || letters[i - 1] != letter }.map { it.value to it.index }
        adapter.notifyDataSetChanged()
        searching.visibility = if (group == null && tab != 0) View.VISIBLE else View.GONE
        heading.visibility = if (group == null) View.GONE else View.VISIBLE
        headline.text = "< ${group?.name}"
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            !mayRead(this) -> "asciiamp needs to see your music.\n\n[ allow ]"
            tab == 0 -> "The queue is empty.\nTap a song to start."
            words.isNotEmpty() -> "Nothing found for \"$words\"."
            tab == 5 && group == null -> "No playlists yet.\nTap ... beside a song to start one."
            group != null -> "This playlist is empty."
            else -> "No music found on this phone."
        }
    }

    // ------------------------------------------------------------- picking

    private fun pick(track: Track) {
        if (!picked.remove(track)) picked += track
        showPicked()
    }

    /** All songs in sight, or none of them if they are picked already. */
    private fun pickAll() {
        val here = rows.mapNotNull { it.track }
        if (!picked.addAll(here)) picked -= here.toSet()
        showPicked()
    }

    private fun unpick() { picked.clear(); showPicked() }

    private fun showPicked() {
        picking.visibility = if (picked.isEmpty()) View.GONE else View.VISIBLE
        amount.text = "${picked.size} selected"
        adapter.notifyDataSetChanged()
    }

    private fun morePicked() {
        val what = picked.toList()
        val name = playlist
        val taking: Options = if (name == null) emptyList()
        else listOf("remove from playlist" to { if (keep { playlists.remove(name, what.map { it.path }) }) unpick() })
        panel(count(what.size), null, adding(what).take(2).map { (words, act) -> words to { act(); unpick() } } + taking)
    }

    private fun songs(from: List<Track>, now: String?) = from.mapIndexed { i, track ->
        Row(track.title, "${track.artist} - ${track.album}", "${track.id}" == now, adding(listOf(track)) + taking(track) + visiting(track) + picking(track), track) { play(from, i) }
    }

    private fun groups(from: List<Group>) = from.map {
        Row(it.name, it.detail, options = listOf("play" to { play(it.tracks, 0) }) + adding(it.tracks)) {
            enter(it)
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
                Unit
            } },
            "delete playlist" to {
                val about = label(13f, TEXT).apply { text = "The songs stay on the phone."; setPadding(dp(20), 0, dp(20), dp(8)) }
                panel("Delete $name?", about, listOf("yes, delete it" to { keep { playlists.delete(name) }; Unit }, "cancel" to {}))
                Unit
            },
        )
        return Row(name, about.detail, options = options) {
            enter(about, name)
        }
    }

    private fun taking(track: Track): Options {
        val name = playlist ?: return emptyList()
        return listOf("remove from playlist" to { keep { playlists.remove(name, listOf(track.path)) }; Unit })
    }

    private fun choosePlaylist(what: List<Track>, done: () -> Unit = {}) {
        fun add(name: String) {
            var added = 0
            if (!keep { added = playlists.add(name, what.map { it.path }) }) return
            say(if (added == 0) "Already in $name" else "Added ${count(added)} to $name")
            done()
        }
        val names = playlists.names
        if (names.isEmpty()) return askName("New playlist", "", ::add)
        panel("Add to playlist", null, listOf("+ new playlist" to { askName("New playlist", "", ::add) }) + names.map { it to { add(it) } })
    }

    private fun askName(title: String, old: String, then: (String) -> Unit) {
        val field = EditText(this).apply {
            setText(old)
            hint = "name"
            typeface = Typeface.MONOSPACE
            setTextColor(TEXT)
            setHintTextColor(DIM_TEXT)
            background = framed(BACKGROUND, BORDER)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        val done = { field.text.trim().toString().takeIf { it.isNotEmpty() }?.let(then); Unit }
        val box = FrameLayout(this).apply { setPadding(dp(20), dp(4), dp(20), dp(8)); addView(field) }
        val dialog = panel(title, box, listOf("ok" to done, "cancel" to {}), typing = true)
        field.setOnEditorActionListener { _, _, _ -> dialog.dismiss(); done(); true }
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        field.requestFocus()
    }

    /** Changes the playlists, or says that it did not work. */
    private fun keep(change: () -> Unit): Boolean {
        val failed = runCatching(change).exceptionOrNull()
        if (failed is IOException) say("Could not save the playlist: ${failed.message}") else failed?.let { throw it }
        fill()
        return failed == null
    }

    private fun say(words: String) {
        note.text = words
        note.animate().cancel()
        note.alpha = 1f
        note.visibility = View.VISIBLE
        note.animate().alpha(0f).setStartDelay(2500).setDuration(300).withEndAction { note.visibility = View.GONE }
    }

    // --------------------------------------------------------------- queue

    private fun queue(): List<Row> {
        val player = player ?: return emptyList()
        val known = tracks.associateBy { "${it.id}" }
        return List(player.mediaItemCount) { i ->
            val about = player.getMediaItemAt(i).mediaMetadata
            val track = known[player.getMediaItemAt(i).mediaId]
            Row("${about.title}", "${about.artist}", i == player.currentMediaItemIndex,
                listOf("remove from queue" to { player.removeMediaItem(i) }) +
                    listOfNotNull(track).flatMap { listOf("add to playlist" to { choosePlaylist(listOf(it)) }) + visiting(it) + picking(it) }, track) {
                player.seekToDefaultPosition(i)
                start(player)
            }
        }
    }

    private fun picking(track: Track): Options = listOf("select several" to { if (track !in picked) pick(track) })

    private fun visiting(track: Track): Options = listOf(
        "go to album" to { albums(tracks).find { track in it.tracks }?.let { visit(2, it) }; Unit },
        "go to artist" to { artists(tracks).find { track in it.tracks }?.let { visit(3, it) }; Unit },
    )

    private fun adding(what: List<Track>): Options = listOf(
        "play next" to { add(what, (player?.currentMediaItemIndex ?: 0) + 1); say("Playing next: ${count(what.size)}") },
        "add to queue" to { add(what, Int.MAX_VALUE); say("Added ${count(what.size)} to the queue") },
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
        if (toPlayer == paged) return
        paged = toPlayer
        page.visibility = View.VISIBLE
        lists.visibility = View.VISIBLE
        val far = lists.height.toFloat()
        if (toPlayer) page.translationY = far
        page.animate().translationY(if (toPlayer) 0f else far).setDuration(220).withEndAction {
            (if (toPlayer) lists else page).visibility = View.GONE
        }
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

        val watching = playing && paged
        scene.playing = watching
        if (!paged) scene.sleep()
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
        headline = label(16f, MAIN).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, 0, 0)
            background = touchable(null)
            setOnClickListener { leave() }
        }
        heading = LinearLayout(this).apply {
            setBackgroundColor(RAISED)
            addView(headline, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(button("|>", "Play all") { group?.let { if (it.tracks.isNotEmpty()) play(it.tracks, 0) } }, LinearLayout.LayoutParams(dp(56), dp(48)))
            addView(button("mix", "Shuffle all") {
                group?.tracks?.takeIf { it.isNotEmpty() }?.let { player?.shuffleModeEnabled = true; play(it, it.indices.random()) }
            }, LinearLayout.LayoutParams(dp(64), dp(48)))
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
            setBackgroundColor(RAISED)
            addView(search, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(clear, LinearLayout.LayoutParams(dp(56), dp(48)))
        }
        list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            isFastScrollEnabled = true
            divider = null
            setOnItemClickListener { _, _, at, _ -> 
                hideKeyboard()
                val row = rows[at]
                if (picked.isNotEmpty() && row.track != null) pick(row.track) else row.open()
            }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScroll(view: AbsListView, first: Int, shown: Int, all: Int) = Unit
                override fun onScrollStateChanged(view: AbsListView, state: Int) {
                    if (state == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) hideKeyboard()
                }
            })
            setOnItemLongClickListener { _, _, at, _ ->
                val track = rows[at].track
                if (track != null) { hideKeyboard(); pick(track) } else more(rows[at])
                true
            }
        }
        empty = button("", null) { if (!mayRead(this)) allow() }
        trouble = button("some songs did not play  [ why? ]", null) { explain() }.apply { textSize = 13f; setTextColor(ACCENT) }
        amount = label(14f, ACCENT).apply { gravity = Gravity.CENTER_VERTICAL; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        picking = LinearLayout(this).apply {
            background = framed(RAISED, ACCENT)
            visibility = View.GONE
            fun add(view: View, wide: Int) = addView(view, LinearLayout.LayoutParams(dp(wide), dp(52)))
            add(button("x", "Stop selecting", ::unpick), 44)
            addView(amount, LinearLayout.LayoutParams(0, dp(52), 1f))
            add(button("all", "Select all", ::pickAll).apply { textSize = 14f }, 44)
            add(button("add to playlist", null) { choosePlaylist(picked.toList(), ::unpick) }.apply { textSize = 13f }, 128)
            add(button("...", "More for the selected songs", ::morePicked), 44)
        }
        titles = listOf(label(15f, ACCENT), label(20f, ACCENT).apply { gravity = Gravity.CENTER })
        details = listOf(label(12f, TEXT), label(14f, TEXT).apply { gravity = Gravity.CENTER })
        starts = List(2) { button("|>", "Play") { player?.let { if (it.isPlaying) it.pause() else start(it) } } }
        small = LinearLayout(this).apply {
            background = framed(RAISED, BORDER)
            gravity = Gravity.CENTER_VERTICAL
            addView(column(titles[0], details[0]).apply {
                setPadding(dp(16), dp(10), 0, dp(10))
                contentDescription = "Open the player"
                background = touchable(null)
                setOnClickListener { hideKeyboard(); turn(true) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(starts[0], LinearLayout.LayoutParams(dp(56), dp(56)))
            addView(button(">|", "Next") { player?.seekToNext() }, LinearLayout.LayoutParams(dp(56), dp(56)))
        }
        lists = column(bar(tabs, 48), searching, heading).apply {
            addView(FrameLayout(this@MainActivity).apply { addView(list); addView(empty) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(trouble, LinearLayout.LayoutParams(-1, dp(48)))
            addView(picking, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(6), dp(4), dp(6), 0) })
            addView(small, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(6), dp(4), dp(6), dp(6)) })
        }

        scene = SceneView(this).apply {
            setOnClickListener { SCENES.keys.toList().let { all -> show(all[(all.indexOf(kind) + 1) % all.size]) } }
        }
        picture = button("", null) {
            panel("Visualizer", null, SCENES.keys.map { (if (it == scene.kind) "> $it" else it) to { show(it) } })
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
        starts[1].background = touchable(framed(RAISED, MAIN))
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(BACKGROUND)
            isClickable = true // so that nothing below it can be touched
            addView(LinearLayout(this@MainActivity).apply {
                addView(button("v", "Close the player") { turn(false) }, LinearLayout.LayoutParams(dp(56), dp(48)))
                addView(picture, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(button("...", "More for this song") {
                    val id = player?.currentMediaItem?.mediaId
                    tracks.find { "${it.id}" == id }?.let { panel(it.title, null, listOf("add to playlist" to { choosePlaylist(listOf(it)) }) + visiting(it)) }
                }, LinearLayout.LayoutParams(dp(56), dp(48)))
            })
            addView(scene, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(titles[1])
            addView(details[1])
            addView(line, LinearLayout.LayoutParams(-1, dp(48)))
            addView(bar(keys, 60), LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(4), 0, dp(4), dp(10)) })
        }
        note = label(13f, TEXT).apply {
            background = framed(RAISED, MAIN)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }

        return FrameLayout(this).apply {
            setBackgroundColor(BACKGROUND)
            addView(lists)
            addView(page)
            addView(note, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { setMargins(dp(16), 0, dp(16), dp(88)) })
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
        val body = label(12f, TEXT).apply { isSingleLine = false; this.text = text; setPadding(dp(20), 0, dp(20), dp(8)) }
        panel("Why songs did not play", body, listOf(
            "copy" to { getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("asciiamp", text)) },
            "clear" to { Trouble.reports.clear(); show() },
        ))
    }
}
