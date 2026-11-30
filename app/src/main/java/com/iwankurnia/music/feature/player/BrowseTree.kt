package com.iwankurnia.music.feature.player

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaLibraryService.LibraryParams
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Song

/**
 * What Android Auto (and any other media browser) sees. The extras track owns the tree's
 * contents and installs a [BrowseProvider] in [BrowseTree.provider] (from ExtrasModule.install);
 * PlaybackService's MediaLibrarySession.Callback asks it for everything and only falls back to a
 * bare root when none is installed.
 *
 * Every call runs on a background thread and may block (database, network). Items that play must
 * use the player's media ids so the service can resolve them: `song:<id>` (one song),
 * `album:<albumKey>`, `playlist:<id>` (expand to their songs) and `station:<id>`. Build song items
 * with [PlayerItems.song] where possible. Anything else is passed to [BrowseProvider.resolve].
 */
interface BrowseProvider {
    /** The root item (browsable, not playable). [params] carries Auto's "recent"/"offline" hints. */
    fun getRoot(params: LibraryParams?): MediaItem

    /** Children of [parentId], one page ([page] from 0, [pageSize] items). */
    fun getChildren(parentId: String, page: Int, pageSize: Int, params: LibraryParams?): List<MediaItem>

    /** One item by id, or null when unknown. */
    fun getItem(mediaId: String): MediaItem?

    /** Everything matching [query] (the service pages it). */
    fun search(query: String, params: LibraryParams?): List<MediaItem>

    /**
     * Playable items for an id the player does not know itself (smart playlists, "shuffle all",
     * genres...), or null to let the player try. Return song items from [PlayerItems.song].
     */
    fun resolve(mediaId: String): List<MediaItem>? = null
}

object BrowseTree {
    @Volatile var provider: BrowseProvider? = null

    const val ROOT_ID = "root"

    /** The root when no provider is installed: an empty, browsable folder. */
    val fallbackRoot: MediaItem = MediaItem.Builder()
        .setMediaId(ROOT_ID)
        .setMediaMetadata(
            MediaMetadata.Builder().setTitle("Music").setIsBrowsable(true).setIsPlayable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED).build(),
        )
        .build()

    /** Songs of a playlist in its order (own playlists; smart ones go through the provider). */
    fun playlistSongs(id: Long): List<Song> {
        val ids = Library.db.rawQuery("SELECT song_id FROM playlist_songs WHERE playlist_id = ? ORDER BY position", arrayOf(id.toString()))
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        return Library.songsByIds(ids)
    }

    fun playlistName(id: Long): String? =
        Library.db.rawQuery("SELECT name FROM playlists WHERE id = ?", arrayOf(id.toString())).use { if (it.moveToFirst()) it.getString(0) else null }
}
