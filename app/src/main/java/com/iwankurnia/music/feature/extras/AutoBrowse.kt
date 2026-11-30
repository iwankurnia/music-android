package com.iwankurnia.music.feature.extras

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.Station

/** Media ids of the car's browse tree. Songs, albums, playlists and stations use the app-wide ids. */
object AutoIds {
    const val ROOT = "root"
    const val TAB_LIBRARY = "tab:library"
    const val TAB_PLAYLISTS = "tab:playlists"
    const val TAB_RADIO = "tab:radio"
    const val TAB_DOWNLOADED = "tab:downloaded"
    const val RECENT = "lib:recent"
    const val ALBUMS = "lib:albums"
    const val ARTISTS = "lib:artists"
    const val SONGS = "lib:songs"
    const val OFF = "msg:off"

    fun song(id: Long) = "song:$id"
    fun album(key: String) = "album:$key"
    fun artist(name: String) = "artist:$name"
    fun playlist(id: Long) = "playlist:$id"
    fun station(id: Long) = "station:$id"

    /** ("song", "42") from "song:42"; the value keeps any further colons (album keys may have them). */
    fun split(mediaId: String): Pair<String, String>? {
        val colon = mediaId.indexOf(':')
        if (colon <= 0) return null
        return mediaId.substring(0, colon) to mediaId.substring(colon + 1)
    }

    /** Items [page] * [pageSize] until the next page; the whole list for a non-positive size. */
    fun <T> page(list: List<T>, page: Int, pageSize: Int): List<T> {
        if (pageSize <= 0 || pageSize == Int.MAX_VALUE) return if (page <= 0) list else emptyList()
        val from = page.toLong() * pageSize
        if (page < 0 || from >= list.size) return emptyList()
        return list.subList(from.toInt(), minOf(list.size, (from + pageSize).toInt()))
    }
}

/**
 * The Android Auto browse tree (Auto.dc.html): tabs Library, Playlists, Radio and Downloaded.
 * Plain functions returning Media3 items, read straight from the database; the player track's
 * MediaLibrarySession callback calls them (wired at merge, see ExtrasModule).
 */
object AutoBrowse {
    // Content style hints Android Auto reads from the extras (androidx.media MediaConstants).
    private const val STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
    private const val SEARCH_SUPPORTED = "android.media.browse.SEARCH_SUPPORTED"
    private const val STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
    private const val STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
    private const val LIST = 1
    private const val GRID = 2
    private const val CATEGORY_LIST = 3

    @Volatile private var app: Context? = null

    /** Follows the "Android Auto" setting (Settings → Playback). */
    @Volatile var enabled: Boolean = true

    /** Songs of a smart playlist, in order; the collections track fills it. */
    @Volatile var smartSongs: (Long) -> List<Song> = { emptyList() }

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Extras for the session's library root params (content styles and search). */
    fun rootExtras(): Bundle = Bundle().apply {
        putBoolean(STYLE_SUPPORTED, true)
        putBoolean(SEARCH_SUPPORTED, true)
        putInt(STYLE_BROWSABLE, LIST)
        putInt(STYLE_PLAYABLE, LIST)
    }

    fun root(): MediaItem = folder(AutoIds.ROOT, "Music", extras = rootExtras())

    fun children(parentId: String, page: Int = 0, pageSize: Int = Int.MAX_VALUE): List<MediaItem> {
        if (!enabled) {
            return if (parentId == AutoIds.ROOT && page <= 0) listOf(offMessage()) else emptyList()
        }
        // Songs can be many: page them in SQL.
        if (parentId == AutoIds.SONGS) return songsPage(page, pageSize)
        return AutoIds.page(all(parentId), page, pageSize)
    }

    private fun all(parentId: String): List<MediaItem> = when (parentId) {
        AutoIds.ROOT -> listOf(
            folder(AutoIds.TAB_LIBRARY, "Library", style = CATEGORY_LIST),
            folder(AutoIds.TAB_PLAYLISTS, "Playlists", style = LIST),
            folder(AutoIds.TAB_RADIO, "Radio", playableStyle = LIST),
            folder(AutoIds.TAB_DOWNLOADED, "Downloaded", playableStyle = LIST),
        )
        AutoIds.TAB_LIBRARY -> listOf(
            folder(AutoIds.RECENT, "Recently played", playableStyle = LIST),
            folder(AutoIds.ALBUMS, "Albums", style = GRID),
            folder(AutoIds.ARTISTS, "Artists", style = LIST),
            folder(AutoIds.SONGS, "Songs", playableStyle = LIST),
        )
        AutoIds.TAB_PLAYLISTS -> playlists()
        AutoIds.TAB_RADIO -> stations().map(::stationItem)
        AutoIds.TAB_DOWNLOADED -> downloaded().map(::songItem)
        AutoIds.RECENT -> recent().map(::songItem)
        AutoIds.ALBUMS -> Library.albums().map(::albumItem)
        AutoIds.ARTISTS -> Library.artists().map { a ->
            folder(
                AutoIds.artist(a.name), a.name,
                subtitle = if (a.albumCount == 1) "1 album" else "${a.albumCount} albums",
                art = a.artPath, style = GRID,
            )
        }
        else -> byId(parentId)
    }

    private fun byId(parentId: String): List<MediaItem> {
        val (kind, value) = AutoIds.split(parentId) ?: return emptyList()
        return when (kind) {
            "album" -> Library.albumSongs(value).map(::songItem)
            "artist" -> Library.albums("artist = ? OR album_artist = ?", arrayOf(value, value), "year, title COLLATE NOCASE").map(::albumItem)
            "playlist" -> value.toLongOrNull()?.let(::playlistSongs).orEmpty().map(::songItem)
            else -> emptyList()
        }
    }

    fun item(mediaId: String): MediaItem? {
        if (mediaId == AutoIds.ROOT) return root()
        if (!enabled) return null
        val (kind, value) = AutoIds.split(mediaId) ?: return null
        return when (kind) {
            "song" -> value.toLongOrNull()?.let(Library::song)?.let(::songItem)
            "album" -> Library.album(value)?.let(::albumItem)
            "artist" -> folder(mediaId, value, style = GRID)
            "playlist" -> playlists().firstOrNull { it.mediaId == mediaId }
            "station" -> value.toLongOrNull()?.let(::station)?.let(::stationItem)
            "tab", "lib" -> (all(AutoIds.ROOT) + all(AutoIds.TAB_LIBRARY)).firstOrNull { it.mediaId == mediaId }
            else -> null
        }
    }

    /** Voice and typed search in the car: songs by title, artist or album, then stations. */
    fun search(query: String): List<MediaItem> {
        if (!enabled) return emptyList()
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val like = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"
        val songs = Library.songs(
            "(title LIKE ? ESCAPE '\\' OR artist LIKE ? ESCAPE '\\' OR album LIKE ? ESCAPE '\\')",
            // The fourth argument is the title match in ORDER BY: title hits first.
            arrayOf(like, like, like, like),
            "CASE WHEN title LIKE ? ESCAPE '\\' THEN 0 ELSE 1 END, title COLLATE NOCASE LIMIT 50",
        )
        val stations = queryStations("name LIKE ? ESCAPE '\\'", arrayOf(like), "favourite DESC, name COLLATE NOCASE LIMIT 10")
        return songs.map(::songItem) + stations.map(::stationItem)
    }

    // ---- items ----

    private fun offMessage(): MediaItem = MediaItem.Builder()
        .setMediaId(AutoIds.OFF)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle("Android Auto is off")
                .setSubtitle("Turn it on in Music: Settings, Playback")
                .setIsBrowsable(false)
                .setIsPlayable(false)
                .build(),
        )
        .build()

    private fun folder(
        id: String,
        title: String,
        subtitle: String? = null,
        art: String? = null,
        style: Int? = null,
        playableStyle: Int? = null,
        extras: Bundle? = null,
    ): MediaItem {
        val ex = extras ?: Bundle().apply {
            if (style != null) putInt(STYLE_BROWSABLE, style)
            if (playableStyle != null) putInt(STYLE_PLAYABLE, playableStyle)
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .apply { if (subtitle != null) setSubtitle(subtitle) }
                    .setArtworkUri(artUri(art))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(ex)
                    .build(),
            )
            .build()
    }

    private fun albumItem(a: Album): MediaItem = MediaItem.Builder()
        .setMediaId(AutoIds.album(a.key))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(a.title)
                .setSubtitle(a.artist)
                .setArtist(a.artist)
                .setAlbumTitle(a.title)
                .setArtworkUri(artUri(a.artPath))
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_ALBUM)
                .setExtras(Bundle().apply { putInt(STYLE_PLAYABLE, LIST) })
                .build(),
        )
        .build()

    fun songItem(s: Song): MediaItem = MediaItem.Builder()
        .setMediaId(AutoIds.song(s.id))
        .setUri(s.uri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(s.title)
                .setSubtitle(s.subtitle)
                .setArtist(s.artist)
                .setAlbumTitle(s.album)
                .setAlbumArtist(s.albumArtist)
                .setDurationMs(s.durationMs.takeIf { it > 0 })
                .setArtworkUri(artUri(s.artPath))
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        )
        .build()

    fun stationItem(st: Station): MediaItem = MediaItem.Builder()
        .setMediaId(AutoIds.station(st.id))
        .setUri(st.url)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(st.name)
                .setSubtitle(listOf(st.tags.split(',').firstOrNull()?.trim().orEmpty(), st.country).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Radio" })
                .setStation(st.name)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                .build(),
        )
        .build()

    /** Album art as a content uri Auto can open (see [ArtProvider]); null for none. */
    private fun artUri(path: String?): Uri? = app?.let { ArtProvider.uriFor(it, path) }

    // ---- queries ----

    private fun songsPage(page: Int, pageSize: Int): List<MediaItem> {
        val size = if (pageSize <= 0 || pageSize == Int.MAX_VALUE) -1 else pageSize
        if (size < 0 && page > 0) return emptyList()
        val limit = if (size < 0) "" else " LIMIT $size OFFSET ${page.toLong() * size}"
        return Library.songs(orderBy = "title COLLATE NOCASE$limit").map(::songItem)
    }

    private fun recent(): List<Song> {
        val ids = Library.db.rawQuery(
            "SELECT p.song_id FROM plays p JOIN songs s ON s.id = p.song_id WHERE s.hidden = 0 " +
                "GROUP BY p.song_id ORDER BY MAX(p.played_at) DESC LIMIT 50",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        return Library.songsByIds(ids)
    }

    private fun downloaded(): List<Song> =
        Library.songs("id IN (SELECT song_id FROM downloads WHERE state = 'DONE')", emptyArray(), "artist COLLATE NOCASE, album COLLATE NOCASE, disc, track")

    private fun playlists(): List<MediaItem> =
        Library.db.rawQuery(
            "SELECT p.id, p.name, p.kind, (SELECT COUNT(*) FROM playlist_songs ps WHERE ps.playlist_id = p.id), " +
                "(SELECT s.art_path FROM playlist_songs ps JOIN songs s ON s.id = ps.song_id WHERE ps.playlist_id = p.id AND s.art_path IS NOT NULL ORDER BY ps.position LIMIT 1) " +
                "FROM playlists p ORDER BY p.updated_at DESC",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val smart = c.getString(2) == "SMART"
                    val n = c.getInt(3)
                    add(
                        playlistFolder(
                            AutoIds.playlist(c.getLong(0)), c.getString(1),
                            if (smart) "Smart playlist" else if (n == 1) "Playlist · 1 song" else "Playlist · $n songs",
                            if (c.isNull(4)) null else c.getString(4),
                        ),
                    )
                }
            }
        }

    private fun playlistFolder(id: String, name: String, subtitle: String, art: String?): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(name)
                .setSubtitle(subtitle)
                .setArtworkUri(artUri(art))
                .setIsBrowsable(true)
                .setIsPlayable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                .setExtras(Bundle().apply { putInt(STYLE_PLAYABLE, LIST) })
                .build(),
        )
        .build()

    /** Songs of a playlist in its order: own ones from the table, smart ones from [smartSongs]. */
    fun playlistSongs(id: Long): List<Song> {
        val kind = Library.db.rawQuery("SELECT kind FROM playlists WHERE id = ?", arrayOf(id.toString())).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: return emptyList()
        if (kind == "SMART") return runCatching { smartSongs(id) }.getOrDefault(emptyList())
        val ids = Library.db.rawQuery("SELECT song_id FROM playlist_songs WHERE playlist_id = ? ORDER BY position", arrayOf(id.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        return Library.songsByIds(ids)
    }

    /** Favourite stations; the most recently played ones when there are no favourites yet. */
    private fun stations(): List<Station> {
        val favs = queryStations("favourite = 1", emptyArray(), "name COLLATE NOCASE")
        return favs.ifEmpty { queryStations("last_played > 0", emptyArray(), "last_played DESC LIMIT 20") }
    }

    private fun station(id: Long): Station? = queryStations("id = ?", arrayOf(id.toString()), "id").firstOrNull()

    private fun queryStations(where: String, args: Array<String>, orderBy: String): List<Station> =
        Library.db.rawQuery(
            "SELECT id, uuid, name, url, homepage, favicon, tags, country, codec, bitrate, favourite, custom FROM stations WHERE $where ORDER BY $orderBy",
            args,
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
