package com.iwankurnia.music.core.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.model.Artist
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * The shared song store: the songs table plus favourites and plays. Every query is plain SQL on
 * [db]. Writers call [changed] after a write; every `...Flow()` re-queries on the next tick, so
 * screens stay live without a database observer.
 *
 * Feature tracks add their own queries as extension functions or repositories in their own
 * packages (see [Library.db]); this file holds what several tracks share.
 */
object Library {
    lateinit var db: SQLiteDatabase
        private set

    /** Bumped on every write; flows map it to fresh query results. */
    val ticks = MutableStateFlow(0L)

    fun init(context: Context) {
        if (::db.isInitialized) return
        db = MusicDb(context.applicationContext).writableDatabase
    }

    fun changed() { ticks.value = ticks.value + 1 }

    /** A flow that re-runs [query] on IO after every [changed]. */
    fun <T> live(query: () -> T): Flow<T> = ticks.map { query() }.flowOn(Dispatchers.IO)

    // ---- songs ----

    const val SONG_COLUMNS = "id, uri, source, source_id, folder, file_name, title, artist, album, album_artist, album_key, genre, " +
        "year, track, disc, duration_ms, mime, bitrate, sample_rate, bits, size, modified, added_at, art_path, lrc_path, rg_track, rg_album"

    fun songFrom(c: Cursor): Song = Song(
        id = c.getLong(0), uri = c.getString(1), source = runCatching { SourceKind.valueOf(c.getString(2)) }.getOrDefault(SourceKind.PHONE),
        sourceId = c.getString(3), folder = c.getString(4), fileName = c.getString(5), title = c.getString(6),
        artist = c.getString(7), album = c.getString(8), albumArtist = c.getString(9), albumKey = c.getString(10),
        genre = c.getString(11), year = c.getInt(12), track = c.getInt(13), disc = c.getInt(14), durationMs = c.getLong(15),
        mime = c.getString(16), bitrate = c.getInt(17), sampleRate = c.getInt(18), bitsPerSample = c.getInt(19),
        size = c.getLong(20), modified = c.getLong(21), addedAt = c.getLong(22),
        artPath = if (c.isNull(23)) null else c.getString(23), lrcPath = if (c.isNull(24)) null else c.getString(24),
        replayGainTrack = if (c.isNull(25)) null else c.getFloat(25), replayGainAlbum = if (c.isNull(26)) null else c.getFloat(26),
    )

    /** Songs matching [where] (an SQL condition on the songs table), hidden ones left out. */
    fun songs(where: String = "1", args: Array<String> = emptyArray(), orderBy: String = "title COLLATE NOCASE"): List<Song> =
        db.rawQuery("SELECT $SONG_COLUMNS FROM songs WHERE hidden = 0 AND ($where) ORDER BY $orderBy", args).use { c ->
            buildList { while (c.moveToNext()) add(songFrom(c)) }
        }

    fun songsFlow(where: String = "1", args: Array<String> = emptyArray(), orderBy: String = "title COLLATE NOCASE"): Flow<List<Song>> =
        live { songs(where, args, orderBy) }

    fun song(id: Long): Song? = songs("id = ?", arrayOf(id.toString())).firstOrNull()

    /** Songs by id, in the order of [ids] (missing ones dropped). */
    fun songsByIds(ids: List<Long>): List<Song> {
        if (ids.isEmpty()) return emptyList()
        val byId = ids.distinct().chunked(500).flatMap { chunk ->
            songs("id IN (${chunk.joinToString(",")})")
        }.associateBy { it.id }
        return ids.mapNotNull { byId[it] }
    }

    fun songByUri(uri: String): Song? =
        db.rawQuery("SELECT $SONG_COLUMNS FROM songs WHERE uri = ?", arrayOf(uri)).use { c -> if (c.moveToFirst()) songFrom(c) else null }

    fun albumSongs(albumKey: String): List<Song> = songs("album_key = ?", arrayOf(albumKey), "disc, track, title COLLATE NOCASE")

    fun songCount(): Int = db.rawQuery("SELECT COUNT(*) FROM songs WHERE hidden = 0", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    /**
     * Inserts or updates [songs] by uri, keeping each existing row's id, added_at and hidden flag
     * (so playlists, plays and favourites survive a rescan). Call [changed] once afterwards.
     */
    fun upsertSongs(songs: List<Song>) {
        db.beginTransaction()
        try {
            songs.forEach { s ->
                val v = ContentValues().apply {
                    put("uri", s.uri); put("source", s.source.name); put("source_id", s.sourceId); put("folder", s.folder)
                    put("file_name", s.fileName); put("title", s.title); put("artist", s.artist); put("album", s.album)
                    put("album_artist", s.albumArtist); put("album_key", s.albumKey); put("genre", s.genre); put("year", s.year)
                    put("track", s.track); put("disc", s.disc); put("duration_ms", s.durationMs); put("mime", s.mime)
                    put("bitrate", s.bitrate); put("sample_rate", s.sampleRate); put("bits", s.bitsPerSample); put("size", s.size)
                    put("modified", s.modified); put("art_path", s.artPath); put("lrc_path", s.lrcPath)
                    put("rg_track", s.replayGainTrack); put("rg_album", s.replayGainAlbum)
                }
                val updated = db.update("songs", v, "uri = ?", arrayOf(s.uri))
                if (updated == 0) {
                    v.put("added_at", if (s.addedAt > 0) s.addedAt else System.currentTimeMillis())
                    db.insert("songs", null, v)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Deletes songs of one source that a rescan did not find ([keepUris]). Returns how many went. */
    fun removeMissing(source: SourceKind, sourceId: String, keepUris: Set<String>): Int {
        val gone = db.rawQuery("SELECT id, uri FROM songs WHERE source = ? AND source_id = ?", arrayOf(source.name, sourceId)).use { c ->
            buildList { while (c.moveToNext()) if (c.getString(1) !in keepUris) add(c.getLong(0)) }
        }
        gone.chunked(500).forEach { chunk -> db.delete("songs", "id IN (${chunk.joinToString(",")})", null) }
        return gone.size
    }

    fun setHidden(ids: List<Long>, hidden: Boolean) {
        if (ids.isEmpty()) return
        db.execSQL("UPDATE songs SET hidden = ${if (hidden) 1 else 0} WHERE id IN (${ids.joinToString(",")})")
        changed()
    }

    // ---- albums and artists ----

    fun albums(where: String = "1", args: Array<String> = emptyArray(), orderBy: String = "title COLLATE NOCASE"): List<Album> =
        db.rawQuery(
            """SELECT album_key, MAX(album) AS title,
                      COALESCE(NULLIF(MAX(album_artist), ''), MAX(artist)) AS artist,
                      MAX(year) AS year, COUNT(*) AS n, SUM(duration_ms) AS dur, MAX(art_path) AS art,
                      MIN(added_at) AS added, GROUP_CONCAT(DISTINCT source) AS sources
               FROM songs WHERE hidden = 0 AND album_key != '' AND ($where)
               GROUP BY album_key ORDER BY $orderBy""",
            args,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Album(
                        key = c.getString(0), title = c.getString(1) ?: "", artist = c.getString(2) ?: "", year = c.getInt(3),
                        songCount = c.getInt(4), durationMs = c.getLong(5), artPath = c.getString(6), addedAt = c.getLong(7),
                        sources = (c.getString(8) ?: "").split(',').mapNotNull { s -> runCatching { SourceKind.valueOf(s) }.getOrNull() }.toSet(),
                    ),
                )
            }
        }

    fun albumsFlow(orderBy: String = "title COLLATE NOCASE"): Flow<List<Album>> = live { albums(orderBy = orderBy) }

    fun album(key: String): Album? = albums("album_key = ?", arrayOf(key)).firstOrNull()

    fun artists(): List<Artist> =
        db.rawQuery(
            """SELECT artist, COUNT(DISTINCT album_key), COUNT(*), MAX(art_path)
               FROM songs WHERE hidden = 0 AND artist != '' GROUP BY artist COLLATE NOCASE ORDER BY artist COLLATE NOCASE""",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(Artist(c.getString(0), c.getInt(1), c.getInt(2), c.getString(3))) } }

    fun artistsFlow(): Flow<List<Artist>> = live { artists() }

    // ---- favourites ----

    fun isFavourite(songId: Long): Boolean =
        db.rawQuery("SELECT 1 FROM favourites WHERE song_id = ?", arrayOf(songId.toString())).use { it.moveToFirst() }

    fun favouriteFlow(songId: Long): Flow<Boolean> = live { isFavourite(songId) }

    fun setFavourite(songId: Long, on: Boolean) {
        if (on) db.execSQL("INSERT OR REPLACE INTO favourites(song_id, at) VALUES (?, ?)", arrayOf<Any>(songId, System.currentTimeMillis()))
        else db.delete("favourites", "song_id = ?", arrayOf(songId.toString()))
        changed()
    }

    // ---- plays (written by the player, read by stats and smart playlists) ----

    fun recordPlay(songId: Long, msPlayed: Long, completed: Boolean, skipped: Boolean, at: Long = System.currentTimeMillis()) {
        db.insert("plays", null, ContentValues().apply {
            put("song_id", songId); put("played_at", at); put("ms_played", msPlayed)
            put("completed", if (completed) 1 else 0); put("skipped", if (skipped) 1 else 0)
        })
        changed()
    }

    fun playCount(songId: Long): Int =
        db.rawQuery("SELECT COUNT(*) FROM plays WHERE song_id = ? AND skipped = 0", arrayOf(songId.toString())).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }
}
