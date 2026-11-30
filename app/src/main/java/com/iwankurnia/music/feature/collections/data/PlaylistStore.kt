package com.iwankurnia.music.feature.collections.data

import android.content.ContentValues
import android.content.Context
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Playlist
import com.iwankurnia.music.core.model.PlaylistKind
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.collections.smart.SmartPlaylists
import com.iwankurnia.music.feature.collections.smart.SmartRules
import kotlinx.coroutines.flow.first

/** One tile of a playlist's 2×2 cover: an album's art, or its gradient seed. */
data class MosaicTile(val artPath: String?, val seed: String)

/** Own and smart playlists in the shared database. Writers call [Library.changed]. */
object PlaylistStore {

    // ---- reading ----

    fun all(): List<Playlist> = rows("1", emptyArray()).map { p ->
        // Smart playlists count what their rules match now.
        if (p.kind != PlaylistKind.SMART) p else {
            val songs = SmartPlaylists.entries(p.id)
            p.copy(songCount = songs.size, durationMs = songs.sumOf { it.song.durationMs })
        }
    }

    /** Playlist rows; smart ones carry no count (their songs come from [SmartPlaylists]). */
    private fun rows(where: String, args: Array<String>): List<Playlist> =
        Library.db.rawQuery(
            """SELECT p.id, p.name, p.kind, p.rules_json, COUNT(s.id), COALESCE(SUM(s.duration_ms), 0), p.keep_downloaded, p.updated_at
               FROM playlists p
               LEFT JOIN playlist_songs ps ON ps.playlist_id = p.id
               LEFT JOIN songs s ON s.id = ps.song_id AND s.hidden = 0
               WHERE $where
               GROUP BY p.id
               ORDER BY p.updated_at DESC, p.id DESC""",
            args,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Playlist(
                        id = c.getLong(0), name = c.getString(1),
                        kind = runCatching { PlaylistKind.valueOf(c.getString(2)) }.getOrDefault(PlaylistKind.OWN),
                        rulesJson = if (c.isNull(3)) null else c.getString(3),
                        songCount = c.getInt(4), durationMs = c.getLong(5), keepDownloaded = c.getInt(6) == 1, updatedAt = c.getLong(7),
                    ),
                )
            }
        }

    /** Own playlists only (no smart evaluation): the Add to playlist sheet. */
    fun own(): List<Playlist> = rows("p.kind = 'OWN'", emptyArray())

    /** One playlist's row; a smart one's count is not filled in. */
    fun row(id: Long): Playlist? = rows("p.id = ?", arrayOf(id.toString())).firstOrNull()

    /** Smart ones in the order they were made (the four built-ins first). */
    fun smart(): List<Playlist> = all().filter { it.kind == PlaylistKind.SMART }.sortedBy { it.id }


    fun songs(id: Long): List<Song> = Library.songsByIds(songIds(id))

    fun songIds(id: Long): List<Long> =
        Library.db.rawQuery(
            "SELECT ps.song_id FROM playlist_songs ps JOIN songs s ON s.id = ps.song_id WHERE ps.playlist_id = ? AND s.hidden = 0 ORDER BY ps.position",
            arrayOf(id.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Up to four albums from the playlist, in the order they first appear. */
    fun mosaic(id: Long): List<MosaicTile> =
        Library.db.rawQuery(
            """SELECT s.album_key, MAX(s.art_path), MAX(s.album), MIN(ps.position) AS first
               FROM playlist_songs ps JOIN songs s ON s.id = ps.song_id
               WHERE ps.playlist_id = ? AND s.hidden = 0
               GROUP BY CASE WHEN s.album_key = '' THEN 'song:' || s.id ELSE s.album_key END
               ORDER BY first LIMIT 4""",
            arrayOf(id.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(MosaicTile(c.getString(1), c.getString(0).ifEmpty { c.getString(2) ?: "" })) } }

    /** Own playlists that already hold every one of [songIds]. */
    fun holding(songIds: List<Long>): Set<Long> {
        if (songIds.isEmpty()) return emptySet()
        val distinct = songIds.distinct()
        val out = mutableSetOf<Long>()
        distinct.chunked(500).forEachIndexed { i, chunk ->
            val found = Library.db.rawQuery(
                "SELECT playlist_id, COUNT(DISTINCT song_id) FROM playlist_songs WHERE song_id IN (${chunk.joinToString(",")}) GROUP BY playlist_id",
                null,
            ).use { c -> buildMap { while (c.moveToNext()) put(c.getLong(0), c.getInt(1)) } }
            val full = found.filterValues { it == chunk.size }.keys
            if (i == 0) out += full else out.retainAll(full)
        }
        return out
    }

    // ---- writing ----

    fun create(name: String): Long {
        val now = System.currentTimeMillis()
        val id = Library.db.insert("playlists", null, ContentValues().apply {
            put("name", name.trim()); put("kind", PlaylistKind.OWN.name); put("created_at", now); put("updated_at", now)
        })
        Library.changed()
        return id
    }

    /** Creates ([id] 0) or updates a smart playlist; returns its id. */
    fun saveSmart(id: Long, name: String, rules: SmartRules): Long {
        val now = System.currentTimeMillis()
        val v = ContentValues().apply { put("name", name.trim()); put("rules_json", rules.toJson()); put("updated_at", now) }
        val out = if (id == 0L) {
            v.put("kind", PlaylistKind.SMART.name); v.put("created_at", now)
            Library.db.insert("playlists", null, v)
        } else {
            Library.db.update("playlists", v, "id = ?", arrayOf(id.toString()))
            id
        }
        Library.changed()
        return out
    }

    fun rename(id: Long, name: String) {
        Library.db.update("playlists", ContentValues().apply { put("name", name.trim()); put("updated_at", System.currentTimeMillis()) }, "id = ?", arrayOf(id.toString()))
        Library.changed()
    }

    fun delete(id: Long) {
        Library.db.delete("playlists", "id = ?", arrayOf(id.toString()))
        Library.changed()
    }

    /**
     * Appends the songs the playlist does not hold yet; returns how many were added. A playlist kept
     * downloaded queues the new network songs for download (unless keeping playlists in sync is off).
     */
    suspend fun add(context: Context, id: Long, songIds: List<Long>): Int {
        val existing = allSongIds(id).toSet()
        val fresh = songIds.distinct().filter { it !in existing }
        if (fresh.isEmpty()) return 0
        val db = Library.db
        db.beginTransaction()
        try {
            var pos = db.rawQuery("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlist_id = ?", arrayOf(id.toString()))
                .use { c -> if (c.moveToFirst()) c.getInt(0) else -1 }
            fresh.forEach { sid ->
                pos += 1
                db.execSQL("INSERT INTO playlist_songs(playlist_id, position, song_id) VALUES (?, ?, ?)", arrayOf<Any>(id, pos, sid))
            }
            touch(id)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        Library.changed()
        if (isKeptDownloaded(id) && SettingsStore.flow(context).first().keepPlaylistsSynced) {
            val nas = Library.songsByIds(fresh).filter { it.source == SourceKind.NAS }
            if (nas.isNotEmpty()) Hooks.downloadSongs(context, nas)
        }
        return fresh.size
    }

    fun remove(id: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        val keep = allSongIds(id).filter { it !in songIds.toSet() }
        writeOrder(id, keep)
    }

    /** Saves a new order (from Edit mode's drag); songs not in [orderedIds] are kept at the end. */
    fun reorder(id: Long, orderedIds: List<Long>) {
        val all = allSongIds(id)
        val rest = all.filter { it !in orderedIds.toSet() }
        writeOrder(id, orderedIds.filter { it in all.toSet() } + rest)
    }

    suspend fun setKeepDownloaded(context: Context, id: Long, on: Boolean) {
        Library.db.execSQL("UPDATE playlists SET keep_downloaded = ? WHERE id = ?", arrayOf<Any>(if (on) 1 else 0, id))
        Library.changed()
        if (on) {
            val nas = songs(id).filter { it.source == SourceKind.NAS && Hooks.downloadedFile(it.id) == null }
            if (nas.isNotEmpty()) Hooks.downloadSongs(context, nas)
        }
    }

    // ---- helpers ----

    private fun isKeptDownloaded(id: Long): Boolean =
        Library.db.rawQuery("SELECT keep_downloaded FROM playlists WHERE id = ?", arrayOf(id.toString())).use { c -> c.moveToFirst() && c.getInt(0) == 1 }

    /** Every song id in order, hidden ones included (so editing never drops them). */
    private fun allSongIds(id: Long): List<Long> =
        Library.db.rawQuery("SELECT song_id FROM playlist_songs WHERE playlist_id = ? ORDER BY position", arrayOf(id.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    private fun writeOrder(id: Long, ids: List<Long>) {
        val db = Library.db
        db.beginTransaction()
        try {
            db.delete("playlist_songs", "playlist_id = ?", arrayOf(id.toString()))
            ids.forEachIndexed { i, sid ->
                db.execSQL("INSERT INTO playlist_songs(playlist_id, position, song_id) VALUES (?, ?, ?)", arrayOf<Any>(id, i, sid))
            }
            touch(id)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        Library.changed()
    }

    private fun touch(id: Long) {
        Library.db.execSQL("UPDATE playlists SET updated_at = ? WHERE id = ?", arrayOf<Any>(System.currentTimeMillis(), id))
    }

    /** Makes the four built-in smart playlists once (they may be edited or deleted afterwards). */
    fun seedSmartOnce(context: Context) {
        val prefs = context.getSharedPreferences("collections", Context.MODE_PRIVATE)
        if (prefs.getBoolean("smart_seeded", false)) return
        val has = Library.db.rawQuery("SELECT COUNT(*) FROM playlists WHERE kind = 'SMART'", null).use { c -> c.moveToFirst() && c.getInt(0) > 0 }
        if (!has) {
            val base = System.currentTimeMillis()
            com.iwankurnia.music.feature.collections.smart.SmartSeeds.all.forEachIndexed { i, seed ->
                Library.db.insert("playlists", null, ContentValues().apply {
                    put("name", seed.name); put("kind", PlaylistKind.SMART.name); put("rules_json", seed.rules.toJson())
                    put("created_at", base + i); put("updated_at", base + i)
                })
            }
            Library.changed()
        }
        prefs.edit().putBoolean("smart_seeded", true).apply()
    }
}
