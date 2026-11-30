package com.iwankurnia.music.feature.sources.radio

import okhttp3.Request
import java.io.IOException

/** What a Test of a stream address found. */
sealed interface ProbeResult {
    /** It plays: [url] is the stream itself (a .pls or .m3u read for you). */
    data class Plays(val url: String, val summary: String) : ProbeResult
    data class Fails(val message: String) : ProbeResult
}

/**
 * Stream addresses as people paste them: plain streams, HLS, or `.pls` / `.m3u` playlists that
 * point at the stream. Parsing is pure (tested); [probe] does the network part.
 */
object StreamLinks {
    /** The stream addresses in a `.pls` file, File1 first. */
    fun parsePls(text: String): List<String> =
        text.lineSequence()
            .map { it.trim() }
            .mapNotNull { line ->
                val m = Regex("^File(\\d+)\\s*=\\s*(.+)$", RegexOption.IGNORE_CASE).find(line) ?: return@mapNotNull null
                m.groupValues[1].toInt() to m.groupValues[2].trim()
            }
            .filter { isHttp(it.second) }
            .sortedBy { it.first }
            .map { it.second }
            .toList()

    /** The stream addresses in an `.m3u` (comments and blank lines skipped). */
    fun parseM3u(text: String): List<String> =
        text.lineSequence().map { it.trim().removePrefix("﻿") }.filter { it.isNotEmpty() && !it.startsWith("#") && isHttp(it) }.toList()

    /** True for an HLS playlist (the playlist is the stream; nothing to resolve). */
    fun isHls(text: String): Boolean = text.lineSequence().any { it.trim().startsWith("#EXT-X-") }

    fun isHttp(s: String): Boolean = s.startsWith("http://", true) || s.startsWith("https://", true)

    /** What kind of link it is, from its address and Content-Type. */
    enum class Kind { PLS, M3U, HLS, AUDIO, OTHER }

    fun kind(url: String, contentType: String?): Kind {
        val ct = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            ct == "audio/x-scpls" || path.endsWith(".pls") -> Kind.PLS
            ct in HLS_TYPES || path.endsWith(".m3u8") -> Kind.HLS
            ct == "audio/x-mpegurl" || ct == "audio/mpegurl" || path.endsWith(".m3u") -> Kind.M3U
            ct.startsWith("audio/") || ct == "application/ogg" || ct == "video/mp2t" || ct == "application/octet-stream" -> Kind.AUDIO
            else -> Kind.OTHER
        }
    }

    private val HLS_TYPES = setOf("application/vnd.apple.mpegurl", "application/x-mpegurl")

    /** "AAC", "MP3"… for a stream's Content-Type. */
    fun formatOf(contentType: String?): String {
        val ct = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        return when {
            ct == "audio/mpeg" || ct == "audio/mp3" -> "MP3"
            ct.startsWith("audio/aac") || ct == "audio/aacp" || ct == "audio/mp4" -> "AAC"
            ct == "audio/ogg" || ct == "application/ogg" -> "Ogg"
            ct == "audio/opus" -> "Opus"
            ct == "audio/flac" -> "FLAC"
            ct in HLS_TYPES -> "HLS"
            else -> "Audio"
        }
    }

    /** "AAC, 128 kbps, stereo" from the response headers. */
    fun summary(contentType: String?, icyBr: String?, icyAudioInfo: String?): String {
        val parts = mutableListOf(formatOf(contentType))
        val info = icyAudioInfo.orEmpty().split(';').mapNotNull {
            val kv = it.split('=', limit = 2)
            if (kv.size == 2) kv[0].trim().lowercase() to kv[1].trim() else null
        }.toMap()
        val br = icyBr?.substringBefore(',')?.trim()?.toIntOrNull() ?: info["ice-bitrate"]?.toIntOrNull()
        if (br != null && br > 0) parts += "$br kbps"
        when (info["ice-channels"]?.toIntOrNull()) {
            1 -> parts += "mono"
            2 -> parts += "stereo"
        }
        return parts.joinToString(", ")
    }

    /** Follows `.pls` / `.m3u` links (two levels at most) and checks the stream answers with audio. */
    fun probe(address: String): ProbeResult {
        var url = address.trim()
        if (!isHttp(url)) return ProbeResult.Fails("Type an address that starts with http:// or https://.")
        try {
            repeat(3) {
                val req = Request.Builder().url(url).header("Icy-MetaData", "1").get().build()
                RadioBrowser.http.newCall(req).execute().use { r ->
                    if (!r.isSuccessful) return ProbeResult.Fails("The station answered with error ${r.code}. Check the address.")
                    val ct = r.header("Content-Type")
                    when (kind(r.request.url.toString(), ct)) {
                        Kind.PLS, Kind.M3U -> {
                            val text = r.body?.source()?.let { src -> src.request(64 * 1024); src.buffer.clone().readUtf8() }.orEmpty()
                            if (isHls(text)) return ProbeResult.Plays(r.request.url.toString(), "HLS")
                            val next = (parsePls(text).ifEmpty { parseM3u(text) }).firstOrNull()
                                ?: return ProbeResult.Fails("That playlist has no stream address in it.")
                            url = next
                        }
                        Kind.HLS -> return ProbeResult.Plays(r.request.url.toString(), "HLS")
                        Kind.AUDIO -> return ProbeResult.Plays(
                            r.request.url.toString(),
                            summary(ct, r.header("icy-br"), r.header("ice-audio-info") ?: r.header("icy-audio-info")),
                        )
                        Kind.OTHER -> return ProbeResult.Fails(
                            if (ct?.startsWith("text/html") == true) "That's a web page, not a stream. Look for a link ending in .pls, .m3u or the stream itself."
                            else "That address doesn't send audio (${ct ?: "no type"}).",
                        )
                    }
                }
            }
            return ProbeResult.Fails("That playlist only points at other playlists.")
        } catch (e: IllegalArgumentException) {
            return ProbeResult.Fails("That isn't a web address Music can use.")
        } catch (e: IOException) {
            return ProbeResult.Fails("Couldn't reach the station. Check the address and your connection.")
        }
    }
}
