package com.iwankurnia.music.feature.library

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey

/**
 * Lyrics text for Search's Lyrics filter, read only when that filter is on: the `.lrc` beside a
 * song (local or on a share), else lyrics embedded in the file's tags. Kept in memory for the
 * process; a song is read again when its file changes.
 */
object LyricsIndex {
    private class Entry(val modified: Long, val lines: List<String>)

    private val cache = ConcurrentHashMap<Long, Entry>()
    private val mutex = Mutex()

    /** (read, total) while songs are being read for the first time. */
    val progress = MutableStateFlow(0 to 0)

    /** Lyric lines of every song in [songs] that has any, reading what is not cached yet. */
    suspend fun linesFor(context: Context, songs: List<Song>): Map<Long, List<String>> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val todo = songs.filter { s -> cache[s.id]?.modified != s.modified }
            if (todo.isNotEmpty()) {
                val paths = localPaths(context)
                progress.value = 0 to todo.size
                todo.forEachIndexed { i, s ->
                    currentCoroutineContext().ensureActive()
                    val lines = runCatching { read(context, s, paths[s.uri]) }.getOrNull().orEmpty()
                    cache[s.id] = Entry(s.modified, lines)
                    if (i % 10 == 0) progress.value = i to todo.size
                }
                progress.value = todo.size to todo.size
            }
            songs.mapNotNull { s -> cache[s.id]?.lines?.takeIf { it.isNotEmpty() }?.let { s.id to it } }.toMap()
        }
    }

    private suspend fun read(context: Context, s: Song, path: String?): List<String> {
        val lrc = s.lrcPath
        if (lrc != null) {
            val text = if (NasUri.isNas(lrc)) Hooks.openNas(context, lrc).use { it.readBytes().toString(Charsets.UTF_8) }
            else File(lrc).takeIf { it.canRead() }?.readText()
            if (!text.isNullOrBlank()) return LibraryRules.lyricLines(text)
        }
        val file = path?.let { File(it) }?.takeIf { it.canRead() } ?: return emptyList()
        val tag = AudioFileIO.read(file).tag ?: return emptyList()
        val text = runCatching { tag.getFirst(FieldKey.LYRICS) }.getOrNull().orEmpty()
        return if (text.isBlank()) emptyList() else LibraryRules.lyricLines(text)
    }

    /** content:// uri → file path, for every music file MediaStore knows. */
    private fun localPaths(context: Context): Map<String, String> = buildMap {
        LibraryScanner.volumes(context).forEach { v ->
            runCatching {
                val base = MediaStore.Audio.Media.getContentUri(v.volumeName)
                context.contentResolver.query(base, arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA), null, null, null)?.use { c ->
                    while (c.moveToNext()) c.getString(1)?.let { put(ContentUris.withAppendedId(base, c.getLong(0)).toString(), it) }
                }
            }
        }
    }
}
