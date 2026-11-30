package com.iwankurnia.music.feature.sources.scan

import android.content.Context
import com.iwankurnia.music.core.data.ExtraScanner
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.ScanState
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.sources.ShareScan
import com.iwankurnia.music.feature.sources.SourcesPrefs
import com.iwankurnia.music.feature.sources.downloads.Downloads
import com.iwankurnia.music.feature.sources.nas.CachedReader
import com.iwankurnia.music.feature.sources.nas.NasClient
import com.iwankurnia.music.feature.sources.nas.NasClients
import com.iwankurnia.music.feature.sources.nas.NasEntry
import com.iwankurnia.music.feature.sources.nas.NasPaths
import com.iwankurnia.music.feature.sources.nas.NasShare
import com.iwankurnia.music.feature.sources.shares.FilesShares
import com.iwankurnia.music.feature.sources.shares.NasInclusion
import com.iwankurnia.music.feature.sources.shares.SharesStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.coroutineContext

/**
 * Adds the songs on the included network shares to the library. Walks each share's music folder,
 * reads tags over the network without downloading whole files, caches album art, and only re-reads
 * files whose size or date changed. A share that can't be reached keeps its songs.
 */
object NasScanner : ExtraScanner {
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override suspend fun scan(context: Context, progress: (ScanState) -> Unit): Int =
        mutex.withLock { withContext(Dispatchers.IO) { run(context.applicationContext, null, progress) } }

    /**
     * A NAS-only scan in the background (a share switched on, a new share from Files), reporting
     * through [ScanRegistry.state] itself. [only] limits it to some shares; null = all included.
     */
    fun rescan(context: Context, only: Set<String>? = null) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                if (ScanRegistry.state.value.running) return@withLock
                ScanRegistry.state.value = ScanState(running = true, stage = "Network shares")
                var found = 0
                var error: String? = null
                try {
                    found = run(app, only) { s ->
                        ScanRegistry.state.value = s.copy(running = true)
                        if (s.error != null) error = s.error
                    }
                } catch (e: Exception) {
                    error = e.message
                }
                ScanRegistry.state.value = ScanState(running = false, stage = "", found = found, done = found, total = found, finishedAt = System.currentTimeMillis(), error = error)
            }
        }
    }

    /** Removes the songs of shares no longer in the library (switched off here, or gone from Files). */
    fun purgeLater(context: Context) {
        val app = context.applicationContext
        scope.launch {
            mutex.withLock {
                val s = FilesShares.status.value as? SharesStatus.Ready ?: return@withLock
                val settings = SettingsStore.get(app)
                purge(app, s.shares.map { it.id }.toSet()) { NasInclusion.isOn(settings, it) }
            }
        }
    }

    private suspend fun run(context: Context, only: Set<String>?, progress: (ScanState) -> Unit): Int {
        val status = FilesShares.refresh(context)
        val settings = SettingsStore.get(context)
        val isOn = { id: String -> NasInclusion.isOn(settings, id) }
        if (status !is SharesStatus.Ready) {
            if (status != SharesStatus.Missing || hasNasSongs()) progress(ScanState(running = true, stage = "Network shares", error = statusMessage(status)))
            return 0
        }
        purge(context, status.shares.map { it.id }.toSet(), isOn)
        var total = 0
        var lastError: String? = null
        for (share in status.shares.filter { isOn(it.id) && (only == null || it.id in only) }) {
            coroutineContext.ensureActive()
            val before = SourcesPrefs.scan(context, share.id)
            SourcesPrefs.setScan(context, share.id, before.copy(running = true))
            try {
                total += scanShare(context, share, settings.excludedFolders, settings.skipShortFiles) { found, done, all ->
                    progress(ScanState(running = true, stage = share.name, found = found, done = done, total = all, error = lastError))
                }
                SourcesPrefs.setScan(context, share.id, ShareScan(finishedAt = System.currentTimeMillis(), error = null))
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) {
                    SourcesPrefs.setScan(context, share.id, before.copy(running = false))
                    throw e
                }
                lastError = e.message ?: "Couldn't read ${share.name}."
                SourcesPrefs.setScan(context, share.id, before.copy(running = false, error = lastError))
                progress(ScanState(running = true, stage = share.name, error = lastError))
            }
        }
        runCatching { Downloads.syncPlaylists(context) }
        return total
    }

    fun statusMessage(s: SharesStatus): String? = when (s) {
        SharesStatus.Missing -> "Network shares need the Files app."
        SharesStatus.TooOld -> "Network shares need a newer Files app."
        is SharesStatus.Off -> s.message
        is SharesStatus.Failed -> s.message
        else -> null
    }

    private fun hasNasSongs(): Boolean =
        Library.db.rawQuery("SELECT 1 FROM songs WHERE source = 'NAS' LIMIT 1", null).use { it.moveToFirst() }

    private fun purge(context: Context, inFiles: Set<String>, isOn: (String) -> Boolean) {
        val inDb = Library.db.rawQuery("SELECT DISTINCT source_id FROM songs WHERE source = 'NAS'", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }
        var changed = false
        for (id in inDb) {
            if (id in inFiles && isOn(id)) continue
            val ids = Library.db.rawQuery("SELECT id FROM songs WHERE source = 'NAS' AND source_id = ?", arrayOf(id)).use { c ->
                buildList { while (c.moveToNext()) add(c.getLong(0)) }
            }
            Downloads.removeNow(context, ids)
            Library.removeMissing(SourceKind.NAS, id, emptySet())
            changed = true
        }
        if (changed) Library.changed()
    }

    private fun existing(shareId: String): Map<String, Song> =
        Library.db.rawQuery("SELECT ${Library.SONG_COLUMNS} FROM songs WHERE source = 'NAS' AND source_id = ?", arrayOf(shareId)).use { c ->
            buildMap { while (c.moveToNext()) Library.songFrom(c).let { put(it.uri, it) } }
        }

    private class Found(val entry: NasEntry, val dir: String, val names: List<String>)

    private suspend fun scanShare(
        context: Context,
        share: NasShare,
        excluded: Set<String>,
        skipShort: Boolean,
        progress: (found: Int, done: Int, total: Int) -> Unit,
    ): Int {
        val client = NasClients.get(share.id)
        val root = NasPaths.normalise(share.rootPath)
        val old = existing(share.id)
        val artDir = File(context.filesDir, "art")

        // 1. Walk. A folder that can't be listed makes the walk incomplete: nothing gets removed then.
        val found = mutableListOf<Found>()
        var complete = true
        val dirs = ArrayDeque<String>().apply { add(root) }
        var first = true
        while (dirs.isNotEmpty()) {
            coroutineContext.ensureActive()
            val dir = dirs.removeFirst()
            val entries = try {
                client.list(dir)
            } catch (e: IOException) {
                if (first) throw e
                complete = false
                continue
            }
            first = false
            val folder = NasPaths.relativeFolder(root, NasPaths.child(dir, "x"))
            if (ScanRules.isExcluded(excluded, SourceKind.NAS, share.id, folder)) continue
            val names = entries.filter { !it.isDir }.map { it.name }
            entries.forEach { e ->
                when {
                    e.isDir && !ScanRules.skipFolder(e.name) -> dirs.add(e.path)
                    !e.isDir && ScanRules.isAudio(e.name) -> found += Found(e, dir, names)
                }
            }
            progress(found.size, 0, 0)
        }

        // 2. Read what changed, keep what didn't.
        val keep = HashSet<String>()
        // Albums whose embedded picture was already looked for in this scan.
        val artTried = HashSet<String>()
        val batch = mutableListOf<Song>()
        fun flush() {
            if (batch.isEmpty()) return
            Library.upsertSongs(batch.toList())
            batch.clear()
            Library.changed()
        }
        found.forEachIndexed { i, f ->
            coroutineContext.ensureActive()
            val path = f.entry.path
            val uri = NasUri.of(share.id, path)
            val lrc = ScanRules.lrcFor(f.entry.name, f.names)?.let { NasUri.of(share.id, NasPaths.child(f.dir, it)) }
            val prev = old[uri]
            if (prev != null && prev.size == f.entry.size && prev.modified == f.entry.modified) {
                keep += uri
                // Read before covers were picked up from the tags: look once per album now.
                val art = prev.artPath?.takeIf { File(it).isFile }
                    ?: prev.albumKey.takeIf { it.isNotEmpty() }?.let { key ->
                        val file = TagReader.artFile(artDir, key)
                        if (!file.isFile && artTried.add(key)) {
                            runCatching { CachedReader(client.openRandom(path, f.entry.size)).use { findArt(client, f, it, file) } }
                        }
                        file.takeIf { it.isFile }?.absolutePath
                    }
                if (prev.lrcPath != lrc || prev.artPath != art) batch += prev.copy(lrcPath = lrc, artPath = art)
            } else {
                val song = runCatching { read(client, share, root, f, uri, lrc, artDir, artTried) }.getOrNull()
                when {
                    song != null -> if (!(skipShort && song.durationMs in 1 until 30_000)) {
                        keep += uri
                        batch += song
                    }
                    // Couldn't read it this time: keep what we had, and re-read it next scan.
                    prev != null -> {
                        keep += uri
                        if (prev.lrcPath != lrc) batch += prev.copy(lrcPath = lrc)
                    }
                    // New and unreadable: named from its folders, with no date so the next scan reads it again.
                    else -> {
                        keep += uri
                        batch += fallback(share, root, f, uri, lrc).copy(modified = 0)
                    }
                }
            }
            if (batch.size >= 25) flush()
            progress(found.size, i + 1, found.size)
        }
        flush()
        if (complete && Library.removeMissing(SourceKind.NAS, share.id, keep) > 0) Library.changed()
        return keep.size
    }

    private fun read(client: NasClient, share: NasShare, root: String, f: Found, uri: String, lrc: String?, artDir: File, artTried: MutableSet<String>): Song {
        val folder = NasPaths.relativeFolder(root, f.entry.path)
        CachedReader(client.openRandom(f.entry.path, f.entry.size)).use { reader ->
            val (tags, _) = TagReader.read(reader, wantPicture = false)
            val title = tags.title.ifBlank { ScanRules.titleFromFile(f.entry.name) }
            val album = tags.album.ifBlank { ScanRules.albumFromFolder(folder) }
            val artist = tags.artist.ifBlank { tags.albumArtist.ifBlank { ScanRules.artistFromFolder(folder) } }
            val key = ScanRules.albumKey(tags.albumArtist, artist, album)
            val art = TagReader.artFile(artDir, key)
            // A new or changed file refreshes its album's art once per scan (a changed cover must
            // replace the old one), and every song of an album still without art is tried (the
            // reader is open already). Unchanged songs only look once per album, as that means
            // opening the file. Art set by hand stays when the file has no picture of its own.
            if (key.isNotEmpty() && (artTried.add(key) || !art.isFile)) findArt(client, f, reader, art)
            return Song(
                id = 0, uri = uri, source = SourceKind.NAS, sourceId = share.id, folder = folder, fileName = f.entry.name,
                title = title, artist = artist, album = album, albumArtist = tags.albumArtist, albumKey = key, genre = tags.genre,
                year = tags.year, track = tags.track.takeIf { it > 0 } ?: ScanRules.trackFromFile(f.entry.name), disc = tags.disc,
                durationMs = tags.durationMs, mime = tags.mime.ifBlank { ScanRules.mimeFor(f.entry.name) }, bitrate = tags.bitrate,
                sampleRate = tags.sampleRate, bitsPerSample = tags.bitsPerSample, size = f.entry.size, modified = f.entry.modified,
                addedAt = 0, artPath = art.takeIf { it.isFile }?.absolutePath, lrcPath = lrc, replayGainTrack = null, replayGainAlbum = null,
            )
        }
    }

    /**
     * Saves an album's art to [art]: the picture embedded in the file, else a cover image in its
     * folder. (MediaMetadataRetriever's HAS_IMAGE is about still images in HEIF files, not album
     * art, so the picture itself is asked for; the reader's cache makes the second pass cheap.)
     */
    private fun findArt(client: NasClient, f: Found, reader: CachedReader, art: File) {
        runCatching { TagReader.read(reader, wantPicture = true).second?.let { TagReader.saveArt(it, art) } }
        if (!art.isFile) ScanRules.coverIn(f.names)?.let { cover -> runCatching { saveCover(client, NasPaths.child(f.dir, cover), art) } }
    }

    /** A song named from its folders and file name, when its tags can't be read. */
    private fun fallback(share: NasShare, root: String, f: Found, uri: String, lrc: String?): Song {
        val folder = NasPaths.relativeFolder(root, f.entry.path)
        val album = ScanRules.albumFromFolder(folder)
        val artist = ScanRules.artistFromFolder(folder)
        return Song(
            id = 0, uri = uri, source = SourceKind.NAS, sourceId = share.id, folder = folder, fileName = f.entry.name,
            title = ScanRules.titleFromFile(f.entry.name), artist = artist, album = album, albumArtist = "",
            albumKey = ScanRules.albumKey("", artist, album), genre = "", year = 0, track = ScanRules.trackFromFile(f.entry.name), disc = 0,
            durationMs = 0, mime = ScanRules.mimeFor(f.entry.name), bitrate = 0, sampleRate = 0, bitsPerSample = 0,
            size = f.entry.size, modified = f.entry.modified, addedAt = 0, artPath = null, lrcPath = lrc, replayGainTrack = null, replayGainAlbum = null,
        )
    }

    private fun saveCover(client: NasClient, path: String, target: File) {
        client.openRead(path).use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (out.size() < MAX_COVER) {
                val n = input.read(buf, 0, minOf(buf.size, MAX_COVER - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            if (out.size() > 0) TagReader.saveArt(out.toByteArray(), target)
        }
    }

    private const val MAX_COVER = 8 * 1024 * 1024
}
