package com.iwankurnia.music.feature.collections.tags

import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.provider.MediaStore
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.feature.collections.art.ArtCache
import com.iwankurnia.music.feature.collections.smart.AudioFormat
import java.io.File
import java.util.logging.Level
import java.util.logging.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.audio.exceptions.CannotReadException
import org.jaudiotagger.audio.exceptions.CannotWriteException
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.TagOptionSingleton
import org.jaudiotagger.tag.images.AndroidArtwork

/** What to change in one file. null = leave it, "" = clear it. */
data class TagEdit(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val year: String? = null,
    val track: String? = null,
    val disc: String? = null,
    val discTotal: String? = null,
    val lyrics: String? = null,
    /** A JPEG to embed as the front cover. */
    val art: ByteArray? = null,
) {
    val isEmpty: Boolean
        get() = listOf(title, artist, album, albumArtist, genre, year, track, disc, discTotal, lyrics).all { it == null } && art == null
}

/** How Music may write a song's file. */
sealed interface Access {
    /** A file Music may write itself. */
    data class Direct(val file: File) : Access
    /** A MediaStore item: writable after the person allows it (or already allowed). */
    data class Store(val uri: Uri, val granted: Boolean) : Access
    /** A file on a network share, written back through the sources track. */
    data object Nas : Access
    data class Refused(val reason: String) : Access
}

/** Tag reading and writing with jaudiotagger, on copies in the cache so a failed write never harms a file. */
object TagIo {
    init {
        TagOptionSingleton.getInstance().isAndroid = true
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
    }

    /** "1 of 2", "1/2" or "1" → ("1", "2" or null); blank → ("", null). */
    fun parseDisc(text: String): Pair<String, String?> {
        val t = text.trim()
        if (t.isEmpty()) return "" to null
        val parts = t.split(Regex("\\s*(?:of|/)\\s*", RegexOption.IGNORE_CASE)).filter { it.isNotBlank() }
        val n = parts.getOrNull(0)?.trim()?.toIntOrNull()?.toString() ?: return t to null
        val total = parts.getOrNull(1)?.trim()?.toIntOrNull()?.toString()
        return n to total
    }

    fun formatDisc(disc: Int, total: Int?): String = when {
        disc <= 0 -> ""
        total != null && total > 0 -> "$disc of $total"
        else -> disc.toString()
    }

    /** The file extension jaudiotagger needs to pick its reader. */
    fun extension(song: Song): String {
        val fromName = song.fileName.substringAfterLast('.', "").lowercase()
        if (fromName.isNotEmpty() && fromName.length <= 5) return fromName
        return when (AudioFormat.of(song.mime)) {
            AudioFormat.FLAC -> "flac"
            AudioFormat.MP3 -> "mp3"
            AudioFormat.AAC -> "m4a"
            AudioFormat.OGG -> "ogg"
            AudioFormat.OPUS -> "opus"
            AudioFormat.WAV -> "wav"
            AudioFormat.AIFF -> "aif"
            AudioFormat.WMA -> "wma"
            AudioFormat.DSD -> "dsf"
            AudioFormat.APE -> "ape"
            null -> "mp3"
        }
    }

    fun access(context: Context, song: Song): Access {
        val uri = song.uri
        if (NasUri.isNas(uri)) return Access.Nas
        if (uri.startsWith("file://")) {
            val f = File(Uri.parse(uri).path ?: return Access.Refused("The file's path is unreadable"))
            if (!f.exists()) return Access.Refused("The file is gone")
            if (f.canWrite()) return Access.Direct(f)
            val store = storeUriForPath(context, f.absolutePath) ?: return Access.Refused("Android does not let Music change this file")
            return Access.Store(store, granted(context, store))
        }
        if (uri.startsWith("content://")) {
            val u = Uri.parse(uri)
            return Access.Store(u, granted(context, u))
        }
        return Access.Refused("Music cannot write to this kind of address")
    }

    private fun granted(context: Context, uri: Uri): Boolean =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(), android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun storeUriForPath(context: Context, path: String): Uri? {
        val base = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        return context.contentResolver.query(base, arrayOf(MediaStore.Audio.Media._ID), "${MediaStore.Audio.Media.DATA} = ?", arrayOf(path), null)?.use { c ->
            if (c.moveToFirst()) ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), c.getLong(0)) else null
        }
    }

    /** Copies the song into the cache under its own extension; the caller deletes it. */
    suspend fun copyToTemp(context: Context, song: Song): File = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "tag-edit").apply { mkdirs() }
        val tmp = File(dir, "song-${song.id}-${System.nanoTime()}.${extension(song)}")
        val input = when {
            NasUri.isNas(song.uri) -> Hooks.openNas(context, song.uri)
            song.uri.startsWith("file://") -> File(Uri.parse(song.uri).path!!).inputStream()
            else -> context.contentResolver.openInputStream(Uri.parse(song.uri)) ?: error("The file could not be opened")
        }
        input.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        tmp
    }

    /** Lyrics stored in the file's tags, or null. */
    fun readLyrics(file: File): String? = runCatching {
        AudioFileIO.read(file).tag?.getFirst(FieldKey.LYRICS)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /** Disc total stored in the file's tags, or null. */
    fun readDiscTotal(file: File): Int? = runCatching {
        AudioFileIO.read(file).tag?.getFirst(FieldKey.DISC_TOTAL)?.trim()?.toIntOrNull()
    }.getOrNull()

    /** Writes [edit] into [file] (a cache copy). Throws [TagWriteError] with a readable reason. */
    fun apply(file: File, edit: TagEdit) {
        try {
            val af = AudioFileIO.read(file)
            val tag = af.tagOrCreateAndSetDefault
            fun set(key: FieldKey, v: String?) {
                if (v == null) return
                if (v.isBlank()) runCatching { tag.deleteField(key) } else tag.setField(key, v.trim())
            }
            set(FieldKey.TITLE, edit.title)
            set(FieldKey.ARTIST, edit.artist)
            set(FieldKey.ALBUM, edit.album)
            set(FieldKey.ALBUM_ARTIST, edit.albumArtist)
            set(FieldKey.GENRE, edit.genre)
            set(FieldKey.YEAR, edit.year)
            set(FieldKey.TRACK, edit.track)
            set(FieldKey.DISC_NO, edit.disc)
            set(FieldKey.DISC_TOTAL, edit.discTotal)
            set(FieldKey.LYRICS, edit.lyrics)
            edit.art?.let { jpeg ->
                val (w, h) = ArtCache.size(jpeg)
                runCatching { tag.deleteArtworkField() }
                tag.setField(AndroidArtwork().apply {
                    binaryData = jpeg; mimeType = "image/jpeg"; pictureType = 3; description = ""
                    width = w; height = h
                })
            }
            af.commit()
        } catch (e: CannotReadException) {
            throw TagWriteError("Music can't write tags into .${file.extension} files")
        } catch (e: CannotWriteException) {
            throw TagWriteError("The tags could not be written: ${e.message ?: "unknown error"}")
        } catch (e: TagWriteError) {
            throw e
        } catch (e: Exception) {
            throw TagWriteError("The tags could not be written: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    /** Puts the tagged copy back where the song lives. */
    suspend fun writeBack(context: Context, song: Song, access: Access, tagged: File) = withContext(Dispatchers.IO) {
        when (access) {
            is Access.Direct -> tagged.inputStream().use { i -> access.file.outputStream().use { i.copyTo(it) } }
            is Access.Store -> {
                val out = context.contentResolver.openOutputStream(access.uri, "wt") ?: throw TagWriteError("Android refused to open the file for writing")
                out.use { o -> tagged.inputStream().use { it.copyTo(o) } }
            }
            Access.Nas -> Hooks.writeNas(context, song.uri, tagged)
            is Access.Refused -> throw TagWriteError(access.reason)
        }
    }
}

class TagWriteError(message: String) : Exception(message)
