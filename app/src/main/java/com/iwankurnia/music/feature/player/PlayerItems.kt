package com.iwankurnia.music.feature.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.model.Station
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Songs and stations as Media3 items. Media ids: `song:<id>`, `station:<id>`, and for browsing
 * `album:<albumKey>`, `playlist:<id>`. A song item carries the whole [Song] in its metadata
 * extras, so the service and the controller never need a database lookup to know what plays.
 */
object PlayerItems {
    const val SONG = "song:"
    const val STATION = "station:"
    const val ALBUM = "album:"
    const val PLAYLIST = "playlist:"

    /** Queue flags in the metadata extras: added by the user (Play next / Add to queue) or by Keep playing. */
    const val FLAG_KEY = "music.flag"
    const val FLAG_NONE = 0
    const val FLAG_ADDED = 1
    const val FLAG_AUTO = 2

    private const val K_STATION = "music.station"
    private val json = Json { ignoreUnknownKeys = true }

    /** Set once at start-up: art goes to the system UI, Bluetooth and Auto as a content uri they can open. */
    @Volatile var appContext: android.content.Context? = null

    /**
     * The art of a song for other apps: System UI (notification, lock screen) cannot open our private
     * files, so cached art is served by the extras track's ArtProvider; web art stays as it is.
     */
    fun artworkUri(artPath: String?): Uri? {
        if (artPath.isNullOrBlank()) return null
        if (artPath.startsWith("http")) return Uri.parse(artPath)
        val ctx = appContext ?: return Uri.fromFile(File(artPath))
        return com.iwankurnia.music.feature.extras.ArtProvider.uriFor(ctx, artPath) ?: Uri.fromFile(File(artPath))
    }

    fun songId(mediaId: String): Long? = if (mediaId.startsWith(SONG)) mediaId.removePrefix(SONG).toLongOrNull() else null
    fun stationId(mediaId: String): Long? = if (mediaId.startsWith(STATION)) mediaId.removePrefix(STATION).toLongOrNull() else null

    fun song(s: Song, flag: Int = FLAG_NONE): MediaItem {
        val extras = songBundle(s).apply { putInt(FLAG_KEY, flag) }
        val meta = MediaMetadata.Builder()
            .setTitle(s.title)
            .setArtist(s.artist.ifBlank { null })
            .setAlbumTitle(s.album.ifBlank { null })
            .setAlbumArtist(s.albumArtist.ifBlank { null })
            .setGenre(s.genre.ifBlank { null })
            .setTrackNumber(s.track.takeIf { it > 0 })
            .setDiscNumber(s.disc.takeIf { it > 0 })
            .setReleaseYear(s.year.takeIf { it > 0 })
            .setDurationMs(s.durationMs.takeIf { it > 0 })
            .setArtworkUri(artworkUri(s.artPath))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()
        val uri = Uri.parse(s.uri)
        return MediaItem.Builder()
            .setMediaId(SONG + s.id)
            .setUri(uri)
            .setMediaMetadata(meta)
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .build()
    }

    /** The same song item with another queue flag. */
    fun withFlag(item: MediaItem, flag: Int): MediaItem {
        val extras = Bundle(item.mediaMetadata.extras ?: Bundle()).apply { putInt(FLAG_KEY, flag) }
        return item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setExtras(extras).build()).build()
    }

    fun flagOf(item: MediaItem): Int = item.mediaMetadata.extras?.getInt(FLAG_KEY, FLAG_NONE) ?: FLAG_NONE

    /**
     * A station as the controller sends it: [Station] in the request extras; the service resolves
     * `.pls`/`.m3u` addresses to the real stream and sets the uri ([station]).
     */
    fun stationRequest(st: Station): MediaItem =
        MediaItem.Builder()
            .setMediaId(STATION + st.id)
            .setMediaMetadata(stationMeta(st, null))
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setMediaUri(Uri.parse(st.url))
                    .setExtras(Bundle().apply { putString(K_STATION, json.encodeToString(Station.serializer(), st)) })
                    .build(),
            )
            .build()

    /** A playable station item on [streamUrl], with [streamTitle] (ICY "now playing") as its artist line. */
    fun station(st: Station, streamUrl: String, streamTitle: String? = null, hls: Boolean = PlaylistFiles.isHlsUrl(streamUrl)): MediaItem =
        MediaItem.Builder()
            .setMediaId(STATION + st.id)
            .setUri(streamUrl)
            .apply { if (hls) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setMediaMetadata(stationMeta(st, streamTitle))
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setMediaUri(Uri.parse(st.url))
                    .setExtras(Bundle().apply { putString(K_STATION, json.encodeToString(Station.serializer(), st)) })
                    .build(),
            )
            .build()

    private fun stationMeta(st: Station, streamTitle: String?): MediaMetadata =
        MediaMetadata.Builder()
            .setTitle(st.name)
            .setDisplayTitle(st.name)
            .setArtist(streamTitle?.ifBlank { null })
            .setStation(st.name)
            .setArtworkUri(st.favicon.takeIf { it.startsWith("http") }?.let(Uri::parse))
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
            .setExtras(Bundle().apply { putString(K_STATION, json.encodeToString(Station.serializer(), st)) })
            .build()

    fun stationOf(item: MediaItem): Station? {
        val s = item.mediaMetadata.extras?.getString(K_STATION) ?: item.requestMetadata.extras?.getString(K_STATION) ?: return null
        return runCatching { json.decodeFromString(Station.serializer(), s) }.getOrNull()
    }

    /** The song in [item], rebuilt from its extras; falls back to the plain metadata. */
    fun songOf(item: MediaItem): Song? {
        val id = songId(item.mediaId) ?: return null
        val e = item.mediaMetadata.extras
        val m = item.mediaMetadata
        if (e != null && e.containsKey("s.uri")) return songFromBundle(id, e)
        return Song(
            id = id, uri = item.requestMetadata.mediaUri?.toString() ?: item.localConfiguration?.uri?.toString() ?: "",
            source = SourceKind.PHONE, sourceId = "", folder = "", fileName = "",
            title = m.title?.toString() ?: "", artist = m.artist?.toString() ?: "", album = m.albumTitle?.toString() ?: "",
            albumArtist = m.albumArtist?.toString() ?: "", albumKey = "", genre = m.genre?.toString() ?: "",
            year = m.releaseYear ?: 0, track = m.trackNumber ?: 0, disc = m.discNumber ?: 0, durationMs = m.durationMs ?: 0,
            mime = "", bitrate = 0, sampleRate = 0, bitsPerSample = 0, size = 0, modified = 0, addedAt = 0,
            artPath = m.artworkUri?.let { if (it.scheme == "file") it.path else it.toString() }, lrcPath = null,
            replayGainTrack = null, replayGainAlbum = null,
        )
    }

    private fun songBundle(s: Song) = Bundle().apply {
        putString("s.uri", s.uri); putString("s.source", s.source.name); putString("s.sourceId", s.sourceId)
        putString("s.folder", s.folder); putString("s.fileName", s.fileName); putString("s.title", s.title)
        putString("s.artist", s.artist); putString("s.album", s.album); putString("s.albumArtist", s.albumArtist)
        putString("s.albumKey", s.albumKey); putString("s.genre", s.genre); putInt("s.year", s.year)
        putInt("s.track", s.track); putInt("s.disc", s.disc); putLong("s.duration", s.durationMs)
        putString("s.mime", s.mime); putInt("s.bitrate", s.bitrate); putInt("s.rate", s.sampleRate)
        putInt("s.bits", s.bitsPerSample); putLong("s.size", s.size); putLong("s.modified", s.modified)
        putLong("s.added", s.addedAt); putString("s.art", s.artPath); putString("s.lrc", s.lrcPath)
        s.replayGainTrack?.let { putFloat("s.rgt", it) }; s.replayGainAlbum?.let { putFloat("s.rga", it) }
    }

    private fun songFromBundle(id: Long, b: Bundle) = Song(
        id = id, uri = b.getString("s.uri") ?: "",
        source = runCatching { SourceKind.valueOf(b.getString("s.source") ?: "") }.getOrDefault(SourceKind.PHONE),
        sourceId = b.getString("s.sourceId") ?: "", folder = b.getString("s.folder") ?: "", fileName = b.getString("s.fileName") ?: "",
        title = b.getString("s.title") ?: "", artist = b.getString("s.artist") ?: "", album = b.getString("s.album") ?: "",
        albumArtist = b.getString("s.albumArtist") ?: "", albumKey = b.getString("s.albumKey") ?: "", genre = b.getString("s.genre") ?: "",
        year = b.getInt("s.year"), track = b.getInt("s.track"), disc = b.getInt("s.disc"), durationMs = b.getLong("s.duration"),
        mime = b.getString("s.mime") ?: "", bitrate = b.getInt("s.bitrate"), sampleRate = b.getInt("s.rate"),
        bitsPerSample = b.getInt("s.bits"), size = b.getLong("s.size"), modified = b.getLong("s.modified"), addedAt = b.getLong("s.added"),
        artPath = b.getString("s.art"), lrcPath = b.getString("s.lrc"),
        replayGainTrack = if (b.containsKey("s.rgt")) b.getFloat("s.rgt") else null,
        replayGainAlbum = if (b.containsKey("s.rga")) b.getFloat("s.rga") else null,
    )
}
