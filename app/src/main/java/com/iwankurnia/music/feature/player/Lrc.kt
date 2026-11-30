package com.iwankurnia.music.feature.player

/** One line of lyrics. [timeMs] is -1 for plain (unsynced) lyrics. */
data class LyricLine(val timeMs: Long, val text: String)

/**
 * Parsed lyrics. [synced] when the lines carry timestamps; [tags] holds the LRC metadata tags
 * (ar, ti, al, by, length, ...); [fileOffsetMs] is the file's own `[offset:]`, already applied to
 * the line times.
 */
data class Lyrics(
    val lines: List<LyricLine>,
    val synced: Boolean,
    val tags: Map<String, String> = emptyMap(),
    val fileOffsetMs: Long = 0,
) {
    val isEmpty: Boolean get() = lines.none { it.text.isNotBlank() }

    companion object {
        val NONE = Lyrics(emptyList(), synced = false)
    }
}

/**
 * LRC parser. Handles `[mm:ss]`, `[mm:ss.x]`, `[mm:ss.xx]`, `[mm:ss.xxx]` and `[mm:ss:xx]`,
 * several timestamps in front of one line, the metadata tags, `[offset:±ms]` (a positive offset
 * shows the lines sooner, as the format says) and enhanced word timings (`<mm:ss.xx>`, dropped).
 * Text without any timestamps comes back as plain lyrics.
 */
object Lrc {
    private val TIME = Regex("""^\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val TAG = Regex("""^\[([A-Za-z#][A-Za-z0-9_#-]*):([^\]]*)]""")
    private val WORD_TIME = Regex("""<\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

    fun parse(text: String): Lyrics {
        val tags = linkedMapOf<String, String>()
        val timed = mutableListOf<Pair<Long, String>>()
        val plain = mutableListOf<String>()
        text.removePrefix("﻿").lineSequence().forEach { raw ->
            var line = raw.trim()
            val times = mutableListOf<Long>()
            var isTag = false
            while (line.startsWith("[")) {
                val t = TIME.find(line)
                if (t != null) {
                    times += toMs(t.groupValues[1], t.groupValues[2], t.groupValues[3])
                    line = line.substring(t.range.last + 1)
                    continue
                }
                val g = TAG.find(line)
                if (g != null && times.isEmpty()) {
                    tags[g.groupValues[1].lowercase()] = g.groupValues[2].trim()
                    isTag = true
                    line = line.substring(g.range.last + 1).trim()
                    continue
                }
                break
            }
            val body = line.replace(WORD_TIME, "").replace(Regex("\\s+"), " ").trim()
            when {
                times.isNotEmpty() -> times.forEach { timed += it to body }
                isTag -> Unit
                else -> plain += body
            }
        }
        val offset = tags["offset"]?.trim()?.removePrefix("+")?.toLongOrNull() ?: 0L
        if (timed.isNotEmpty()) {
            val lines = timed
                .map { (t, s) -> LyricLine((t - offset).coerceAtLeast(0), s) }
                .sortedBy { it.timeMs } // stable: lines that share a time keep their order
            return Lyrics(lines, synced = true, tags = tags, fileOffsetMs = offset)
        }
        // Plain lyrics: keep paragraph breaks, drop leading and trailing blank lines.
        val trimmed = plain.dropWhile { it.isBlank() }.dropLastWhile { it.isBlank() }
        return Lyrics(trimmed.map { LyricLine(-1, it) }, synced = false, tags = tags)
    }

    /** "5" = 500 ms, "45" = 450 ms, "456" = 456 ms. */
    private fun toMs(min: String, sec: String, frac: String): Long {
        val f = if (frac.isEmpty()) 0L else frac.padEnd(3, '0').take(3).toLong()
        return min.toLong() * 60_000 + sec.toLong() * 1000 + f
    }

    /**
     * Index of the line playing at [positionMs] (the last line that has started), or -1 before the
     * first line. [lines] are sorted by time.
     */
    fun indexAt(lines: List<LyricLine>, positionMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].timeMs <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    /** "As timed in the file" or "Shifted −0.5 s, saved for this song". */
    fun offsetLabel(offsetMs: Long): String {
        if (offsetMs == 0L) return "As timed in the file"
        val sign = if (offsetMs > 0) "+" else "−"
        return "Shifted $sign${String.format(java.util.Locale.UK, "%.1f", kotlin.math.abs(offsetMs) / 1000.0)} s, saved for this song"
    }
}
