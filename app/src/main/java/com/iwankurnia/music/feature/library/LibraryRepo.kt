package com.iwankurnia.music.feature.library

import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.model.Station

/** The library track's own queries on the shared database (see [Library]). Call them off the main thread. */
object LibraryRepo {

    private fun int(sql: String, args: Array<String>? = null): Int =
        Library.db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    private fun long(sql: String, args: Array<String>? = null): Long =
        Library.db.rawQuery(sql, args).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

    // ---- counts for Library and Welcome ----

    data class Overview(
        val songs: Int = 0,
        val albums: Int = 0,
        val artists: Int = 0,
        val playlists: Int = 0,
        val lrcFiles: Int = 0,
        val albumsWithoutArt: Int = 0,
        val durationMs: Long = 0,
        /** Local kinds present (PHONE, SD, USB) and NAS location ids. */
        val localKinds: List<SourceKind> = emptyList(),
        val nasIds: List<String> = emptyList(),
        val downloadedBytes: Long = 0,
    )

    fun overview(): Overview {
        val kinds = Library.db.rawQuery("SELECT DISTINCT source, source_id FROM songs WHERE hidden = 0", null).use { c ->
            buildList { while (c.moveToNext()) add((runCatching { SourceKind.valueOf(c.getString(0)) }.getOrNull() ?: SourceKind.PHONE) to c.getString(1)) }
        }
        return Overview(
            songs = Library.songCount(),
            albums = int("SELECT COUNT(DISTINCT album_key) FROM songs WHERE hidden = 0 AND album_key != ''"),
            artists = int("SELECT COUNT(DISTINCT lower(artist)) FROM songs WHERE hidden = 0 AND artist != ''"),
            playlists = int("SELECT COUNT(*) FROM playlists"),
            lrcFiles = int("SELECT COUNT(*) FROM songs WHERE hidden = 0 AND lrc_path IS NOT NULL"),
            albumsWithoutArt = int(
                "SELECT COUNT(*) FROM (SELECT album_key FROM songs WHERE hidden = 0 AND album_key != '' GROUP BY album_key HAVING MAX(art_path) IS NULL)",
            ),
            durationMs = long("SELECT IFNULL(SUM(duration_ms), 0) FROM songs WHERE hidden = 0"),
            localKinds = kinds.map { it.first }.filter { it != SourceKind.NAS }.distinct().sortedBy { it.ordinal },
            nasIds = kinds.filter { it.first == SourceKind.NAS }.map { it.second }.distinct(),
            downloadedBytes = long("SELECT IFNULL(SUM(CASE WHEN total > 0 THEN total ELSE bytes END), 0) FROM downloads WHERE state = 'DONE'"),
        )
    }

    /** "Phone and Home NAS". */
    fun sourcesLabel(o: Overview): String {
        val names = o.localKinds.map { LibraryScanner.shortName(it) } + o.nasIds.map { Hooks.nasName(it) ?: "Network share" }.distinct()
        return LibraryRules.joinNames(names)
    }

    // ---- albums ----

    enum class AlbumSort(val label: String) { TITLE("Title"), ARTIST("Artist"), YEAR("Year"), ADDED("Date added"), PLAYED("Most played") }

    fun albumOrder(sort: AlbumSort, reversed: Boolean): String {
        val (asc, desc) = if (reversed) "DESC" to "ASC" else "ASC" to "DESC"
        return when (sort) {
            AlbumSort.TITLE -> "title COLLATE NOCASE $asc"
            AlbumSort.ARTIST -> "artist COLLATE NOCASE $asc, year $asc, title COLLATE NOCASE $asc"
            AlbumSort.YEAR -> "year $desc, title COLLATE NOCASE ASC"
            AlbumSort.ADDED -> "added $desc, title COLLATE NOCASE ASC"
            AlbumSort.PLAYED -> "(SELECT COUNT(*) FROM plays p JOIN songs s2 ON s2.id = p.song_id WHERE s2.album_key = songs.album_key AND p.skipped = 0) $desc, title COLLATE NOCASE ASC"
        }
    }

    fun recentlyAdded(limit: Int): List<Album> = Library.albums(orderBy = "added DESC, title COLLATE NOCASE").take(limit)

    /** Albums played most recently first. */
    fun playedLately(limit: Int): List<Album> {
        val keys = Library.db.rawQuery(
            """SELECT s.album_key, MAX(p.played_at) AS m FROM plays p JOIN songs s ON s.id = p.song_id
               WHERE s.hidden = 0 AND s.album_key != '' GROUP BY s.album_key ORDER BY m DESC LIMIT $limit""",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        if (keys.isEmpty()) return emptyList()
        val byKey = Library.albums("album_key IN (${keys.joinToString(",") { "?" }})", keys.toTypedArray()).associateBy { it.key }
        return keys.mapNotNull { byKey[it] }
    }

    /** Album keys with at least one downloaded song (NAS songs kept on the phone). */
    fun downloadedAlbumKeys(): Set<String> =
        nasSongIds().filter { (id, _) -> Hooks.downloadedFile(id) != null }.map { it.second }.toSet()

    private fun nasSongIds(): List<Pair<Long, String>> =
        Library.db.rawQuery("SELECT id, album_key FROM songs WHERE hidden = 0 AND source = 'NAS'", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }
        }

    // ---- songs ----

    enum class SongSort(val label: String) { TITLE("Title"), ARTIST("Artist"), ALBUM("Album"), ADDED("Date added"), PLAYED("Most played") }

    /** All songs in [sort] order, with play counts (for "Most played"). */
    fun songs(sort: SongSort): List<Song> {
        val order = when (sort) {
            SongSort.TITLE -> "title COLLATE NOCASE"
            SongSort.ARTIST -> "artist COLLATE NOCASE, album COLLATE NOCASE, disc, track"
            SongSort.ALBUM -> "album COLLATE NOCASE, disc, track"
            SongSort.ADDED -> "added_at DESC, title COLLATE NOCASE"
            SongSort.PLAYED -> "IFNULL(p.n, 0) DESC, title COLLATE NOCASE"
        }
        return Library.db.rawQuery(
            """SELECT ${Library.SONG_COLUMNS} FROM songs
               LEFT JOIN (SELECT song_id, COUNT(*) AS n FROM plays WHERE skipped = 0 GROUP BY song_id) p ON p.song_id = songs.id
               WHERE hidden = 0 ORDER BY $order""",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(Library.songFrom(c)) } }
    }

    /** The key a song is filed under in [sort]: its title, artist or album (letters for the index). */
    fun sectionKey(song: Song, sort: SongSort): String? = when (sort) {
        SongSort.TITLE -> song.title
        SongSort.ARTIST -> song.artist
        SongSort.ALBUM -> song.album
        else -> null
    }

    // ---- artists ----

    data class ArtistInfo(
        val name: String,
        val songs: List<Song>,
        /** Songs by play count, most first (only played ones). */
        val mostPlayed: List<Pair<Song, Int>>,
        /** Their own albums (album artist or main artist), newest first. */
        val albums: List<Album>,
        /** Albums of others they appear on, with how many of their songs. */
        val appearsOn: List<Pair<Album, Int>>,
        val msPlayed: Long,
        val pictureArt: String?,
        val pictureSeed: String,
    )

    fun artist(name: String): ArtistInfo {
        val songs = Library.songs("artist = ? COLLATE NOCASE OR album_artist = ? COLLATE NOCASE", arrayOf(name, name), "album COLLATE NOCASE, disc, track")
        val counts = playCounts(songs.map { it.id })
        val mostPlayed = songs.mapNotNull { s -> counts[s.id]?.takeIf { it > 0 }?.let { s to it } }.sortedByDescending { it.second }
        val keys = songs.map { it.albumKey }.filter { it.isNotEmpty() }.distinct()
        val albums = if (keys.isEmpty()) emptyList() else Library.albums("album_key IN (${keys.joinToString(",") { "?" }})", keys.toTypedArray(), "year DESC, title COLLATE NOCASE")
        val (own, others) = albums.partition { it.artist.equals(name, ignoreCase = true) }
        val appears = others.map { a -> a to songs.count { it.albumKey == a.key } }
        val msPlayed = if (songs.isEmpty()) 0L else long(
            "SELECT IFNULL(SUM(ms_played), 0) FROM plays WHERE song_id IN (${songs.joinToString(",") { it.id.toString() }})",
        )
        // Their picture: the art of the album they are played most from.
        val byAlbumPlays = songs.groupBy { it.albumKey }.mapValues { (_, l) -> l.sumOf { counts[it.id] ?: 0 } }
        val top = albums.filter { it.artPath != null }.maxByOrNull { byAlbumPlays[it.key] ?: 0 } ?: albums.firstOrNull()
        return ArtistInfo(name, songs, mostPlayed, own, appears, msPlayed, top?.artPath, top?.key ?: name)
    }

    fun playCounts(ids: List<Long>): Map<Long, Int> {
        if (ids.isEmpty()) return emptyMap()
        return ids.chunked(500).flatMap { chunk ->
            Library.db.rawQuery(
                "SELECT song_id, COUNT(*) FROM plays WHERE skipped = 0 AND song_id IN (${chunk.joinToString(",")}) GROUP BY song_id", null,
            ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getInt(1)) } }
        }.toMap()
    }

    // ---- downloads (state of an album's NAS songs) ----

    enum class DownloadState { NONE, PARTLY, RUNNING, DONE }

    fun downloadState(songs: List<Song>): DownloadState {
        val nas = songs.filter { it.source == SourceKind.NAS }
        if (nas.isEmpty()) return DownloadState.NONE
        val have = nas.count { Hooks.downloadedFile(it.id) != null }
        if (have == nas.size) return DownloadState.DONE
        val running = int(
            "SELECT COUNT(*) FROM downloads WHERE state IN ('QUEUED', 'RUNNING') AND song_id IN (${nas.joinToString(",") { it.id.toString() }})",
        )
        return when {
            running > 0 -> DownloadState.RUNNING
            have > 0 -> DownloadState.PARTLY
            else -> DownloadState.NONE
        }
    }

    // ---- folders ----

    data class FolderNode(val folder: String, val songCount: Int, val albumCount: Int)

    /** Songs of one source below [folder] (any depth). */
    fun songsBelow(source: SourceKind, sourceId: String, folder: String): List<Song> {
        val f = LibraryRules.folderOf(folder)
        return if (f.isEmpty()) Library.songs("source = ? AND source_id = ?", arrayOf(source.name, sourceId), "folder, disc, track, file_name COLLATE NOCASE")
        else Library.songs(
            "source = ? AND source_id = ? AND (folder = ? OR substr(folder, 1, ?) = ?)",
            arrayOf(source.name, sourceId, f, (f.length + 1).toString(), "$f/"),
            "folder, disc, track, file_name COLLATE NOCASE",
        )
    }

    /** Which (source, sourceId) pairs have local songs. */
    fun localSources(): List<Pair<SourceKind, String>> =
        Library.db.rawQuery("SELECT DISTINCT source, source_id FROM songs WHERE hidden = 0 AND source != 'NAS'", null).use { c ->
            buildList { while (c.moveToNext()) runCatching { SourceKind.valueOf(c.getString(0)) }.getOrNull()?.let { add(it to c.getString(1)) } }
        }.sortedWith(compareBy({ it.first.ordinal }, { it.second }))

    // ---- radio (search) ----

    fun searchStations(q: String, limit: Int = 20): List<Station> {
        val like = "%${q.trim()}%"
        return Library.db.rawQuery(
            """SELECT id, uuid, name, url, homepage, favicon, tags, country, codec, bitrate, favourite, custom FROM stations
               WHERE name LIKE ? OR tags LIKE ? OR country LIKE ? ORDER BY favourite DESC, name COLLATE NOCASE LIMIT $limit""",
            arrayOf(like, like, like),
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Station(
                        id = c.getLong(0), uuid = c.getString(1), name = c.getString(2), url = c.getString(3), homepage = c.getString(4),
                        favicon = c.getString(5), tags = c.getString(6), country = c.getString(7), codec = c.getString(8),
                        bitrate = c.getInt(9), favourite = c.getInt(10) != 0, custom = c.getInt(11) != 0,
                    ),
                )
            }
        }
    }
}
