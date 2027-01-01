package io.github.zgf43.asciiamp

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import android.provider.MediaStore
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.SectionIndexer
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream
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
        val options: Options, val track: Track? = null, val cover: Track? = track,
        val icon: Int = R.drawable.ic_song, val open: () -> Unit,
    )

    private val names = listOf("queue", "folders", "albums", "artists", "songs", "playlists")
    private val pictures = listOf(R.drawable.ic_queue, R.drawable.ic_folder, R.drawable.ic_album, R.drawable.ic_artist,
        R.drawable.ic_song, R.drawable.ic_playlist)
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
    private var leaving = emptyList<Track>() // while Android asks whether to delete them
    private var grabbed = -1 // the row whose handle was touched
    private var moving = -1 // where that row is now, once it follows the finger
    private var finger = 0f
    private val slack by lazy { ViewConfiguration.get(this).scaledTouchSlop }
    private var paged = false // whether the page with the scene is open
    private var full = false // whether the scene has the whole screen
    internal var player: Player? = null
        private set
    private var connection: ListenableFuture<MediaController>? = null
    private var dragging = false
    private val clock = Handler(Looper.getMainLooper())

    private lateinit var tabs: List<LinearLayout>
    private lateinit var search: EditText
    private lateinit var searching: View
    private lateinit var heading: View
    private lateinit var headline: TextView
    private lateinit var subline: TextView
    private lateinit var out: View
    private lateinit var starting: List<View>
    private lateinit var queues: View
    private lateinit var dots: View
    private lateinit var note: TextView
    private lateinit var list: ListView
    private lateinit var empty: Button
    private lateinit var trouble: Button
    private lateinit var picking: View
    private lateinit var amount: TextView
    private lateinit var lists: View
    private lateinit var page: View
    private lateinit var around: List<View> // everything on the page but the scene
    private lateinit var moon: ImageButton
    private lateinit var small: View
    private lateinit var scene: SceneView
    private lateinit var picture: Button
    private lateinit var line: SeekLine
    private lateinit var titles: List<TextView>
    private lateinit var details: List<TextView>
    private lateinit var covers: List<ImageView>
    private lateinit var thin: ProgressBar
    private lateinit var starts: List<ImageButton>
    private lateinit var shuffle: ImageButton
    private lateinit var repeat: ImageButton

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
            view.setBackgroundColor(if (at == moving) veil(MAIN, 0x40) else if (chosen) veil(ACCENT, 0x26) else if (row.playing) veil(MAIN, 0x1A) else 0)
            val cover = view.getChildAt(0) as ImageView
            if (chosen) {
                Covers.show(cover, null, R.drawable.ic_check)
                (cover.background as GradientDrawable).setColor(ACCENT)
                cover.tint(BACKGROUND)
            } else Covers.show(cover, row.cover, row.icon)
            val words = view.getChildAt(1) as LinearLayout
            (words.getChildAt(0) as TextView).apply {
                text = row.title
                contentDescription = when {
                    choosing -> "${row.title}, ${if (chosen) "selected" else "not selected"}"
                    row.playing -> "${row.title}, playing"
                    else -> null
                }
                setTextColor(if (row.playing) MAIN else TEXT)
            }
            (words.getChildAt(1) as TextView).text = row.detail
            view.getChildAt(2).apply {
                visibility = if (movable()) View.VISIBLE else View.GONE
                contentDescription = "Move ${row.title}"
                setOnTouchListener { _, touch ->
                    if (touch.actionMasked == MotionEvent.ACTION_DOWN) { grabbed = at; finger = touch.rawY }
                    false
                }
                setOnClickListener { askWhere(at) } // for who cannot drag
            }
            view.getChildAt(3).apply {
                // The slider for long lists is in this place. So only playlists have the dots, and the handles stay clear of it.
                visibility = if (movable()) View.INVISIBLE else if (tab == 5 && group == null) View.VISIBLE else View.GONE
                contentDescription = "More for ${row.title}"
                setOnClickListener { more(row) }
            }
            return view
        }
    }

    private fun rowView() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS // or the row itself could not be tapped
        addView(cover(), LinearLayout.LayoutParams(dp(48), dp(48)).apply { setMargins(dp(12), dp(7), dp(14), dp(7)) })
        addView(column(label(16f, TEXT), label(13f, DIM_TEXT)), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(16) })
        addView(icon(R.drawable.ic_move, null) {}.apply { tint(DIM_TEXT); isFocusable = false }, LinearLayout.LayoutParams(dp(44), dp(56)))
        addView(icon(R.drawable.ic_more, null) {}.apply { tint(DIM_TEXT); isFocusable = false }, LinearLayout.LayoutParams(dp(52), dp(56)))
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
        Look.load(this)
        draw()
        if (!mayRead(this)) requestPermissions(arrayOf(MUSIC_PERMISSION), 0)
    }

    private fun draw() {
        setContentView(build())
        val light = isLight(BACKGROUND)
        @Suppress("DEPRECATION")
        window.apply {
            statusBarColor = BACKGROUND
            navigationBarColor = BACKGROUND
            // Dark symbols on a light background.
            decorView.systemUiVisibility = if (light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0
        }
        choose(tab)
        show()
    }

    /** Draws everything in the new colors, with the same things open as before. */
    private fun redraw() {
        val words = search.text.toString()
        val open = group
        val name = playlist
        val there = list.onSaveInstanceState()
        val delay = scene.delay
        scene.sleep()
        draw()
        scene.delay = delay
        search.setText(words)
        group = open
        playlist = name
        fill()
        list.onRestoreInstanceState(there)
        showPicked()
        if (paged) { page.visibility = View.VISIBLE; lists.visibility = View.GONE }
        fill(full)
        window.decorView.requestApplyInsets()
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
        drop(false)
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<String>, results: IntArray) = load()

    private fun load() {
        thread {
            val found = loadLibrary(this)
            runOnUiThread { tracks = found.tracks; hollow = found.empty; fill(); show(); hint() }
        }
    }

    /** Once, because nothing on the screen shows that a song can be held. */
    private fun hint() {
        val saved = getPreferences(MODE_PRIVATE)
        if (tracks.isEmpty() || saved.getBoolean("hinted", false)) return
        say("Hold a song to add, delete or do more with it")
        saved.edit().putBoolean("hinted", true).apply()
    }

    @Deprecated("The replacement needs Android 13")
    override fun onBackPressed() {
        when {
            full -> fill(false)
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
                    paged -> if (!upright || y < 0 || !inside(scene, from)) return false else if (full) fill(false) else turn(false)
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
        if (grabbed >= 0) return drag(touch)
        if (!swipes.onTouchEvent(touch)) return super.dispatchTouchEvent(touch)
        cancel(touch) // the row below the finger must not take the swipe for a tap
        return true
    }

    private fun cancel(touch: MotionEvent) {
        val end = MotionEvent.obtain(touch).apply { action = MotionEvent.ACTION_CANCEL }
        super.dispatchTouchEvent(end)
        end.recycle()
    }

    // -------------------------------------------------------------- moving

    private fun movable() = picked.isEmpty() && rows.size > 1 && (playlist != null || tab == 0 && group == null)

    private fun drag(touch: MotionEvent): Boolean {
        val ends = touch.actionMasked == MotionEvent.ACTION_UP || touch.actionMasked == MotionEvent.ACTION_CANCEL
        if (moving < 0) {
            if (touch.actionMasked != MotionEvent.ACTION_MOVE || abs(touch.rawY - finger) < slack) {
                if (ends || touch.actionMasked == MotionEvent.ACTION_DOWN) grabbed = -1
                return super.dispatchTouchEvent(touch)
            }
            cancel(touch)
            moving = grabbed
            list.post(scroll)
        }
        finger = touch.rawY
        follow()
        if (ends) drop(touch.actionMasked == MotionEvent.ACTION_UP)
        return true
    }

    /** Puts the row where the finger is. */
    private fun follow() {
        val top = IntArray(2).also(list::getLocationOnScreen)[1]
        val y = (finger - top).toInt().coerceIn(0, maxOf(0, list.height - 1))
        val to = list.pointToPosition(list.width / 2, y).takeIf { it in rows.indices } ?: if (y > list.height / 2 && list.lastVisiblePosition == rows.lastIndex) rows.lastIndex else return
        if (to != moving) {
            rows = rows.toMutableList().apply { add(to, removeAt(moving)) }
            moving = to
        }
        adapter.notifyDataSetChanged()
    }

    /** Near an edge the list goes on by itself. */
    private val scroll = object : Runnable {
        override fun run() {
            if (moving < 0) return
            val y = finger - IntArray(2).also(list::getLocationOnScreen)[1]
            val step = if (y < dp(56)) -dp(7) else if (y > list.height - dp(56)) dp(7) else 0
            if (step != 0 && list.canScrollList(step)) { list.scrollListBy(step); follow() }
            list.postDelayed(this, 16)
        }
    }

    private fun drop(here: Boolean) {
        val from = grabbed
        val to = moving
        grabbed = -1
        moving = -1
        if (to < 0) return
        if (here) move(from, to, rows) else fill()
    }

    /** [now] are the rows with the song in its new place. */
    private fun move(from: Int, to: Int, now: List<Row>) {
        val name = playlist
        if (from == to) fill()
        else if (name != null) keep { playlists.sort(name, now.mapNotNull { it.track?.path }) }
        else { player?.moveMediaItem(from, to); fill() }
    }

    private fun askWhere(at: Int) {
        fun to(place: Int) = move(at, place, rows.toMutableList().apply { add(place, removeAt(at)) })
        val up: Options = if (at == 0) emptyList() else listOf("to the top" to { to(0) }, "up" to { to(at - 1) })
        val down: Options = if (at == rows.lastIndex) emptyList() else listOf("down" to { to(at + 1) }, "to the bottom" to { to(rows.lastIndex) })
        panel("Move ${rows[at].title}", null, up + down)
    }

    // --------------------------------------------------------------- lists

    private fun choose(which: Int) {
        tab = which
        group = null
        tabs.forEachIndexed { i, button -> 
            val color = if (i == which) MAIN else DIM_TEXT
            (button.getChildAt(0) as ImageView).tint(color)
            (button.getChildAt(1) as TextView).setTextColor(color)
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
        if (moving >= 0) return // it is done once the row is dropped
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
            else -> songs(tracks, now) + Row(if (hollow == 1) "1 empty file left out" else "$hollow empty files left out", "0 bytes: there is no sound in them", options = emptyList(), icon = R.drawable.ic_close) {}
        }
        val letters = if (group != null || tab == 0) emptyList() else rows.map { row ->
            plain(row.title).firstOrNull()?.takeIf { it.isLetter() }?.uppercase() ?: "#"
        }
        sections = letters.withIndex().filter { (i, letter) -> i == 0 || letters[i - 1] != letter }.map { it.value to it.index }
        adapter.notifyDataSetChanged()
        searching.visibility = if (group == null && tab != 0) View.VISIBLE else View.GONE
        val whole = group == null && tab == 4 && rows.any { it.track != null }
        val all = PlayerService.shared
        val queued = group == null && tab == 0 && all != null
        val listed = group == null && tab == 5
        heading.visibility = if (group != null || whole || queued || listed) View.VISIBLE else View.GONE
        for (button in starting) button.visibility = if (queued || listed) View.GONE else View.VISIBLE
        queues.visibility = if (queued) View.VISIBLE else View.GONE
        dots.visibility = if (queued || listed || whole) View.VISIBLE else View.GONE
        out.visibility = if (group == null) View.GONE else View.VISIBLE
        headline.text = when {
            queued -> all!!.names[all.now]
            listed -> if (playlists.names.size == 1) "1 playlist" else "${playlists.names.size} playlists"
            else -> group?.name ?: count(rows.count { it.track != null })
        }
        subline.visibility = if (group == null && !queued) View.GONE else View.VISIBLE
        subline.text = count(rows.size) + if (queued && all!!.names.size > 1) ", queue ${all.now + 1} of ${all.names.size}" else ""
        empty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        empty.text = when {
            !mayRead(this) -> "asciiamp needs to see your music.\n\n[ allow ]"
            tab == 0 -> "The queue is empty.\nTap a song to start."
            words.isNotEmpty() -> "Nothing found for \"$words\"."
            tab == 5 && group == null -> "No playlists yet.\nHold a song, then add it to one."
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
        val one = what.singleOrNull()
        val title = one?.title ?: count(what.size)
        val taking: Options = when {
            name != null -> listOf("remove from playlist" to { if (keep { playlists.remove(name, what.map { it.path }) }) unpick() })
            tab == 0 -> listOf("remove from queue" to { PlayerService.shared?.remove(what); unpick() })
            else -> emptyList()
        }
        // Adding to a playlist has a button of its own beside this menu.
        val others = adding(what, one?.title ?: "Selected songs").take(3) + (one?.let(::visiting) ?: emptyList())
        panel(title, null, others.map { (words, act) -> words to { act(); unpick() } } + taking + deleting(what))
    }

    private fun songs(from: List<Track>, now: String?) = from.mapIndexed { i, track ->
        Row(track.title, "${track.artist} - ${track.album}", "${track.id}" == now, emptyList(), track) { play(from, i) }
    }

    private fun groups(from: List<Group>) = from.map {
        Row(it.name, it.detail, options = listOf("play" to { play(it.tracks, 0) }) + adding(it.tracks, it.name),
            cover = if (tab == 1) null else it.tracks[0], icon = pictures[tab]) {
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
        val options = listOf("play" to { play(about.tracks, 0) }) + adding(about.tracks, name) + listOf(
            "rename" to { askName("Rename $name", name) { new ->
                if (new != name && !new.equals(name, true) && new in playlists) say("There already is a playlist called $new")
                else keep { playlists.rename(name, new) }
                Unit
            } },
            "delete playlist" to {
                panel("Delete $name?", about("The songs stay on the phone."), listOf("yes, delete it" to { keep { playlists.delete(name) }; Unit }, "cancel" to {}))
                Unit
            },
        )
        return Row(name, about.detail, options = options, cover = about.tracks.firstOrNull(), icon = R.drawable.ic_playlist) {
            enter(about, name)
        }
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
        panel("Add to playlist", null, listOf("+ new playlist" to { askName("New playlist", "", ::add) }) + names.map { it to { add(it) } }, icon = R.drawable.ic_playlist)
    }

    private fun moreApp() = panel("asciiamp ${BuildConfig.VERSION_NAME}", about("The app never goes online. To check for updates, it opens its page in your browser."), listOf(
        "even loudness" to ::askLoudness,
        "check for updates" to {
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/zgf43/asciiamp-android/releases/latest"))) }
            catch (e: ActivityNotFoundException) { say("This phone has no browser") }
        },
    ))

    private fun morePlaylists() = panel("Playlists", about("A backup is a file that stays when asciiamp is uninstalled. Keep it in Downloads or in the cloud."), listOf(
        "back up playlists" to {
            if (playlists.names.isEmpty()) say("There are no playlists yet")
            else ask(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE, "asciiamp playlists.json"), BACKUP)
        },
        // Any type: many apps that keep files do not know what a .json is.
        "restore a backup" to { ask(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), RESTORE) },
    ))

    private fun ask(where: Intent, code: Int) {
        try { @Suppress("DEPRECATION") startActivityForResult(where.addCategory(Intent.CATEGORY_OPENABLE), code) }
        catch (e: ActivityNotFoundException) { say("This phone has no app to choose a file with") }
    }

    @Deprecated("The replacement needs another library")
    override fun onActivityResult(code: Int, result: Int, answer: Intent?) {
        if (code == DELETE) { if (result == RESULT_OK && leaving.isNotEmpty()) deleted(leaving); return }
        val file = answer?.data
        if (result != RESULT_OK || file == null) return
        val text = if (code == BACKUP) playlists.backup() else ""
        thread { // the file may be in the cloud
            val done = runCatching {
                if (code == BACKUP) {
                    (contentResolver.openOutputStream(file, "wt") ?: throw IOException("the file cannot be written")).use { it.write(text.encodeToByteArray()) }
                    null
                } else {
                    val most = 10_000_000
                    val bytes = (contentResolver.openInputStream(file) ?: throw IOException("the file cannot be read")).use { from ->
                        ByteArrayOutputStream().also { to ->
                            val part = ByteArray(65536)
                            while (to.size() <= most) { val got = from.read(part); if (got < 0) break; to.write(part, 0, got) }
                        }
                    }
                    if (bytes.size() > most) throw IOException("this is no asciiamp backup")
                    bytes.toString("UTF-8") to loadLibrary(this).tracks.map { it.path }
                }
            }
            runOnUiThread {
                done.onSuccess { found ->
                    if (found == null) say("Playlists backed up")
                    else {
                        var lists = 0
                        if (keep { lists = playlists.restore(found.first, found.second) }) say(if (lists == 1) "Restored 1 playlist" else "Restored $lists playlists")
                    }
                }.onFailure { say("That did not work: ${it.message}") }
            }
        }
    }

    private fun askName(title: String, old: String, then: (String) -> Unit) {
        val field = EditText(this).apply {
            setText(old)
            hint = "Name"
            setTextColor(TEXT)
            setHintTextColor(DIM_TEXT)
            highlightColor = veil(MAIN, 0x55)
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
        if (failed is IOException) say("That did not work: ${failed.message}") else failed?.let { throw it }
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
                listOf("remove from queue" to { player.removeMediaItem(i) }), track) {
                player.seekToDefaultPosition(i)
                start(player)
            }
        }
    }

    /** Android itself asks the user before it deletes anything. Before Android 11 it could not do that. */
    private fun deleting(what: List<Track>): Options = if (Build.VERSION.SDK_INT < 30) emptyList() else listOf("delete from phone" to {
        if (what.size > 2000) say("Android deletes 2000 songs at a time at most")
        else {
            leaving = what
            val question = MediaStore.createDeleteRequest(contentResolver, what.map { songUri(it.id) })
            startIntentSenderForResult(question.intentSender, DELETE, null, 0, 0, 0)
        }
    })

    /** Takes songs that were just deleted out of everything that still has them. */
    private fun deleted(gone: List<Track>) {
        PlayerService.shared?.remove(gone)
        tracks -= gone.toSet()
        picked.clear()
        showPicked()
        val open = group
        if (open != null && playlist == null) {
            val left = open.tracks - gone.toSet()
            if (left.isEmpty()) leave() else group = open.copy(tracks = left)
        }
        val paths = gone.map { it.path }.toSet()
        if (keep { for (name in playlists.names) if (playlists[name].any { it in paths }) playlists.remove(name, paths.toList()) })
            say("Deleted ${if (gone.size == 1) gone[0].title else count(gone.size)}")
    }

    private fun visiting(track: Track): Options = listOf(
        "go to album" to { albums(tracks).find { track in it.tracks }?.let { visit(2, it) }; Unit },
        "go to artist" to { artists(tracks).find { track in it.tracks }?.let { visit(3, it) }; Unit },
    )

    private fun adding(what: List<Track>, name: String): Options = listOf(
        "play next" to { add(what, (player?.currentMediaItemIndex ?: 0) + 1); say("Playing next: ${count(what.size)}") },
        "add to queue" to { chooseQueue(what) },
        "play in new queue" to { PlayerService.shared?.start(name); play(what, 0); say("Playing in a new queue") },
        "add to playlist" to { choosePlaylist(what) },
    )

    private fun chooseQueue(what: List<Track>) {
        val all = PlayerService.shared ?: return
        fun into(which: Int) {
            if (which == all.now) add(what, Int.MAX_VALUE) else all.add(which, what)
            say("Added ${count(what.size)} to ${if (all.names.size == 1) "the queue" else all.names[which]}")
        }
        if (all.names.size == 1) into(0)
        else panel("Add to which queue?", null, all.names.mapIndexed { i, name -> (if (i == all.now) "$name (now)" else name) to { into(i) } }, icon = R.drawable.ic_queue)
    }

    private fun showQueues() {
        val all = PlayerService.shared ?: return
        panel("Queues", null, listOf("+ new queue" to { askName("New queue", "") { all.start(it); fill() } }) + all.names.mapIndexed { i, name ->
            "$name, ${count(all.size(i))}${if (i == all.now) " (now)" else ""}" to { all.open(i, tracks); choose(0) }
        }, icon = R.drawable.ic_queue)
    }

    private fun moreQueue() {
        val all = PlayerService.shared ?: return
        val name = all.names[all.now]
        panel(name, null, listOf(
            "+ new queue" to { askName("New queue", "") { all.start(it); fill() } },
            "rename queue" to { askName("Rename $name", name) { all.rename(it); fill() } },
            "delete queue" to {
                panel("Delete $name?", about("The songs stay on the phone."), listOf("yes, delete it" to { all.delete(tracks); choose(0) }, "cancel" to {}))
                Unit
            },
        ))
    }

    private fun about(words: String) = label(13f, TEXT).apply { isSingleLine = false; text = words; setPadding(dp(20), 0, dp(20), dp(8)) }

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
        fill(false)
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

    /** On its side, the phone shows only the picture. */
    override fun onConfigurationChanged(now: Configuration) {
        super.onConfigurationChanged(now)
        if (paged) fill(now.orientation == Configuration.ORIENTATION_LANDSCAPE)
    }

    /** Gives the scene the whole screen, or takes it back. */
    private fun fill(whole: Boolean) {
        full = whole
        for (view in around) view.visibility = if (whole) View.GONE else View.VISIBLE
        if (Build.VERSION.SDK_INT >= 30) window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (whole) hide(WindowInsets.Type.systemBars()) else show(WindowInsets.Type.systemBars())
        } else @Suppress("DEPRECATION") window.decorView.apply {
            val bars = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            systemUiVisibility = if (whole) systemUiVisibility or bars else systemUiVisibility and bars.inv()
        }
        val saved = getPreferences(MODE_PRIVATE)
        if (!whole || saved.getBoolean("filled", false)) return
        say("Swipe down or go back to see the buttons")
        saved.edit().putBoolean("filled", true).apply()
    }

    private fun askSleep() {
        val sleep = PlayerService.sleep ?: return
        val now = if (sleep.atEndOfSong) "The music stops after this song." else if (sleep.on) "The music stops in ${minutes(sleep.left)}." else "The music gets quieter at the end, then stops."
        val off: Options = if (sleep.on) listOf("turn it off" to { sleep.off(); show(); say("The sleep timer is off") }) else emptyList()
        panel("Sleep timer", about(now), off + listOf(15, 30, 45, 60, 90).map { length ->
            minutes(length) to { sleep.after(length); show(); say("The music stops in ${minutes(length)}") }
        } + ("After this song" to { sleep.afterThisSong(); show(); say("The music stops after this song") }), icon = R.drawable.ic_moon)
    }

    private fun minutes(count: Int) = if (count == 1) "1 minute" else "$count minutes"

    private fun askLoudness() {
        val level = PlayerService.loudness ?: return
        val quieter = level.quieter
        val song = when {
            !level.on || player?.currentMediaItem == null -> ""
            quieter == null -> "\n\nThis song is not measured yet."
            quieter < 0.5f -> "\n\nThis song plays as loud as it is."
            else -> "\n\nThis song is turned down by %.0f dB.".format(quieter)
        }
        panel("Even loudness is ${if (level.on) "on" else "off"}", about("Turns loud songs down, so that you don't have to reach for the volume. Your files are not changed.$song"),
            listOf((if (level.on) "turn it off" else "turn it on") to { level.on = !level.on; say("Even loudness is ${if (level.on) "on" else "off"}") }, "cancel" to {}))
    }

    private fun show(kind: String) {
        scene.kind = kind
        picture.text = shown(kind)
        picture.contentDescription = "Visualizer: $kind. Choose another."
        getPreferences(MODE_PRIVATE).edit().putString("scene", kind).apply()
    }

    /** Wireless headphones play later than others, and not all of them tell the phone by how much. */
    private fun output(): String {
        val wireless = getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
        return if (wireless) "delay-bluetooth" else "delay"
    }

    private fun askTiming() {
        val key = output()
        val words = about("")
        fun use(delay: Int) {
            scene.delay = delay
            getPreferences(MODE_PRIVATE).edit().putInt(key, delay).apply()
            words.text = when {
                delay > 0 -> "The picture comes $delay ms later."
                delay < 0 -> "The picture comes ${-delay} ms earlier."
                else -> "If the picture is ahead of the music, move this to the right. If it is late, to the left."
            } + if (key == "delay") "" else "\nFor Bluetooth only."
        }
        val bar = SeekBar(this).apply {
            contentDescription = "Timing of the picture"
            max = 80
            progress = scene.delay / 10 + 30
            progressTintList = ColorStateList.valueOf(MAIN)
            thumbTintList = ColorStateList.valueOf(MAIN)
            setPadding(dp(28), dp(12), dp(28), dp(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, at: Int, byUser: Boolean) { if (byUser) use((at - 30) * 10) }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }
        use(scene.delay)
        panel("Timing", column(words, bar), listOf("ok" to {}, "reset" to { use(0) })).window!!.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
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
            button.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            button.contentDescription = if (playing) "Pause" else "Play"
        }
        val track = tracks.find { "${it.id}" == player?.currentMediaItem?.mediaId }
        for (cover in covers) if (cover.tag != track?.id || cover.drawable == null) Covers.show(cover, track, R.drawable.ic_song)
        val mixed = player?.shuffleModeEnabled == true
        shuffle.tint(if (mixed) MAIN else DIM_TEXT)
        shuffle.contentDescription = if (mixed) "Shuffle is on" else "Shuffle is off"
        val mode = player?.repeatMode ?: Player.REPEAT_MODE_OFF
        repeat.tint(if (mode == Player.REPEAT_MODE_OFF) DIM_TEXT else MAIN)
        repeat.setImageResource(if (mode == Player.REPEAT_MODE_ONE) R.drawable.ic_repeat_one else R.drawable.ic_repeat)
        repeat.contentDescription = arrayOf("Repeat is off", "Repeats this song", "Repeats the queue")[mode]

        val watching = playing && paged
        if (watching) scene.delay = getPreferences(MODE_PRIVATE).getInt(output(), 0)
        scene.playing = watching
        if (!paged) scene.sleep()
        val awake = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        if (watching) window.addFlags(awake) else window.clearFlags(awake)
        clock.removeCallbacksAndMessages(null)
        tick()
    }

    private fun showSleep() {
        val sleep = PlayerService.sleep
        moon.tint(if (sleep?.on == true) MAIN else DIM_TEXT)
        val spoken = if (sleep?.on != true) "Sleep timer is off" else if (sleep.atEndOfSong) "Sleep timer: after this song" else "Sleep timer: ${minutes(sleep.left)} left"
        if (moon.contentDescription != spoken) moon.contentDescription = spoken
    }

    private fun tick() {
        val player = player ?: return
        if (!dragging) {
            line.max = (player.duration.coerceAtLeast(0) / 1000).toInt()
            line.progress = (player.currentPosition / 1000).toInt()
            thin.max = line.max
            thin.progress = line.progress
        }
        showSleep()
        if (player.isPlaying) clock.postDelayed(::tick, 500)
    }

    // --------------------------------------------------------------- looks

    private fun build(): View {
        tabs = names.mapIndexed { i, name ->
            column().apply {
                gravity = Gravity.CENTER
                contentDescription = name
                background = touchable(null)
                addView(ImageView(context).apply { setImageResource(pictures[i]) }, LinearLayout.LayoutParams(dp(24), dp(24)))
                addView(label(11f, DIM_TEXT).apply { text = shown(name); setPadding(0, dp(3), 0, 0) }, LinearLayout.LayoutParams(-2, -2))
                setOnClickListener { choose(i) }
            }
        }
        headline = label(17f, TEXT)
        subline = label(12f, DIM_TEXT)
        out = icon(R.drawable.ic_back, "Back to the list") { leave() }
        fun inSight() = rows.mapNotNull { it.track }
        heading = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(out, LinearLayout.LayoutParams(dp(48), dp(52)))
            addView(column(headline, subline).apply { setPadding(dp(14), 0, 0, 0); setOnClickListener { if (group != null) leave() else if (tab == 0) showQueues() } }, LinearLayout.LayoutParams(0, -2, 1f))
            starting = listOf(icon(R.drawable.ic_play, "Play all") { inSight().let { if (it.isNotEmpty()) play(it, 0) } }.apply { tint(MAIN) }, icon(R.drawable.ic_shuffle, "Shuffle all") {
                inSight().takeIf { it.isNotEmpty() }?.let { player?.shuffleModeEnabled = true; play(it, it.indices.random()) }
            }.apply { tint(MAIN) })
            queues = icon(R.drawable.ic_down, "Change the queue", ::showQueues).apply { tint(MAIN) }
            dots = icon(R.drawable.ic_more, "More for this list") { when (tab) { 0 -> moreQueue(); 5 -> morePlaylists(); else -> moreApp() } }
            for (button in starting + queues + dots) addView(button, LinearLayout.LayoutParams(dp(52), dp(52)))
        }
        search = EditText(this).apply {
            hint = "Search"
            contentDescription = "Search"
            textSize = 16f
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            background = null
            setTextColor(TEXT)
            setHintTextColor(DIM_TEXT)
            highlightColor = veil(MAIN, 0x55)
            setPadding(dp(12), 0, 0, 0)
            setOnEditorActionListener { _, _, _ -> hideKeyboard(); true }
        }
        val clear = icon(R.drawable.ic_close, "Clear the search") { search.text.clear() }.apply { visibility = View.INVISIBLE }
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
            setPadding(dp(12), dp(8), dp(4), dp(4))
            addView(LinearLayout(context).apply {
                background = framed(RAISED, 0)
                gravity = Gravity.CENTER_VERTICAL
                addView(ImageView(context).apply { setImageResource(R.drawable.ic_search); tint(DIM_TEXT) }, LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginStart = dp(14) })
                addView(search, LinearLayout.LayoutParams(0, dp(48), 1f))
                addView(clear, LinearLayout.LayoutParams(dp(48), dp(48)))
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(icon(R.drawable.ic_colors, "Colors", ::askColors).apply { tint(DIM_TEXT) }, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            isFastScrollEnabled = true
            divider = null
            selector = touchable(null)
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
        trouble = button("Some songs did not play. See why?", null) { explain() }.apply { textSize = 13f; setTextColor(ACCENT) }
        amount = label(14f, ACCENT).apply { gravity = Gravity.CENTER_VERTICAL; accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        picking = LinearLayout(this).apply {
            background = framed(RAISED, ACCENT)
            visibility = View.GONE
            fun add(view: View, wide: Int) = addView(view, LinearLayout.LayoutParams(dp(wide), dp(52)))
            add(icon(R.drawable.ic_close, "Stop selecting", ::unpick), 44)
            addView(amount, LinearLayout.LayoutParams(0, dp(52), 1f))
            add(button("All", "Select all", ::pickAll).apply { textSize = 14f }, 44)
            add(button("Add to playlist", null) { choosePlaylist(picked.toList(), ::unpick) }.apply { textSize = 13f }, 128)
            add(icon(R.drawable.ic_more, "More for the selected songs", ::morePicked), 44)
        }
        titles = listOf(label(15f, TEXT), label(20f, TEXT))
        details = listOf(label(12f, DIM_TEXT), label(14f, DIM_TEXT))
        covers = List(2) { cover() }
        thin = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            progressTintList = ColorStateList.valueOf(MAIN)
            progressBackgroundTintList = ColorStateList.valueOf(BORDER)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        starts = List(2) { icon(R.drawable.ic_play, "Play") { player?.let { if (it.isPlaying) it.pause() else start(it) } } }
        val strip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(covers[0], LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginStart = dp(8) })
            addView(column(titles[0], details[0]).apply {
                setPadding(dp(12), dp(10), 0, dp(10))
                contentDescription = "Open the player"
                background = touchable(null)
                setOnClickListener { hideKeyboard(); turn(true) }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(starts[0], LinearLayout.LayoutParams(dp(52), dp(56)))
            addView(icon(R.drawable.ic_next, "Next") { player?.seekToNext() }, LinearLayout.LayoutParams(dp(52), dp(56)))
        }
        small = column(strip).apply {
            background = framed(RAISED, BORDER)
            clipToOutline = true
            addView(thin, LinearLayout.LayoutParams(-1, dp(3)))
        }
        lists = column(bar(tabs, 58), searching, heading).apply {
            addView(FrameLayout(this@MainActivity).apply { addView(list); addView(empty) }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(trouble, LinearLayout.LayoutParams(-1, dp(48)))
            addView(picking, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(6), dp(4), dp(6), 0) })
            addView(small, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(6), dp(4), dp(6), dp(6)) })
        }

        scene = SceneView(this).apply {
            setOnClickListener { SCENES.keys.toList().let { all -> show(all[(all.indexOf(kind) + 1) % all.size]) } }
        }
        picture = button("", null) {
            panel("Visualizer", null, SCENES.keys.map { (if (it == scene.kind) "${shown(it)} (now)" else shown(it)) to { show(it) } } + ("full screen" to { fill(true) }) + ("adjust the timing" to ::askTiming) + ("change the colors" to ::askColors), icon = R.drawable.ic_scene)
        }.apply { textSize = 14f; setTextColor(DIM_TEXT) }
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
        shuffle = icon(R.drawable.ic_shuffle, null) { player?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
        repeat = icon(R.drawable.ic_repeat, null) {
            player?.let { it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            } }
        }
        val keys = listOf(shuffle, icon(R.drawable.ic_previous, "Previous") { player?.seekToPrevious() }, starts[1],
            icon(R.drawable.ic_next, "Next") { player?.seekToNext() }, repeat)
        for (key in keys.slice(listOf(1, 3))) { key.scaleType = ImageView.ScaleType.FIT_CENTER; key.setPadding(0, dp(14), 0, dp(14)) }
        starts[1].apply {
            background = RippleDrawable(ColorStateList.valueOf(0x55000000), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(MAIN) }, null)
            tint(BACKGROUND)
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(17), dp(17), dp(17), dp(17))
        }
        val controls = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            for (key in keys) addView(key, if (key === starts[1]) LinearLayout.LayoutParams(dp(68), dp(68)) else LinearLayout.LayoutParams(0, dp(60), 1f))
        }
        val about = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(covers[1], LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(14) })
            addView(column(titles[1], details[1]), LinearLayout.LayoutParams(0, -2, 1f))
        }
        moon = icon(R.drawable.ic_moon, null, ::askSleep)
        val top = LinearLayout(this).apply {
            addView(icon(R.drawable.ic_down, "Close the player") { turn(false) }, LinearLayout.LayoutParams(dp(56), dp(48)))
            addView(View(context), LinearLayout.LayoutParams(dp(48), 0)) // so that the name stays in the middle
            addView(picture, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(moon, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(icon(R.drawable.ic_more, "More for this song") {
                val id = player?.currentMediaItem?.mediaId
                tracks.find { "${it.id}" == id }?.let { panel(it.title, null, listOf("add to playlist" to { choosePlaylist(listOf(it)) }) + visiting(it) + deleting(listOf(it))) }
            }, LinearLayout.LayoutParams(dp(56), dp(48)))
        }
        around = listOf(top, about, line, controls)
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setBackgroundColor(BACKGROUND)
            isClickable = true // so that nothing below it can be touched
            addView(top)
            addView(scene, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(about)
            addView(line, LinearLayout.LayoutParams(-1, dp(48)))
            addView(controls, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(8), 0, dp(8), dp(14)) })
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

    private fun askColors() { hideKeyboard(); ColorPanel(this, ::redraw) }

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

    private companion object {
        const val BACKUP = 1
        const val RESTORE = 2
        const val DELETE = 3
    }
}
