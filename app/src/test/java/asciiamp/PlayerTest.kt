package io.github.zgf43.asciiamp

import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HeaderViewListAdapter
import android.widget.ImageView
import android.widget.ListView
import android.widget.SectionIndexer
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaSessionService
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToLong
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** A phone with a few made-up songs. */
class Songs : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, with: Array<String>?, order: String?) =
        MatrixCursor(columns).apply {
            addRow(arrayOf(1L, "Neon Backspace", "The Carriage Returns", "Night Shift", 7L, 2, "/storage/emulated/0/Music/Night Shift/02.mp3", 9L))
            addRow(arrayOf(2L, "Escape Sequence", "Tilde Pool", "Night Shift", 7L, 1, "/storage/emulated/0/Music/Night Shift/01.mp3", 9L))
            addRow(arrayOf(3L, "carrier Tone", "Tilde Pool", "Dial-up", 8L, 1, "/storage/emulated/0/Music/Dial-up/a.flac", 0L))
            addRow(arrayOf(4L, null, "<unknown>", null, 9L, 0, "/storage/emulated/0/Download/found.ogg", 9L))
            addRow(arrayOf(5L, "Hollow 4", "Tilde Pool", "Dial-up", 8L, 2, "/storage/emulated/0/Music/Dial-up/b.mp3", 0L))
        }
    /** The list calls 3 and 5 empty, but only 5 is. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = File.createTempFile("song", null).apply { if (uri.lastPathSegment != "5") writeText("sound"); deleteOnExit() }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, with: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, with: Array<String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-420dpi")
class PlayerTest {
    private val app = RuntimeEnvironment.getApplication()
    private lateinit var player: Player
    private lateinit var service: ServiceController<PlayerService>
    private lateinit var controller: ActivityController<MainActivity>
    private val screen get() = controller.get().window.decorView

    @Before fun open() {
        Trouble.reports.clear()
        Covers.read = { _, id -> if (id > 2) throw FileNotFoundException() else picture() } // only one album has a cover
        Robolectric.buildContentProvider(Songs::class.java).create(ProviderInfo().apply { authority = "media" })
        shadowOf(app).grantPermissions(MUSIC_PERMISSION)
        val name = ComponentName(app, PlayerService::class.java)
        service = Robolectric.buildService(PlayerService::class.java).create() // the simulated phone does not do that itself
        val door = service.get().onBind(Intent(MediaSessionService.SERVICE_INTERFACE).setComponent(name))
        shadowOf(app).setComponentNameAndServiceForBindService(name, door)
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        player = service.get().sessions.single().player
        settle { list().count == 5 && controller.get().player != null }
    }

    private fun picture() = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).also {
        Canvas(it).apply {
            drawColor(0xFF27345C.toInt())
            drawCircle(140f, 60f, 34f, Paint().apply { color = 0xFFF3C969.toInt() })
            drawRect(0f, 140f, 200f, 200f, Paint().apply { color = 0xFF7A3E68.toInt() })
        }
    }

    @After fun close() { controller.pause().stop().destroy(); service.destroy() }

    private fun settle(until: () -> Boolean) {
        repeat(2000) { pass(); if (until()) return; Thread.sleep(10) }
        fail("it did not happen: song ${player.currentMediaItemIndex}, state ${player.playbackState}, " +
            "${player.playerError?.cause}, at ${player.currentPosition} ms")
    }

    private fun pass() = shadowOf(Looper.getMainLooper()).idleFor(10, TimeUnit.MILLISECONDS)

    private fun all(view: View = screen): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { all(view.getChildAt(it)) } else emptyList()

    private fun list() = all().filterIsInstance<ListView>().single()

    private fun tap(name: String) {
        all().first { it.isShown && it.hasOnClickListeners() && (it.contentDescription ?: (it as? TextView)?.text)?.toString().equals(name, true) }
            .performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tapRow(at: Int) { list().performItemClick(null, at, 0); shadowOf(Looper.getMainLooper()).idle() }

    @Suppress("DEPRECATION")
    private fun back() { controller.get().onBackPressed(); shadowOf(Looper.getMainLooper()).idle() }

    private fun shows(words: String) = all().any { it.isShown && (it as? TextView)?.text?.contains(words) == true }

    private fun reads(words: String) = all().any { it.isShown && (it as? TextView)?.text?.toString().equals(words, true) }

    private fun titles(): List<String> = List(list().count) {
        (((list().adapter.getView(it, null, list()) as ViewGroup).getChildAt(1) as ViewGroup).getChildAt(0) as TextView)
            .run { contentDescription ?: text }.toString()
    }

    private fun picture(name: String, screen: View = this.screen) {
        repeat(50) { pass() }
        val image = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(image))
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun findsMusicAndPutsItInOrder() {
        assertEquals(listOf("carrier Tone", "Escape Sequence", "found.ogg", "Neon Backspace", "1 empty file left out"), titles())
        val covers = { all(list()).filterIsInstance<ImageView>().mapNotNull { it.drawable as? BitmapDrawable } }
        settle { covers().size == 2 } // the others get a tile
        picture("songs")
        tap("folders")
        assertEquals(listOf("Dial-up", "Download", "Night Shift"), titles())
        picture("folders")
        tap("artists")
        assertEquals(listOf("The Carriage Returns", "Tilde Pool", "Unknown artist"), titles())
        tap("albums")
        tapRow(1)
        assertEquals(listOf("Escape Sequence", "Neon Backspace"), titles()) // by track number
        back()
        assertEquals(3, list().count)
    }

    @Test fun aTapPlaysTheAlbumFromThere() {
        tap("albums")
        tapRow(1)
        tapRow(1)
        settle { player.mediaItemCount == 2 }
        assertEquals(listOf("2", "1"), List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId })
        assertEquals(1, player.currentMediaItemIndex)
        assertTrue(player.playWhenReady)
        assertEquals("content://media/external/audio/media/1", "${player.currentMediaItem!!.localConfiguration!!.uri}")
        tap("queue")
        assertEquals(listOf("Escape Sequence", "Neon Backspace, playing"), titles())
        picture("queue")
    }

    @Test fun searchFindsSongsAlbumsAndArtists() {
        val field = all().filterIsInstance<EditText>().single()
        assertFalse(field.isFocused) // no keyboard at the start
        field.setText("tilde  SÉQ ")
        assertEquals(listOf("Escape Sequence"), titles())
        field.setText("Tilde")
        assertEquals(listOf("carrier Tone", "Escape Sequence"), titles())
        picture("search")
        tapRow(1)
        settle { player.mediaItemCount == 2 } // what was found is what plays
        assertEquals("2", player.currentMediaItem!!.mediaId)
        field.setText("night")
        tap("albums")
        assertEquals(listOf("Night Shift"), titles())
        tapRow(0)
        assertEquals(2, list().count) // all of the album, not only what is called "night"
        assertFalse(field.isShown)
        back()
        assertEquals(listOf("Night Shift"), titles())
        tap("queue")
        assertEquals(2, list().count)
        tap("folders")
        field.setText("music") // is in every path, but no folder has that name
        assertEquals(0, list().count)
        assertTrue(shows("Nothing found"))
        back()
        assertEquals("", "${field.text}")
        assertEquals(3, list().count)
    }

    @Test fun searchIgnoresAccents() {
        assertTrue(matches(plain("Álvaro Soler - Sofía"), "alvaro sofia"))
        assertTrue(matches(plain("Beyonce"), "Beyoncé"))
        assertTrue(matches(plain("Șatra B.E.N.Z."), "satra"))
        assertFalse(matches(plain("Sofia"), "sofia live"))
    }

    @Test fun remembersTheQueueWithoutDeletedSongs() {
        val tracks = loadLibrary(app).tracks
        player.setMediaItems(tracks.map { it.toItem() }, 2, 5000)
        player.repeatMode = Player.REPEAT_MODE_ALL
        save(player, app)
        val other = buildPlayer(app)
        restore(other, app, tracks.drop(1))
        assertEquals(3, other.mediaItemCount)
        assertEquals("${tracks[2].id}", other.currentMediaItem!!.mediaId)
        assertEquals(5000, other.currentPosition)
        assertEquals(Player.REPEAT_MODE_ALL, other.repeatMode)
        other.release()
    }

    @Test fun sheHearsWhatIsPlayingAndNotWhatComesNext() {
        val song = testSong()
        val part = 4410 // the player hands over a tenth of a second at a time
        for (k in 0 until 20) {
            val sound = ByteBuffer.allocate(part * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until part) repeat(2) { sound.putShort((song[k * part + i] * 32768).toInt().toShort()) }
            sound.flip()
            Heard.write(sound, 9_000_000_000 + k * 100_000, 44100, 2, C.ENCODING_PCM_16BIT)
        }
        Heard.playing(true)
        Heard.at(9_001_000_000, 0) // one of two seconds is heard
        val heard = FloatArray(1000)
        Heard.read(heard, Heard.place(Heard.seconds(500_000_000)).roundToLong() - 1000) // half a second later
        val end = 66150
        assertArrayEquals(song.copyOfRange(end - 1000, end), heard, 1e-3f)
        Heard.playing(false)
        Heard.read(heard, Heard.written - 1000)
        assertTrue(heard.all { it == 0f })
        Heard.playing(true)
        Heard.cut(true) // after a jump the old sound is not heard any more
        Heard.read(heard, Heard.written - 1000)
        assertTrue(heard.all { it == 0f })
        Heard.playing(false)
    }

    @Test fun thePlayerPageShowsTheScene() {
        tapRow(3)
        tap("Open the player")
        val scene = all().filterIsInstance<SceneView>().single()
        assertTrue(scene.isShown && scene.height > screen.height / 2)
        val song = testSong()
        val sound = ByteBuffer.allocate(song.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (value in song) sound.putShort((value * 32768).toInt().toShort())
        sound.flip()
        Heard.write(sound, 0, 44100, 1, C.ENCODING_PCM_16BIT)
        Heard.playing(true)
        for (name in SCENES.keys) {
            assertTrue(reads(name))
            for (frame in 750 until 890) { Heard.at(frame * 1_000_000L / 30); scene.listen(1 / 30f) }
            picture("player-$name")
            scene.performClick() // on to the next, and at the end back to the first
        }
        tap("Visualizer: lofi. Choose another.")
        choose("vinyl")
        assertEquals("vinyl", scene.kind)
        assertEquals("vinyl", controller.get().getPreferences(0).getString("scene", null))
        Heard.playing(false)
        tap("Shuffle is off")
        settle { player.shuffleModeEnabled }
    }

    @Test fun playsARealFileAndSkipsABrokenOne() {
        val broken = File.createTempFile("broken", ".mp3").apply { writeText("this is no music") }
        // The simulated speaker takes a whole song at once, so it is a short one: only the last seconds are kept.
        val good = File.createTempFile("good", ".wav").apply {
            val bytes = File("src/test/resources/song.wav").readBytes().copyOf(44 + 5 * 88200)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, bytes.size - 8).putInt(40, bytes.size - 44)
            writeBytes(bytes)
        }
        val before = Heard.seconds()
        player.setMediaItems(listOf(broken, good).map { MediaItem.fromUri(Uri.fromFile(it)) })
        player.prepare()
        player.play()
        var now = 0.0
        settle { now = Heard.seconds(); player.currentMediaItemIndex == 1 && player.isPlaying && now - 1_000_000 in 1.0..4.5 }
        assertNotEquals(before, now, 0.0)
        val song = testSong()
        val heard = FloatArray(2000)
        Heard.read(heard, Heard.place(now).toLong() - 2000)
        val end = ((now - 1_000_000) * 44100).toInt() // the player's own time starts there
        assertTrue("silent at $now", heard.any { abs(it) > 0.01f })
        assertTrue((-2..2).any { off -> heard.indices.all { abs(song[end - 2000 + it + off] - heard[it]) < 1e-3f } })
        assertTrue(Trouble.text(), "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED" in Trouble.text())
        settle { shows("See why?") }
        picture("trouble")
        Trouble.reports.clear()
        good.delete()
        broken.delete()
    }

    @Test fun givesUpAfterThreeBrokenSongs() {
        val broken = File.createTempFile("broken", ".mp3").apply { writeText("this is no music") }
        player.setMediaItems(List(9) { MediaItem.fromUri(Uri.fromFile(broken)) })
        player.prepare()
        player.play()
        settle { Trouble.reports.size == 3 }
        repeat(100) { pass() }
        assertEquals(2, player.currentMediaItemIndex)
        Trouble.reports.clear()
        broken.delete()
    }

    /** Open the menu of a row, then choose. */
    private fun hold(row: Int, choice: String) {
        (list().adapter.getView(row, null, list()) as ViewGroup).getChildAt(2).performClick()
        choose(choice)
    }

    private fun pressLong(row: Int) {
        list().onItemLongClickListener!!.onItemLongClick(list(), null, row, 0)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun picksSeveralSongsForAPlaylist() {
        pressLong(0)
        assertEquals(listOf("carrier Tone, selected", "Escape Sequence, not selected", "found.ogg, not selected", "Neon Backspace, not selected", "1 empty file left out"), titles())
        tapRow(3)
        tapRow(2)
        tapRow(2) // and off again
        assertTrue(shows("2 selected"))
        assertEquals(0, player.mediaItemCount) // picking does not play
        picture("picking")
        all().filterIsInstance<EditText>().single().setText("escape") // searching keeps what was picked
        tapRow(0)
        assertTrue(shows("3 selected"))
        tap("add to playlist")
        answer("Trip")
        assertFalse(shows("selected"))
        assertEquals(listOf("a.flac", "02.mp3", "01.mp3"), Playlists(File(app.filesDir, "playlists.json"))["Trip"].map { it.substringAfterLast('/') })

        tap("playlists")
        back() // clears the search
        tapRow(0)
        pressLong(0)
        tap("Select all")
        assertTrue(shows("3 selected"))
        tapRow(2)
        tap("More for the selected songs")
        choose("remove from playlist")
        assertEquals(listOf("Escape Sequence"), titles())
        assertFalse(shows("selected"))

        tap("albums") // albums still open while picking
        tapRow(1)
        hold(0, "select several")
        back()
        assertFalse(shows("selected"))
        assertTrue(reads("Night Shift")) // back only stopped the picking
        pressLong(1)
        tap("More for the selected songs")
        choose("add to queue")
        settle { player.mediaItemCount == 1 }
    }

    private fun panel() = all(ShadowDialog.getLatestDialog()!!.window!!.decorView)

    private fun choose(choice: String) {
        shadowOf(Looper.getMainLooper()).idle()
        panel().first { it is TextView && it.text.toString().equals(choice, true) }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun answer(name: String) {
        panel().filterIsInstance<EditText>().single().setText(name)
        choose("ok")
    }

    /** Moves a finger over the screen, starting in the middle of [from]. */
    private fun swipe(from: View, across: Int, down: Int) {
        val at = IntArray(2).also(from::getLocationInWindow)
        val x = at[0] + from.width / 2f
        val y = at[1] + from.height / 2f
        val start = SystemClock.uptimeMillis()
        for (i in 0..5) {
            val action = if (i == 0) MotionEvent.ACTION_DOWN else if (i == 5) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
            val touch = MotionEvent.obtain(start, start + i * 10, action, x + across * i / 5f, y + down * i / 5f, 0)
            controller.get().dispatchTouchEvent(touch)
            touch.recycle()
        }
        repeat(50) { pass() }
    }

    @Test fun swipesGoFromTabToTabAndOpenThePlayer() {
        swipe(list(), 500, 0) // from songs back to artists
        assertEquals(listOf("The Carriage Returns", "Tilde Pool", "Unknown artist"), titles())
        assertEquals(0, player.mediaItemCount) // and that was not a tap
        tapRow(1)
        swipe(list(), 500, 0) // out of the artist
        assertEquals(3, list().count)
        swipe(list(), -500, 0)
        swipe(list(), -500, 0)
        assertTrue(shows("No playlists yet"))
        swipe(list().parent as View, -500, 0) // there is nothing after the last
        assertTrue(shows("No playlists yet"))
        tap("songs")
        swipe(list(), 0, -500) // that is only scrolling
        assertEquals(5, list().count)
        tapRow(0)
        settle { shows("carrier Tone") && all().any { it.isShown && it.contentDescription == "Open the player" } }
        swipe(all().first { it.contentDescription == "Open the player" }, 0, -500)
        val scene = all().filterIsInstance<SceneView>().single()
        assertTrue(scene.isShown && !list().isShown)
        swipe(scene, 0, 500)
        assertTrue(!scene.isShown && list().isShown)
    }

    @Test fun findsTheWayToTheAlbumAndBack() {
        tap("More for Neon Backspace")
        picture("menu", ShadowDialog.getLatestDialog()!!.window!!.decorView)
        choose("go to album")
        assertEquals(listOf("Escape Sequence", "Neon Backspace"), titles())
        assertTrue(reads("Night Shift"))
        picture("album")
        tap("Play all")
        // These songs hold no music, so the player gives up on both and stays at the second.
        settle { player.mediaItemCount == 2 && Trouble.reports.size == 2 }
        assertEquals(listOf("2", "1"), List(2) { player.getMediaItemAt(it).mediaId })
        repeat(20) { pass() }
        tap("Open the player")
        tap("More for this song")
        choose("go to artist")
        repeat(50) { pass() }
        assertTrue(reads("The Carriage Returns") && list().isShown)
        back()
        assertEquals(3, list().count)
    }

    @Test fun lettersLeadThroughLongLists() {
        val index = list().adapter as? SectionIndexer ?: (list().adapter as HeaderViewListAdapter).wrappedAdapter as SectionIndexer
        assertEquals(listOf("C", "E", "F", "N", "#"), index.sections.toList())
        assertEquals(2, index.getPositionForSection(2))
        assertEquals(1, index.getSectionForPosition(1))
        tap("queue")
        assertEquals(0, index.sections.size)
        assertEquals(0, index.getSectionForPosition(0))
    }

    @Test fun makesChangesAndDeletesPlaylists() {
        tap("playlists")
        assertTrue(shows("No playlists yet"))
        tap("songs")
        hold(3, "add to playlist")
        answer(" Late night ")
        hold(0, "add to playlist")
        choose("Late night")
        hold(0, "add to playlist") // twice is once
        choose("Late night")
        tap("albums")
        hold(1, "add to playlist")
        choose("+ new playlist")
        answer("Album")
        tap("playlists")
        assertEquals(listOf("Album", "Late night"), titles())
        picture("lists")
        tapRow(1)
        assertEquals(listOf("Neon Backspace", "carrier Tone"), titles()) // in the order they were added
        tapRow(1)
        settle { player.mediaItemCount == 2 }
        assertEquals("3", player.currentMediaItem!!.mediaId)
        hold(0, "remove from playlist")
        assertEquals(1, list().count)
        back()
        hold(1, "rename")
        answer("album") // taken
        assertEquals(listOf("Album", "Late night"), titles())
        hold(1, "rename")
        answer("Dawn")
        hold(0, "delete playlist")
        choose("yes, delete it")
        assertEquals(listOf("Dawn"), titles())
        val saved = Playlists(File(app.filesDir, "playlists.json"))
        assertEquals(listOf("Dawn"), saved.names)
        assertEquals(listOf("/storage/emulated/0/Music/Dial-up/a.flac"), saved["Dawn"])
    }

    @Test fun neverLosesPlaylistsSilently() {
        val file = File.createTempFile("lists", ".json").apply { writeText("{ half a fi") }
        val lists = Playlists(file)
        assertEquals(emptyList<String>(), lists.names)
        assertEquals("{ half a fi", File(file.path + ".damaged").readText())
        lists.add("Șatra \"1\"", listOf("/a/ă.mp3", "/b.mp3"))
        assertEquals(listOf("/a/ă.mp3", "/b.mp3"), Playlists(file)["șatra \"1\""])

        val nowhere = Playlists(File("/no/such/folder/on\u0000this/phone.json"))
        assertThrows(IOException::class.java) { nowhere.add("x", listOf("/a.mp3")) }
        assertEquals(emptyList<String>(), nowhere.names) // it does not pretend
    }

    private fun item(title: String, artist: String) = MediaItem.Builder().setMediaId(title)
        .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist).build()).build().playable()

    private fun order(player: Player) = shuffled(player.currentTimeline)

    @Test fun shufflePlaysEverySongAndKeepsArtistsApart() {
        val other = buildPlayer(app)
        val items = List(30) { item("song $it", "artist ${it / 10}") } // three artists, ten songs each
        other.setMediaItems(items, 17, 0)
        other.shuffleModeEnabled = true
        assertEquals(17, order(other).first()) // so all others are still to come
        assertEquals((0 until 30).toList(), order(other).sorted())
        assertTrue(order(other).zipWithNext().none { (a, b) -> a / 10 == b / 10 })
        assertEquals(17, other.currentMediaItemIndex)

        other.setMediaItems(items, 4, 0) // a new list, with shuffle on already
        assertEquals(4, order(other).first())
        assertTrue(order(other).zipWithNext().none { (a, b) -> a / 10 == b / 10 })

        repeat(5) { other.seekToNextMediaItem() }
        val before = order(other)
        val chosen = before[20]
        other.seekToDefaultPosition(chosen) // the user taps a song further on
        assertEquals(before.take(6) + chosen, order(other).take(7))
        assertEquals((0 until 30).toList(), order(other).sorted())

        other.addMediaItem(other.currentMediaItemIndex + 1, item("now", "x")) // play next
        assertEquals(other.currentMediaItemIndex + 1, order(other)[7])
        other.addMediaItems(List(5) { item("later $it", "y") })
        assertTrue(order(other).indexOf(33) > 6 && order(other).size == 36)
        other.removeMediaItem(0)
        assertEquals((0 until 35).toList(), order(other).sorted())
        other.release()
    }

    @Test fun shuffleWithRepeatNeverRunsOutOrRepeatsEarly() {
        val other = buildPlayer(app)
        for (size in listOf(2, 3, 5, 12)) {
            other.setMediaItems(List(size) { item("song $it", "artist $it") })
            other.shuffleModeEnabled = true
            other.repeatMode = Player.REPEAT_MODE_ALL
            val heard = MutableList(size * 5) { pass(); other.currentMediaItemIndex.also { other.seekToNextMediaItem() } }
            assertEquals(size, heard.take(size).toSet().size)
            assertEquals((0 until size).toSet(), heard.takeLast(size * 2).toSet())
            heard.windowed(maxOf(2, size / 3 + 1)).forEach { assertEquals("$size: $heard", it.size, it.toSet().size) }
        }
        other.release()
    }

    @Test fun carriesOnWithTheSameRound() {
        val tracks = List(20) { Track(it + 1L, "t$it", "a${it % 4}", "b", 1, it, "/m/$it.mp3") }
        val one = buildPlayer(app)
        one.setMediaItems(tracks.map { it.toItem() })
        one.shuffleModeEnabled = true
        repeat(7) { one.seekToNextMediaItem() }
        val ids = order(one).map { one.getMediaItemAt(it).mediaId }
        val now = one.currentMediaItem!!.mediaId
        save(one, app)
        one.release()
        val gone = ids[12] // deleted in the meantime
        val two = buildPlayer(app)
        restore(two, app, tracks.filter { "${it.id}" != gone })
        assertEquals(now, two.currentMediaItem!!.mediaId)
        assertEquals(ids - gone, order(two).map { two.getMediaItemAt(it).mediaId })
        two.release()
    }
}
