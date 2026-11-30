package com.iwankurnia.music.core.model

import kotlinx.serialization.Serializable

/** Where a song lives. NAS songs stream over the network unless downloaded. */
enum class SourceKind(val label: String, val short: String) {
    PHONE("This phone", "Phone"),
    SD("SD card", "SD"),
    USB("USB drive", "USB"),
    NAS("Network share", "NAS"),
}

/**
 * One song in the library.
 *
 * [uri] is how the player opens it: `content://media/...` for phone/SD/USB songs that MediaStore
 * knows, `file:///...` for files found by walking a folder, and `nas://<locationId>/<path>` for a
 * song on a network share (see [NasUri]). [albumKey] groups songs into albums (album artist +
 * album, lower-cased). [artPath] is a cached JPEG in the app's files dir, or null.
 */
data class Song(
    val id: Long,
    val uri: String,
    val source: SourceKind,
    /** Volume id for SD/USB, Files location id for NAS, "" for the phone. */
    val sourceId: String,
    /** Folder shown in Folders, relative to the source root: "Music/Kite Radio/Monsoon Static". */
    val folder: String,
    val fileName: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val albumKey: String,
    val genre: String,
    val year: Int,
    val track: Int,
    val disc: Int,
    val durationMs: Long,
    val mime: String,
    val bitrate: Int,
    val sampleRate: Int,
    val bitsPerSample: Int,
    val size: Long,
    val modified: Long,
    val addedAt: Long,
    val artPath: String?,
    val lrcPath: String?,
    val replayGainTrack: Float?,
    val replayGainAlbum: Float?,
) {
    /** "Kite Radio · Monsoon Static". */
    val subtitle: String get() = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" · ")
}

data class Album(
    val key: String,
    val title: String,
    val artist: String,
    val year: Int,
    val songCount: Int,
    val durationMs: Long,
    val artPath: String?,
    val addedAt: Long,
    val sources: Set<SourceKind>,
)

data class Artist(
    val name: String,
    val albumCount: Int,
    val songCount: Int,
    val artPath: String?,
)

/** An internet radio station: from the radio-browser.info directory, or added by hand. */
@Serializable
data class Station(
    val id: Long = 0,
    /** radio-browser.info stationuuid, "" for a station added by hand. */
    val uuid: String = "",
    val name: String,
    val url: String,
    val homepage: String = "",
    val favicon: String = "",
    val tags: String = "",
    val country: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val favourite: Boolean = false,
    val custom: Boolean = false,
)

enum class PlaylistKind { OWN, SMART }

data class Playlist(
    val id: Long,
    val name: String,
    val kind: PlaylistKind,
    /** Smart playlists: the rules as JSON (the collections track owns the format). */
    val rulesJson: String?,
    val songCount: Int,
    val durationMs: Long,
    val keepDownloaded: Boolean,
    val updatedAt: Long,
)

enum class RepeatMode { OFF, ALL, ONE }

/** `nas://<locationId>/<url-encoded path>`: a song on one of the network shares Files shares with Music. */
object NasUri {
    const val SCHEME = "nas"

    fun of(locationId: String, path: String): String =
        "$SCHEME://$locationId/" + path.trimStart('/').split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }

    fun isNas(uri: String): Boolean = uri.startsWith("$SCHEME://")

    /** (locationId, decoded path with a leading '/'), or null when [uri] is not a NAS uri. */
    fun parse(uri: String): Pair<String, String>? {
        if (!isNas(uri)) return null
        val rest = uri.removePrefix("$SCHEME://")
        val slash = rest.indexOf('/')
        if (slash <= 0) return null
        val id = rest.substring(0, slash)
        val path = "/" + rest.substring(slash + 1).split('/').joinToString("/") { java.net.URLDecoder.decode(it, "UTF-8") }
        return id to path
    }
}

/**
 * How songs group into albums: album artist (or the artist when there is none) and album name,
 * trimmed and lower-cased. "" when the song has no album name (it is in no album).
 * Added by the collections track (the tag editor recomputes keys after edits); scanners should use
 * it too so an edited album and a rescanned one keep the same key.
 */
object AlbumKeys {
    fun of(albumArtist: String, artist: String, album: String): String {
        if (album.isBlank()) return ""
        val who = albumArtist.trim().ifEmpty { artist.trim() }
        return who.lowercase(java.util.Locale.ROOT) + "|" + album.trim().lowercase(java.util.Locale.ROOT)
    }
}
