package com.iwankurnia.music.feature.player

import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.Station
import java.util.Locale
import kotlin.math.abs

/** Words for formats, loudness and the like (Now Playing badge, Song details). */
object PlayerFormat {
    private val LOSSLESS = setOf("FLAC", "WAV", "AIFF", "ALAC", "APE", "WV", "DSD")

    /** "FLAC", "MP3", "AAC", ... from the mime type, falling back to the file extension. */
    fun codec(mime: String, fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val m = mime.lowercase()
        return when {
            "flac" in m || ext == "flac" -> "FLAC"
            "mpeg" in m && "mp4" !in m || ext == "mp3" -> "MP3"
            "wav" in m || ext == "wav" -> "WAV"
            "aiff" in m || ext == "aif" || ext == "aiff" -> "AIFF"
            "opus" in m || ext == "opus" -> "OPUS"
            "ogg" in m || "vorbis" in m || ext == "ogg" || ext == "oga" -> "OGG"
            "alac" in m -> "ALAC"
            "ape" in m || ext == "ape" -> "APE"
            "wavpack" in m || ext == "wv" -> "WV"
            "dsf" in m || "dsd" in m || ext == "dsf" || ext == "dff" -> "DSD"
            "aac" in m || "mp4" in m || "m4a" in m || ext == "m4a" || ext == "aac" || ext == "mp4" -> "AAC"
            "wma" in m || ext == "wma" -> "WMA"
            ext.isNotEmpty() -> ext.uppercase()
            else -> "Audio"
        }
    }

    fun isLossless(song: Song): Boolean {
        val c = codec(song.mime, song.fileName)
        // An .m4a with a bit depth is Apple Lossless rather than AAC.
        return c in LOSSLESS || (c == "AAC" && song.bitsPerSample > 0 && kbps(song.bitrate) > 500)
    }

    private fun kbps(v: Int): Int = if (v < 10_000) v else v / 1000

    /** "48 kHz", "44.1 kHz". */
    fun sampleRate(hz: Int): String {
        val k = hz / 1000.0
        return if (abs(k - k.toLong()) < 0.05) "${k.toLong()} kHz" else String.format(Locale.UK, "%.1f kHz", k)
    }

    /** "320 kbps". Bits per second (MediaStore) or, for small values, already kbps. */
    fun bitrate(bps: Int): String = String.format(Locale.UK, "%,d kbps", if (bps < 10_000) bps else (bps + 500) / 1000)

    /**
     * The badge under the seek bar: "FLAC · 24-bit · 48 kHz" for lossless, "MP3 · 320 kbps" for
     * lossy, as much as is known.
     */
    fun badge(song: Song): String {
        val codec = if (isLossless(song) && codec(song.mime, song.fileName) == "AAC") "ALAC" else codec(song.mime, song.fileName)
        val parts = mutableListOf(codec)
        if (isLossless(song)) {
            if (song.bitsPerSample > 0) parts += "${song.bitsPerSample}-bit"
            if (song.sampleRate > 0) parts += sampleRate(song.sampleRate)
        } else {
            if (song.bitrate > 0) parts += bitrate(song.bitrate) else if (song.sampleRate > 0) parts += sampleRate(song.sampleRate)
        }
        return parts.joinToString(" · ")
    }

    /** "AAC · 128 kbps" for a station; codec alone when the bit rate is unknown. */
    fun stationBadge(station: Station): String {
        val codec = station.codec.trim().uppercase().ifBlank { "Stream" }
        return if (station.bitrate > 0) "$codec · ${station.bitrate} kbps" else codec
    }

    /** "FLAC · 24-bit · 48 kHz" (details sheet, with the lossy bit rate left to its own row). */
    fun detailsFormat(song: Song): String {
        val parts = mutableListOf(codec(song.mime, song.fileName))
        if (song.bitsPerSample > 0) parts += "${song.bitsPerSample}-bit"
        if (song.sampleRate > 0) parts += sampleRate(song.sampleRate)
        return parts.joinToString(" · ")
    }

    /** "ReplayGain −7.2 dB (album)", or a note when the file has none. */
    fun loudness(song: Song): String {
        val album = song.replayGainAlbum
        val track = song.replayGainTrack
        return when {
            album != null -> "ReplayGain ${db(album)} (album)" + (track?.let { ", ${db(it)} (track)" } ?: "")
            track != null -> "ReplayGain ${db(track)} (track)"
            else -> "No ReplayGain tags"
        }
    }

    /** "−7.2 dB", "+1.5 dB". */
    fun db(v: Float): String {
        val sign = if (v < 0) "−" else if (v > 0) "+" else ""
        return sign + String.format(Locale.UK, "%.1f dB", abs(v))
    }

    /** "1:55 of 5:10". */
    fun progress(positionMs: Long, durationMs: Long): String =
        "${com.iwankurnia.music.core.ui.formatDuration(positionMs)} of ${com.iwankurnia.music.core.ui.formatDuration(durationMs)}"

    /** "Live for 42 min", "Live for 1 h 5 min". */
    fun liveFor(ms: Long): String {
        val min = (ms / 60_000).coerceAtLeast(0)
        return when {
            min < 1 -> "Live"
            min < 60 -> "Live for $min min"
            else -> "Live for ${min / 60} h ${min % 60} min"
        }
    }
}
