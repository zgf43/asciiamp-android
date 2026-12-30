package io.github.zgf43.asciiamp

import android.app.AlertDialog
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ProviderInfo
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaSessionService
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import kotlin.math.abs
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
import org.robolectric.shadows.ShadowAlertDialog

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
        all().first { it.isShown && it.hasOnClickListeners() && (it.contentDescription ?: (it as? TextView)?.text)?.toString() == name }
            .performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun tapRow(at: Int) { list().performItemClick(null, at, 0); shadowOf(Looper.getMainLooper()).idle() }

    @Suppress("DEPRECATION")
    private fun back() { controller.get().onBackPressed(); shadowOf(Looper.getMainLooper()).idle() }

    private fun shows(words: String) = all().any { it.isShown && (it as? TextView)?.text?.contains(words) == true }

    private fun titles(): List<String> = List(list().count) {
        ((list().adapter.getView(it, null, list()) as ViewGroup).getChildAt(0) as TextView).text.toString()
    }

    private fun picture(name: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val image = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
        screen.draw(Canvas(image))
        File("build/screens").mkdirs()
        File("build/screens/$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun findsMusicAndPutsItInOrder() {
        assertEquals(listOf("carrier Tone", "Escape Sequence", "found.ogg", "Neon Backspace", "1 empty file left out"), titles())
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
        assertEquals(listOf("Escape Sequence", "> Neon Backspace"), titles())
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
        Heard.read(heard, Heard.seconds(500_000_000)) // half a second later
        val end = 66150
        assertArrayEquals(song.copyOfRange(end - 1000, end), heard, 1e-3f)
        Heard.playing(false)
        Heard.read(heard, Heard.seconds())
        assertTrue(heard.all { it == 0f })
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
            assertTrue(shows("[ $name ]"))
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
        val good = File("src/test/resources/song.wav")
        val before = Heard.seconds()
        player.setMediaItems(listOf(broken, good).map { MediaItem.fromUri(Uri.fromFile(it)) })
        player.prepare()
        player.play()
        settle { player.currentMediaItemIndex == 1 && player.isPlaying }
        assertNotEquals(before, Heard.seconds(), 0.0)
        assertTrue(Trouble.text(), "ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED" in Trouble.text())
        settle { shows("why?") }
        picture("trouble")
        Trouble.reports.clear()
        val song = testSong()
        val heard = FloatArray(2000)
        // The simulated speaker takes the whole song at once, and only the last seconds of it are kept.
        settle { player.currentPosition > 26_000 }
        val now = Heard.seconds()
        Heard.read(heard, now)
        val end = ((now - 1_000_000) * 44100).toInt() // the player's own time starts there
        assertTrue("silent at $now, ${player.currentPosition} ms", heard.any { abs(it) > 0.01f })
        assertTrue((-2..2).any { off -> heard.indices.all { abs(song[end - 2000 + it + off] - heard[it]) < 1e-3f } })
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

    /** Press and hold a row, then choose. */
    private fun hold(row: Int, choice: String) {
        list().onItemLongClickListener!!.onItemLongClick(list(), null, row, 0)
        choose(choice)
    }

    private fun choose(choice: String) {
        shadowOf(Looper.getMainLooper()).idle()
        val choices = ShadowAlertDialog.getLatestAlertDialog()!!.listView
        choices.performItemClick(null, (0 until choices.count).first { choices.getItemAtPosition(it) == choice }, 0)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun answer(name: String?) {
        val dialog = ShadowAlertDialog.getLatestAlertDialog()!!
        if (name != null) all(dialog.window!!.decorView).filterIsInstance<EditText>().single().setText(name)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun makesChangesAndDeletesPlaylists() {
        tap("lists")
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
        tap("lists")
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
        answer(null)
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
}
