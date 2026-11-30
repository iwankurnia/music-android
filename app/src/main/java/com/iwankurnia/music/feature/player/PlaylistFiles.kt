package com.iwankurnia.music.feature.player

import java.net.URI

/**
 * Radio station addresses are often a small playlist file (`.pls`, `.m3u`) that names the real
 * stream. These read the first stream out of them.
 */
object PlaylistFiles {
    private fun pathOf(url: String): String = url.substringBefore('#').substringBefore('?').lowercase()

    /** True for a `.pls`, `.m3u` or `.asx` address (not HLS `.m3u8`). */
    fun needsResolving(url: String): Boolean {
        val p = pathOf(url)
        return p.endsWith(".pls") || p.endsWith(".m3u") || p.endsWith(".asx")
    }

    fun isHlsUrl(url: String): Boolean = pathOf(url).endsWith(".m3u8")

    /** HLS media or master playlists say so in their tags. */
    fun isHlsPlaylist(text: String): Boolean = text.contains("#EXT-X-")

    /** The lowest-numbered FileN= entry of a PLS file. */
    fun parsePls(text: String): String? =
        text.lineSequence()
            .map { it.trim() }
            .mapNotNull { line ->
                val m = Regex("""^File(\d+)\s*=\s*(.+)$""", RegexOption.IGNORE_CASE).find(line) ?: return@mapNotNull null
                m.groupValues[1].toInt() to m.groupValues[2].trim()
            }
            .sortedBy { it.first }
            .firstOrNull()?.second

    /** The first entry of an M3U file (comments and blank lines skipped); null for HLS. */
    fun parseM3u(text: String): String? {
        if (isHlsPlaylist(text)) return null
        return text.removePrefix("﻿").lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
    }

    /** The first `<ref href="...">` of an ASX file. */
    fun parseAsx(text: String): String? =
        Regex("""<ref\s+href\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.trim()

    /**
     * The stream a playlist file points at, or null when [text] is not one of them. [contentType]
     * is the server's Content-Type, used when the address has no telling extension.
     */
    fun firstStream(url: String, text: String, contentType: String? = null): String? {
        val p = pathOf(url)
        val ct = contentType?.lowercase().orEmpty()
        val found = when {
            p.endsWith(".pls") || ct.contains("scpls") || text.trimStart().startsWith("[playlist]", ignoreCase = true) -> parsePls(text)
            p.endsWith(".asx") || ct.contains("ms-asf") || text.trimStart().startsWith("<asx", ignoreCase = true) -> parseAsx(text)
            else -> parseM3u(text)
        } ?: return null
        return resolve(url, found)
    }

    /** [ref] made absolute against [base] (relative entries are rare but allowed). */
    fun resolve(base: String, ref: String): String =
        if (ref.contains("://")) ref else runCatching { URI(base).resolve(ref).toString() }.getOrDefault(ref)
}
