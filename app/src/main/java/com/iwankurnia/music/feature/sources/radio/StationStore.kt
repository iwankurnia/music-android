package com.iwankurnia.music.feature.sources.radio

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.feature.sources.scan.TagReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * Stations kept on the phone (the `stations` table): favourites, stations added by hand
 * (custom = 1) and recently played ones (last_played). Directory results stay in memory until
 * one of those makes them worth keeping.
 */
object StationStore {
    val ticks = MutableStateFlow(0L)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private const val COLS = "id, uuid, name, url, homepage, favicon, tags, country, codec, bitrate, favourite, custom"

    private fun from(c: Cursor) = Station(
        id = c.getLong(0), uuid = c.getString(1), name = c.getString(2), url = c.getString(3), homepage = c.getString(4),
        favicon = c.getString(5), tags = c.getString(6), country = c.getString(7), codec = c.getString(8), bitrate = c.getInt(9),
        favourite = c.getInt(10) == 1, custom = c.getInt(11) == 1,
    )

    private fun query(where: String, args: Array<String> = emptyArray(), order: String): List<Station> =
        Library.db.rawQuery("SELECT $COLS FROM stations WHERE $where ORDER BY $order", args).use { c -> buildList { while (c.moveToNext()) add(from(c)) } }

    fun favourites(): List<Station> = query("favourite = 1", order = "added_at, id")

    fun recent(limit: Int = 6): List<Station> = query("last_played > 0", order = "last_played DESC LIMIT $limit")

    fun favouritesFlow(): Flow<List<Station>> = ticks.map { favourites() }.flowOn(Dispatchers.IO)

    fun recentFlow(): Flow<List<Station>> = ticks.map { recent() }.flowOn(Dispatchers.IO)

    /** The saved row for [s] (by id, else directory uuid, else stream address), or null. */
    fun find(s: Station): Station? = when {
        s.id > 0 -> query("id = ?", arrayOf(s.id.toString()), "id").firstOrNull()
        s.uuid.isNotBlank() -> query("uuid = ?", arrayOf(s.uuid), "id").firstOrNull()
        else -> query("url = ? AND uuid = ''", arrayOf(s.url), "id").firstOrNull()
    }

    /** Saves [s] (insert or update) and returns it with its id. */
    @Synchronized
    fun save(s: Station, change: ContentValues.() -> Unit = {}): Station {
        val saved = find(s)
        val v = ContentValues().apply {
            put("uuid", s.uuid); put("name", s.name); put("url", s.url); put("homepage", s.homepage); put("favicon", s.favicon)
            put("tags", s.tags); put("country", s.country); put("codec", s.codec); put("bitrate", s.bitrate)
            put("favourite", if (s.favourite) 1 else 0); put("custom", if (s.custom) 1 else 0)
            change()
        }
        val id = if (saved != null) {
            Library.db.update("stations", v, "id = ?", arrayOf(saved.id.toString()))
            saved.id
        } else {
            v.put("added_at", System.currentTimeMillis())
            Library.db.insert("stations", null, v)
        }
        ticks.value = ticks.value + 1
        return find(s.copy(id = id)) ?: s.copy(id = id)
    }

    fun setFavourite(s: Station, on: Boolean) = scope.launch {
        val base = find(s) ?: s
        save(base.copy(favourite = on))
    }

    /** A station added by hand: kept, and shown with the favourites. */
    fun addCustom(name: String, url: String, genre: String): Station =
        save(Station(name = name, url = url, tags = genre, favourite = true, custom = true))

    fun delete(s: Station) = scope.launch {
        val saved = find(s) ?: return@launch
        Library.db.delete("stations", "id = ?", arrayOf(saved.id.toString()))
        ticks.value = ticks.value + 1
    }

    /** Plays [s]: remembered as recently played, the directory told (its click count), then handed to the player. */
    fun play(s: Station) {
        scope.launch {
            val base = find(s) ?: s
            val saved = save(base.copy(name = s.name, url = s.url, favicon = s.favicon.ifBlank { base.favicon })) {
                put("last_played", System.currentTimeMillis())
            }
            withContext(Dispatchers.Main) { Playback.player.playStation(saved) }
            if (saved.uuid.isNotBlank()) RadioBrowser.click(saved.uuid)
        }
    }
}

/**
 * Station logos cached in filesDir/favicons (the art loader only reads files): fetched once, at
 * most 1 MB, images only.
 */
object Favicons {
    fun file(context: Context, url: String): File = File(File(context.filesDir, "favicons"), TagReader.md5(url) + ".img")

    /** The cached logo for [url], fetching it first when needed; null when there is none. */
    suspend fun get(context: Context, url: String): File? = withContext(Dispatchers.IO) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return@withContext null
        val f = file(context, url)
        if (f.isFile && f.length() > 0) return@withContext f
        val failed = File(f.parentFile, f.name + ".none")
        if (failed.isFile && System.currentTimeMillis() - failed.lastModified() < 7L * 24 * 3600 * 1000) return@withContext null
        runCatching {
            RadioBrowser.http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                val type = r.header("Content-Type").orEmpty()
                val body = r.body
                if (!r.isSuccessful || body == null || !(type.startsWith("image/") || type.isBlank())) error("not an image")
                if (body.contentLength() > MAX) error("too big")
                val bytes = body.byteStream().use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        if (out.size() > MAX) error("too big")
                    }
                    out.toByteArray()
                }
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                if (bounds.outWidth <= 0) error("not an image")
                f.parentFile?.mkdirs()
                f.writeBytes(bytes)
            }
            f
        }.getOrElse {
            runCatching { failed.parentFile?.mkdirs(); failed.writeText("") }
            null
        }
    }

    private const val MAX = 1024 * 1024
}
