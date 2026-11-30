package com.iwankurnia.music.feature.sources

import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.feature.sources.nas.NasPaths
import com.iwankurnia.music.feature.sources.nas.NasProtocol
import com.iwankurnia.music.feature.sources.nas.NasShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NasPathsTest {
    private fun roundTrip(id: String, path: String) {
        val uri = NasUri.of(id, path)
        assertTrue(uri, NasUri.isNas(uri))
        assertEquals(id to path, NasUri.parse(uri))
    }

    @Test fun `nas uris survive spaces, unicode and reserved characters`() {
        roundTrip("loc-1", "/Music/Kite Radio/Monsoon Static/01 Gold Coast.flac")
        roundTrip("loc-1", "/Musik/Björk/Homogenic/Jóga.mp3")
        roundTrip("abc", "/音楽/坂本龍一/戦場のメリークリスマス.m4a")
        roundTrip("abc", "/Mixes/Night 🌙 Drive/a+b & c #1 (live) 100%?.opus")
        roundTrip("abc", "/a.flac")
    }

    @Test fun `nas uris are plain ascii and use %20 for spaces`() {
        val uri = NasUri.of("id", "/A B/ü.mp3")
        assertEquals("nas://id/A%20B/%C3%BC.mp3", uri)
        assertTrue(uri.all { it.code < 128 })
    }

    @Test fun `non nas uris are not parsed`() {
        assertNull(NasUri.parse("content://media/external/audio/1"))
        assertNull(NasUri.parse("nas://"))
        assertFalse(NasUri.isNas("file:///sdcard/a.mp3"))
    }

    @Test fun `paths normalise and join`() {
        assertEquals("/", NasPaths.normalise(""))
        assertEquals("/", NasPaths.normalise("//"))
        assertEquals("/a/b", NasPaths.normalise("a//b/./"))
        assertEquals("/a/b", NasPaths.child("/a", "b"))
        assertEquals("/b", NasPaths.child("/", "b"))
        assertEquals("/a", NasPaths.parent("/a/b"))
        assertEquals("/", NasPaths.parent("/a"))
        assertEquals("b.flac", NasPaths.name("/a/b.flac"))
        assertEquals("Music\\2024", NasPaths.toSmb("/Music/2024"))
        assertEquals("", NasPaths.toSmb("/"))
    }

    @Test fun `relative folders drop the share root and the file`() {
        assertEquals("Kite Radio/Monsoon Static", NasPaths.relativeFolder("/Music", "/Music/Kite Radio/Monsoon Static/01.flac"))
        assertEquals("", NasPaths.relativeFolder("/Music", "/Music/loose.mp3"))
        assertEquals("Music/A", NasPaths.relativeFolder("/", "/Music/A/x.mp3"))
        assertEquals("Other/A", NasPaths.relativeFolder("/Music", "/Other/A/x.mp3"))
        assertEquals("/Music/Kite Radio", NasPaths.underRoot("/Music", "Kite Radio"))
        assertEquals("/Music", NasPaths.underRoot("/Music", ""))
    }

    @Test fun `percent decoding keeps plus and emoji`() {
        assertEquals("a+b c", NasPaths.percentDecode("a+b%20c"))
        assertEquals("🌙", NasPaths.percentDecode("%F0%9F%8C%99"))
        assertEquals("🌙 x", NasPaths.percentDecode("🌙%20x"))
        assertEquals("100%", NasPaths.percentDecode("100%"))
        assertEquals("a%20b", NasPaths.encodeSegment("a b").let { it })
        assertEquals("a b/ü", NasPaths.percentDecode(NasPaths.encodeSegment("a b") + "/" + NasPaths.encodeSegment("ü")))
    }

    @Test fun `share addresses read like the canvas and hide secrets`() {
        val smb = NasShare("1", "Home NAS", NasProtocol.SMB, "192.168.1.10", 445, share = "media", rootPath = "/Music", password = "hunter2")
        assertEquals("SMB · 192.168.1.10 · /media/Music", smb.address)
        val sftp = NasShare("2", "Raspberry Pi", NasProtocol.SFTP, "pi.local", 22, path = "/srv/media", rootPath = "/srv/media", privateKey = "KEY")
        assertEquals("SFTP · pi.local · /srv/media", sftp.address)
        val dav = NasShare("3", "Cloud", NasProtocol.WEBDAV, "nas.local", 443, path = "/remote.php/dav/files/iwan", rootPath = "/", https = true)
        assertEquals("/remote.php/dav/files/iwan", dav.displayPath)
        assertFalse(smb.toString().contains("hunter2"))
        assertFalse(sftp.toString().contains("KEY"))
    }

    @Test fun `a changed login changes the connection key`() {
        val a = NasShare("1", "NAS", NasProtocol.SMB, "h", 445, password = "x")
        assertEquals(a.connectionKey(), a.copy(name = "Renamed").connectionKey())
        assertTrue(a.connectionKey() != a.copy(password = "y").connectionKey())
        assertTrue(a.connectionKey() != a.copy(pinnedCertSha256 = "ab").connectionKey())
    }
}
