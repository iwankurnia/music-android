package com.iwankurnia.music.feature.collections

import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.collections.smart.SongFacts

/** A song with sensible defaults for rule tests. */
fun song(
    id: Long = 1,
    title: String = "Low Tide FM",
    artist: String = "Kite Radio",
    album: String = "Monsoon Static",
    albumArtist: String = "",
    genre: String = "Indie pop",
    year: Int = 2024,
    durationMs: Long = 310_000,
    mime: String = "audio/flac",
    bits: Int = 16,
    source: SourceKind = SourceKind.PHONE,
    sourceId: String = "",
    addedAt: Long = 0,
) = Song(
    id = id, uri = "content://media/$id", source = source, sourceId = sourceId, folder = "Music", fileName = "$title.flac",
    title = title, artist = artist, album = album, albumArtist = albumArtist, albumKey = "${artist.lowercase()}|${album.lowercase()}",
    genre = genre, year = year, track = 1, disc = 1, durationMs = durationMs, mime = mime, bitrate = 900, sampleRate = 44100,
    bitsPerSample = bits, size = 1000, modified = 0, addedAt = addedAt, artPath = null, lrcPath = null,
    replayGainTrack = null, replayGainAlbum = null,
)

fun facts(
    song: com.iwankurnia.music.core.model.Song = song(),
    plays: Int = 0,
    skips: Int = 0,
    lastPlayed: Long? = null,
    favourite: Boolean = false,
    downloaded: Boolean = false,
) = SongFacts(song, plays, skips, lastPlayed, favourite, downloaded)
