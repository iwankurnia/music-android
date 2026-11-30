package com.iwankurnia.music.feature.library

import com.iwankurnia.music.core.model.SourceKind
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

/**
 * The library's pure rules: no Android, no database, so they are unit-tested
 * (app/src/test/.../LibraryRulesTest.kt).
 */
object LibraryRules {

    /** Songs shorter than this are left out when "Skip short files" is on (ringtones, voice notes). */
    const val SHORT_FILE_MS = 30_000L

    /** Largest side of a cached album art JPEG. */
    const val ART_MAX_PX = 600

    /** "Kite Radio|monsoon static": lower-cased (album artist, else artist) + "|" + lower-cased album. "" when there is no album. */
    fun albumKey(albumArtist: String, artist: String, album: String): String =
        com.iwankurnia.music.core.model.AlbumKeys.of(albumArtist, artist, album)

    /**
     * MediaStore fills an untagged file's album with its folder's name ("Download"). When the album
     * is just the folder the song sits in and nobody is named as artist, it is no album at all ("").
     * [album], [artist] and [albumArtist] are already cleaned ("<unknown>" is "").
     */
    fun albumOrNone(album: String, artist: String, albumArtist: String, relativePath: String?): String {
        if (album.isEmpty() || artist.isNotBlank() || albumArtist.isNotBlank()) return album
        val folder = folderName(folderOf(relativePath))
        return if (folder.isNotEmpty() && album.equals(folder, ignoreCase = true)) "" else album
    }

    /** MediaStore's RELATIVE_PATH ("Music/Kite Radio/") as a folder: no leading or trailing slash. */
    fun folderOf(relativePath: String?): String =
        (relativePath ?: "").replace('\\', '/').trim('/').split('/').filter { it.isNotEmpty() }.joinToString("/")

    /** The folder part of an absolute or relative file path ("Music/a/b.mp3" → "Music/a"). */
    fun parentFolder(path: String): String = folderOf(path.replace('\\', '/').substringBeforeLast('/', ""))

    /** The last segment of a folder ("Music/Kite Radio" → "Kite Radio"), "" for the root. */
    fun folderName(folder: String): String = folderOf(folder).substringAfterLast('/')

    /** The direct child of [parent] that [folder] lies in, or null when [folder] is not below it. */
    fun childOf(parent: String, folder: String): String? {
        val p = folderOf(parent)
        val f = folderOf(folder)
        if (p.isEmpty()) return f.substringBefore('/').ifEmpty { null }
        if (!f.startsWith("$p/")) return null
        return p + "/" + f.removePrefix("$p/").substringBefore('/')
    }

    /** True when [folder] is [parent] itself or anywhere below it. */
    fun isWithin(folder: String, parent: String): Boolean {
        val p = folderOf(parent)
        val f = folderOf(folder)
        return p.isEmpty() || f == p || f.startsWith("$p/")
    }

    /** Left out by "Skip short files"? Unknown durations (0) are kept. */
    fun isShort(durationMs: Long, skipShortFiles: Boolean): Boolean = skipShortFiles && durationMs in 1 until SHORT_FILE_MS

    /** An entry of AppSettings.excludedFolders: "<source>:<sourceId>:<folder>"; an empty folder leaves the whole source out. */
    fun exclusionKey(source: SourceKind, sourceId: String, folder: String): String = "${source.name}:$sourceId:${folderOf(folder)}"

    data class Exclusion(val source: SourceKind, val sourceId: String, val folder: String)

    fun parseExclusion(key: String): Exclusion? {
        val first = key.indexOf(':')
        if (first <= 0) return null
        val second = key.indexOf(':', first + 1)
        if (second < 0) return null
        val source = runCatching { SourceKind.valueOf(key.substring(0, first)) }.getOrNull() ?: return null
        return Exclusion(source, key.substring(first + 1, second), folderOf(key.substring(second + 1)))
    }

    /** Is [folder] of that source left out by [excluded] (the folder itself or one of its parents)? */
    fun isExcluded(excluded: Set<String>, source: SourceKind, sourceId: String, folder: String): Boolean =
        excluded.any { k ->
            val e = parseExclusion(k) ?: return@any false
            e.source == source && e.sourceId == sourceId && isWithin(folder, e.folder)
        }

    /** The whole source is switched off (Welcome's switches). */
    fun isSourceOff(excluded: Set<String>, source: SourceKind, sourceId: String): Boolean =
        exclusionKey(source, sourceId, "") in excluded

    /** Cached art for an album: "<sha-1 of the album key>.jpg", the same name every scan. */
    fun artFileName(albumKey: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(albumKey.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) } + ".jpg"
    }

    /** inSampleSize so a [w] × [h] picture decodes to no less than [target] px on its shorter side. */
    fun sampleSize(w: Int, h: Int, target: Int = ART_MAX_PX): Int {
        var s = 1
        while (minOf(w, h) / (s * 2) >= target) s *= 2
        return s
    }

    /** The `.lrc` beside a song: same base name ("01 Rain.flac" → "01 Rain.lrc"). */
    fun lrcNameFor(fileName: String): String = fileName.substringBeforeLast('.', fileName) + ".lrc"

    /** "01 Rain on Tin Roofs.flac" → "01 Rain on Tin Roofs". */
    fun baseName(fileName: String): String = fileName.substringBeforeLast('.', fileName)

    /** "flac" from a file name, upper-cased for badges ("FLAC"). */
    fun extensionBadge(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "")
        return if (ext.isEmpty() || ext.length > 5) "AUDIO" else ext.uppercase(Locale.ROOT)
    }

    /** MediaStore's TRACK packs the disc in the thousands (2003 = disc 2, track 3). */
    fun trackOf(track: Int): Int = if (track >= 1000) track % 1000 else track.coerceAtLeast(0)

    /** Disc from DISC_NUMBER ("2", "2/3"), else from TRACK's thousands; 0 when unknown. */
    fun discOf(discNumber: String?, track: Int): Int =
        leadingInt(discNumber) ?: if (track >= 1000) track / 1000 else 0

    /** "3/12" → 3, " 07 " → 7, "" → null. */
    fun leadingInt(s: String?): Int? = s?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull()

    /** MediaStore's "<unknown>" placeholders count as empty. */
    fun clean(s: String?): String {
        val t = s?.trim() ?: return ""
        return if (t.equals("<unknown>", ignoreCase = true)) "" else t
    }

    /** "-6.54 dB", "+1.2", "-6,54 dB" → the number; null when it does not parse. */
    fun parseReplayGain(value: String?): Float? {
        val v = value?.trim()?.replace(',', '.') ?: return null
        val m = Regex("""^\+?(-?\d+(?:\.\d+)?)""").find(v) ?: return null
        return m.groupValues[1].toFloatOrNull()
    }

    /** Pulls track and album gain out of a tag's (name, value) pairs, whatever the format calls them. */
    fun replayGainOf(fields: List<Pair<String, String>>): Pair<Float?, Float?> {
        fun find(suffix: String) = fields.firstOrNull { (k, _) -> k.lowercase(Locale.ROOT).trim().endsWith(suffix) }?.second
        return parseReplayGain(find("replaygain_track_gain")) to parseReplayGain(find("replaygain_album_gain"))
    }

    private val lossless = setOf("FLAC", "WAV", "ALAC", "AIFF", "APE", "WV", "DSD")

    /** Short format name from the mime type, the file name helping where the mime is vague. */
    fun formatName(mime: String, fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        val m = mime.lowercase(Locale.ROOT)
        return when {
            "flac" in m || ext == "flac" -> "FLAC"
            ext == "opus" || "opus" in m -> "Opus"
            "ogg" in m || "vorbis" in m || ext == "ogg" -> "Ogg"
            "mpeg" in m && ext != "m4a" || ext == "mp3" -> "MP3"
            ext == "alac" -> "ALAC"
            "wav" in m || ext == "wav" -> "WAV"
            "aiff" in m || ext == "aif" || ext == "aiff" -> "AIFF"
            "wma" in m || ext == "wma" -> "WMA"
            "ape" in m || ext == "ape" -> "APE"
            "wavpack" in m || ext == "wv" -> "WV"
            "dsd" in m || ext == "dsf" || ext == "dff" -> "DSD"
            "mp4" in m || "aac" in m || "m4a" in m || ext == "m4a" || ext == "aac" -> "AAC"
            ext.isNotEmpty() -> ext.uppercase(Locale.ROOT)
            else -> "Audio"
        }
    }

    /** "FLAC 24-bit", "MP3 320 kbps", "Opus". */
    fun formatLabel(mime: String, fileName: String, bitrate: Int, bitsPerSample: Int): String {
        val name = formatName(mime, fileName)
        return when {
            name in lossless && bitsPerSample > 0 -> "$name $bitsPerSample-bit"
            name !in lossless && bitrate > 0 -> "$name ${(bitrate + 500) / 1000} kbps"
            else -> name
        }
    }

    /** The section letter for a name: A–Z (accents dropped), "#" for anything else. */
    fun letterOf(name: String): String {
        val c = Normalizer.normalize(name.trim().take(1), Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: return "#"
        return if (c in 'A'..'Z') c.toString() else "#"
    }

    /** Where [query] occurs in [text], ignoring case: start/end pairs, for highlighting. */
    fun matchRanges(text: String, query: String): List<IntRange> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = mutableListOf<IntRange>()
        var from = 0
        while (true) {
            val i = text.indexOf(q, from, ignoreCase = true)
            if (i < 0) break
            out += i until i + q.length
            from = i + q.length
        }
        return out
    }

    private val lrcTag = Regex("""\[[^\]]*]""")
    private val lrcMeta = Regex("""^\s*\[(ar|ti|al|au|by|re|ve|length|offset|#)\s*:.*]\s*$""", RegexOption.IGNORE_CASE)

    /** Plain lyric lines from an `.lrc` (or plain) text: timestamps and header tags removed, blanks dropped. */
    fun lyricLines(text: String): List<String> =
        text.lineSequence()
            .filterNot { lrcMeta.matches(it) }
            .map { it.replace(lrcTag, "").replace(Regex("""<\d+:\d+(?:\.\d+)?>"""), "").trim() }
            .filter { it.isNotEmpty() }
            .toList()

    /** The first lyric line holding [query], shortened around the match, or null. */
    fun lyricSnippet(lines: List<String>, query: String, max: Int = 48): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val line = lines.firstOrNull { it.contains(q, ignoreCase = true) } ?: return null
        if (line.length <= max) return line
        val i = line.indexOf(q, ignoreCase = true)
        val start = (i - (max - q.length) / 2).coerceIn(0, (line.length - max).coerceAtLeast(0))
        val cut = line.substring(start, (start + max).coerceAtMost(line.length))
        return (if (start > 0) "…" else "") + cut.trim() + (if (start + max < line.length) "…" else "")
    }

    /** "Phone and Home NAS", "Phone, SD card and Home NAS". */
    fun joinNames(names: List<String>): String = when (names.size) {
        0 -> ""
        1 -> names[0]
        else -> names.dropLast(1).joinToString(", ") + " and " + names.last()
    }

    /** "1 song", "19 songs"; "1 album", "2 albums". */
    fun count(n: Int, one: String, many: String = one + "s"): String =
        if (n == 1) "1 $one" else String.format(Locale.UK, "%,d %s", n, many)

    /** "35 minutes", "1 hour", "71 hours", "6 h played" helpers. */
    fun minutesLabel(ms: Long): String {
        val min = (ms + 30_000) / 60_000
        return when {
            min < 60 -> count(min.toInt(), "minute")
            else -> {
                val h = min / 60
                val m = min % 60
                if (m == 0L || h >= 10) count(h.toInt(), "hour") else "${count(h.toInt(), "hour")} ${count(m.toInt(), "minute")}"
            }
        }
    }

    /** "71 hours" for a whole library (rounded down under 1 h to minutes). */
    fun hoursLabel(ms: Long): String {
        val h = ms / 3_600_000
        return if (h < 1) minutesLabel(ms) else count(h.toInt(), "hour")
    }
}
