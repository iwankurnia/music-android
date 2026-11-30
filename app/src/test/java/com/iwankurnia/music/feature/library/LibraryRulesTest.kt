package com.iwankurnia.music.feature.library

import com.iwankurnia.music.core.model.SourceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRulesTest {

    @Test fun albumKeyPrefersAlbumArtistAndLowerCases() {
        assertEquals("kite radio|monsoon static", LibraryRules.albumKey("Kite Radio", "Someone Else", "Monsoon Static"))
        assertEquals("sari wening|slow fern", LibraryRules.albumKey("", "Sari Wening", "Slow Fern"))
        assertEquals("sari wening|slow fern", LibraryRules.albumKey("  ", " Sari Wening ", " Slow Fern "))
        assertEquals("", LibraryRules.albumKey("Kite Radio", "Kite Radio", ""))
        assertEquals("|untitled", LibraryRules.albumKey("", "", "Untitled"))
    }

    @Test fun folderNameAsAlbumOfAnUntaggedFileIsNoAlbum() {
        assertEquals("", LibraryRules.albumOrNone("Download", "", "", "Download/"))
        assertEquals("", LibraryRules.albumOrNone("download", "", "", "Music/Download/"))
        // Someone is named: the album is believed.
        assertEquals("Download", LibraryRules.albumOrNone("Download", "Kite Radio", "", "Download/"))
        assertEquals("Download", LibraryRules.albumOrNone("Download", "", "Kite Radio", "Download/"))
        // A real album name that is not the folder stays.
        assertEquals("Slow Fern", LibraryRules.albumOrNone("Slow Fern", "", "", "Download/"))
        assertEquals("", LibraryRules.albumOrNone("", "", "", "Download/"))
    }

    @Test fun folderOfDropsSlashes() {
        assertEquals("Music/Kite Radio/Monsoon Static", LibraryRules.folderOf("Music/Kite Radio/Monsoon Static/"))
        assertEquals("Music", LibraryRules.folderOf("/Music/"))
        assertEquals("", LibraryRules.folderOf(null))
        assertEquals("", LibraryRules.folderOf("/"))
        assertEquals("a/b", LibraryRules.folderOf("a//b/"))
        assertEquals("Music/a", LibraryRules.parentFolder("Music/a/b.mp3"))
        assertEquals("", LibraryRules.parentFolder("b.mp3"))
        assertEquals("Monsoon Static", LibraryRules.folderName("Music/Kite Radio/Monsoon Static"))
    }

    @Test fun childAndWithin() {
        assertEquals("Music", LibraryRules.childOf("", "Music/Kite Radio"))
        assertEquals("Music/Kite Radio", LibraryRules.childOf("Music", "Music/Kite Radio/Monsoon Static"))
        assertNull(LibraryRules.childOf("Music", "Music"))
        assertNull(LibraryRules.childOf("Music", "Musical/x"))
        assertTrue(LibraryRules.isWithin("Music/a", "Music"))
        assertTrue(LibraryRules.isWithin("Music", "Music"))
        assertTrue(LibraryRules.isWithin("anything", ""))
        assertFalse(LibraryRules.isWithin("Musical", "Music"))
    }

    @Test fun shortFileRule() {
        assertTrue(LibraryRules.isShort(12_000, true))
        assertFalse(LibraryRules.isShort(30_000, true))
        assertFalse(LibraryRules.isShort(12_000, false))
        assertFalse("unknown duration is kept", LibraryRules.isShort(0, true))
    }

    @Test fun exclusions() {
        val key = LibraryRules.exclusionKey(SourceKind.PHONE, "", "Music/Voice notes/")
        assertEquals("PHONE::Music/Voice notes", key)
        val set = setOf(key, LibraryRules.exclusionKey(SourceKind.SD, "1a2b-3c4d", ""))
        assertTrue(LibraryRules.isExcluded(set, SourceKind.PHONE, "", "Music/Voice notes/2026"))
        assertFalse(LibraryRules.isExcluded(set, SourceKind.PHONE, "", "Music/Voice"))
        assertTrue(LibraryRules.isExcluded(set, SourceKind.SD, "1a2b-3c4d", "anything/at/all"))
        assertFalse(LibraryRules.isExcluded(set, SourceKind.SD, "other", "Music"))
        assertTrue(LibraryRules.isSourceOff(set, SourceKind.SD, "1a2b-3c4d"))
        assertFalse(LibraryRules.isSourceOff(set, SourceKind.PHONE, ""))
        val e = LibraryRules.parseExclusion("NAS:loc:7:/Music")
        assertEquals(SourceKind.NAS, e?.source)
        assertNull(LibraryRules.parseExclusion("bogus"))
    }

    @Test fun artFileNamingIsStableAndDistinct() {
        val a = LibraryRules.artFileName("kite radio|monsoon static")
        assertEquals(a, LibraryRules.artFileName("kite radio|monsoon static"))
        assertNotEquals(a, LibraryRules.artFileName("kite radio|night ferry ep"))
        assertTrue(a.matches(Regex("[0-9a-f]{40}\\.jpg")))
    }

    @Test fun sampleSizeKeepsAtLeastTarget() {
        assertEquals(1, LibraryRules.sampleSize(500, 500))
        assertEquals(1, LibraryRules.sampleSize(1000, 1000))
        assertEquals(2, LibraryRules.sampleSize(1200, 1400))
        assertEquals(4, LibraryRules.sampleSize(3000, 2400))
    }

    @Test fun trackAndDisc() {
        assertEquals(3, LibraryRules.trackOf(2003))
        assertEquals(7, LibraryRules.trackOf(7))
        assertEquals(2, LibraryRules.discOf(null, 2003))
        assertEquals(1, LibraryRules.discOf("1/2", 2003))
        assertEquals(0, LibraryRules.discOf("", 5))
        assertEquals(3, LibraryRules.leadingInt("3/12"))
        assertEquals("", LibraryRules.clean("<unknown>"))
    }

    @Test fun replayGain() {
        assertEquals(-6.54f, LibraryRules.parseReplayGain("-6.54 dB")!!, 0.001f)
        assertEquals(1.2f, LibraryRules.parseReplayGain("+1.2 dB")!!, 0.001f)
        assertEquals(-3.5f, LibraryRules.parseReplayGain("-3,5")!!, 0.001f)
        assertNull(LibraryRules.parseReplayGain("loud"))
        val (t, a) = LibraryRules.replayGainOf(
            listOf("TXXX:REPLAYGAIN_TRACK_GAIN" to "-7.10 dB", "----:com.apple.iTunes:replaygain_album_gain" to "-8.00 dB"),
        )
        assertEquals(-7.1f, t!!, 0.001f)
        assertEquals(-8f, a!!, 0.001f)
    }

    @Test fun formats() {
        assertEquals("FLAC 24-bit", LibraryRules.formatLabel("audio/flac", "a.flac", 900_000, 24))
        assertEquals("MP3 320 kbps", LibraryRules.formatLabel("audio/mpeg", "a.mp3", 320_000, 0))
        assertEquals("Opus", LibraryRules.formatLabel("audio/ogg", "a.opus", 0, 0))
        assertEquals("AAC 256 kbps", LibraryRules.formatLabel("audio/mp4", "a.m4a", 256_000, 0))
        assertEquals("FLAC", LibraryRules.extensionBadge("01 Rain.flac"))
        assertEquals("01 Rain.lrc", LibraryRules.lrcNameFor("01 Rain.flac"))
    }

    @Test fun letters() {
        assertEquals("A", LibraryRules.letterOf("afterglow"))
        assertEquals("E", LibraryRules.letterOf("Éclair"))
        assertEquals("#", LibraryRules.letterOf("99 Luftballons"))
        assertEquals("#", LibraryRules.letterOf(""))
    }

    @Test fun matchesAndLyrics() {
        assertEquals(listOf(0..3, 13..16), LibraryRules.matchRanges("Kite Radio · kite", "kite"))
        assertTrue(LibraryRules.matchRanges("abc", " ").isEmpty())
        val lines = LibraryRules.lyricLines("[ar:Harbour Lights]\n[00:12.30]Paper kites over the harbour\n\n[00:15.00]<00:15.10>salt in the air")
        assertEquals(listOf("Paper kites over the harbour", "salt in the air"), lines)
        assertEquals("Paper kites over the harbour", LibraryRules.lyricSnippet(lines, "KITE"))
        assertNull(LibraryRules.lyricSnippet(lines, "ferry"))
    }

    @Test fun labels() {
        assertEquals("Phone and Home NAS", LibraryRules.joinNames(listOf("Phone", "Home NAS")))
        assertEquals("Phone, SD card and Home NAS", LibraryRules.joinNames(listOf("Phone", "SD card", "Home NAS")))
        assertEquals("1 song", LibraryRules.count(1, "song"))
        assertEquals("1,036 songs", LibraryRules.count(1036, "song"))
        assertEquals("35 minutes", LibraryRules.minutesLabel(35 * 60_000L))
        assertEquals("1 hour 5 minutes", LibraryRules.minutesLabel(65 * 60_000L))
        assertEquals("71 hours", LibraryRules.hoursLabel(71 * 3_600_000L + 1000))
    }
}
