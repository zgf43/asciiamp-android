package io.github.zgf43.asciiamp

import android.os.Bundle
import android.content.ClipData
import android.app.PendingIntent
import android.app.Activity
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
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
import android.widget.SeekBar
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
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

private var asked: Bundle? = null // what Android was asked to delete

private var tagless: String? = null // the title that the phone makes up for song 4, from its file

/** A phone with a few made-up songs. */
class Songs : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, with: Array<String>?, order: String?) =
        MatrixCursor(columns).apply {
            addRow(arrayOf(1L, "Neon Backspace", "The Carriage Returns", "Night Shift", 7L, 2, "/storage/emulated/0/Music/Night Shift/02.mp3", 9L))
            addRow(arrayOf(2L, "Escape Sequence", "Tilde Pool", "Night Shift", 7L, 1, "/storage/emulated/0/Music/Night Shift/01.mp3", 9L))
            addRow(arrayOf(3L, "carrier Tone", "Tilde Pool", "Dial-up", 8L, 1, "/storage/emulated/0/Music/Dial-up/a.flac", 0L))
            addRow(arrayOf(4L, tagless, "<unknown>", null, 9L, 0, "/storage/emulated/0/Download/${tagless ?: "found"}.ogg", 9L))
            addRow(arrayOf(5L, "Hollow 4", "Tilde Pool", "Dial-up", 8L, 2, "/storage/emulated/0/Music/Dial-up/b.mp3", 0L))
        }
    override fun call(method: String, about: String?, extras: Bundle?): Bundle {
        asked = extras
        val question = PendingIntent.getActivity(context, 0, Intent("question"), PendingIntent.FLAG_IMMUTABLE)
        return Bundle().apply { putParcelable("result", question) }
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

/** The app that keeps files, with one file. */
class Files : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, columns: Array<String>?, where: String?, with: Array<String>?, order: String?) = null
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor = ParcelFileDescriptor.open(kept, ParcelFileDescriptor.parseMode(mode))
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, where: String?, with: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, with: Array<String>?) = 0

    companion object { val kept: File = File.createTempFile("kept", ".json").apply { deleteOnExit() } }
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
        app.getSharedPreferences("look", 0).edit().clear().commit()
        app.getSharedPreferences("loudness", 0).edit().clear().commit()
        Leveler.measurer = { _, _ -> null }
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

    /** Notes fade at once on the simulated phone. */
    private fun said(words: String) = all().any { (it as? TextView)?.text?.contains(words) == true }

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
        assertEquals(listOf("carrier Tone", "Escape Sequence", "found", "Neon Backspace", "1 empty file left out"), titles())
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

    @Test fun songsWithoutTagsGetTheirNamesFromTheFile() {
        for ((stem, names) in mapOf(
            "Alvaro Soler - Sofia [qaZ0oAh4evU]" to ("Alvaro Soler" to "Sofia"),
            "Becky G, Bad Bunny - Mayores (Official Video) [GMFewiplIbw]" to ("Becky G, Bad Bunny" to "Mayores (Official Video)"),
            "A - B - C" to ("A" to "B - C"), "01 - Intro" to ("" to "Intro"), "Song [live]" to ("" to "Song [live]"),
            "AC-DC" to ("" to "AC-DC"), " - Odd" to ("" to "- Odd"), "[qaZ0oAh4evU]" to ("" to "[qaZ0oAh4evU]"),
        )) assertEquals(stem, names, namesFromFile(stem))
        tagless = "Alvaro Soler - Sofia [qaZ0oAh4evU]"
        try {
            val song = loadLibrary(controller.get()).tracks.single { it.id == 4L }
            assertEquals("Alvaro Soler" to "Sofia", song.artist to song.title)
            assertEquals("Tilde Pool", loadLibrary(controller.get()).tracks.single { it.id == 2L }.artist) // tags go first
        } finally { tagless = null }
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
        Queues(player as ExoPlayer, app).save()
        val other = buildPlayer(app)
        Queues(other, app).restore(tracks.drop(1))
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

    /** Hold a row, then choose. */
    private fun hold(row: Int, choice: String) {
        pressLong(row)
        val more = "More for the selected songs"
        if (all().none { it.isShown && it.contentDescription == more }) choose(choice) // not a song
        else if (choice == "add to playlist") tap(choice)
        else { tap(more); choose(choice) }
    }

    private fun pressLong(row: Int) {
        list().onItemLongClickListener!!.onItemLongClick(list(), null, row, 0)
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun picksSeveralSongsForAPlaylist() {
        pressLong(0)
        assertEquals(listOf("carrier Tone, selected", "Escape Sequence, not selected", "found, not selected", "Neon Backspace, not selected", "1 empty file left out"), titles())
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
        pressLong(0)
        back()
        assertFalse(shows("selected"))
        assertTrue(reads("Night Shift")) // back only stopped the picking
        pressLong(1)
        tap("More for the selected songs")
        choose("add to queue")
        settle { player.mediaItemCount == 1 }
    }

    @Test fun checkingForUpdatesOpensTheBrowser() {
        tap("songs")
        tap("More for this list")
        assertTrue(panel().any { (it as? TextView)?.text?.toString() == "asciiamp ${BuildConfig.VERSION_NAME}" })
        picture("updates", ShadowDialog.getLatestDialog()!!.window!!.decorView)
        choose("check for updates")
        val asked = shadowOf(controller.get()).nextStartedActivity
        assertEquals(Intent.ACTION_VIEW, asked.action)
        assertEquals("https://github.com/zgf43/asciiamp-android/releases/latest", "${asked.data}")
        tap("albums")
        tapRow(0) // not in an album
        assertFalse(all().any { it.isShown && it.contentDescription == "More for this list" })
    }

    @Suppress("DEPRECATION")
    private fun answerDelete(result: Int): List<String> {
        val clip = asked!!.getParcelable<ClipData>("clip_data")!!
        shadowOf(controller.get()).internalCallDispatchActivityResult(null, 3, result, null)
        shadowOf(Looper.getMainLooper()).idle()
        return List(clip.itemCount) { clip.getItemAt(it).uri.lastPathSegment!! }
    }

    @Test fun theSliderCoversNothingThatCanBeTapped() {
        fun shown(row: Int, part: Int) = (list().adapter.getView(row, null, list()) as ViewGroup).getChildAt(part).visibility
        assertTrue(said("Hold a song"))
        for (name in listOf("songs", "albums", "artists", "folders")) { tap(name); assertEquals(name, View.GONE, shown(0, 3)) }
        tap("songs")
        pressLong(1)
        tap("More for the selected songs")
        picture("holding")
        picture("held", ShadowDialog.getLatestDialog()!!.window!!.decorView)
        choose("go to artist")
        assertFalse(shows("selected"))
        assertTrue(reads("Tilde Pool"))
        player.setMediaItems(loadLibrary(app).tracks.map { it.toItem() })
        back()
        tap("queue")
        settle { list().count == 4 }
        assertEquals(View.VISIBLE, shown(0, 2)) // the handle, with room beside it for the slider
        assertEquals(View.INVISIBLE, shown(0, 3))
        hold(1, "remove from queue")
        settle { list().count == 3 }
        assertFalse("Escape Sequence" in titles())
    }

    @Test fun deletesSongsWhenAndroidMay() {
        val file = File(app.filesDir, "playlists.json")
        val night = "/storage/emulated/0/Music/Night Shift"
        Playlists(file).apply { add("Trip", listOf("$night/02.mp3", "$night/01.mp3", "/gone.mp3")) }
        controller.recreate()
        settle { list().count == 5 && controller.get().player != null }
        tap("albums")
        tapRow(1)
        // Not started: these songs hold no sound, so the player would skip them.
        player.setMediaItems(albums(loadLibrary(app).tracks)[1].tracks.map { it.toItem() })
        settle { titles()[0] == "Escape Sequence, playing" }

        hold(0, "delete from phone")
        assertEquals(listOf("2"), answerDelete(Activity.RESULT_CANCELED))
        assertTrue(shows("1 selected"))
        back()
        assertEquals(listOf("Escape Sequence, playing", "Neon Backspace"), titles())
        assertEquals(2, player.mediaItemCount)

        hold(0, "delete from phone")
        picture("deleting")
        answerDelete(Activity.RESULT_OK)
        settle { player.mediaItemCount == 1 }
        assertEquals("1", player.currentMediaItem!!.mediaId) // the next one goes on
        settle { titles() == listOf("Neon Backspace, playing") } // still in the album
        assertTrue(said("Deleted Escape Sequence"))
        assertEquals(listOf("$night/02.mp3", "/gone.mp3"), Playlists(file)["Trip"]) // others that are missing stay

        back()
        tap("songs")
        pressLong(0)
        pressLong(1)
        tap("More for the selected songs")
        choose("delete from phone")
        assertEquals(listOf("3", "4"), answerDelete(Activity.RESULT_OK))
        assertFalse(shows("selected"))
        assertEquals(listOf("Neon Backspace, playing", "1 empty file left out"), titles())

        tap("albums")
        tapRow(0)
        hold(0, "delete from phone")
        answerDelete(Activity.RESULT_OK)
        assertEquals(0, player.mediaItemCount)
        assertTrue(shows("No music found")) // the empty album has closed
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
        pressLong(3)
        tap("More for the selected songs")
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

    private fun ids() = List(player.mediaItemCount) { player.getMediaItemAt(it).mediaId }

    @Test fun keepsSeveralQueuesWithTheirPlaces() {
        tap("albums")
        hold(1, "play in new queue") // the queue is empty, so that is the one
        settle { ids() == listOf("2", "1") }
        val all = PlayerService.shared!!
        assertEquals(listOf("Night Shift"), all.names)
        player.pause()
        hold(0, "play in new queue")
        settle { ids() == listOf("3") }
        player.pause()
        assertEquals(listOf("Night Shift", "Dial-up"), all.names)
        hold(0, "add to queue")
        choose("Night Shift") // the one that waits
        tap("queue")
        assertTrue(shows("Dial-up") && shows("1 song, queue 2 of 2"))
        tap("Change the queue")
        picture("queues", ShadowDialog.getLatestDialog()!!.window!!.decorView)
        choose("Night Shift, 3 songs")
        settle { ids() == listOf("2", "1", "3") }
        player.seekTo(1, 5000)
        all.open(1, loadLibrary(app).tracks)
        assertEquals(listOf("3"), ids())
        all.open(0, loadLibrary(app).tracks)
        assertEquals(1, player.currentMediaItemIndex)
        assertEquals(5000, player.currentPosition)
        settle { titles().size == 3 }
        picture("queue-named")

        tap("More for this list")
        choose("rename queue")
        answer("Dial-up") // taken
        assertEquals(listOf("Dial-up 2", "Dial-up"), all.names)
        tap("Change the queue")
        choose("+ new queue")
        answer("Later")
        settle { player.mediaItemCount == 0 && shows("The queue is empty") }
        assertEquals(listOf("Dial-up 2", "Dial-up", "Later"), all.names)

        // All of it is there after a restart, also that this one is empty.
        val other = buildPlayer(app)
        val again = Queues(other, app).apply { restore(loadLibrary(app).tracks) }
        assertEquals(listOf(3, 1, 0), again.names.indices.map(again::size))
        assertEquals(2, again.now)
        again.open(0, loadLibrary(app).tracks)
        assertEquals(listOf("2", "1", "3"), List(3) { other.getMediaItemAt(it).mediaId })
        other.release()

        tap("More for this list")
        choose("delete queue")
        choose("yes, delete it")
        settle { ids() == listOf("3") }
        assertEquals(listOf("Dial-up 2", "Dial-up"), all.names)
        all.open(0, loadLibrary(app).tracks)
        all.delete(loadLibrary(app).tracks) // the first: the one after it takes over
        assertEquals(listOf("Dial-up"), all.names)
        assertEquals(listOf("3"), ids())
        all.delete(loadLibrary(app).tracks)
        assertEquals(listOf("Queue 1"), all.names)
        assertEquals(0, player.mediaItemCount)
    }

    @Test fun keepsAQueueWhoseSongsAreOutOfReach() {
        val tracks = loadLibrary(app).tracks
        val one = buildPlayer(app)
        one.setMediaItems(tracks.map { it.toItem() })
        Queues(one, app).save()
        one.clearMediaItems()
        val two = Queues(one, app)
        two.restore(emptyList()) // the music may not be read
        two.restore(listOf(Track(99, "x", "y", "z", 1, 1, "/x"))) // the card is out
        two.save()
        two.restore(tracks)
        assertEquals(tracks.size, one.mediaItemCount)
        one.release()
    }

    /** Drags the handle of a row down by so many rows. */
    private fun drag(row: Int, by: Int, picture: String? = null) {
        repeat(20) { pass() }
        val view = list().getChildAt(row - list().firstVisiblePosition) as ViewGroup
        val handle = view.getChildAt(2)
        assertTrue(handle.isShown)
        val at = IntArray(2).also(handle::getLocationInWindow)
        val x = at[0] + handle.width / 2f
        val y = at[1] + handle.height / 2f
        val start = SystemClock.uptimeMillis()
        for (i in 0..10) {
            if (i == 10 && picture != null) picture(picture)
            val action = if (i == 0) MotionEvent.ACTION_DOWN else if (i == 10) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE
            val touch = MotionEvent.obtain(start, start + i * 10, action, x, y + by * view.height * minOf(i, 9) / 9f, 0)
            controller.get().dispatchTouchEvent(touch)
            touch.recycle()
            pass()
        }
        repeat(20) { pass() }
    }

    @Test fun movesSongsInTheQueueAndInPlaylists() {
        player.setMediaItems(loadLibrary(app).tracks.map { it.toItem() })
        settle { controller.get().player!!.mediaItemCount == 4 }
        tap("queue")
        assertEquals(listOf("3", "2", "4", "1"), ids())
        drag(0, 2, "dragging")
        settle { ids() == listOf("2", "4", "3", "1") }
        assertEquals("3", player.currentMediaItem!!.mediaId) // it plays on
        assertEquals("carrier Tone, playing", titles()[2])
        drag(3, -3)
        settle { ids() == listOf("1", "2", "4", "3") }
        tap("Move Neon Backspace") // without dragging
        choose("to the bottom")
        settle { ids() == listOf("2", "4", "3", "1") }

        val file = File(app.filesDir, "playlists.json")
        tap("songs")
        for (row in 0..2) { hold(row, "add to playlist"); if (row == 0) answer("Trip") else choose("Trip") }
        assertFalse(all(list()).any { it.isShown && it.contentDescription == "Move carrier Tone" }) // only where there is an order to change
        tap("playlists")
        tapRow(0)
        assertEquals(listOf("carrier Tone", "Escape Sequence", "found"), titles().map { it.removeSuffix(", playing") })
        drag(2, -2)
        assertEquals(listOf("found", "carrier Tone", "Escape Sequence"), titles().map { it.removeSuffix(", playing") })
        assertEquals(listOf("found.ogg", "a.flac", "01.mp3"), Playlists(file)["Trip"].map { it.substringAfterLast('/') })
        picture("playlist")
    }

    @Test fun movingKeepsTheTurnsOfShuffle() {
        val other = buildPlayer(app)
        other.setMediaItems(List(12) { item("song $it", "artist $it") })
        other.shuffleModeEnabled = true
        repeat(3) { other.seekToNextMediaItem() }
        fun turns() = order(other).map { other.getMediaItemAt(it).mediaId }
        val before = turns()
        val now = other.currentMediaItemIndex
        other.moveMediaItem((now + 5) % 12, (now + 8) % 12)
        assertEquals(before, turns())
        val last = before.last()
        val from = (0 until 12).first { other.getMediaItemAt(it).mediaId == last }
        val here = other.currentMediaItemIndex
        other.moveMediaItem(from, if (from > here) here + 1 else here) // to right after this one
        assertEquals(before.take(4) + last + before.drop(4).dropLast(1), turns())
        other.release()
    }

    @Test fun playlistsSurviveAsABackup() {
        val file = File(app.filesDir, "playlists.json")
        val music = "/storage/emulated/0/Music"
        Playlists(file).apply { add("Trip", listOf("$music/Dial-up/a.flac", "/old/card/02.mp3", "/gone.mp3")); add("Șatra", listOf("$music/Night Shift/01.mp3")) }
        controller.recreate()
        settle { list().count == 5 }
        tap("playlists")
        assertTrue(shows("2 playlists"))
        tap("More for this list")
        choose("back up playlists")
        val asked = shadowOf(controller.get()).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, asked.intent.action)
        val uri = Uri.parse("content://files/backup")
        Robolectric.buildContentProvider(Files::class.java).create(ProviderInfo().apply { authority = "files" })
        Files.kept.writeText("x".repeat(5000)) // an older and longer backup is written over
        shadowOf(controller.get()).receiveResult(asked.intent, Activity.RESULT_OK, Intent().setData(uri))
        settle { said("Playlists backed up") }

        file.delete() // as if the app was installed anew
        controller.recreate()
        settle { list().count == 5 }
        tap("playlists")
        assertTrue(shows("No playlists yet"))
        val kept = Files.kept.readText()
        fun restore(text: String) {
            tap("More for this list")
            choose("restore a backup")
            val again = shadowOf(controller.get()).nextStartedActivityForResult
            Files.kept.writeText(text)
            shadowOf(controller.get()).receiveResult(again.intent, Activity.RESULT_OK, Intent().setData(uri))
        }
        restore("no backup")
        settle { said("this is no asciiamp backup") }
        restore(kept)
        settle { said("Restored 2 playlists") }
        assertEquals(listOf("Șatra", "Trip").toSet(), titles().toSet())
        val lists = Playlists(file)
        // One song was found in its new folder, and the one that is gone is not forgotten.
        assertEquals(listOf("$music/Dial-up/a.flac", "$music/Night Shift/02.mp3", "/gone.mp3"), lists["Trip"])
        lists.add("Trip", listOf("/new.mp3"))
        lists.restore(kept, emptyList()) // what is there already stays
        assertTrue("/new.mp3" in lists["Trip"])
        lists.sort("Trip", listOf("/new.mp3", "$music/Night Shift/02.mp3", "$music/Dial-up/a.flac"))
        assertEquals("/new.mp3", lists["Trip"][0])
        assertEquals("/gone.mp3", lists["Trip"][2])
        assertThrows(IOException::class.java) { lists.restore("{\"playlists\": {\"a\": 3}}", emptyList()) }
    }

    @Test fun loudSongsAreTurnedDown() {
        var asked = 0
        Leveler.measurer = { _, _ -> asked++; if (asked == 1) -8f else -20f }
        player.setMediaItems(loadLibrary(app).tracks.take(2).map { it.toItem() }) // these files cannot be played, only measured
        settle { abs(player.volume - 0.5f) < 0.01f }
        settle { asked == 2 } // the next song, ahead of time
        repeat(20) { pass() }
        tap("songs")
        tap("More for this list")
        choose("even loudness")
        assertTrue(panel().any { (it as? TextView)?.text?.contains("turned down by 6 dB") == true })
        picture("loudness", ShadowDialog.getLatestDialog()!!.window!!.decorView)
        player.seekToNextMediaItem()
        settle { player.volume == 1f } // a quiet one stays as it is
        player.seekToPreviousMediaItem()
        settle { abs(player.volume - 0.5f) < 0.01f }
        assertEquals(2, asked) // once for each
        choose("turn it off")
        settle { player.volume == 1f }
        assertFalse(app.getSharedPreferences("loudness", 0).getBoolean("on", true))
    }

    @Test fun theSleepTimerFadesAndStops() {
        val song = File.createTempFile("good", ".wav").apply { writeBytes(File("src/test/resources/song.wav").readBytes()) }
        player.setMediaItems(List(3) { MediaItem.fromUri(Uri.fromFile(song)) })
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.prepare()
        settle { controller.get().player!!.mediaItemCount == 3 }
        val sleep = PlayerService.sleep!!
        tap("Open the player")
        tap("Sleep timer is off")
        picture("sleep", ShadowDialog.getLatestDialog()!!.window!!.decorView)
        choose("15 minutes")
        assertEquals(15, sleep.left)
        tap("Sleep timer: 15 minutes left")
        choose("turn it off")
        assertFalse(sleep.on)
        back()
        repeat(40) { pass() } // the simulated phone never rests while the picture moves
        player.play()
        settle { player.isPlaying }
        sleep.after(1)
        fun wait(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(seconds, TimeUnit.SECONDS)
        wait(35)
        assertTrue(player.playWhenReady)
        val loud = player.volume
        wait(15)
        assertTrue("${player.volume} of $loud", player.volume < 0.4f * loud && player.playWhenReady)
        wait(12)
        assertFalse(player.playWhenReady)
        assertFalse(sleep.on)
        assertTrue(player.volume > 0f) // for when it goes on

        sleep.after(1) // and paused through the end of it
        wait(1)
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 90_000)
        player.play()
        repeat(20) { pass() }
        assertTrue(player.playWhenReady)
        player.pause()
        song.delete()
    }

    @Test fun theMusicCanStopAfterThisSong() {
        val song = File.createTempFile("good", ".wav").apply {
            val bytes = File("src/test/resources/song.wav").readBytes().copyOf(44 + 2 * 88200)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).putInt(4, bytes.size - 8).putInt(40, bytes.size - 44)
            writeBytes(bytes)
        }
        player.setMediaItems(List(3) { MediaItem.fromUri(Uri.fromFile(song)) })
        player.prepare()
        player.play()
        PlayerService.sleep!!.afterThisSong()
        settle { !player.playWhenReady }
        assertEquals(0, player.currentMediaItemIndex)
        assertFalse(PlayerService.sleep!!.on) // only once
        player.play()
        settle { player.currentMediaItemIndex == 1 && player.isPlaying }
        player.pause()
        song.delete()
    }

    @Test fun thePictureFillsTheScreenWhenThePhoneIsTurned() {
        tapRow(3)
        tap("Open the player")
        val scene = all().filterIsInstance<SceneView>().single()
        val small = scene.height
        controller.get().onConfigurationChanged(android.content.res.Configuration(controller.get().resources.configuration).apply { orientation = 2 })
        repeat(20) { pass() }
        assertTrue(scene.height > small && scene.height > screen.height * 0.9)
        assertFalse(shows("Cats") || all().any { it.isShown && it is SeekLine })
        scene.performClick() // a tap still shows the next one
        assertEquals("sakura", scene.kind)
        back()
        repeat(20) { pass() }
        assertEquals(small, scene.height)
        assertTrue(scene.isShown && reads("sakura"))
        tap("Visualizer: sakura. Choose another.")
        choose("full screen")
        assertFalse(reads("sakura"))
        picture("full")
        controller.get().onConfigurationChanged(android.content.res.Configuration(controller.get().resources.configuration).apply { orientation = 1 })
        assertTrue(reads("sakura"))
        back()
        assertTrue(list().isShown)
    }

    @Test @Config(qualifiers = "w891dp-h411dp-land-420dpi") fun theScenesFillAWideScreen() {
        tapRow(3)
        tap("Open the player")
        tap("Visualizer: lofi. Choose another.")
        choose("full screen")
        val scene = all().filterIsInstance<SceneView>().single()
        val song = testSong()
        val sound = ByteBuffer.allocate(song.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (value in song) sound.putShort((value * 32768).toInt().toShort())
        sound.flip()
        Heard.write(sound, 0, 44100, 1, C.ENCODING_PCM_16BIT)
        Heard.playing(true)
        for (name in SCENES.keys) {
            for (frame in 750 until 890) { Heard.at(frame * 1_000_000L / 30); scene.listen(1 / 30f) }
            picture("wide-$name")
            scene.performClick()
        }
        Heard.playing(false)
    }

    @Test fun theTimingOfThePictureCanBeSet() {
        tapRow(3)
        tap("Open the player")
        val scene = all().filterIsInstance<SceneView>().single()
        tap("Visualizer: ${scene.kind}. Choose another.")
        choose("adjust the timing")
        val bar = panel().filterIsInstance<SeekBar>().single()
        assertEquals(30, bar.progress)
        shadowOf(bar).onSeekBarChangeListener.onProgressChanged(bar, 45, true)
        assertEquals(150, scene.delay)
        picture("timing", ShadowDialog.getLatestDialog()!!.window!!.decorView)
        choose("ok")
        assertEquals(150, controller.get().getPreferences(0).getInt("delay", 0))
    }

    @Test fun themesAndOwnColorsAreKept() {
        fun ground() = (controller.get().findViewById<ViewGroup>(android.R.id.content).getChildAt(0).background as ColorDrawable).color
        fun panelPicture(name: String) = picture(name, ShadowDialog.getLatestDialog()!!.window!!.decorView)
        fun press(name: String) {
            panel().first { it.hasOnClickListeners() && (it.contentDescription ?: (it as? TextView)?.text)?.toString().equals(name, true) }.performClick()
            shadowOf(Looper.getMainLooper()).idle()
        }
        tap("albums")
        tapRow(1)
        tapRow(1)
        settle { player.mediaItemCount == 2 }
        tap("Open the player")
        tap("Visualizer: ${all().filterIsInstance<SceneView>().single().kind}. Choose another.")
        choose("change the colors")
        panelPicture("colors")
        press("Paper theme")
        assertEquals(0xFFF6F1E4.toInt(), ground())
        assertTrue(all().filterIsInstance<SceneView>().single().isShown) // the page is still open
        assertEquals(2, list().count) // and below it the album
        picture("paper-player")
        back()
        repeat(50) { pass() }
        assertTrue(list().isShown && all().none { it is SceneView && it.isShown })
        picture("paper-album")
        assertTrue(controller.get().window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR != 0)

        press("Purple theme")
        press("Main color")
        press("Color #ff8a5c")
        assertEquals(0xFFFF8A5C.toInt(), MAIN)
        val hue = panel().filterIsInstance<SeekBar>().first()
        shadowOf(hue).onSeekBarChangeListener.onProgressChanged(hue, 180, true)
        assertEquals(180f, FloatArray(3).also { Color.colorToHSV(MAIN, it) }[0], 1f)
        panelPicture("picker")
        press("ok")
        press("Text color")
        press("Color #2b2b2b")
        assertTrue(contrast(TEXT, BACKGROUND) > 10) // dark on dark is not shown
        press("original color")
        press("ok")
        val own = MAIN
        press("Ocean theme")
        assertEquals(0xFF4CC2FF.toInt(), MAIN)
        press("Purple theme")
        assertEquals(own, MAIN)
        Look.load(app) // as after a restart
        assertEquals(own, MAIN)
        panelPicture("colors-own")
        picture("purple-album")
        press("original colors")
        assertEquals(0xFFB98CFF.toInt(), MAIN)
        press("ok")
        back()
        tap("songs")
        for (name in THEMES.keys) {
            for (part in listOf(TEXT, MAIN, ACCENT, DIM_TEXT)) assertTrue(name, contrast(part, BACKGROUND) >= 2)
            tap("Colors")
            press("$name theme")
            press("ok")
            picture("theme-$name")
        }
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
        Queues(one, app).save()
        one.release()
        val gone = ids[12] // deleted in the meantime
        val two = buildPlayer(app)
        Queues(two, app).restore(tracks.filter { "${it.id}" != gone })
        assertEquals(now, two.currentMediaItem!!.mediaId)
        assertEquals(ids - gone, order(two).map { two.getMediaItemAt(it).mediaId })
        two.release()
    }
}
