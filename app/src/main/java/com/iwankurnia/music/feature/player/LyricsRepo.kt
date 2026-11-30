package com.iwankurnia.music.feature.player

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.nio.charset.Charset
import java.util.logging.Level
import java.util.logging.Logger

enum class LyricsSource(val words: String) {
    LRC_FILE("from the .lrc file beside the song"),
    EMBEDDED("embedded in the file"),
    ONLINE("from LRCLIB"),
}

data class LoadedLyrics(val lyrics: Lyrics, val source: LyricsSource) {
    /** "Synced · from the .lrc file beside the song", "Plain lyrics · from LRCLIB". */
    val label: String get() = (if (lyrics.synced) "Synced" else "Plain lyrics") + " · " + source.words
}

/**
 * Where lyrics come from, in order: the song's `.lrc` file (or one beside it), lyrics embedded in
 * the file's tags, then LRCLIB when online lookups are allowed. LRCLIB answers are cached under
 * filesDir/lyrics, "nothing found" too (for a week).
 */
object LyricsRepo {
    private val json = Json { ignoreUnknownKeys = true }
    private const val NOT_FOUND_TTL = 7L * 24 * 3_600_000

    /** Held so the logging system keeps the level (it only holds loggers weakly). */
    private val quiet: Logger = Logger.getLogger("org.jaudiotagger").apply { level = Level.OFF }

    suspend fun load(context: Context, song: Song, allowOnline: Boolean): LoadedLyrics? = withContext(Dispatchers.IO) {
        lrcFile(context, song)?.let { return@withContext LoadedLyrics(Lrc.parse(it), LyricsSource.LRC_FILE) }
        embedded(context, song)?.let { return@withContext LoadedLyrics(Lrc.parse(it), LyricsSource.EMBEDDED) }
        val cached = cached(context, song.id)
        when {
            cached?.found == true -> LoadedLyrics(cached.lyrics, LyricsSource.ONLINE)
            cached != null && System.currentTimeMillis() - cached.at < NOT_FOUND_TTL -> null
            allowOnline -> online(context, song)
            else -> null
        }
    }

    /** Look up online now, whatever the cache says (the Lyrics menu's "Look up online"). */
    suspend fun lookUp(context: Context, song: Song): LoadedLyrics? = withContext(Dispatchers.IO) { online(context, song) }

    // ---- .lrc ----

    private suspend fun lrcFile(context: Context, song: Song): String? {
        song.lrcPath?.takeIf { it.isNotBlank() }?.let { p -> readPath(context, p)?.let { return it } }
        // A sidecar with the song's name, when the library did not record one.
        val uri = song.uri
        when {
            uri.startsWith("file://") -> Uri.parse(uri).path?.let { sidecar(File(it)) }?.let { return readFile(it) }
            uri.startsWith("content://") -> mediaPath(context, uri)?.let { sidecar(File(it)) }?.let { return readFile(it) }
            NasUri.isNas(uri) -> {
                val (loc, path) = NasUri.parse(uri) ?: return null
                val lrc = path.substringBeforeLast('.') + ".lrc"
                return runCatching { Hooks.openNas(context, NasUri.of(loc, lrc)).use { decode(it.readBytes()) } }.getOrNull()
            }
        }
        return null
    }

    private fun sidecar(audio: File): File? {
        val base = audio.nameWithoutExtension
        val dir = audio.parentFile ?: return null
        return listOf("$base.lrc", "$base.LRC").map { File(dir, it) }.firstOrNull { it.canRead() }
    }

    private suspend fun readPath(context: Context, p: String): String? = runCatching {
        when {
            NasUri.isNas(p) -> Hooks.openNas(context, p).use { decode(it.readBytes()) }
            p.startsWith("content://") -> context.contentResolver.openInputStream(Uri.parse(p))?.use { decode(it.readBytes()) }
            p.startsWith("file://") -> Uri.parse(p).path?.let { readFile(File(it)) }
            else -> readFile(File(p))
        }
    }.getOrNull()

    private fun readFile(f: File): String? = runCatching { if (f.canRead()) decode(f.readBytes()) else null }.getOrNull()

    /** UTF-8, or Windows-1252 for old files that are not valid UTF-8. */
    private fun decode(bytes: ByteArray): String {
        val utf = String(bytes, Charsets.UTF_8)
        return if (utf.contains('�')) String(bytes, Charset.forName("windows-1252")) else utf
    }

    private fun mediaPath(context: Context, uri: String): String? = runCatching {
        context.contentResolver.query(Uri.parse(uri), arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    // ---- embedded (USLT / LYRICS / ©lyr) ----

    private fun embedded(context: Context, song: Song): String? {
        val (file, temp) = localFile(context, song) ?: return null
        return try {
            runCatching { AudioFileIO.read(file).tag?.getFirst(FieldKey.LYRICS) }.getOrNull()?.takeIf { it.isNotBlank() }
        } finally {
            if (temp) file.delete()
        }
    }

    /** A readable file for the tag reader; second = a temporary copy to delete afterwards. */
    private fun localFile(context: Context, song: Song): Pair<File, Boolean>? {
        val uri = song.uri
        if (NasUri.isNas(uri)) return Hooks.downloadedFile(song.id)?.takeIf { it.canRead() }?.let { it to false }
        if (uri.startsWith("file://")) return Uri.parse(uri).path?.let(::File)?.takeIf { it.canRead() }?.let { it to false }
        if (uri.startsWith("content://")) {
            mediaPath(context, uri)?.let(::File)?.takeIf { it.canRead() }?.let { return it to false }
            if (song.size in 1..MAX_COPY) {
                val ext = song.fileName.substringAfterLast('.', "mp3")
                val tmp = File(context.cacheDir, "lyrics-tag.$ext")
                val ok = runCatching { context.contentResolver.openInputStream(Uri.parse(uri))?.use { i -> tmp.outputStream().use { i.copyTo(it) } } != null }.getOrDefault(false)
                if (ok) return tmp to true
            }
        }
        return null
    }

    private const val MAX_COPY = 200L * 1024 * 1024

    // ---- LRCLIB ----

    private class Cached(val found: Boolean, val lyrics: Lyrics, val at: Long)

    private fun cacheFile(context: Context, songId: Long) = File(File(context.filesDir, "lyrics").apply { mkdirs() }, "$songId.json")

    private fun cached(context: Context, songId: Long): Cached? = runCatching {
        val f = cacheFile(context, songId)
        if (!f.exists()) return null
        val o = json.parseToJsonElement(f.readText()).jsonObject
        val found = (o["found"] as? JsonPrimitive)?.booleanOrNull ?: false
        val synced = (o["synced"] as? JsonPrimitive)?.contentOrNull
        val plain = (o["plain"] as? JsonPrimitive)?.contentOrNull
        val at = (o["at"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
        Cached(found, toLyrics(synced, plain, (o["instrumental"] as? JsonPrimitive)?.booleanOrNull == true), at)
    }.getOrNull()

    private fun toLyrics(synced: String?, plain: String?, instrumental: Boolean): Lyrics = when {
        !synced.isNullOrBlank() -> Lrc.parse(synced)
        !plain.isNullOrBlank() -> Lrc.parse(plain)
        instrumental -> Lyrics(listOf(LyricLine(-1, "Instrumental")), synced = false)
        else -> Lyrics.NONE
    }

    private fun online(context: Context, song: Song): LoadedLyrics? {
        val hit = runCatching { fetch(song) }.getOrElse { return null } // offline: try again next time
        val (synced, plain, instrumental) = hit ?: Triple(null, null, false)
        val found = !synced.isNullOrBlank() || !plain.isNullOrBlank() || instrumental
        runCatching {
            cacheFile(context, song.id).writeText(
                buildJsonObject {
                    put("found", found); put("synced", synced); put("plain", plain)
                    put("instrumental", instrumental); put("at", System.currentTimeMillis().toString())
                }.toString(),
            )
        }
        return if (found) LoadedLyrics(toLyrics(synced, plain, instrumental), LyricsSource.ONLINE) else null
    }

    /** (synced, plain, instrumental), or null when LRCLIB has nothing. Throws when offline. */
    private fun fetch(song: Song): Triple<String?, String?, Boolean>? {
        val artist = song.artist.ifBlank { song.albumArtist }
        if (song.title.isBlank()) return null
        val get = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
            .addQueryParameter("artist_name", artist)
            .addQueryParameter("track_name", song.title)
            .addQueryParameter("album_name", song.album)
            .apply { if (song.durationMs > 0) addQueryParameter("duration", (song.durationMs / 1000).toString()) }
            .build()
        request(get.toString())?.let { body ->
            val o = json.parseToJsonElement(body).jsonObject
            return pickFields(o)
        }
        val search = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", song.title)
            .apply { if (artist.isNotBlank()) addQueryParameter("artist_name", artist) }
            .build()
        val body = request(search.toString()) ?: return null
        val list = (json.parseToJsonElement(body) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: return null
        val best = list.firstOrNull { !((it["syncedLyrics"] as? JsonPrimitive)?.contentOrNull).isNullOrBlank() } ?: list.firstOrNull() ?: return null
        return pickFields(best)
    }

    private fun pickFields(o: JsonObject): Triple<String?, String?, Boolean> = Triple(
        (o["syncedLyrics"] as? JsonPrimitive)?.contentOrNull,
        (o["plainLyrics"] as? JsonPrimitive)?.contentOrNull,
        (o["instrumental"] as? JsonPrimitive)?.booleanOrNull == true,
    )

    /** The body, or null on 404; throws on network trouble. */
    private fun request(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", Stations.USER_AGENT).build()
        Stations.http.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw IllegalStateException("LRCLIB ${r.code}")
            return r.body?.string()
        }
    }

    // ---- per-song timing ----

    fun offset(songId: Long): Long =
        Library.db.rawQuery("SELECT offset_ms FROM lyrics_offsets WHERE song_id = ?", arrayOf(songId.toString())).use { if (it.moveToFirst()) it.getLong(0) else 0L }

    fun setOffset(songId: Long, offsetMs: Long) {
        if (offsetMs == 0L) Library.db.delete("lyrics_offsets", "song_id = ?", arrayOf(songId.toString()))
        else Library.db.insertWithOnConflict(
            "lyrics_offsets", null,
            ContentValues().apply { put("song_id", songId); put("offset_ms", offsetMs) },
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
    }
}
