package com.iwankurnia.music.feature.sources.ui

import com.iwankurnia.music.core.model.Song

/** A sub-folder of a share's music, summed from the library. */
data class FolderSummary(
    val name: String,
    /** Relative to the share root: "Kite Radio/Monsoon Static". */
    val path: String,
    val songs: List<Song>,
) {
    val albumKeys: Set<String> get() = songs.map { it.albumKey }.filter { it.isNotBlank() }.toSet()
    val artists: Set<String> get() = songs.map { it.albumArtist.ifBlank { it.artist } }.filter { it.isNotBlank() }.toSet()
    val size: Long get() = songs.sumOf { it.size }
}

/** Where a tap on a folder goes. */
sealed interface FolderTarget {
    data class Album(val albumKey: String) : FolderTarget
    data class Artist(val name: String) : FolderTarget
    data class Inside(val path: String) : FolderTarget
}

/** Browsing a share by its folders, from the songs the library already has. Pure. */
object FolderView {
    /** The folders directly inside [folder] ("" = the share's music folder), by name. */
    fun children(folder: String, songs: List<Song>): List<FolderSummary> {
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        return songs.filter { it.folder.startsWith(prefix) && it.folder.length > prefix.length }
            .groupBy { it.folder.removePrefix(prefix).substringBefore('/') }
            .map { (name, list) -> FolderSummary(name, prefix + name, list) }
            .sortedBy { it.name.lowercase() }
    }

    /** Songs right in [folder], in album order. */
    fun songsIn(folder: String, songs: List<Song>): List<Song> =
        songs.filter { it.folder == folder }.sortedWith(compareBy({ it.disc }, { it.track }, { it.title.lowercase() }))

    /**
     * A folder that is one album opens the album; one artist's folder opens the artist; anything
     * else opens the folder itself.
     */
    fun target(f: FolderSummary): FolderTarget = when {
        f.albumKeys.size == 1 -> FolderTarget.Album(f.albumKeys.first())
        f.artists.size == 1 -> FolderTarget.Artist(f.artists.first())
        else -> FolderTarget.Inside(f.path)
    }

    /** "2 albums · 1.1 GB" style counts (the size is added by the screen). */
    fun albumsLabel(f: FolderSummary): String {
        val albums = f.albumKeys.size
        return when {
            albums == 1 -> "1 album"
            albums > 1 -> "$albums albums"
            f.songs.size == 1 -> "1 song"
            else -> "${f.songs.size} songs"
        }
    }

    /** "On Home NAS › Music › Kite Radio". */
    fun breadcrumb(shareName: String, rootName: String, folder: String): String =
        (listOf("On $shareName") + listOfNotNull(rootName.ifBlank { null }) + folder.split('/').filter { it.isNotBlank() }).joinToString(" › ")
}
