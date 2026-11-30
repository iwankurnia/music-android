package com.iwankurnia.music.feature.collections

import com.iwankurnia.music.feature.collections.stats.SourceShare
import com.iwankurnia.music.feature.collections.stats.StatsPeriod
import com.iwankurnia.music.feature.collections.stats.StatsPeriods
import com.iwankurnia.music.feature.collections.stats.StatsRepo
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatsPeriodsTest {
    private val zone = ZoneId.of("Asia/Jakarta")
    private fun at(y: Int, mo: Int, d: Int, h: Int = 0, mi: Int = 0) = LocalDateTime.of(y, mo, d, h, mi).atZone(zone).toInstant().toEpochMilli()

    @Test fun `week starts on Monday and shows the days so far`() {
        // 30 Nov 2026 is a Monday.
        val mon = StatsPeriods.range(StatsPeriod.WEEK, at(2026, 11, 30, 10), zone)
        assertEquals(at(2026, 11, 30), mon.start)
        assertEquals(at(2026, 12, 7), mon.end)
        assertEquals(listOf("Today"), mon.buckets.map { it.label })

        val wed = StatsPeriods.range(StatsPeriod.WEEK, at(2026, 12, 2, 8), zone)
        assertEquals(at(2026, 11, 30), wed.start)
        assertEquals(listOf("Mon", "Tue", "Today"), wed.buckets.map { it.label })
        assertEquals(at(2026, 12, 1), wed.buckets[1].start)
        assertEquals(at(2026, 12, 2), wed.buckets[1].end)
        assertTrue(wed.buckets.last().current)

        // Sunday just before midnight still belongs to the week that began on Monday.
        val sun = StatsPeriods.range(StatsPeriod.WEEK, at(2026, 12, 6, 23, 59), zone)
        assertEquals(at(2026, 11, 30), sun.start)
        assertEquals(7, sun.buckets.size)
        assertEquals("This week", sun.chartCaption)
    }

    @Test fun `month splits into sevens with the current one last`() {
        val r = StatsPeriods.range(StatsPeriod.MONTH, at(2026, 11, 30, 10), zone)
        assertEquals(at(2026, 11, 1), r.start)
        assertEquals(at(2026, 12, 1), r.end)
        assertEquals(listOf("W1", "W2", "W3", "W4", "Now"), r.buckets.map { it.label })
        assertEquals(at(2026, 11, 29), r.buckets[4].start)
        assertEquals(at(2026, 12, 1), r.buckets[4].end)
        assertEquals(at(2026, 11, 8), r.buckets[1].start)
        assertEquals("November", r.chartCaption)
        assertEquals("Hours per week", r.chartTitle)

        // February 2026 has 28 days: four weeks exactly; on the 10th only two so far.
        val feb = StatsPeriods.range(StatsPeriod.MONTH, at(2026, 2, 28, 12), zone)
        assertEquals(listOf("W1", "W2", "W3", "Now"), feb.buckets.map { it.label })
        assertEquals(at(2026, 3, 1), feb.end)
        val early = StatsPeriods.range(StatsPeriod.MONTH, at(2026, 2, 10), zone)
        assertEquals(listOf("W1", "Now"), early.buckets.map { it.label })
    }

    @Test fun `year has the months so far`() {
        val r = StatsPeriods.range(StatsPeriod.YEAR, at(2026, 11, 30, 10), zone)
        assertEquals(at(2026, 1, 1), r.start)
        assertEquals(at(2027, 1, 1), r.end)
        assertEquals(11, r.buckets.size)
        assertEquals("J", r.buckets[0].label)
        assertEquals("N", r.buckets[10].label)
        assertTrue(r.buckets[10].current)
        assertEquals(at(2026, 3, 1), r.buckets[2].start)
        assertEquals("2026", r.chartCaption)
    }

    @Test fun `all time runs from the first play`() {
        val r = StatsPeriods.range(StatsPeriod.ALL, at(2026, 11, 30), zone, firstPlay = at(2024, 6, 1))
        assertEquals(0L, r.start)
        assertEquals(listOf("2024", "2025", "2026"), r.buckets.map { it.label })
        assertEquals("Since 2024", r.chartCaption)
        assertEquals("since you started", r.totalSuffix)
        assertEquals(listOf("2026"), StatsPeriods.range(StatsPeriod.ALL, at(2026, 11, 30), zone).buckets.map { it.label })
        // Never more than eight bars.
        assertEquals(8, StatsPeriods.range(StatsPeriod.ALL, at(2026, 1, 2), zone, firstPlay = at(2010, 1, 1)).buckets.size)
    }

    @Test fun `plays land in the bar their time falls in`() {
        val r = StatsPeriods.range(StatsPeriod.MONTH, at(2026, 11, 30, 10), zone)
        val plays = listOf(
            at(2026, 11, 1) to 1000L, // first instant of W1
            at(2026, 11, 7, 23, 59) to 2000L, // end of W1
            at(2026, 11, 8) to 4000L, // first instant of W2
            at(2026, 11, 30, 9) to 8000L, // now
            at(2026, 10, 31, 23, 59) to 16000L, // last month: left out
            at(2026, 12, 1) to 32000L, // next month: left out
        )
        assertEquals(listOf(3000L, 4000L, 0L, 0L, 8000L), StatsPeriods.bucketTotals(r.buckets, plays))
    }

    @Test fun `totals read like the canvas`() {
        assertEquals("6 h 05 min", StatsPeriods.formatTotal((6 * 60 + 5) * 60_000L))
        assertEquals("31 h 20 min", StatsPeriods.formatTotal((31 * 60 + 20) * 60_000L + 59_000))
        assertEquals("288 h", StatsPeriods.formatTotal(288 * 3_600_000L + 30 * 60_000L))
        assertEquals("25 min", StatsPeriods.formatTotal(25 * 60_000L))
        assertEquals("0 min", StatsPeriods.formatTotal(0))
        assertEquals("5 hours", StatsPeriods.spokenHours(5 * 3_600_000L))
        assertEquals("1.5 hours", StatsPeriods.spokenHours(90 * 60_000L))
        assertEquals("1 hour", StatsPeriods.spokenHours(60 * 60_000L))
        assertEquals("40 minutes", StatsPeriods.spokenHours(40 * 60_000L))
    }

    @Test fun `source shares add up to 100 and merge past three`() {
        assertEquals(listOf(58, 31, 11), StatsPeriods.percentages(listOf(580, 310, 110)))
        assertEquals(100, StatsPeriods.percentages(listOf(1, 1, 1)).sum())
        assertEquals(listOf(0, 0), StatsPeriods.percentages(listOf(0, 0)))
        val merged = StatsRepo.mergeSources(
            listOf(SourceShare("PHONE", 10), SourceShare("NAS:a", 50), SourceShare("PHONE", 5), SourceShare("SD", 7), SourceShare("USB", 3), SourceShare("NAS:b", 2), SourceShare("X", 0)),
        )
        assertEquals(listOf("NAS:a", "PHONE", "SD", "OTHER"), merged.map { it.key })
        assertEquals(listOf(50L, 15L, 7L, 5L), merged.map { it.ms })
    }
}
