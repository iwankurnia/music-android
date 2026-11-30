package com.iwankurnia.music.feature.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.ScanState
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.TagTextField
import org.jaudiotagger.tag.id3.AbstractID3v2Frame
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.id3.framebody.FrameBodyTXXX

/**
 * Songs on the phone, SD cards and USB drives, read from MediaStore (every external volume).
 * Unchanged files (same size and date) keep their row as it is; new and changed ones are read in
 * full: MediaStore's tags, sample rate and bit depth from MediaMetadataRetriever, ReplayGain,
 * album artist and disc from jaudiotagger when the file path is readable, embedded art (or a
 * cover.jpg beside the file) saved once per album, and a `.lrc` with the same base name.
 */
object LibraryScanner {

    /** A mounted storage volume as the library sees it. */
    data class LocalVolume(
        /** MediaStore's volume name: "external_primary", "1a2b-3c4d". */
        val volumeName: String,
        val kind: SourceKind,
        /** "" for the phone, the volume name for SD and USB (Song.sourceId). */
        val sourceId: String,
        /** "This phone", "SD card · SanDisk", "USB drive". */
        val label: String,
        val directory: File?,
    )

    init {
        // jaudiotagger logs every frame it reads through java.util.logging; keep it quiet.
        runCatching {
            Logger.getLogger("org.jaudiotagger").level = Level.OFF
            TagOptionSingleton.getInstance().isAndroid = true
        }
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Every mounted external volume, the phone first. */
    fun volumes(context: Context): List<LocalVolume> {
        val names = runCatching { MediaStore.getExternalVolumeNames(context) }.getOrDefault(emptySet())
        val storage = context.getSystemService(StorageManager::class.java)
        val svs = runCatching { storage.storageVolumes }.getOrDefault(emptyList())
        return names.map { name ->
            val sv = svs.firstOrNull { it.mediaStoreVolumeName == name }
            val primary = name == MediaStore.VOLUME_EXTERNAL_PRIMARY || sv?.isPrimary == true
            val desc = runCatching { sv?.getDescription(context) }.getOrNull().orEmpty().trim()
            val kind = when {
                primary -> SourceKind.PHONE
                desc.contains("usb", ignoreCase = true) -> SourceKind.USB
                else -> SourceKind.SD
            }
            val label = when (kind) {
                SourceKind.PHONE -> "This phone"
                SourceKind.SD -> {
                    val brand = desc.replace(Regex("(?i)\\s*SD\\s*card\\s*"), " ").trim()
                    if (brand.isEmpty()) "SD card" else "SD card · $brand"
                }
                else -> "USB drive"
            }
            LocalVolume(name, kind, if (primary) "" else name, label, runCatching { sv?.directory }.getOrNull())
        }.sortedWith(compareBy({ it.kind.ordinal }, { it.volumeName }))
    }

    /** Short name for a source in titles and chips: "Phone", "SD card", "USB drive". */
    fun shortName(kind: SourceKind): String = when (kind) {
        SourceKind.PHONE -> "Phone"
        SourceKind.SD -> "SD card"
        SourceKind.USB -> "USB drive"
        SourceKind.NAS -> "Network"
    }

    /** For Welcome's source list: how many songs a volume holds and its top folders ("Music, Download"). */
    data class Summary(val songs: Int, val topFolders: List<String>)

    fun summary(context: Context, v: LocalVolume): Summary {
        if (!hasPermission(context)) return Summary(0, emptyList())
        val paths = relativePaths(context, v)
        val tops = paths.map { LibraryRules.folderOf(it).substringBefore('/') }.filter { it.isNotEmpty() }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return Summary(paths.size, tops.take(3))
    }

    /** RELATIVE_PATH of every music file on [v] (cheap: one column). */
    fun relativePaths(context: Context, v: LocalVolume): List<String> = runCatching {
        context.contentResolver.query(
            MediaStore.Audio.Media.getContentUri(v.volumeName),
            arrayOf(MediaStore.Audio.Media.RELATIVE_PATH),
            // Counted like the scan with "Skip short files" on (the default), so Welcome's numbers match.
            "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ${LibraryRules.SHORT_FILE_MS}", null, null,
        )?.use { c -> buildList { while (c.moveToNext()) add(c.getString(0) ?: "") } } ?: emptyList()
    }.getOrDefault(emptyList())

    /** One MediaStore row, before the file itself is read. */
    private class Row(
        val id: Long, val title: String, val artist: String, val album: String, val albumArtist: String, val genre: String,
        val year: Int, val track: Int, val disc: Int, val durationMs: Long, val mime: String, val size: Long,
        val modifiedMs: Long, val addedMs: Long, val bitrate: Int, val relativePath: String, val displayName: String, val data: String?,
    )

    /** The volume's music rows; null when MediaStore gave no answer (no cursor). */
    private fun query(context: Context, v: LocalVolume): List<Row>? {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ARTIST, MediaStore.Audio.Media.GENRE,
            MediaStore.Audio.Media.YEAR, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DISC_NUMBER,
            MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_MODIFIED, MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.BITRATE,
            MediaStore.Audio.Media.RELATIVE_PATH, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.DATA,
        )
        return context.contentResolver.query(
            MediaStore.Audio.Media.getContentUri(v.volumeName), projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, null,
        )?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val track = c.getInt(7)
                    val name = c.getString(16) ?: ""
                    val artist = LibraryRules.clean(c.getString(2))
                    val albumArtist = LibraryRules.clean(c.getString(4))
                    val relativePath = c.getString(15) ?: ""
                    add(
                        Row(
                            id = c.getLong(0),
                            title = LibraryRules.clean(c.getString(1)).ifEmpty { LibraryRules.baseName(name) },
                            artist = artist,
                            album = LibraryRules.albumOrNone(LibraryRules.clean(c.getString(3)), artist, albumArtist, relativePath),
                            albumArtist = albumArtist,
                            genre = LibraryRules.clean(c.getString(5)),
                            year = c.getInt(6),
                            track = LibraryRules.trackOf(track),
                            disc = LibraryRules.discOf(c.getString(8), track),
                            durationMs = c.getLong(9),
                            mime = c.getString(10) ?: "",
                            size = c.getLong(11),
                            modifiedMs = c.getLong(12) * 1000,
                            addedMs = c.getLong(13) * 1000,
                            bitrate = c.getInt(14),
                            relativePath = relativePath,
                            displayName = name,
                            data = c.getString(17),
                        ),
                    )
                }
            }
        }
    }

    /** The cached art file for an album (it may not exist yet). The tag editor can write here too. */
    fun artFileFor(context: Context, albumKey: String): File = File(File(context.filesDir, "art"), LibraryRules.artFileName(albumKey))

    /**
     * Scans every mounted volume and writes the songs table; returns the songs found. Does nothing
     * (and removes nothing) without the Music and audio permission.
     */
    suspend fun scan(context: Context, progress: (ScanState) -> Unit): Int = withContext(Dispatchers.IO) {
        if (!hasPermission(context)) return@withContext 0
        val settings = SettingsStore.get(context)
        val vols = volumes(context)
        val perVolume = vols.map { v ->
            val off = LibraryRules.isSourceOff(settings.excludedFolders, v.kind, v.sourceId)
            Triple(v, off, if (off) null else runCatching { query(context, v) }.getOrNull())
        }
        val total = perVolume.sumOf { it.third?.size ?: 0 }
        File(context.filesDir, "art").mkdirs()
        val artDone = HashSet<String>()
        var done = 0
        var found = 0
        for ((v, off, rows) in perVolume) {
            if (off) {
                // Switched off on Welcome: its songs leave the library.
                Library.removeMissing(v.kind, v.sourceId, emptySet())
                Library.changed()
                continue
            }
            // MediaStore failed or gave no cursor: keep the volume's songs as they are (removing them
            // would take their plays, favourites and playlist places with them).
            if (rows == null) continue
            progress(ScanState(running = true, stage = v.label, found = found, done = done, total = total))
            val existing = existingSongs(v.kind, v.sourceId)
            val keep = HashSet<String>(rows.size * 2)
            val batch = ArrayList<Song>()
            for (r in rows) {
                currentCoroutineContext().ensureActive()
                done++
                val folder = LibraryRules.folderOf(r.relativePath)
                if (LibraryRules.isShort(r.durationMs, settings.skipShortFiles)) continue
                if (LibraryRules.isExcluded(settings.excludedFolders, v.kind, v.sourceId, folder)) continue
                val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(v.volumeName), r.id).toString()
                keep += uri
                found++
                val old = existing[uri]
                // Same file as before. A row whose folder-guessed album is now read as "none" (see
                // LibraryRules.albumOrNone) is read again so it leaves that album.
                val albumCleared = old != null && r.album.isEmpty() && old.album.isNotEmpty()
                if (old != null && old.modified == r.modifiedMs && old.size == r.size && !albumCleared) {
                    // Unchanged: only pick up a .lrc that appeared since.
                    if (old.lrcPath == null) lrcFor(r.data)?.let { batch += old.copy(lrcPath = it) }
                } else {
                    batch += runCatching { read(context, v, r, uri, folder, old, artDone) }.getOrElse { basic(v, r, uri, folder, old) }
                }
                if (batch.size >= 50) {
                    Library.upsertSongs(batch)
                    batch.clear()
                    Library.changed()
                }
                if (done % 10 == 0) progress(ScanState(running = true, stage = v.label, found = found, done = done, total = total))
            }
            if (batch.isNotEmpty()) Library.upsertSongs(batch)
            Library.removeMissing(v.kind, v.sourceId, keep)
            Library.changed()
        }
        removeExcludedLeftovers(settings.excludedFolders)
        shareAlbumArt()
        Library.changed()
        progress(ScanState(running = true, stage = "", found = found, done = total, total = total))
        found
    }

    /** Every song of one source, hidden ones included, by uri. */
    private fun existingSongs(source: SourceKind, sourceId: String): Map<String, Song> =
        Library.db.rawQuery(
            "SELECT ${Library.SONG_COLUMNS} FROM songs WHERE source = ? AND source_id = ?",
            arrayOf(source.name, sourceId),
        ).use { c -> buildMap { while (c.moveToNext()) Library.songFrom(c).let { put(it.uri, it) } } }

    /** Songs in folders left out while their volume was not mounted. */
    private fun removeExcludedLeftovers(excluded: Set<String>) {
        val rules = excluded.mapNotNull { LibraryRules.parseExclusion(it) }.filter { it.source != SourceKind.NAS }
        if (rules.isEmpty()) return
        val gone = Library.db.rawQuery("SELECT id, source, source_id, folder FROM songs WHERE source != 'NAS'", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val src = c.getString(1)
                    val sid = c.getString(2)
                    val folder = c.getString(3)
                    if (rules.any { it.source.name == src && it.sourceId == sid && LibraryRules.isWithin(folder, it.folder) }) add(c.getLong(0))
                }
            }
        }
        gone.chunked(500).forEach { ids -> Library.db.delete("songs", "id IN (${ids.joinToString(",")})", null) }
    }

    /** Songs of an album with no art of their own take the art another song of the album has. */
    private fun shareAlbumArt() {
        Library.db.execSQL(
            """UPDATE songs SET art_path = (SELECT MAX(s2.art_path) FROM songs s2 WHERE s2.album_key = songs.album_key)
               WHERE art_path IS NULL AND album_key != ''""",
        )
    }

    /** A song from MediaStore's columns alone (when reading the file fails). */
    private fun basic(v: LocalVolume, r: Row, uri: String, folder: String, old: Song?): Song {
        val key = LibraryRules.albumKey(r.albumArtist, r.artist, r.album)
        return Song(
            id = old?.id ?: 0, uri = uri, source = v.kind, sourceId = v.sourceId, folder = folder, fileName = r.displayName,
            title = r.title, artist = r.artist, album = r.album, albumArtist = r.albumArtist, albumKey = key, genre = r.genre,
            year = r.year, track = r.track, disc = r.disc, durationMs = r.durationMs, mime = r.mime, bitrate = r.bitrate,
            sampleRate = old?.sampleRate ?: 0, bitsPerSample = old?.bitsPerSample ?: 0, size = r.size, modified = r.modifiedMs,
            addedAt = r.addedMs, artPath = old?.artPath?.takeIf { File(it).exists() }, lrcPath = lrcFor(r.data),
            replayGainTrack = old?.replayGainTrack, replayGainAlbum = old?.replayGainAlbum,
        )
    }

    /** A new or changed song, read in full. */
    private fun read(context: Context, v: LocalVolume, r: Row, uri: String, folder: String, old: Song?, artDone: MutableSet<String>): Song {
        val file = r.data?.let { File(it) }?.takeIf { it.canRead() }

        // Tags MediaStore leaves out: album artist, disc, ReplayGain.
        var albumArtist = r.albumArtist
        var disc = r.disc
        var rgTrack: Float? = null
        var rgAlbum: Float? = null
        if (file != null) {
            runCatching { readTags(file) }.getOrNull()?.let { t ->
                if (albumArtist.isEmpty()) albumArtist = t.albumArtist
                if (disc == 0) disc = t.disc
                rgTrack = t.rgTrack
                rgAlbum = t.rgAlbum
            }
        }
        val key = LibraryRules.albumKey(albumArtist, r.artist, r.album)

        var bitrate = r.bitrate
        var sampleRate = 0
        var bits = 0
        var picture: ByteArray? = null
        val needArt = key.isNotEmpty() && key !in artDone
        runCatching {
            MediaMetadataRetriever().use { mmr ->
                mmr.setDataSource(context, Uri.parse(uri))
                if (bitrate <= 0) bitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 0
                sampleRate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: 0
                bits = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() ?: 0
                if (needArt) picture = mmr.embeddedPicture
            }
        }

        val artFile = if (key.isNotEmpty()) artFileFor(context, key) else null
        val artPath: String? = when {
            artFile == null -> null
            key in artDone -> artFile.absolutePath
            picture != null && saveArt(picture!!, artFile) -> { artDone += key; artFile.absolutePath }
            coverBeside(file)?.let { saveArt(it.readBytes(), artFile) } == true -> { artDone += key; artFile.absolutePath }
            artFile.exists() -> artFile.absolutePath
            // Art found online or set in the tag editor elsewhere stays.
            else -> old?.artPath?.takeIf { File(it).exists() }
        }

        return Song(
            id = old?.id ?: 0, uri = uri, source = v.kind, sourceId = v.sourceId, folder = folder, fileName = r.displayName,
            title = r.title, artist = r.artist, album = r.album, albumArtist = albumArtist, albumKey = key, genre = r.genre,
            year = r.year, track = r.track, disc = disc, durationMs = r.durationMs, mime = r.mime, bitrate = bitrate,
            sampleRate = sampleRate, bitsPerSample = bits, size = r.size, modified = r.modifiedMs, addedAt = r.addedMs,
            artPath = artPath, lrcPath = lrcFor(r.data), replayGainTrack = rgTrack, replayGainAlbum = rgAlbum,
        )
    }

    private class Tags(val albumArtist: String, val disc: Int, val rgTrack: Float?, val rgAlbum: Float?)

    private fun readTags(file: File): Tags? {
        val tag = AudioFileIO.read(file).tag ?: return null
        val pairs = mutableListOf<Pair<String, String>>()
        if (tag is AbstractID3v2Tag) {
            tag.getFields("TXXX").forEach { f ->
                val body = (f as? AbstractID3v2Frame)?.body as? FrameBodyTXXX ?: return@forEach
                pairs += (body.description ?: "") to (body.firstTextValue ?: "")
            }
        }
        val it = tag.fields
        while (it.hasNext()) {
            val f = it.next()
            if (f is AbstractID3v2Frame) continue
            if (f is TagTextField) pairs += (f.id ?: "") to (f.content ?: "")
        }
        val (t, a) = LibraryRules.replayGainOf(pairs)
        val albumArtist = runCatching { tag.getFirst(FieldKey.ALBUM_ARTIST) }.getOrNull().orEmpty().trim()
        val disc = LibraryRules.leadingInt(runCatching { tag.getFirst(FieldKey.DISC_NO) }.getOrNull()) ?: 0
        return Tags(albumArtist, disc, t, a)
    }

    /** The `.lrc` beside the file, when it exists and can be seen. */
    private fun lrcFor(path: String?): String? {
        val f = path?.let { File(it) } ?: return null
        val dir = f.parentFile ?: return null
        val base = LibraryRules.baseName(f.name)
        return listOf("$base.lrc", "$base.LRC").map { File(dir, it) }.firstOrNull { runCatching { it.isFile && it.canRead() }.getOrDefault(false) }?.absolutePath
    }

    private val coverNames = listOf("cover.jpg", "folder.jpg", "Cover.jpg", "Folder.jpg", "front.jpg", "cover.png", "folder.png", "AlbumArt.jpg")

    private fun coverBeside(file: File?): File? {
        val dir = file?.parentFile ?: return null
        return coverNames.map { File(dir, it) }.firstOrNull { runCatching { it.isFile && it.canRead() && it.length() in 1..20_000_000 }.getOrDefault(false) }
    }

    /** Decodes [bytes], fits it in 600 px and writes a JPEG to [out]. False when it is not a picture. */
    fun saveArt(bytes: ByteArray, out: File): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false
        val opts = BitmapFactory.Options().apply { inSampleSize = LibraryRules.sampleSize(bounds.outWidth, bounds.outHeight) }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return false
        val max = LibraryRules.ART_MAX_PX
        val scale = minOf(1f, max.toFloat() / maxOf(decoded.width, decoded.height))
        val bmp = if (scale < 1f) Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true) else decoded
        out.parentFile?.mkdirs()
        val tmp = File(out.parentFile, out.name + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (bmp !== decoded) bmp.recycle()
        decoded.recycle()
        tmp.renameTo(out) || run { out.delete(); tmp.renameTo(out) }
    }.getOrDefault(false)
}
