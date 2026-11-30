package com.iwankurnia.music.feature.collections.tags

import android.app.Application
import android.app.PendingIntent
import android.content.ContentValues
import android.media.MediaScannerConnection
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.AlbumKeys
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.collections.art.ArtCache
import com.iwankurnia.music.feature.collections.art.CoverLookup
import com.iwankurnia.music.feature.collections.art.CoverOption
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One editable text with what it was when the editor opened; [several] = the songs disagreed. */
class Field(initial: String, val several: Boolean = false) {
    val initial = initial
    var text by mutableStateOf(initial)

    /** The new value to write, or null when untouched (a "several" field left blank stays as it is). */
    val change: String?
        get() = when {
            text.trim() == initial.trim() -> null
            several && text.isBlank() -> null
            else -> text.trim()
        }
}

/**
 * The tag and art editor's state and saving. Album fields go to every song of the album, song
 * fields to the one song; files are tagged on cache copies and put back (directly, through
 * MediaStore after the person allows it, or onto the network share).
 */
class TagEditorVm(app: Application, private val songId: Long, private val albumKeyArg: String) : AndroidViewModel(app) {
    private val context get() = getApplication<Application>()

    var loading by mutableStateOf(true); private set
    var loadError by mutableStateOf<String?>(null); private set
    var song by mutableStateOf<Song?>(null); private set
    var albumSongs by mutableStateOf<List<Song>>(emptyList()); private set

    var album by mutableStateOf(Field("")); private set
    var albumArtist by mutableStateOf(Field("")); private set
    var year by mutableStateOf(Field("")); private set
    var genre by mutableStateOf(Field("")); private set
    var disc by mutableStateOf(Field("")); private set
    var title by mutableStateOf(Field("")); private set
    var artist by mutableStateOf(Field("")); private set
    var track by mutableStateOf(Field("")); private set
    var lyrics by mutableStateOf(Field("")); private set
    var lyricsLoading by mutableStateOf(false); private set

    // Art
    var artPath by mutableStateOf<String?>(null); private set
    var artSeed by mutableStateOf(""); private set
    var picked by mutableStateOf<ByteArray?>(null); private set
    var pickedPreview by mutableStateOf<String?>(null); private set
    var covers by mutableStateOf<List<CoverOption>?>(null); private set
    var chosenCover by mutableStateOf(-1); private set
    var finding by mutableStateOf(false); private set
    var artNote by mutableStateOf<String?>(null); private set
    var artOnline by mutableStateOf(true); private set

    // Saving
    var saving by mutableStateOf(false); private set
    var progress by mutableStateOf(""); private set
    var saveError by mutableStateOf<String?>(null); private set
    /** Set when saving finished: the album key the songs now have ("" when not an album). */
    var savedAlbumKey by mutableStateOf<String?>(null); private set
    /** MediaStore asks the person; the screen launches it and calls [consentDone]. */
    var consent by mutableStateOf<PendingIntent?>(null); private set
    private var consentAnswer: CompletableDeferred<Boolean>? = null

    /** A NAS song's copy made for reading lyrics, reused when saving. */
    private var songCopy: File? = null

    val isAlbumMode get() = songId == 0L
    val hasNas get() = albumSongs.any { NasUri.isNas(it.uri) } || song?.let { NasUri.isNas(it.uri) } == true

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        artOnline = SettingsStore.flow(context).first().artOnline
        val (one, group) = withContext(Dispatchers.IO) {
            if (songId != 0L) {
                val s = Library.song(songId)
                s to (if (s == null) emptyList() else if (s.albumKey.isNotBlank()) Library.albumSongs(s.albumKey).ifEmpty { listOf(s) } else listOf(s))
            } else {
                null to Library.albumSongs(albumKeyArg)
            }
        }
        if (group.isEmpty()) {
            loadError = if (songId != 0L) "This song is no longer in the library." else "This album is no longer in the library."
            loading = false
            return
        }
        song = one
        albumSongs = group
        fun agree(get: (Song) -> String): Field {
            val values = group.map(get).distinct()
            return if (values.size == 1) Field(values[0]) else Field("", several = true)
        }
        album = agree { it.album }
        albumArtist = agree { it.albumArtist }
        year = agree { if (it.year > 0) it.year.toString() else "" }
        genre = agree { it.genre }
        disc = agree { TagIo.formatDisc(it.disc, null) }
        artPath = group.firstNotNullOfOrNull { it.artPath }
        artSeed = group.first().albumKey.ifEmpty { group.first().album }
        one?.let { s ->
            title = Field(s.title)
            artist = Field(s.artist)
            track = Field(if (s.track > 0) s.track.toString() else "")
        }
        loading = false
        one?.let { readSongTags(it) }
    }

    /** Lyrics and the disc total live only in the file: read them from a copy. */
    private suspend fun readSongTags(s: Song) {
        lyricsLoading = true
        withContext(Dispatchers.IO) {
            runCatching {
                val copy = TagIo.copyToTemp(context, s)
                val l = TagIo.readLyrics(copy) ?: ""
                val total = TagIo.readDiscTotal(copy)
                withContext(Dispatchers.Main) {
                    lyrics = Field(l)
                    if (albumSongs.size == 1 || !disc.several) {
                        val d = TagIo.formatDisc(s.disc, total)
                        if (disc.text == disc.initial) disc = Field(d)
                    }
                }
                if (NasUri.isNas(s.uri)) songCopy = copy else copy.delete()
            }
        }
        lyricsLoading = false
    }

    // ---- art ----

    fun usePhonePicture(uri: Uri) {
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() }?.let { ArtCache.normalise(it) } }.getOrNull()
            }
            if (bytes == null) { artNote = "That picture could not be read."; return@launch }
            setPicked(bytes)
            chosenCover = -2
            artNote = null
        }
    }

    private suspend fun setPicked(bytes: ByteArray) {
        val f = File(context.cacheDir, "art-edit/picked-${System.nanoTime()}.jpg")
        withContext(Dispatchers.IO) { f.parentFile?.mkdirs(); f.writeBytes(bytes) }
        picked = bytes
        pickedPreview = f.absolutePath
    }

    fun findOnline() {
        if (finding) return
        val a = album.text.ifBlank { album.initial }.trim()
        val who = albumArtist.text.ifBlank { albumArtist.initial }.ifBlank { song?.artist ?: albumSongs.firstOrNull()?.artist ?: "" }.trim()
        if (a.isEmpty()) { artNote = "Give the album a name first: the search uses it."; return }
        finding = true
        artNote = null
        viewModelScope.launch {
            try {
                val found = CoverLookup.covers(a, who, context.cacheDir)
                covers = found
                if (found.isEmpty()) artNote = "MusicBrainz has no covers for $a."
            } catch (e: IOException) {
                artNote = "MusicBrainz could not be reached. Check the connection and try again."
            } catch (e: Exception) {
                artNote = "The search failed: ${e.message ?: "unknown error"}"
            } finally {
                finding = false
            }
        }
    }

    /** -1 = keep the current art. */
    fun chooseCover(index: Int) {
        if (index == -1) {
            chosenCover = -1; picked = null; pickedPreview = null; return
        }
        val c = covers?.getOrNull(index) ?: return
        chosenCover = index
        artNote = null
        viewModelScope.launch {
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    val f = File(context.cacheDir, "art-lookup/${c.release.id}-full.jpg")
                    if (!f.exists()) CoverLookup.download(c.image.fullUrl, f)
                    ArtCache.normalise(f.readBytes())
                }.getOrNull()
            }
            if (chosenCover != index) return@launch
            if (bytes == null) { artNote = "That cover could not be downloaded."; chosenCover = -1; return@launch }
            setPicked(bytes)
        }
    }

    // ---- saving ----

    fun consentDone(allowed: Boolean) {
        consent = null
        consentAnswer?.complete(allowed)
    }

    private fun edits(): Map<Long, TagEdit> {
        val (discNo, discTotal) = disc.change?.let { TagIo.parseDisc(it) } ?: (null to null)
        val albumEdit = TagEdit(
            album = album.change, albumArtist = albumArtist.change, year = year.change, genre = genre.change,
            disc = discNo, discTotal = if (disc.change != null) (discTotal ?: "") else null, art = picked,
        )
        val s = song
        val out = linkedMapOf<Long, TagEdit>()
        albumSongs.forEach { a -> if (!albumEdit.isEmpty) out[a.id] = albumEdit }
        if (s != null) {
            val base = out[s.id] ?: TagEdit()
            val e = base.copy(title = title.change, artist = artist.change, track = track.change, lyrics = lyrics.change)
            if (!e.isEmpty) out[s.id] = e
        }
        return out
    }

    val dirty: Boolean get() = edits().isNotEmpty()

    fun save() {
        if (saving) return
        val targets = edits()
        if (targets.isEmpty()) { savedAlbumKey = albumSongs.firstOrNull()?.albumKey ?: ""; return }
        saving = true
        saveError = null
        viewModelScope.launch {
            val failures = mutableListOf<Pair<Song, String>>()
            val written = mutableListOf<Pair<Song, TagEdit>>()
            val songs = albumSongs.associateBy { it.id } + listOfNotNull(song).associateBy { it.id }
            val plan = withContext(Dispatchers.IO) { targets.keys.mapNotNull { songs[it] }.map { it to TagIo.access(context, it) } }

            // One question from Android for every MediaStore song that needs it.
            val ask = plan.mapNotNull { (_, a) -> (a as? Access.Store)?.takeIf { !it.granted }?.uri }
            var allowed = true
            if (ask.isNotEmpty()) {
                val answer = CompletableDeferred<Boolean>()
                consentAnswer = answer
                consent = runCatching { MediaStore.createWriteRequest(context.contentResolver, ask) }.getOrNull()
                allowed = if (consent == null) false else answer.await()
            }

            val artFile = picked?.let { bytes -> withContext(Dispatchers.IO) { ArtCache.store(context, albumSongs.firstOrNull()?.albumKey ?: "song:$songId", bytes) } }
            plan.forEachIndexed { i, (s, access) ->
                progress = "Saving ${i + 1} of ${plan.size}…"
                val edit = targets.getValue(s.id)
                if (access is Access.Refused) { failures += s to access.reason; return@forEachIndexed }
                if (access is Access.Store && !access.granted && !allowed) { failures += s to "Android did not allow the change"; return@forEachIndexed }
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val copy = songCopy?.takeIf { s.id == songId && it.exists() } ?: TagIo.copyToTemp(context, s)
                        try {
                            TagIo.apply(copy, edit)
                            TagIo.writeBack(context, s, access, copy)
                        } finally {
                            copy.delete()
                            if (copy == songCopy) songCopy = null
                        }
                    }
                }
                result.onSuccess { written += s to edit }.onFailure { e -> failures += s to (e.message ?: "unknown error") }
            }

            val newKey = withContext(Dispatchers.IO) { updateRows(written, artFile) }
            withContext(Dispatchers.IO) { rescanMediaStore(written.map { it.first }) }
            saving = false
            progress = ""
            if (failures.isEmpty()) {
                savedAlbumKey = newKey
            } else {
                val names = failures.take(3).joinToString("; ") { (s, why) -> "${s.title}: $why" } + if (failures.size > 3) "; and ${failures.size - 3} more" else ""
                saveError = if (written.isEmpty()) "Nothing was saved. $names." else "Saved ${written.size} of ${plan.size} songs. Not saved: $names."
            }
        }
    }

    /** Brings the songs table in line with what was written; returns the album's key now. */
    private fun updateRows(written: List<Pair<Song, TagEdit>>, artFile: String?): String {
        var key = albumSongs.firstOrNull()?.albumKey ?: ""
        if (written.isEmpty()) return key
        val db = Library.db
        db.beginTransaction()
        try {
            written.forEach { (s, e) ->
                val newTitle = e.title ?: s.title
                val newArtist = e.artist ?: s.artist
                val newAlbum = e.album ?: s.album
                val newAlbumArtist = e.albumArtist ?: s.albumArtist
                val keyChanged = e.album != null || e.albumArtist != null || e.artist != null
                val newKey = if (keyChanged) AlbumKeys.of(newAlbumArtist, newArtist, newAlbum) else s.albumKey
                if (s.albumKey == albumSongs.firstOrNull()?.albumKey) key = newKey
                val v = ContentValues().apply {
                    put("title", newTitle.ifBlank { s.fileName.substringBeforeLast('.') })
                    put("artist", newArtist)
                    put("album", newAlbum)
                    put("album_artist", newAlbumArtist)
                    put("album_key", newKey)
                    put("genre", e.genre ?: s.genre)
                    put("year", e.year?.toIntOrNull() ?: if (e.year != null) 0 else s.year)
                    put("track", e.track?.toIntOrNull() ?: if (e.track != null) 0 else s.track)
                    put("disc", e.disc?.toIntOrNull() ?: if (e.disc != null) 0 else s.disc)
                    if (artFile != null && e.art != null) put("art_path", artFile)
                }
                db.update("songs", v, "id = ?", arrayOf(s.id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        Library.changed()
        return key
    }

    /** Tells MediaStore the phone files changed, so its own titles and albums follow. */
    @Suppress("DEPRECATION")
    private fun rescanMediaStore(songs: List<Song>) {
        val paths = songs.filter { it.source != SourceKind.NAS }.mapNotNull { s ->
            when {
                s.uri.startsWith("file://") -> Uri.parse(s.uri).path
                s.uri.startsWith("content://") -> runCatching {
                    context.contentResolver.query(Uri.parse(s.uri), arrayOf(MediaStore.Audio.Media.DATA), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull()
                else -> null
            }
        }
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
    }

    /** The share's name for the footer ("Home NAS"), or null. */
    fun shareName(): String? = albumSongs.firstOrNull { it.source == SourceKind.NAS }?.let { Hooks.nasName(it.sourceId) }

    override fun onCleared() {
        songCopy?.delete()
        consentAnswer?.complete(false)
    }
}
