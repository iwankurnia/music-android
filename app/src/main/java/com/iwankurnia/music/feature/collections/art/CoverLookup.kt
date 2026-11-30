package com.iwankurnia.music.feature.collections.art

import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** A MusicBrainz release found by album and artist. */
data class MbRelease(
    val id: String,
    val title: String,
    val artist: String,
    val date: String,
    val country: String,
    val format: String,
    val score: Int,
    val releaseGroupId: String,
)

/** A front cover on the Cover Art Archive: a small preview and the large picture. */
data class CoverImage(val thumbUrl: String, val fullUrl: String, val midUrl: String = fullUrl)

/** A cover offered in the tag editor. */
data class CoverOption(val release: MbRelease, val image: CoverImage, val thumbFile: File)

/**
 * MusicBrainz (release search) and the Cover Art Archive (front covers). Keyless; sends only the
 * album and artist; the User-Agent names the app, never the person. MusicBrainz is asked at most
 * once a second (their rule), across the whole app.
 */
object CoverLookup {
    const val USER_AGENT = "Music/1.0 (Android; personal player)"
    private const val MB = "https://musicbrainz.org/ws/2/release/"
    private const val CAA = "https://coverartarchive.org/release/"

    private val json = Json { ignoreUnknownKeys = true }

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val gate = Mutex()
    private var lastMb = 0L

    /** Waits so MusicBrainz sees at most one request a second. */
    private suspend fun mbTurn() = gate.withLock {
        val wait = lastMb + 1100 - System.currentTimeMillis()
        if (wait > 0) delay(wait)
        lastMb = System.currentTimeMillis()
    }

    /** Lucene query text with its special characters escaped, inside a phrase. */
    fun phrase(text: String): String {
        val special = "+-&|!(){}[]^\"~*?:\\/"
        val sb = StringBuilder("\"")
        text.trim().forEach { c -> if (c in special) sb.append('\\'); sb.append(c) }
        return sb.append('"').toString()
    }

    fun searchQuery(album: String, artist: String): String =
        if (artist.isBlank()) "release:${phrase(album)}" else "release:${phrase(album)} AND artist:${phrase(artist)}"

    fun searchUrl(album: String, artist: String, limit: Int = 10): String =
        MB + "?query=" + URLEncoder.encode(searchQuery(album, artist), "UTF-8").replace("+", "%20") + "&fmt=json&limit=$limit"

    /** Releases from a MusicBrainz search response, best first. */
    fun parseReleases(body: String): List<MbRelease> {
        val root = json.parseToJsonElement(body).jsonObject
        val list = root["releases"] as? JsonArray ?: return emptyList()
        return list.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            val credit = (o["artist-credit"] as? JsonArray)?.joinToString("") { c ->
                val co = c as? JsonObject ?: return@joinToString ""
                (co.str("name") ?: (co["artist"] as? JsonObject)?.str("name") ?: "") + (co.str("joinphrase") ?: "")
            } ?: ""
            val format = (o["media"] as? JsonArray)?.mapNotNull { (it as? JsonObject)?.str("format") }?.distinct()?.joinToString(", ") ?: ""
            MbRelease(
                id = id,
                title = o.str("title") ?: "",
                artist = credit,
                date = o.str("date") ?: "",
                country = o.str("country") ?: "",
                format = format,
                score = o["score"]?.jsonPrimitive?.intOrNull ?: o.str("score")?.toIntOrNull() ?: 0,
                releaseGroupId = (o["release-group"] as? JsonObject)?.str("id") ?: "",
            )
        }.sortedByDescending { it.score }
    }

    /** The front cover from a Cover Art Archive release response, or null. */
    fun parseFront(body: String): CoverImage? {
        val root = json.parseToJsonElement(body).jsonObject
        val images = root["images"] as? JsonArray ?: return null
        val objs = images.mapNotNull { it as? JsonObject }
        val front = objs.firstOrNull { it["front"]?.jsonPrimitive?.booleanOrNull == true }
            ?: objs.firstOrNull { o -> (o["types"] as? JsonArray)?.any { it.jsonPrimitive.contentOrNull == "Front" } == true }
            ?: return null
        val full = front.str("image") ?: return null
        val thumbs = front["thumbnails"] as? JsonObject
        val small = thumbs?.str("250") ?: thumbs?.str("small") ?: thumbs?.str("500") ?: full
        val large = thumbs?.str("1200") ?: thumbs?.str("large") ?: thumbs?.str("500") ?: full
        val mid = thumbs?.str("500") ?: thumbs?.str("large") ?: large
        return CoverImage(https(small), https(large), https(mid))
    }

    /** The archive hands out http links; the same files are served over https. */
    fun https(url: String): String = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url

    private fun JsonObject.str(key: String): String? = (this[key] as? JsonElement)?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }

    private fun get(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).header("Accept", "application/json").build()
        http.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            return r.body?.string()
        }
    }

    suspend fun searchReleases(album: String, artist: String, limit: Int = 10): List<MbRelease> = withContext(Dispatchers.IO) {
        mbTurn()
        get(searchUrl(album, artist, limit))?.let { parseReleases(it) } ?: emptyList()
    }

    suspend fun frontCover(releaseId: String): CoverImage? = withContext(Dispatchers.IO) {
        get(CAA + releaseId)?.let { parseFront(it) }
    }

    /** Downloads [url] to [to] (replacing it). */
    suspend fun download(url: String, to: File) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            to.parentFile?.mkdirs()
            val tmp = File(to.parentFile, to.name + ".part")
            r.body!!.byteStream().use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(to)) { tmp.copyTo(to, overwrite = true); tmp.delete() }
        }
    }

    /**
     * Covers for the tag editor: up to [max] releases that have a front cover, one per release
     * group, with their previews downloaded to [cacheDir].
     */
    suspend fun covers(album: String, artist: String, cacheDir: File, max: Int = 6): List<CoverOption> {
        val releases = searchReleases(album, artist, 15)
        val seenGroups = mutableSetOf<String>()
        val out = mutableListOf<CoverOption>()
        for (r in releases) {
            if (out.size >= max) break
            if (r.releaseGroupId.isNotEmpty() && !seenGroups.add(r.releaseGroupId)) continue
            val img = runCatching { frontCover(r.id) }.getOrNull() ?: continue
            val file = File(cacheDir, "art-lookup/${r.id}-thumb.jpg")
            if (runCatching { download(img.thumbUrl, file) }.isSuccess) out += CoverOption(r, img, file)
        }
        return out
    }
}
