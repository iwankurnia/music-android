package com.iwankurnia.music.feature.sources

import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.sources.nas.NasProtocol
import com.iwankurnia.music.feature.sources.scan.ScanRules
import com.iwankurnia.music.feature.sources.shares.NasInclusion
import com.iwankurnia.music.feature.sources.shares.SharesRows
import com.iwankurnia.music.feature.sources.ui.FolderTarget
import com.iwankurnia.music.feature.sources.ui.FolderView
import com.iwankurnia.music.feature.sources.ui.agoLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanRulesTest {
    @Test fun `new shares from Files are included once, by default`() {
        assertEquals(listOf("c"), SharesRows.newlySeen(listOf("a", "b", "c"), setOf("a", "b")))
        assertTrue(SharesRows.newlySeen(listOf("a"), setOf("a", "gone")).isEmpty())
        // A share switched off stays off: it was seen before.
        assertTrue(SharesRows.newlySeen(listOf("off"), setOf("off")).isEmpty())
    }

    @Test fun `share switches follow Welcome's rules`() {
        val all = com.iwankurnia.music.core.data.AppSettings()
        // An empty list means every share is on.
        assertTrue(NasInclusion.isOn(all, "a"))
        val aOff = NasInclusion.set(all, "a", false)
        assertFalse(NasInclusion.isOn(aOff, "a"))
        assertTrue(NasInclusion.isOn(aOff, "b"))
        assertTrue("NAS:a:" in aOff.excludedFolders)
        assertTrue(NasInclusion.isOn(NasInclusion.set(aOff, "a", true), "a"))
        // A named list: only those, and switching the last one off never turns the rest on.
        val onlyB = all.copy(nasLocations = setOf("b"))
        assertFalse(NasInclusion.isOn(onlyB, "a"))
        val none = NasInclusion.set(onlyB, "b", false)
        assertFalse(NasInclusion.isOn(none, "a"))
        assertFalse(NasInclusion.isOn(none, "b"))
        val aOn = NasInclusion.set(onlyB, "a", true)
        assertTrue(NasInclusion.isOn(aOn, "a") && NasInclusion.isOn(aOn, "b"))
        // New shares are on by default either way.
        assertTrue(NasInclusion.isOn(NasInclusion.includeNew(onlyB, listOf("c")), "c"))
        assertTrue(NasInclusion.isOn(NasInclusion.includeNew(all, listOf("c")), "c"))
        // A whole source switched off is honoured by the scan's folder rule too.
        assertTrue(ScanRules.isExcluded(aOff.excludedFolders, SourceKind.NAS, "a", ""))
    }

    @Test fun `excluded folders cover their sub-folders only`() {
        val ex = setOf("NAS:loc1:Music/Voice notes", "PHONE::Music", "NAS:loc2:")
        assertTrue(ScanRules.isExcluded(ex, SourceKind.NAS, "loc1", "Music/Voice notes"))
        assertTrue(ScanRules.isExcluded(ex, SourceKind.NAS, "loc1", "Music/Voice notes/2024"))
        assertFalse(ScanRules.isExcluded(ex, SourceKind.NAS, "loc1", "Music/Voice notes and more"))
        assertFalse(ScanRules.isExcluded(ex, SourceKind.NAS, "loc1", "Music"))
        assertFalse(ScanRules.isExcluded(ex, SourceKind.NAS, "loc3", "Music"))
        assertTrue(ScanRules.isExcluded(ex, SourceKind.NAS, "loc2", "anything/at/all"))
        assertFalse(ScanRules.isExcluded(ex, SourceKind.NAS, "", "Music"))
    }

    @Test fun `provider rows become shares`() {
        val row = mapOf(
            "id" to "x1", "name" to "Home NAS", "protocol" to "SMB", "host" to "192.168.1.10", "port" to "445",
            "share" to "media", "path" to "/Music", "root_path" to "/Music", "user" to "iwan", "auth" to "password",
            "password" to "secret", "https" to "0",
        )
        val s = SharesRows.share { row[it] }!!
        assertEquals(NasProtocol.SMB, s.protocol)
        assertEquals("/Music", s.rootPath)
        assertEquals("secret", s.password)
        assertFalse(s.https)
        val dav = SharesRows.share { mapOf("id" to "d", "protocol" to "WEBDAV", "host" to "h", "https" to "1", "path" to "/dav")[it] }!!
        assertEquals(443, dav.port)
        assertEquals("/", dav.rootPath)
        assertTrue(dav.https)
        assertNull(SharesRows.share { mapOf("id" to "z", "protocol" to "FTP")[it] })
        assertNull(SharesRows.share { mapOf("protocol" to "SMB")[it] })
    }

    @Test fun `audio files and skipped folders`() {
        listOf("a.mp3", "b.FLAC", "c.m4a", "d.ogg", "e.opus", "f.wav", "g.aiff").forEach { assertTrue(it, ScanRules.isAudio(it)) }
        listOf("a.wma", "cover.jpg", "notes.lrc", "._a.mp3", "a").forEach { assertFalse(it, ScanRules.isAudio(it)) }
        listOf(".git", "@eaDir", "#recycle", "\$RECYCLE.BIN", "System Volume Information").forEach { assertTrue(it, ScanRules.skipFolder(it)) }
        assertFalse(ScanRules.skipFolder("Kite Radio"))
    }

    @Test fun `album keys match the library track`() {
        assertEquals("kite radio|monsoon static", ScanRules.albumKey("", "Kite Radio", "Monsoon Static"))
        assertEquals("various artists|now 99", ScanRules.albumKey("Various Artists", "Someone", "NOW 99"))
    }

    @Test fun `numbers, years and genres from tags`() {
        assertEquals(3, ScanRules.number("3/12"))
        assertEquals(7, ScanRules.number("07"))
        assertEquals(0, ScanRules.number(""))
        assertEquals(0, ScanRules.number(null))
        assertEquals(2019, ScanRules.year("2019"))
        assertEquals(2019, ScanRules.year("2019-04-02"))
        assertEquals(2019, ScanRules.year("20190402T000000.000Z"))
        assertEquals(0, ScanRules.year("unknown"))
        assertEquals("Rock", ScanRules.genre("(17)"))
        assertEquals("Indie", ScanRules.genre("(17)Indie"))
        assertEquals("Jazz", ScanRules.genre("8"))
        assertEquals("Gamelan", ScanRules.genre("Gamelan"))
    }

    @Test fun `titles and tracks from file names`() {
        assertEquals("Gold Coast", ScanRules.titleFromFile("01 - Gold Coast.flac"))
        assertEquals("Gold Coast", ScanRules.titleFromFile("01. Gold Coast.mp3"))
        assertEquals("Gold Coast", ScanRules.titleFromFile("1-03 Gold Coast.mp3"))
        assertEquals("Gold Coast", ScanRules.titleFromFile("Gold Coast.mp3"))
        assertEquals("1999", ScanRules.titleFromFile("1999.mp3"))
        assertEquals(1, ScanRules.trackFromFile("01 - Gold.flac"))
        assertEquals(3, ScanRules.trackFromFile("1-03 Gold.flac"))
        assertEquals(0, ScanRules.trackFromFile("1999.mp3"))
        assertEquals(0, ScanRules.trackFromFile("Gold.mp3"))
    }

    @Test fun `lyrics and covers beside a song`() {
        val names = listOf("01 Gold.flac", "01 Gold.LRC", "Folder.jpg", "back.jpg", "cover.png")
        assertEquals("01 Gold.LRC", ScanRules.lrcFor("01 Gold.flac", names))
        assertNull(ScanRules.lrcFor("02 Silver.flac", names))
        assertEquals("cover.png", ScanRules.coverIn(names))
        assertEquals("Folder.jpg", ScanRules.coverIn(listOf("Folder.jpg", "back.jpg")))
        assertNull(ScanRules.coverIn(listOf("back.jpg")))
    }

    @Test fun `names from folders`() {
        assertEquals("Kite Radio", ScanRules.artistFromFolder("Music/Kite Radio/Monsoon Static"))
        assertEquals("", ScanRules.artistFromFolder("Monsoon Static"))
        assertEquals("Monsoon Static", ScanRules.albumFromFolder("Music/Kite Radio/Monsoon Static"))
        assertEquals("", ScanRules.albumFromFolder(""))
    }

    private fun song(id: Long, folder: String, album: String, artist: String, size: Long = 1000) = Song(
        id = id, uri = "nas://x/$folder/$id.mp3", source = SourceKind.NAS, sourceId = "x", folder = folder, fileName = "$id.mp3",
        title = "Song $id", artist = artist, album = album, albumArtist = "", albumKey = ScanRules.albumKey("", artist, album),
        genre = "", year = 0, track = id.toInt(), disc = 0, durationMs = 1000, mime = "audio/mpeg", bitrate = 0, sampleRate = 0,
        bitsPerSample = 0, size = size, modified = 0, addedAt = 0, artPath = null, lrcPath = null, replayGainTrack = null, replayGainAlbum = null,
    )

    @Test fun `folders open albums, artists or themselves`() {
        val songs = listOf(
            song(1, "Kite Radio/Monsoon Static", "Monsoon Static", "Kite Radio"),
            song(2, "Kite Radio/Monsoon Static", "Monsoon Static", "Kite Radio"),
            song(3, "Kite Radio/Paper Lanterns", "Paper Lanterns", "Kite Radio"),
            song(4, "Mixes", "Mix A", "A"),
            song(5, "Mixes", "Mix B", "B"),
            song(6, "", "Loose", "C"),
        )
        val top = FolderView.children("", songs)
        assertEquals(listOf("Kite Radio", "Mixes"), top.map { it.name })
        assertEquals(FolderTarget.Artist("Kite Radio"), FolderView.target(top[0]))
        assertEquals(FolderTarget.Inside("Mixes"), FolderView.target(top[1]))
        assertEquals("2 albums", FolderView.albumsLabel(top[0]))
        assertEquals(3000L, top[0].size)
        val inside = FolderView.children("Kite Radio", songs)
        assertEquals(FolderTarget.Album("kite radio|monsoon static"), FolderView.target(inside[0]))
        assertEquals(listOf(6L), FolderView.songsIn("", songs).map { it.id })
        assertEquals("On Home NAS › Music › Kite Radio", FolderView.breadcrumb("Home NAS", "Music", "Kite Radio"))
    }

    @Test fun `ago labels`() {
        val now = 1_800_000_000_000L
        assertEquals("just now", agoLabel(now - 20_000, now))
        assertEquals("10 min ago", agoLabel(now - 10 * 60_000, now))
        assertEquals("3 h ago", agoLabel(now - 3 * 3_600_000, now))
        assertEquals("", agoLabel(0, now))
    }
}
