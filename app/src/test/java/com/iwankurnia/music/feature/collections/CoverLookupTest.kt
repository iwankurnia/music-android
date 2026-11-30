package com.iwankurnia.music.feature.collections

import com.iwankurnia.music.core.model.AlbumKeys
import com.iwankurnia.music.feature.collections.art.CoverLookup
import com.iwankurnia.music.feature.collections.tags.TagIo
import com.iwankurnia.music.feature.collections.ui.ago
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoverLookupTest {
    private val search = """
        {"created":"2026-11-30T10:00:00.000Z","count":2,"offset":0,"releases":[
          {"id":"bbb","score":88,"title":"Monsoon Static","status":"Official","date":"2024-03-01","country":"XW",
           "artist-credit":[{"name":"Kite Radio","artist":{"id":"a1","name":"Kite Radio"}}],
           "release-group":{"id":"rg1","primary-type":"Album"},"media":[{"format":"Digital Media","track-count":10}]},
          {"id":"aaa","score":100,"title":"Monsoon Static","date":"2024","country":"GB",
           "artist-credit":[{"name":"Kite Radio","joinphrase":" & ","artist":{"name":"Kite Radio"}},{"artist":{"name":"Laut Biru"}}],
           "release-group":{"id":"rg1"},"media":[{"format":"CD"},{"format":"CD"},{"format":"12\" Vinyl"}]},
          {"title":"no id here"}
        ]}
    """.trimIndent()

    @Test fun `releases parse, best score first`() {
        val r = CoverLookup.parseReleases(search)
        assertEquals(listOf("aaa", "bbb"), r.map { it.id })
        val best = r[0]
        assertEquals(100, best.score)
        assertEquals("Kite Radio & Laut Biru", best.artist)
        assertEquals("CD, 12\" Vinyl", best.format)
        assertEquals("rg1", best.releaseGroupId)
        assertEquals("2024-03-01", r[1].date)
        assertEquals("Digital Media", r[1].format)
        assertEquals(emptyList<Any>(), CoverLookup.parseReleases("""{"count":0}"""))
    }

    @Test fun `the front cover is found and served over https`() {
        val caa = """
            {"images":[
              {"types":["Back"],"front":false,"image":"http://coverartarchive.org/release/aaa/2.jpg","thumbnails":{"250":"http://x/2-250.jpg"}},
              {"types":["Front"],"front":true,"image":"http://coverartarchive.org/release/aaa/1.jpg",
               "thumbnails":{"250":"http://coverartarchive.org/release/aaa/1-250.jpg","500":"http://coverartarchive.org/release/aaa/1-500.jpg",
                             "1200":"http://coverartarchive.org/release/aaa/1-1200.jpg","small":"s","large":"l"}}
            ],"release":"https://musicbrainz.org/release/aaa"}
        """.trimIndent()
        val f = CoverLookup.parseFront(caa)!!
        assertEquals("https://coverartarchive.org/release/aaa/1-250.jpg", f.thumbUrl)
        assertEquals("https://coverartarchive.org/release/aaa/1-1200.jpg", f.fullUrl)
        assertEquals("https://coverartarchive.org/release/aaa/1-500.jpg", f.midUrl)
    }

    @Test fun `front by type when the flag is missing, and none without images`() {
        val typed = """{"images":[{"types":["Front"],"image":"https://a/1.jpg"}]}"""
        val f = CoverLookup.parseFront(typed)!!
        assertEquals("https://a/1.jpg", f.thumbUrl)
        assertEquals("https://a/1.jpg", f.fullUrl)
        assertNull(CoverLookup.parseFront("""{"images":[{"types":["Back"],"front":false,"image":"https://a/2.jpg"}]}"""))
        assertNull(CoverLookup.parseFront("""{"images":[]}"""))
        assertNull(CoverLookup.parseFront("""{}"""))
    }

    @Test fun `search queries escape Lucene and URL characters`() {
        assertEquals("\"AC\\/DC\\: Live\\!\"", CoverLookup.phrase(" AC/DC: Live! "))
        assertEquals("release:\"Monsoon Static\" AND artist:\"Kite Radio\"", CoverLookup.searchQuery("Monsoon Static", "Kite Radio"))
        assertEquals("release:\"Monsoon Static\"", CoverLookup.searchQuery("Monsoon Static", " "))
        val url = CoverLookup.searchUrl("A+B \"x\"", "C&D", 5)
        assertTrue(url.startsWith("https://musicbrainz.org/ws/2/release/?query="))
        assertTrue(url.endsWith("&fmt=json&limit=5"))
        assertTrue(!url.contains(" ") && !url.contains("\"") && url.contains("A%5C%2BB%20%5C%22x%5C%22") && url.contains("C%5C%26D"))
        assertEquals("Music/1.0 (Android; personal player)", CoverLookup.USER_AGENT)
    }

    @Test fun `disc numbers and album keys`() {
        assertEquals("1" to "2", TagIo.parseDisc("1 of 2"))
        assertEquals("2" to "3", TagIo.parseDisc(" 2/3 "))
        assertEquals("1" to null, TagIo.parseDisc("01"))
        assertEquals("" to null, TagIo.parseDisc("  "))
        assertEquals("1 of 1", TagIo.formatDisc(1, 1))
        assertEquals("2", TagIo.formatDisc(2, null))
        assertEquals("", TagIo.formatDisc(0, 3))
        assertEquals("kite radio|monsoon static", AlbumKeys.of("", " Kite Radio", "Monsoon Static "))
        assertEquals("various|mix", AlbumKeys.of("Various", "Kite Radio", "Mix"))
        assertEquals("", AlbumKeys.of("A", "B", " "))
    }

    @Test fun `scan ages`() {
        assertEquals("just now", ago(20_000))
        assertEquals("10 min ago", ago(10 * 60_000L))
        assertEquals("3 h ago", ago(3 * 3_600_000L))
        assertEquals("yesterday", ago(30 * 3_600_000L))
        assertEquals("4 days ago", ago(4 * 86_400_000L))
    }
}
