package com.iwankurnia.music.feature.sources.downloads

import android.app.ForegroundServiceStartNotAllowedException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.StatFs
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.sources.DownloadService
import com.iwankurnia.music.feature.sources.nas.NasPaths
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** One row of the downloads table, with what the screen needs from the song. */
data class DownloadItem(
    val songId: Long,
    val state: DlState,
    val bytes: Long,
    val total: Long,
    val error: String?,
    val localPath: String?,
    val title: String,
    val albumKey: String,
    val album: String,
    val artist: String,
    val size: Long,
    val artPath: String?,
    val sourceId: String,
    val mime: String,
)

/** An album (or a lone song) on the Downloaded screen. */
data class DownloadGroup(
    val key: String,
    val albumKey: String,
    val title: String,
    val artist: String,
    val artPath: String?,
    val state: DlState,
    val songIds: List<Long>,
    val doneCount: Int,
    val bytesDone: Long,
    val bytesTotal: Long,
    val sourceIds: Set<String>,
    val format: String?,
    val error: String?,
) {
    val songCount: Int get() = songIds.size
    val fraction: Float get() = if (bytesTotal > 0) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else 0f
}

/** A playlist kept on the phone (keep_downloaded = 1). */
data class KeptPlaylist(val id: Long, val name: String, val songCount: Int, val doneCount: Int, val bytes: Long)

/**
 * Copies of NAS songs kept on the phone, in app-specific storage (removed with the app). The table
 * is the record; an in-memory index of finished copies answers the player and
 * `Hooks.downloadedFile` without a query.
 */
object Downloads {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val byId = ConcurrentHashMap<Long, File>()
    private val byUri = ConcurrentHashMap<String, File>()

    /** Bumped on every change to the table; the Downloaded screen re-reads on it. */
    val ticks = MutableStateFlow(0L)

    /** Live bytes of the song transferring now (song id → bytes). */
    val progress = MutableStateFlow<Map<Long, Long>>(emptyMap())

    /** "Waiting for Wi-Fi" and the like, while queued songs can't start. */
    private val _waiting = MutableStateFlow<String?>(null)
    val waiting: StateFlow<String?> = _waiting

    /** Songs the user paused or cancelled while they were transferring: the service stops them. */
    internal val stopRequests: MutableSet<Long> = ConcurrentHashMap.newKeySet()

    private fun bump() { ticks.value = ticks.value + 1 }

    fun dir(context: Context): File =
        (context.getExternalFilesDir("downloads") ?: File(context.filesDir, "downloads")).also { it.mkdirs() }

    /** Loads the index; a transfer cut off by the app stopping goes back in the queue. */
    fun init(context: Context) {
        val db = Library.db
        db.execSQL("UPDATE downloads SET state = 'QUEUED' WHERE state = 'RUNNING'")
        db.rawQuery("SELECT d.song_id, d.local_path, s.uri FROM downloads d JOIN songs s ON s.id = d.song_id WHERE d.state = 'DONE'", null).use { c ->
            while (c.moveToNext()) {
                val path = c.getString(1) ?: continue
                val f = File(path)
                if (f.isFile) {
                    byId[c.getLong(0)] = f
                    byUri[c.getString(2)] = f
                }
            }
        }
        // Copies whose row went (the song left the library): nothing points at them any more.
        val known = db.rawQuery("SELECT song_id FROM downloads", null).use { c -> buildSet { while (c.moveToNext()) add(c.getLong(0)) } }
        dir(context).listFiles()?.forEach { f ->
            val id = f.name.substringBefore('.').toLongOrNull()
            if (id == null || id !in known) f.delete()
        }
    }

    fun fileFor(songId: Long): File? = byId[songId]?.takeIf { it.isFile }

    fun fileForUri(uri: String): File? = byUri[uri]?.takeIf { it.isFile }

    fun state(songId: Long): DlState? =
        Library.db.rawQuery("SELECT state FROM downloads WHERE song_id = ?", arrayOf(songId.toString())).use { c ->
            if (c.moveToFirst()) runCatching { DlState.valueOf(c.getString(0)) }.getOrNull() else null
        }

    /** Applies [event] to one row through the [DownloadMachine]. */
    @Synchronized
    fun apply(songId: Long, event: DlEvent, change: ContentValues.() -> Unit = {}): DlState? {
        val now = state(songId)
        val next = DownloadMachine.next(now, event)
        val db = Library.db
        if (next == null) {
            db.delete("downloads", "song_id = ?", arrayOf(songId.toString()))
        } else {
            val v = ContentValues().apply {
                put("state", next.name)
                put("updated_at", System.currentTimeMillis())
                if (next != DlState.FAILED) putNull("error")
                change()
            }
            if (now == null) {
                v.put("song_id", songId)
                db.insert("downloads", null, v)
            } else {
                db.update("downloads", v, "song_id = ?", arrayOf(songId.toString()))
            }
        }
        bump()
        return next
    }

    /** Queues the NAS songs among [songs] (others have nothing to download) and starts the service. */
    fun enqueue(context: Context, songs: List<Song>) {
        val app = context.applicationContext
        scope.launch {
            val nas = songs.filter { it.source == SourceKind.NAS && NasUri.isNas(it.uri) }
            // Same lock order as the service: this object's lock (the one [apply] takes) first, then
            // the database's write connection. Opening the transaction first deadlocked with a
            // service thread inside [apply] waiting for that connection.
            synchronized(this@Downloads) {
                Library.db.beginTransaction()
                try {
                    nas.forEach { s -> apply(s.id, DlEvent.ENQUEUE) { put("total", s.size) } }
                    Library.db.setTransactionSuccessful()
                } finally {
                    Library.db.endTransaction()
                }
            }
            if (nas.isNotEmpty()) kick(app)
        }
    }

    fun pause(ids: Collection<Long>) = scope.launch {
        ids.forEach { id ->
            stopRequests += id
            apply(id, DlEvent.PAUSE)
        }
    }

    fun resume(context: Context, ids: Collection<Long>) {
        val app = context.applicationContext
        scope.launch {
            ids.forEach { apply(it, DlEvent.RESUME) }
            kick(app)
        }
    }

    /** Cancels transfers and removes finished copies, files and rows alike. */
    fun remove(context: Context, ids: Collection<Long>) {
        val app = context.applicationContext
        scope.launch { removeNow(app, ids) }
    }

    fun removeNow(context: Context, ids: Collection<Long>) {
        if (ids.isEmpty()) return
        val dir = dir(context)
        ids.forEach { id ->
            stopRequests += id
            byId.remove(id)?.delete()
            byUri.entries.removeIf { it.value.name.startsWith("$id.") }
            dir.listFiles { f -> f.name.startsWith("$id.") }?.forEach { it.delete() }
            apply(id, DlEvent.REMOVE)
        }
        Library.changed()
    }

    /** Stops keeping a playlist on the phone and removes its songs' copies. */
    fun removePlaylist(context: Context, playlistId: Long) {
        val app = context.applicationContext
        scope.launch {
            Library.db.execSQL("UPDATE playlists SET keep_downloaded = 0 WHERE id = ?", arrayOf<Any>(playlistId))
            val ids = Library.db.rawQuery("SELECT song_id FROM playlist_songs WHERE playlist_id = ?", arrayOf(playlistId.toString())).use { c ->
                buildList { while (c.moveToNext()) add(c.getLong(0)) }
            }
            removeNow(app, ids)
        }
    }

    // ---- used by the service ----

    /** The next queued song: oldest request first, album order within it. */
    fun nextQueued(): Long? = Library.db.rawQuery(
        "SELECT d.song_id FROM downloads d JOIN songs s ON s.id = d.song_id WHERE d.state = 'QUEUED' " +
            "ORDER BY d.updated_at, s.album_key, s.disc, s.track LIMIT 1",
        null,
    ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }

    fun queuedCount(): Int =
        Library.db.rawQuery("SELECT COUNT(*) FROM downloads WHERE state IN ('QUEUED', 'RUNNING')", null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun finished(songId: Long, uri: String, file: File) {
        val state = apply(songId, DlEvent.COMPLETE) {
            put("local_path", file.absolutePath)
            put("bytes", file.length())
            put("total", file.length())
        }
        progress.value = progress.value - songId
        if (state != DlState.DONE) {
            // Removed while the last bytes came in.
            file.delete()
            return
        }
        byId[songId] = file
        byUri[uri] = file
        Library.changed()
    }

    fun setWaiting(text: String?) {
        _waiting.value = text
    }

    /** The file name of a song's copy: "<id>.<ext>". */
    fun fileName(songId: Long, song: Song): String {
        val ext = NasPaths.extension(song.fileName).ifBlank { NasPaths.extension(NasUri.parse(song.uri)?.second.orEmpty()) }.ifBlank { "audio" }
        return "$songId.$ext"
    }

    /**
     * Starts the service when something is queued. Android 12+ only lets an app start a foreground
     * service while it is in the foreground, so in the background the queue simply waits: it carries
     * on the next time Music is open (SourcesModule kicks again on every return to the foreground).
     */
    fun kick(context: Context) {
        if (!inForeground()) return
        if (queuedCount() == 0) return
        val i = Intent(context, DownloadService::class.java)
        try {
            context.startForegroundService(i)
        } catch (e: ForegroundServiceStartNotAllowedException) {
            // Went to the background in between: the queue waits for the next start.
        } catch (e: Exception) {
            // Nothing else to do here either; the rows stay queued.
        }
    }

    private fun inForeground(): Boolean =
        runCatching { ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) }.getOrDefault(false)

    // ---- read by the Downloaded screen ----

    fun items(): List<DownloadItem> = Library.db.rawQuery(
        """SELECT d.song_id, d.state, d.bytes, d.total, d.error, d.local_path, s.title, s.album_key, s.album,
                  COALESCE(NULLIF(s.album_artist, ''), s.artist), s.size, s.art_path, s.source_id, s.mime
           FROM downloads d JOIN songs s ON s.id = d.song_id
           ORDER BY s.album_key, s.disc, s.track""",
        null,
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(
                DownloadItem(
                    songId = c.getLong(0), state = runCatching { DlState.valueOf(c.getString(1)) }.getOrDefault(DlState.QUEUED),
                    bytes = c.getLong(2), total = c.getLong(3), error = c.getString(4), localPath = c.getString(5),
                    title = c.getString(6), albumKey = c.getString(7), album = c.getString(8), artist = c.getString(9) ?: "",
                    size = c.getLong(10), artPath = c.getString(11), sourceId = c.getString(12), mime = c.getString(13),
                ),
            )
        }
    }

    fun keptPlaylists(): List<KeptPlaylist> = Library.db.rawQuery(
        """SELECT p.id, p.name, COUNT(s.id), SUM(CASE WHEN d.state = 'DONE' THEN 1 ELSE 0 END), COALESCE(SUM(s.size), 0)
           FROM playlists p
           LEFT JOIN playlist_songs ps ON ps.playlist_id = p.id
           LEFT JOIN songs s ON s.id = ps.song_id AND s.source = 'NAS'
           LEFT JOIN downloads d ON d.song_id = s.id
           WHERE p.keep_downloaded = 1
           GROUP BY p.id ORDER BY p.name COLLATE NOCASE""",
        null,
    ).use { c -> buildList { while (c.moveToNext()) add(KeptPlaylist(c.getLong(0), c.getString(1), c.getInt(2), c.getInt(3), c.getLong(4))) } }

    /** Groups for the screen; [live] is the running song's byte count. */
    fun groups(items: List<DownloadItem>, live: Map<Long, Long>): List<DownloadGroup> =
        items.groupBy { it.albumKey.ifBlank { "song:${it.songId}" } }.map { (key, list) ->
            val first = list.first()
            val state = DownloadMachine.groupState(list.map { it.state })
            val total = list.sumOf { if (it.total > 0) it.total else it.size }
            val done = list.sumOf {
                when (it.state) {
                    DlState.DONE -> if (it.total > 0) it.total else it.size
                    DlState.RUNNING -> live[it.songId] ?: it.bytes
                    else -> it.bytes
                }
            }
            val formats = list.map { formatOf(it.mime, it.localPath ?: it.title) }.toSet()
            DownloadGroup(
                key = key,
                albumKey = first.albumKey,
                title = if (first.albumKey.isBlank()) first.title else first.album.ifBlank { first.title },
                artist = first.artist,
                artPath = list.firstNotNullOfOrNull { it.artPath },
                state = state,
                songIds = list.map { it.songId },
                doneCount = list.count { it.state == DlState.DONE },
                bytesDone = done,
                bytesTotal = total,
                sourceIds = list.map { it.sourceId }.toSet(),
                format = formats.singleOrNull()?.takeIf { it in LOSSLESS },
                error = list.firstNotNullOfOrNull { it.error.takeIf { _ -> it.state == DlState.FAILED } },
            )
        }

    private val LOSSLESS = setOf("FLAC", "ALAC", "WAV", "AIFF")

    /** "FLAC", "MP3"… from a mime type or a file name. */
    fun formatOf(mime: String, name: String): String {
        val m = mime.lowercase()
        return when {
            "flac" in m -> "FLAC"
            "mpeg" in m || "mp3" in m -> "MP3"
            "wav" in m -> "WAV"
            "aiff" in m -> "AIFF"
            "ogg" in m || "opus" in m -> "Ogg"
            "mp4" in m || "aac" in m || "m4a" in m -> if (name.endsWith(".alac", true)) "ALAC" else "AAC"
            else -> NasPaths.extension(name).uppercase()
        }
    }

    /** On-phone size of the finished copies, and the free space where they live. */
    fun storage(context: Context): Pair<Long, Long> {
        val used = Library.db.rawQuery("SELECT COALESCE(SUM(total), 0) FROM downloads WHERE state = 'DONE'", null).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }
        val free = runCatching { StatFs(dir(context).path).availableBytes }.getOrDefault(0L)
        return used to free
    }

    /** Everything the screen shows, live. */
    fun screenFlow(context: Context): Flow<DownloadsScreenState> {
        val app = context.applicationContext
        return combine(ticks, Library.ticks, progress, waiting, SettingsStore.flow(app)) { _, _, live, wait, s ->
            val items = items()
            DownloadsScreenState(
                groups = groups(items, live),
                playlists = keptPlaylists(),
                storage = storage(app),
                waiting = wait,
                wifiOnly = s.downloadsWifiOnly,
                keepSynced = s.keepPlaylistsSynced,
                loaded = true,
            )
        }.flowOn(Dispatchers.IO)
    }

    /**
     * "Keep playlists in sync": NAS songs of playlists kept on the phone that have no copy yet (and
     * didn't fail) go into the queue.
     */
    suspend fun syncPlaylists(context: Context) {
        if (!SettingsStore.get(context).keepPlaylistsSynced) return
        val missing = Library.db.rawQuery(
            """SELECT DISTINCT s.id FROM playlists p
               JOIN playlist_songs ps ON ps.playlist_id = p.id
               JOIN songs s ON s.id = ps.song_id
               LEFT JOIN downloads d ON d.song_id = s.id
               WHERE p.keep_downloaded = 1 AND s.source = 'NAS' AND s.hidden = 0 AND d.song_id IS NULL""",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
        if (missing.isNotEmpty()) enqueue(context, Library.songsByIds(missing))
    }

    /** Song ids under a share folder with their download state (for the per-folder buttons). */
    fun statesFor(songIds: Collection<Long>): Map<Long, DlState> {
        if (songIds.isEmpty()) return emptyMap()
        return songIds.chunked(500).flatMap { chunk ->
            Library.db.rawQuery("SELECT song_id, state FROM downloads WHERE song_id IN (${chunk.joinToString(",")})", null).use { c ->
                buildList { while (c.moveToNext()) runCatching { DlState.valueOf(c.getString(1)) }.getOrNull()?.let { add(c.getLong(0) to it) } }
            }
        }.toMap()
    }
}

data class DownloadsScreenState(
    val groups: List<DownloadGroup> = emptyList(),
    val playlists: List<KeptPlaylist> = emptyList(),
    val storage: Pair<Long, Long> = 0L to 0L,
    val waiting: String? = null,
    val wifiOnly: Boolean = true,
    val keepSynced: Boolean = true,
    val loaded: Boolean = false,
)
