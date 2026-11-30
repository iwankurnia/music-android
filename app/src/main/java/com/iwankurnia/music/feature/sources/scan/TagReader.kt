package com.iwankurnia.music.feature.sources.scan

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import com.iwankurnia.music.feature.sources.nas.RandomReader
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Tags read from a file; blanks mean "not in the tags". */
data class Tags(
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val genre: String = "",
    val year: Int = 0,
    val track: Int = 0,
    val disc: Int = 0,
    val durationMs: Long = 0,
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val bitsPerSample: Int = 0,
    val mime: String = "",
    val hasPicture: Boolean = false,
)

/**
 * Reads tags over the network without fetching the whole file: MediaMetadataRetriever pulls only
 * the bytes it needs through a [MediaDataSource] backed by a positioned [RandomReader].
 */
object TagReader {
    private class ReaderSource(private val reader: RandomReader) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= reader.length) return -1
            if (size == 0) return 0
            return reader.read(position, buffer, offset, size)
        }

        override fun getSize(): Long = reader.length
        override fun close() {}
    }

    /** Reads the tags; [wantPicture] also returns the embedded picture's bytes. */
    fun read(reader: RandomReader, wantPicture: Boolean): Pair<Tags, ByteArray?> {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ReaderSource(reader))
            fun k(key: Int) = runCatching { mmr.extractMetadata(key) }.getOrNull()?.trim().orEmpty()
            val picture = if (wantPicture) runCatching { mmr.embeddedPicture }.getOrNull() else null
            val tags = Tags(
                title = k(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = k(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = k(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = k(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                genre = ScanRules.genre(k(MediaMetadataRetriever.METADATA_KEY_GENRE)),
                year = ScanRules.year(k(MediaMetadataRetriever.METADATA_KEY_YEAR)).takeIf { it > 0 }
                    ?: ScanRules.year(k(MediaMetadataRetriever.METADATA_KEY_DATE)),
                track = ScanRules.number(k(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)),
                disc = ScanRules.number(k(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)),
                durationMs = k(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull() ?: 0,
                bitrate = k(MediaMetadataRetriever.METADATA_KEY_BITRATE).toIntOrNull() ?: 0,
                sampleRate = k(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE).toIntOrNull() ?: 0,
                bitsPerSample = k(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE).toIntOrNull() ?: 0,
                mime = k(MediaMetadataRetriever.METADATA_KEY_MIMETYPE),
                hasPicture = picture != null || k(MediaMetadataRetriever.METADATA_KEY_HAS_IMAGE) == "yes",
            )
            return tags to picture
        } finally {
            runCatching { mmr.release() }
        }
    }

    /**
     * Where an album's cached art lives: filesDir/art/<sha-1 hex of albumKey>.jpg, the library
     * track's convention, so phone and NAS songs of one album share it.
     */
    fun artFile(artDir: File, albumKey: String): File = File(artDir, sha1(albumKey) + ".jpg")

    /** Saves [bytes] (any image format) as a JPEG no bigger than [MAX_ART] px. True when it worked. */
    fun saveArt(bytes: ByteArray, target: File): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_ART) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return false
        val longest = maxOf(decoded.width, decoded.height)
        val bmp = if (longest <= MAX_ART) decoded else Bitmap.createScaledBitmap(
            decoded, decoded.width * MAX_ART / longest, decoded.height * MAX_ART / longest, true,
        ).also { if (it !== decoded) decoded.recycle() }
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bmp.recycle()
        tmp.renameTo(target)
    }.getOrDefault(false)

    const val MAX_ART = 600

    fun sha1(s: String): String = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    fun md5(s: String): String = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
