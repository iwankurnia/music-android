package com.iwankurnia.music.feature.collections.stats

import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class StatsPeriod(val label: String) { WEEK("Week"), MONTH("Month"), YEAR("Year"), ALL("All") }

/** One bar: [start, end) in epoch millis. [current] = the bar still filling up. */
data class Bucket(val label: String, val spoken: String, val start: Long, val end: Long, val current: Boolean)

/** A period's time range [start, end) and its bars. */
data class PeriodRange(
    val period: StatsPeriod,
    val start: Long,
    val end: Long,
    val buckets: List<Bucket>,
    /** "Hours per week". */
    val chartTitle: String,
    /** "November", "This week", "2026", "Since 2024". */
    val chartCaption: String,
    /** "this month", "since you started". */
    val totalSuffix: String,
)

/**
 * Calendar periods in the phone's time zone; weeks start on Monday (UK). Pure, so the boundaries
 * are unit-tested.
 */
object StatsPeriods {
    fun range(period: StatsPeriod, now: Long, zone: ZoneId = ZoneId.systemDefault(), firstPlay: Long? = null): PeriodRange {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
        return when (period) {
            StatsPeriod.WEEK -> {
                val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val days = (0 until 7).map { monday.plusDays(it.toLong()) }.filter { !it.isAfter(today) }
                PeriodRange(
                    period, ms(monday), ms(monday.plusDays(7)),
                    days.map { d ->
                        val name = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.UK)
                        val full = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.UK)
                        val cur = d == today
                        Bucket(if (cur) "Today" else name, if (cur) "today" else full, ms(d), ms(d.plusDays(1)), cur)
                    },
                    "Hours per day", "This week", "this week",
                )
            }
            StatsPeriod.MONTH -> {
                val first = today.withDayOfMonth(1)
                val next = first.plusMonths(1)
                // Weeks of the month in sevens: 1–7, 8–14, 15–21, 22–28, 29–end.
                val buckets = mutableListOf<Bucket>()
                var d = first
                var n = 1
                while (d.isBefore(next) && !d.isAfter(today)) {
                    val e = minOf(d.plusDays(7), next)
                    val cur = !today.isBefore(d) && today.isBefore(e)
                    buckets += Bucket(if (cur) "Now" else "W$n", if (cur) "this week" else "week $n", ms(d), ms(e), cur)
                    d = e; n++
                }
                PeriodRange(
                    period, ms(first), ms(next), buckets, "Hours per week",
                    first.month.getDisplayName(TextStyle.FULL, Locale.UK), "this month",
                )
            }
            StatsPeriod.YEAR -> {
                val first = today.withDayOfYear(1)
                val months = (0 until 12).map { first.plusMonths(it.toLong()) }.filter { !it.isAfter(today) }
                PeriodRange(
                    period, ms(first), ms(first.plusYears(1)),
                    months.map { m ->
                        val cur = m.month == today.month
                        Bucket(
                            m.month.getDisplayName(TextStyle.NARROW, Locale.UK),
                            if (cur) "this month" else m.month.getDisplayName(TextStyle.FULL, Locale.UK),
                            ms(m), ms(m.plusMonths(1)), cur,
                        )
                    },
                    "Hours per month", today.year.toString(), "this year",
                )
            }
            StatsPeriod.ALL -> {
                val firstYear = firstPlay?.let { Instant.ofEpochMilli(it).atZone(zone).year }?.coerceAtMost(today.year) ?: today.year
                // At most the last eight years as bars; the total still counts everything.
                val years = (maxOf(firstYear, today.year - 7)..today.year).toList()
                PeriodRange(
                    period, 0, ms(LocalDate.of(today.year + 1, 1, 1)),
                    years.map { y ->
                        val cur = y == today.year
                        Bucket(y.toString(), if (cur) "this year" else y.toString(), ms(LocalDate.of(y, 1, 1)), ms(LocalDate.of(y + 1, 1, 1)), cur)
                    },
                    "Hours per year", "Since $firstYear", "since you started",
                )
            }
        }
    }

    /** Listening time per bar from (played_at, ms_played) pairs; plays outside every bar are left out. */
    fun bucketTotals(buckets: List<Bucket>, plays: List<Pair<Long, Long>>): List<Long> {
        val totals = LongArray(buckets.size)
        plays.forEach { (at, ms) ->
            val i = buckets.indexOfFirst { at >= it.start && at < it.end }
            if (i >= 0) totals[i] += ms
        }
        return totals.toList()
    }

    /** "6 h 05 min", "25 min", "288 h" (minutes dropped from 100 hours on). */
    fun formatTotal(ms: Long): String {
        val minutes = ms / 60_000
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h >= 100 -> "$h h"
            h > 0 -> String.format(Locale.UK, "%d h %02d min", h, m)
            else -> "$m min"
        }
    }

    /** "5 hours", "1.5 hours", "40 minutes": the chart's spoken description. */
    fun spokenHours(ms: Long): String {
        val minutes = ms / 60_000
        if (minutes < 60) return if (minutes == 1L) "1 minute" else "$minutes minutes"
        val tenths = Math.round(ms / 360_000.0)
        val text = if (tenths % 10 == 0L) (tenths / 10).toString() else String.format(Locale.UK, "%.1f", tenths / 10.0)
        return if (text == "1") "1 hour" else "$text hours"
    }

    /** Shares that add up to 100 (largest remainder), for the sources bar. */
    fun percentages(values: List<Long>): List<Int> {
        val total = values.sum()
        if (total <= 0) return values.map { 0 }
        val raw = values.map { it * 100.0 / total }
        val floors = raw.map { it.toInt() }.toMutableList()
        var left = 100 - floors.sum()
        raw.withIndex().sortedByDescending { it.value - it.value.toInt() }.forEach { (i, _) -> if (left > 0) { floors[i]++; left-- } }
        return floors
    }
}

data class TopSong(val song: Song, val plays: Int)
data class TopArtist(val name: String, val plays: Int, val ms: Long, val artPath: String?)
/** A source in the listening share: [key] "PHONE", "SD", "USB" or "NAS:<id>". */
data class SourceShare(val key: String, val ms: Long)

data class StatsSnapshot(
    val range: PeriodRange,
    val totalMs: Long,
    val plays: Int,
    val bars: List<Long>,
    val topSongs: List<TopSong>,
    val topArtists: List<TopArtist>,
    val sources: List<SourceShare>,
)

/** Listening stats from the plays table (counted on this phone only). */
object StatsRepo {
    fun firstPlay(): Long? = Library.db.rawQuery("SELECT MIN(played_at) FROM plays", null).use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null }

    fun snapshot(period: StatsPeriod, now: Long = System.currentTimeMillis(), top: Int = 5): StatsSnapshot {
        val range = StatsPeriods.range(period, now, firstPlay = firstPlay())
        val a = arrayOf(range.start.toString(), range.end.toString())
        val db = Library.db
        val total = db.rawQuery("SELECT COALESCE(SUM(ms_played), 0), COALESCE(SUM(CASE WHEN skipped = 0 THEN 1 ELSE 0 END), 0) FROM plays WHERE played_at >= ? AND played_at < ?", a)
            .use { c -> if (c.moveToFirst()) c.getLong(0) to c.getInt(1) else 0L to 0 }
        val plays = db.rawQuery("SELECT played_at, ms_played FROM plays WHERE played_at >= ? AND played_at < ?", a)
            .use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getLong(1)) } }
        val songCols = Library.SONG_COLUMNS.split(',').joinToString(", ") { "s." + it.trim() }
        val topSongs = db.rawQuery(
            """SELECT $songCols, COUNT(*) AS n FROM plays pl JOIN songs s ON s.id = pl.song_id
               WHERE pl.played_at >= ? AND pl.played_at < ? AND pl.skipped = 0 AND s.hidden = 0
               GROUP BY pl.song_id ORDER BY n DESC, MAX(pl.played_at) DESC LIMIT $top""",
            a,
        ).use { c ->
            val n = Library.SONG_COLUMNS.split(',').size
            buildList { while (c.moveToNext()) add(TopSong(Library.songFrom(c), c.getInt(n))) }
        }
        val topArtists = db.rawQuery(
            """SELECT s.artist, COUNT(*) AS n, SUM(pl.ms_played), MAX(s.art_path) FROM plays pl JOIN songs s ON s.id = pl.song_id
               WHERE pl.played_at >= ? AND pl.played_at < ? AND pl.skipped = 0 AND s.artist != ''
               GROUP BY s.artist COLLATE NOCASE ORDER BY n DESC, 3 DESC LIMIT $top""",
            a,
        ).use { c -> buildList { while (c.moveToNext()) add(TopArtist(c.getString(0), c.getInt(1), c.getLong(2), c.getString(3))) } }
        val sources = db.rawQuery(
            """SELECT s.source, s.source_id, SUM(pl.ms_played) AS ms FROM plays pl JOIN songs s ON s.id = pl.song_id
               WHERE pl.played_at >= ? AND pl.played_at < ? GROUP BY s.source, s.source_id ORDER BY ms DESC""",
            a,
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val kind = c.getString(0)
                    add(SourceShare(if (kind == SourceKind.NAS.name) "NAS:" + c.getString(1) else kind, c.getLong(2)))
                }
            }
        }
        return StatsSnapshot(range, total.first, total.second, StatsPeriods.bucketTotals(range.buckets, plays), topSongs, topArtists, mergeSources(sources))
    }

    /** Phone sources merged across volumes, largest first; past three, the rest is "OTHER". */
    fun mergeSources(rows: List<SourceShare>, keep: Int = 3): List<SourceShare> {
        val merged = rows.groupBy { it.key }.map { (k, v) -> SourceShare(k, v.sumOf { it.ms }) }.filter { it.ms > 0 }.sortedByDescending { it.ms }
        if (merged.size <= keep) return merged
        return merged.take(keep) + SourceShare("OTHER", merged.drop(keep).sumOf { it.ms })
    }
}
