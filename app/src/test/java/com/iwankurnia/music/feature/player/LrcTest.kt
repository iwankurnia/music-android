package com.iwankurnia.music.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LrcTest {
    @Test fun parsesHundredthsAndSortsByTime() {
        val l = Lrc.parse("[00:12.50]second\n[00:01.00]first\n")
        assertTrue(l.synced)
        assertEquals(listOf(LyricLine(1000, "first"), LyricLine(12500, "second")), l.lines)
    }

    @Test fun precisionVariants() {
        val l = Lrc.parse("[01:02]a\n[01:02.5]b\n[01:02.45]c\n[01:02.456]d\n[01:02:45]e")
        assertEquals(listOf(62000L, 62450L, 62450L, 62456L, 62500L), l.lines.map { it.timeMs })
        // Lines that share a time keep their file order.
        assertEquals(listOf("a", "c", "e", "d", "b"), l.lines.map { it.text })
    }

    @Test fun severalTimestampsOnOneLine() {
        val l = Lrc.parse("[00:10.00][00:40.00]chorus\n[00:20.00]verse")
        assertEquals(listOf(10000L to "chorus", 20000L to "verse", 40000L to "chorus"), l.lines.map { it.timeMs to it.text })
    }

    @Test fun metadataTagsAreKeptOutOfTheLines() {
        val l = Lrc.parse("[ar:Kite Radio]\n[ti:Low Tide FM]\n[al:Monsoon Static]\n[by:me]\n[length:05:10]\n[00:01.00]hello")
        assertEquals("Kite Radio", l.tags["ar"])
        assertEquals("Low Tide FM", l.tags["ti"])
        assertEquals("05:10", l.tags["length"])
        assertEquals(1, l.lines.size)
    }

    @Test fun positiveOffsetShowsLinesSooner() {
        val l = Lrc.parse("[offset:+500]\n[00:10.00]a\n[00:00.20]b")
        assertEquals(500L, l.fileOffsetMs)
        assertEquals(listOf(0L, 9500L), l.lines.map { it.timeMs })
    }

    @Test fun negativeOffsetShowsLinesLater() {
        val l = Lrc.parse("[offset:-250]\n[00:10.00]a")
        assertEquals(10250L, l.lines.single().timeMs)
    }

    @Test fun wordTimingsAreDropped() {
        val l = Lrc.parse("[00:05.00]<00:05.00>low <00:05.40>tide")
        assertEquals("low tide", l.lines.single().text)
    }

    @Test fun emptyTimedLinesStay() {
        val l = Lrc.parse("[00:05.00]sing\n[00:09.00]\n[00:12.00]again")
        assertEquals(3, l.lines.size)
        assertEquals("", l.lines[1].text)
    }

    @Test fun textWithoutTimestampsIsPlain() {
        val l = Lrc.parse("\n\nThe kettle sings\n\nthe city hums\n\n")
        assertFalse(l.synced)
        assertEquals(listOf("The kettle sings", "", "the city hums"), l.lines.map { it.text })
        assertTrue(l.lines.all { it.timeMs == -1L })
    }

    @Test fun byteOrderMarkAndWindowsLineEnds() {
        val l = Lrc.parse("﻿[00:01.00]a\r\n[00:02.00]b\r\n")
        assertEquals(listOf("a", "b"), l.lines.map { it.text })
    }

    @Test fun indexAtFindsTheLineThatHasStarted() {
        val lines = Lrc.parse("[00:01.00]a\n[00:05.00]b\n[00:09.00]c").lines
        assertEquals(-1, Lrc.indexAt(lines, 500))
        assertEquals(0, Lrc.indexAt(lines, 1000))
        assertEquals(1, Lrc.indexAt(lines, 8999))
        assertEquals(2, Lrc.indexAt(lines, 60_000))
        assertEquals(-1, Lrc.indexAt(emptyList(), 1000))
    }

    @Test fun offsetLabels() {
        assertEquals("As timed in the file", Lrc.offsetLabel(0))
        assertEquals("Shifted −0.5 s, saved for this song", Lrc.offsetLabel(-500))
        assertEquals("Shifted +1.0 s, saved for this song", Lrc.offsetLabel(1000))
    }
}
