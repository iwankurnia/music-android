package com.iwankurnia.music.feature.player

import android.database.Cursor
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Station
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** The bits of the stations table the player needs, and resolving playlist-file addresses. */
object Stations {
    const val USER_AGENT = "Music/1.0 (Android; personal player)"

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private const val COLS = "id, uuid, name, url, homepage, favicon, tags, country, codec, bitrate, favourite, custom"

    private fun from(c: Cursor) = Station(
        id = c.getLong(0), uuid = c.getString(1) ?: "", name = c.getString(2) ?: "", url = c.getString(3) ?: "",
        homepage = c.getString(4) ?: "", favicon = c.getString(5) ?: "", tags = c.getString(6) ?: "",
        country = c.getString(7) ?: "", codec = c.getString(8) ?: "", bitrate = c.getInt(9),
        favourite = c.getInt(10) != 0, custom = c.getInt(11) != 0,
    )

    fun byId(id: Long): Station? =
        Library.db.rawQuery("SELECT $COLS FROM stations WHERE id = ?", arrayOf(id.toString())).use { if (it.moveToFirst()) from(it) else null }

    /** The stations Previous/Next station step through: favourites, or every station when there are none. */
    fun ring(): List<Station> {
        val fav = Library.db.rawQuery("SELECT $COLS FROM stations WHERE favourite = 1 ORDER BY name COLLATE NOCASE", null)
            .use { c -> buildList { while (c.moveToNext()) add(from(c)) } }
        if (fav.isNotEmpty()) return fav
        return Library.db.rawQuery("SELECT $COLS FROM stations ORDER BY last_played DESC, name COLLATE NOCASE", null)
            .use { c -> buildList { while (c.moveToNext()) add(from(c)) } }
    }

    fun markPlayed(id: Long) {
        if (id <= 0) return
        Library.db.execSQL("UPDATE stations SET last_played = ? WHERE id = ?", arrayOf<Any>(System.currentTimeMillis(), id))
        Library.changed()
    }

    fun setFavourite(id: Long, on: Boolean) {
        if (id <= 0) return
        Library.db.execSQL("UPDATE stations SET favourite = ? WHERE id = ?", arrayOf<Any>(if (on) 1 else 0, id))
        Library.changed()
    }

    fun isFavourite(id: Long): Boolean =
        Library.db.rawQuery("SELECT favourite FROM stations WHERE id = ?", arrayOf(id.toString())).use { it.moveToFirst() && it.getInt(0) != 0 }

    /**
     * The stream behind [url]: `.pls`/`.m3u`/`.asx` files are fetched and their first entry
     * returned (playlists that point at further playlists are followed, twice at most). Second
     * value: true when the stream is HLS. Network failures leave the address as it is.
     */
    fun resolveStream(url: String): Pair<String, Boolean> {
        var current = url
        repeat(3) {
            if (PlaylistFiles.isHlsUrl(current)) return current to true
            if (!PlaylistFiles.needsResolving(current)) return current to false
            val body = runCatching {
                http.newCall(Request.Builder().url(current).header("User-Agent", USER_AGENT).build()).execute().use { r ->
                    if (!r.isSuccessful) return current to false
                    val ct = r.header("Content-Type")?.lowercase().orEmpty()
                    // A server that answers a ".m3u" address with audio itself: that is the stream.
                    if (ct.startsWith("audio/") && "url" !in ct && "scpls" !in ct) return current to false
                    val text = r.body?.byteStream()?.use { s ->
                        val buf = ByteArray(64 * 1024)
                        var n = 0
                        while (n < buf.size) { val k = s.read(buf, n, buf.size - n); if (k < 0) break; n += k }
                        String(buf, 0, n, Charsets.UTF_8)
                    } ?: ""
                    Triple(text, ct, PlaylistFiles.isHlsPlaylist(text))
                }
            }.getOrNull() ?: return current to false
            if (body.third) return current to true
            current = PlaylistFiles.firstStream(current, body.first, body.second) ?: return current to false
        }
        return current to PlaylistFiles.isHlsUrl(current)
    }
}
