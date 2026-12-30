package io.github.zgf43.asciiamp

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The user's playlists, kept in [file]. Songs are remembered by where they are: the phone gives
 * them new numbers now and then. Changes throw an IOException if they cannot be saved.
 */
class Playlists(private val file: File) {
    private val lists = sortedMapOf<String, List<String>>(String.CASE_INSENSITIVE_ORDER)
    val names get() = lists.keys.toList()

    init {
        if (file.exists()) try {
            val saved = JSONObject(file.readText())
            for (name in saved.keys()) lists[name] = saved.getJSONArray(name).let { all -> List(all.length()) { all.getString(it) } }
        } catch (e: JSONException) {
            file.copyTo(File(file.path + ".damaged"), overwrite = true) // the next change writes over it
        }
    }

    operator fun contains(name: String) = name in lists

    operator fun get(name: String) = lists[name].orEmpty()

    /** Adds what is not in it yet, and says how many that were. Starts the list if there is none. */
    fun add(name: String, paths: List<String>): Int {
        val old = this[name]
        val new = paths.distinct() - old.toSet()
        change { lists[name] = old + new }
        return new.size
    }

    fun remove(name: String, paths: List<String>) = change { lists[name] = this[name] - paths.toSet() }

    fun delete(name: String) = change { lists.remove(name) }

    fun rename(old: String, new: String) = change { val songs = this[old]; lists.remove(old); lists[new] = songs }

    /** Changes the lists only if that can be saved as well. */
    private fun change(how: () -> Unit) {
        val before = lists.toMap()
        how()
        try {
            // First beside it, then in its place: a full or failing phone leaves the old file whole.
            val new = File(file.path + ".new")
            FileOutputStream(new).use {
                it.write(JSONObject(lists.mapValues { (_, songs) -> JSONArray(songs) }).toString().encodeToByteArray())
                it.fd.sync()
            }
            Files.move(new.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            lists.clear()
            lists.putAll(before)
            throw e
        }
    }
}
