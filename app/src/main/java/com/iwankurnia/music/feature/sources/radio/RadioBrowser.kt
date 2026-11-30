package com.iwankurnia.music.feature.sources.radio

import com.iwankurnia.music.core.model.Station
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** One way to browse the directory: a chip on the Radio page, or a name search. */
sealed interface RadioQuery {
    data class Country(val code: String) : RadioQuery
    data class Tag(val tag: String) : RadioQuery
    data class Name(val name: String) : RadioQuery
}

/**
 * The free radio-browser.info directory (no account). Follows its etiquette: a server picked from
 * the all.api.radio-browser.info DNS name (or its /json/servers list), an honest User-Agent, and a
 * click sent when a station starts. Only the search itself is sent.
 */
object RadioBrowser {
    const val USER_AGENT = "Music/1.0 (Android; personal player)"
    private const val ALL = "all.api.radio-browser.info"

    val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build()) }
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }
    @Volatile private var servers: List<String> = emptyList()

    /** Directory servers, in a random order (spreads the load, as the API asks). */
    @Synchronized
    fun servers(): List<String> {
        if (servers.isNotEmpty()) return servers
        val byDns = runCatching {
            InetAddress.getAllByName(ALL).mapNotNull { a -> a.canonicalHostName.takeIf { it.endsWith(".api.radio-browser.info") } }
        }.getOrDefault(emptyList())
        val list = byDns.ifEmpty {
            runCatching { get("https://$ALL/json/servers".toHttpUrl()).let(::parseServers) }.getOrDefault(emptyList())
        }.distinct().shuffled()
        servers = list.ifEmpty { listOf(ALL) }
        return servers
    }

    /** Tries each server in turn. */
    private fun <T> onAnyServer(block: (String) -> T): T {
        var last: Exception? = null
        for (s in servers()) {
            try {
                return block(s)
            } catch (e: IOException) {
                last = e
            }
        }
        synchronized(this) { servers = emptyList() }
        throw last ?: IOException("No radio directory server answered.")
    }

    fun search(query: RadioQuery, limit: Int = 60): List<Station> = onAnyServer { server ->
        parseStations(get(searchUrl(server, query, limit)))
    }

    fun searchUrl(server: String, query: RadioQuery, limit: Int): HttpUrl {
        val b = HttpUrl.Builder().scheme("https").host(server).addPathSegments("json/stations/search")
        when (query) {
            is RadioQuery.Country -> b.addQueryParameter("countrycode", query.code.uppercase())
            is RadioQuery.Tag -> b.addQueryParameter("tag", query.tag).addQueryParameter("tagExact", "false")
            is RadioQuery.Name -> b.addQueryParameter("name", query.name)
        }
        return b.addQueryParameter("hidebroken", "true")
            .addQueryParameter("order", "votes")
            .addQueryParameter("reverse", "true")
            .addQueryParameter("limit", limit.toString())
            .build()
    }

    /** Tells the directory a station was played (its click count); never fails the caller. */
    fun click(uuid: String) {
        if (uuid.isBlank()) return
        runCatching { onAnyServer { s -> get("https://$s/json/url/$uuid".toHttpUrl()) } }
    }

    private fun get(url: HttpUrl): String {
        http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("The radio directory answered ${r.code}.")
            return r.body?.string() ?: ""
        }
    }

    fun parseServers(text: String): List<String> = runCatching {
        json.parseToJsonElement(text).jsonArray.mapNotNull { (it as? JsonObject)?.str("name")?.takeIf { n -> n.isNotBlank() } }
    }.getOrDefault(emptyList())

    /** Stations from a /json/stations reply; ones without a usable stream address are dropped. */
    fun parseStations(text: String): List<Station> {
        val arr = runCatching { json.parseToJsonElement(text) as? JsonArray }.getOrNull() ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val url = o.str("url_resolved").ifBlank { o.str("url") }.trim()
            val name = o.str("name").trim()
            if (url.isBlank() || name.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) return@mapNotNull null
            val place = o.str("state").trim().ifBlank { o.str("country").trim() }
            Station(
                uuid = o.str("stationuuid"),
                name = name,
                url = url,
                homepage = o.str("homepage"),
                favicon = o.str("favicon"),
                tags = o.str("tags"),
                country = place,
                codec = o.str("codec").trim(),
                bitrate = (o["bitrate"] as? JsonPrimitive)?.intOrNull ?: o.str("bitrate").toIntOrNull() ?: 0,
            )
        }.distinctBy { it.uuid.ifBlank { it.url } }
    }

    private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
}

/** How a station reads in a list: "Jakarta · Jazz · AAC 128 kbps". */
object StationText {
    fun subtitle(s: Station): String = listOf(s.country.ifBlank { "Online" }, genre(s.tags), format(s.codec, s.bitrate))
        .filter { it.isNotBlank() }
        // A place used as a tag ("California" twice) is shown once.
        .distinctBy { it.lowercase() }
        .joinToString(" · ")

    /** The first tag, as a genre: "jazz,smooth jazz" → "Jazz", "lofi" → "Lo-fi". */
    fun genre(tags: String): String {
        val t = tags.split(',').map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return ""
        return when (t.lowercase()) {
            "lofi", "lo-fi", "lo fi" -> "Lo-fi"
            else -> t.replaceFirstChar { it.titlecase() }
        }
    }

    /** "AAC 128 kbps", "MP3", "". */
    fun format(codec: String, bitrate: Int): String {
        val c = codec.trim().uppercase().let { if (it == "UNKNOWN") "" else it }
        return when {
            c.isNotEmpty() && bitrate > 0 -> "$c $bitrate kbps"
            c.isNotEmpty() -> c
            bitrate > 0 -> "$bitrate kbps"
            else -> ""
        }
    }
}
