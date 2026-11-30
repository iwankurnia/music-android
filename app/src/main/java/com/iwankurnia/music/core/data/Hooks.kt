package com.iwankurnia.music.core.data

import android.content.Context
import com.iwankurnia.music.core.model.Song
import java.io.File
import java.io.InputStream

/**
 * Cross-track calls into the sources track (network shares and downloads). The sources track
 * sets them in SourcesModule.install; until then they do nothing / answer "no".
 */
object Hooks {
    /** Queue songs (NAS ones) for download to the phone. */
    @Volatile var downloadSongs: (Context, List<Song>) -> Unit = { _, _ -> }

    /** Remove downloaded copies. */
    @Volatile var removeDownloads: (Context, List<Long>) -> Unit = { _, _ -> }

    /** The downloaded copy of a song, or null. */
    @Volatile var downloadedFile: (songId: Long) -> File? = { null }

    /**
     * Opens a `nas://` uri for reading (lyrics `.lrc` files, tag reading, art). Caller closes it.
     * Throws when the share is unreachable.
     */
    @Volatile var openNas: suspend (Context, String) -> InputStream = { _, uri -> throw IllegalStateException("No network shares: $uri") }

    /** Writes [file] back over a `nas://` uri (the tag editor saving to the share). */
    @Volatile var writeNas: suspend (Context, String, File) -> Unit = { _, uri, _ -> throw IllegalStateException("No network shares: $uri") }

    /** Display name of a Files location id ("Home NAS"), or null when unknown. */
    @Volatile var nasName: (String) -> String? = { null }

    /**
     * The network shares Files shares with Music, for Welcome's sources step and Settings' summary
     * (empty when Files is missing, too old or switched off). Asks Files afresh. A share is in the
     * library when its id is in `AppSettings.nasLocations`; new shares are added there by default.
     */
    @Volatile var nasShares: suspend (Context) -> List<NasShareInfo> = { emptyList() }
}

/** A network share as other screens list it: "Home NAS", "SMB · /Music", 612 songs. */
data class NasShareInfo(
    val id: String,
    val name: String,
    /** Protocol and folder: "SMB · /media/Music". */
    val summary: String,
    val songCount: Int,
    val included: Boolean,
)
