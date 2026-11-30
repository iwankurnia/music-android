package com.iwankurnia.music.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistFilesTest {
    @Test fun knowsWhichAddressesNeedResolving() {
        assertTrue(PlaylistFiles.needsResolving("http://radio.example/listen.pls"))
        assertTrue(PlaylistFiles.needsResolving("http://radio.example/LISTEN.M3U?x=1"))
        assertTrue(PlaylistFiles.needsResolving("http://radio.example/a.asx"))
        assertFalse(PlaylistFiles.needsResolving("http://radio.example/live.m3u8"))
        assertFalse(PlaylistFiles.needsResolving("http://radio.example:8000/stream"))
        assertTrue(PlaylistFiles.isHlsUrl("https://x/y/master.m3u8?token=1"))
    }

    @Test fun plsTakesTheLowestNumberedFile() {
        val pls = "[playlist]\nNumberOfEntries=2\nFile2=http://two.example/stream\nTitle2=Two\n" +
            "File1=http://one.example:8000/stream\nTitle1=One\nVersion=2\n"
        assertEquals("http://one.example:8000/stream", PlaylistFiles.parsePls(pls))
        assertEquals("http://one.example:8000/stream", PlaylistFiles.firstStream("http://r.example/x.pls", pls))
    }

    @Test fun m3uSkipsCommentsAndBlankLines() {
        val m3u = "#EXTM3U\n\n#EXTINF:-1,Kopi Jazz\nhttp://kopi.example/aac\nhttp://kopi.example/mp3\n"
        assertEquals("http://kopi.example/aac", PlaylistFiles.parseM3u(m3u))
    }

    @Test fun hlsIsNotTreatedAsAnM3uList() {
        val hls = "#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=128000\nchunk.m3u8\n"
        assertTrue(PlaylistFiles.isHlsPlaylist(hls))
        assertNull(PlaylistFiles.parseM3u(hls))
    }

    @Test fun relativeEntriesResolveAgainstTheAddress() {
        assertEquals("http://r.example/live/stream.mp3", PlaylistFiles.firstStream("http://r.example/live/list.m3u", "stream.mp3"))
    }

    @Test fun asxAndContentTypeSniffing() {
        val asx = "<asx version=\"3.0\"><entry><ref href=\"http://asx.example/stream\" /></entry></asx>"
        assertEquals("http://asx.example/stream", PlaylistFiles.firstStream("http://r.example/listen", asx))
        assertEquals("http://p.example/s", PlaylistFiles.firstStream("http://r.example/listen", "File1=http://p.example/s", "audio/x-scpls"))
    }

    @Test fun emptyFilesGiveNothing() {
        assertNull(PlaylistFiles.firstStream("http://r.example/a.pls", ""))
        assertNull(PlaylistFiles.firstStream("http://r.example/a.m3u", "#EXTM3U\n"))
    }
}
