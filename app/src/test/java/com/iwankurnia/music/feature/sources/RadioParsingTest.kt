package com.iwankurnia.music.feature.sources

import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.feature.sources.radio.RadioBrowser
import com.iwankurnia.music.feature.sources.radio.RadioQuery
import com.iwankurnia.music.feature.sources.radio.StationText
import com.iwankurnia.music.feature.sources.radio.StreamLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioParsingTest {
    private val reply = """
        [
          {"changeuuid":"x","stationuuid":"9617a958-0601-11e8-ae97-52543be04c81","name":"Kopi Jazz Radio",
           "url":"http://stream.example.net/kopi.pls","url_resolved":"https://stream.example.net/kopi.aac",
           "homepage":"https://kopi.example","favicon":"https://kopi.example/logo.png","tags":"jazz,smooth jazz",
           "country":"Indonesia","countrycode":"ID","state":"Jakarta","codec":"AAC","bitrate":128,"votes":812},
          {"stationuuid":"b","name":"Night Train Lo-fi","url":"https://lofi.example/live","url_resolved":"",
           "tags":"lofi,chill","country":"","state":"","codec":"MP3","bitrate":0},
          {"stationuuid":"c","name":"","url":"https://nameless.example/live"},
          {"stationuuid":"d","name":"Broken","url":"ftp://nope"},
          {"stationuuid":"9617a958-0601-11e8-ae97-52543be04c81","name":"Kopi Jazz Radio dup","url":"https://x"}
        ]
    """.trimIndent()

    @Test fun `stations parse, prefer the resolved address and drop unusable ones`() {
        val list = RadioBrowser.parseStations(reply)
        assertEquals(2, list.size)
        val kopi = list[0]
        assertEquals("Kopi Jazz Radio", kopi.name)
        assertEquals("https://stream.example.net/kopi.aac", kopi.url)
        assertEquals("Jakarta", kopi.country)
        assertEquals(128, kopi.bitrate)
        assertEquals("https://lofi.example/live", list[1].url)
    }

    @Test fun `garbage replies give no stations`() {
        assertTrue(RadioBrowser.parseStations("<html>").isEmpty())
        assertTrue(RadioBrowser.parseStations("{}").isEmpty())
    }

    @Test fun `server list`() {
        assertEquals(
            listOf("de1.api.radio-browser.info", "nl1.api.radio-browser.info"),
            RadioBrowser.parseServers("""[{"ip":"1.2.3.4","name":"de1.api.radio-browser.info"},{"name":"nl1.api.radio-browser.info"},{"ip":"x"}]"""),
        )
    }

    @Test fun `station subtitles read like the canvas`() {
        val list = RadioBrowser.parseStations(reply)
        assertEquals("Jakarta · Jazz · AAC 128 kbps", StationText.subtitle(list[0]))
        assertEquals("Online · Lo-fi · MP3", StationText.subtitle(list[1]))
        assertEquals("Online", StationText.subtitle(Station(name = "x", url = "http://x")))
    }

    @Test fun `a place that is also the first tag shows once`() {
        val s = Station(name = "x", url = "http://x", country = "California", tags = "california,news", codec = "MP3", bitrate = 128)
        assertEquals("California · MP3 128 kbps", StationText.subtitle(s))
    }

    @Test fun `search urls ask for working stations by votes`() {
        val url = RadioBrowser.searchUrl("de1.api.radio-browser.info", RadioQuery.Tag("jazz"), 60).toString()
        assertTrue(url, url.startsWith("https://de1.api.radio-browser.info/json/stations/search?"))
        assertTrue(url.contains("tag=jazz"))
        assertTrue(url.contains("hidebroken=true"))
        assertTrue(url.contains("order=votes"))
        assertTrue(url.contains("reverse=true"))
        assertTrue(RadioBrowser.searchUrl("s", RadioQuery.Country("id"), 10).toString().contains("countrycode=ID"))
        assertTrue(RadioBrowser.searchUrl("s", RadioQuery.Name("Ombak FM"), 10).toString().contains("name=Ombak%20FM"))
    }

    @Test fun `pls files list streams in order`() {
        val pls = listOf(
            "[playlist]", "NumberOfEntries=2", "File2=http://backup.example/stream", "Title1=Main",
            "File1=https://main.example/stream", "File3=not a url", "Version=2",
        ).joinToString("\r\n")
        assertEquals(listOf("https://main.example/stream", "http://backup.example/stream"), StreamLinks.parsePls(pls))
    }

    @Test fun `m3u files skip comments`() {
        val m3u = "﻿#EXTM3U\n#EXTINF:-1,Ombak FM\nhttp://ombak.example/live.mp3\n\n# note\nhttps://ombak.example/backup\n"
        assertEquals(listOf("http://ombak.example/live.mp3", "https://ombak.example/backup"), StreamLinks.parseM3u(m3u))
        assertFalse(StreamLinks.isHls(m3u))
        assertTrue(StreamLinks.isHls("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-STREAM-INF:BANDWIDTH=1\nlow.m3u8"))
    }

    @Test fun `link kinds from address and type`() {
        assertEquals(StreamLinks.Kind.PLS, StreamLinks.kind("http://x/listen.pls", null))
        assertEquals(StreamLinks.Kind.PLS, StreamLinks.kind("http://x/listen", "audio/x-scpls"))
        assertEquals(StreamLinks.Kind.M3U, StreamLinks.kind("http://x/a.m3u?sid=1", "text/plain"))
        assertEquals(StreamLinks.Kind.HLS, StreamLinks.kind("http://x/a.m3u8", null))
        assertEquals(StreamLinks.Kind.HLS, StreamLinks.kind("http://x/live", "application/vnd.apple.mpegurl"))
        assertEquals(StreamLinks.Kind.AUDIO, StreamLinks.kind("http://x/live", "audio/aacp"))
        assertEquals(StreamLinks.Kind.AUDIO, StreamLinks.kind("http://x/live", "application/ogg"))
        assertEquals(StreamLinks.Kind.OTHER, StreamLinks.kind("http://x/", "text/html; charset=utf-8"))
    }

    @Test fun `test summaries`() {
        assertEquals("AAC, 128 kbps, stereo", StreamLinks.summary("audio/aac", "128", "ice-samplerate=44100;ice-bitrate=128;ice-channels=2"))
        assertEquals("MP3, 192 kbps", StreamLinks.summary("audio/mpeg", "192,192", null))
        assertEquals("Ogg, 160 kbps, mono", StreamLinks.summary("application/ogg", null, "ice-bitrate=160;ice-channels=1"))
        assertEquals("Audio", StreamLinks.summary(null, null, null))
    }
}
