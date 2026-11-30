package com.iwankurnia.music.feature.collections

import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.feature.collections.smart.DAY_MS
import com.iwankurnia.music.feature.collections.smart.MatchMode
import com.iwankurnia.music.feature.collections.smart.RuleField
import com.iwankurnia.music.feature.collections.smart.RuleOp
import com.iwankurnia.music.feature.collections.smart.RuleWords
import com.iwankurnia.music.feature.collections.smart.SmartEval
import com.iwankurnia.music.feature.collections.smart.SmartOrder
import com.iwankurnia.music.feature.collections.smart.SmartRule
import com.iwankurnia.music.feature.collections.smart.SmartRules
import com.iwankurnia.music.feature.collections.smart.SmartSeeds
import com.iwankurnia.music.feature.collections.smart.SourceValue
import com.iwankurnia.music.feature.collections.ui.parseLength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartEvalTest {
    private val now = 1_800_000_000_000L

    private fun m(field: RuleField, op: RuleOp, value: String = "", f: com.iwankurnia.music.feature.collections.smart.SongFacts = facts(), value2: String = "") =
        SmartEval.matches(SmartRule(field, op, value, value2), f, now)

    @Test fun `text rules ignore case, also beyond ASCII`() {
        val f = facts(song(artist = "Björk", title = "Jóga"))
        assertTrue(m(RuleField.ARTIST, RuleOp.IS, "BJÖRK", f))
        assertFalse(m(RuleField.ARTIST, RuleOp.IS_NOT, "björk", f))
        assertTrue(m(RuleField.TITLE, RuleOp.CONTAINS, "ÓG", f))
        assertTrue(m(RuleField.TITLE, RuleOp.NOT_CONTAINS, "x", f))
        assertTrue(m(RuleField.TITLE, RuleOp.STARTS_WITH, "jó", f))
        assertFalse(m(RuleField.TITLE, RuleOp.STARTS_WITH, "ga", f))
        assertTrue(m(RuleField.ALBUM, RuleOp.IS, "monsoon static", f))
        assertTrue(m(RuleField.GENRE, RuleOp.CONTAINS, "POP", f))
        assertTrue(m(RuleField.ALBUM_ARTIST, RuleOp.IS_NOT, "anyone", f))
    }

    @Test fun `number rules`() {
        val f = facts(song(year = 1995, durationMs = 185_900, bits = 24), plays = 12, skips = 2)
        assertTrue(m(RuleField.PLAY_COUNT, RuleOp.AT_LEAST, "10", f))
        assertFalse(m(RuleField.PLAY_COUNT, RuleOp.AT_MOST, "11", f))
        assertTrue(m(RuleField.SKIPS, RuleOp.LT, "3", f))
        assertFalse(m(RuleField.SKIPS, RuleOp.GT, "2", f))
        assertTrue(m(RuleField.YEAR, RuleOp.BETWEEN, "1999", f, value2 = "1990"))
        assertTrue(m(RuleField.YEAR, RuleOp.BETWEEN, "1995", f, value2 = "1995"))
        assertFalse(m(RuleField.YEAR, RuleOp.BETWEEN, "1996", f, value2 = "2000"))
        assertTrue(m(RuleField.BIT_DEPTH, RuleOp.EQ, "24", f))
        assertTrue(m(RuleField.BIT_DEPTH, RuleOp.NE, "16", f))
        // Length in whole seconds, like the SQL (185.9 s → 185).
        assertTrue(m(RuleField.DURATION, RuleOp.EQ, "185", f))
        assertTrue(m(RuleField.DURATION, RuleOp.LT, "186", f))
    }

    @Test fun `date rules count back from now and never played is long ago`() {
        val recent = facts(song(addedAt = now - 5 * DAY_MS), lastPlayed = now - 2 * DAY_MS)
        val old = facts(song(addedAt = now - 40 * DAY_MS), lastPlayed = null)
        assertTrue(m(RuleField.ADDED, RuleOp.WITHIN, "30", recent))
        assertFalse(m(RuleField.ADDED, RuleOp.WITHIN, "30", old))
        assertTrue(m(RuleField.ADDED, RuleOp.NOT_WITHIN, "30", old))
        assertTrue(m(RuleField.LAST_PLAYED, RuleOp.WITHIN, "7", recent))
        assertFalse(m(RuleField.LAST_PLAYED, RuleOp.WITHIN, "7", old))
        assertTrue(m(RuleField.LAST_PLAYED, RuleOp.NOT_WITHIN, "7", old))
        // Exactly on the cutoff is within.
        assertTrue(m(RuleField.ADDED, RuleOp.WITHIN, "30", facts(song(addedAt = now - 30 * DAY_MS))))
    }

    @Test fun `favourite, source and format`() {
        assertTrue(m(RuleField.FAVOURITE, RuleOp.IS_TRUE, f = facts(favourite = true)))
        assertTrue(m(RuleField.FAVOURITE, RuleOp.IS_FALSE, f = facts()))
        val nas = facts(song(source = SourceKind.NAS, sourceId = "home"), downloaded = true)
        assertTrue(m(RuleField.SOURCE, RuleOp.IS, "NAS", nas))
        assertTrue(m(RuleField.SOURCE, RuleOp.IS, SourceValue.share("home"), nas))
        assertFalse(m(RuleField.SOURCE, RuleOp.IS, SourceValue.share("office"), nas))
        assertTrue(m(RuleField.SOURCE, RuleOp.IS, SourceValue.DOWNLOADED, nas))
        assertTrue(m(RuleField.SOURCE, RuleOp.IS_NOT, "PHONE", nas))
        assertTrue(m(RuleField.FORMAT, RuleOp.IS, "FLAC", facts(song(mime = "audio/X-FLAC"))))
        assertTrue(m(RuleField.FORMAT, RuleOp.IS_NOT, "MP3", facts(song(mime = "audio/flac"))))
        assertTrue(m(RuleField.FORMAT, RuleOp.IS, "AAC", facts(song(mime = "audio/mp4"))))
    }

    @Test fun `all, any, incomplete and no rules`() {
        val f = facts(song(genre = "Jazz"), plays = 3)
        val jazz = SmartRule(RuleField.GENRE, RuleOp.IS, "jazz")
        val many = SmartRule(RuleField.PLAY_COUNT, RuleOp.AT_LEAST, "10")
        val blank = SmartRule(RuleField.TITLE, RuleOp.IS, "")
        assertFalse(SmartEval.passes(listOf(jazz, many), MatchMode.ALL, f, now))
        assertTrue(SmartEval.passes(listOf(jazz, many), MatchMode.ANY, f, now))
        assertTrue(SmartEval.passes(listOf(jazz, blank), MatchMode.ALL, f, now))
        assertTrue(SmartEval.passes(emptyList(), MatchMode.ANY, f, now))
        assertTrue(SmartEval.passes(listOf(blank), MatchMode.ALL, f, now))
    }

    @Test fun `ordering, limit and minimum length`() {
        val a = facts(song(id = 1, title = "b side", addedAt = 10, durationMs = 200_000), plays = 5, lastPlayed = 100)
        val b = facts(song(id = 2, title = "A side", addedAt = 30, durationMs = 20_000), plays = 9, lastPlayed = 50)
        val c = facts(song(id = 3, title = "c side", addedAt = 20, durationMs = 300_000), plays = 5, lastPlayed = 300)
        val all = listOf(a, b, c)
        fun ids(order: SmartOrder, limit: Int = 0, min: Int = 0) =
            SmartEval.evaluate(SmartRules(order = order, limit = limit, minSeconds = min), all, now, 99).map { it.song.id }
        assertEquals(listOf(2L, 3L, 1L), ids(SmartOrder.MOST_PLAYED))
        assertEquals(listOf(1L, 3L, 2L), ids(SmartOrder.LEAST_PLAYED))
        assertEquals(listOf(2L, 3L, 1L), ids(SmartOrder.RECENTLY_ADDED))
        assertEquals(listOf(3L, 1L, 2L), ids(SmartOrder.RECENTLY_PLAYED))
        assertEquals(listOf(2L, 1L, 3L), ids(SmartOrder.TITLE))
        assertEquals(listOf(2L, 3L), ids(SmartOrder.MOST_PLAYED, limit = 2))
        assertEquals(listOf(3L, 1L), ids(SmartOrder.MOST_PLAYED, min = 30))
    }

    @Test fun `random order is steady for a seed and follows the SQL formula`() {
        val all = (1L..20L).map { facts(song(id = it)) }
        val one = SmartEval.evaluate(SmartRules(order = SmartOrder.RANDOM), all, now, 12345).map { it.song.id }
        val again = SmartEval.evaluate(SmartRules(order = SmartOrder.RANDOM), all.reversed(), now, 12345).map { it.song.id }
        val other = SmartEval.evaluate(SmartRules(order = SmartOrder.RANDOM), all, now, 54321).map { it.song.id }
        assertEquals(one, again)
        assertTrue(one != other)
        val (a, b) = com.iwankurnia.music.feature.collections.smart.SmartSql.randomFactors(12345)
        assertEquals(one, (1L..20L).sortedWith(compareBy<Long> { ((it * it % 1000003) * b + it * a) % 1000003 }.thenBy { it }))
        // Neighbouring days give different orders, not a rotation of the same one.
        val tomorrow = SmartEval.evaluate(SmartRules(order = SmartOrder.RANDOM), all, now, 12346).map { it.song.id }
        assertTrue(one != tomorrow && (0 until 20).none { k -> one.drop(k) + one.take(k) == tomorrow })
    }

    @Test fun `rules survive JSON and bad JSON is refused`() {
        val r = SmartRules(MatchMode.ANY, listOf(SmartRule(RuleField.YEAR, RuleOp.BETWEEN, "1990", "1999")), 25, SmartOrder.RANDOM, 60)
        assertEquals(r, SmartRules.fromJson(r.toJson()))
        assertNull(SmartRules.fromJson("{nope"))
        assertNull(SmartRules.fromJson(null))
        assertEquals(SmartRules(), SmartRules.fromJson("""{"future":true}"""))
    }

    @Test fun `the built-in playlists read like the canvas`() {
        val words = SmartSeeds.all.map { RuleWords.summary(it.rules) }
        assertEquals(listOf("Played 10 times or more", "Added in the last 30 days", "Play count is 0", "Hearted songs"), words)
        assertEquals(
            "play count at least 10 · sorted by most played · up to 50 songs",
            RuleWords.details(SmartSeeds.all[0].rules),
        )
        assertEquals("Every song", RuleWords.summary(SmartRules()))
        assertEquals(
            "Genre is Jazz or length between 1:30 and 3:00",
            RuleWords.summary(SmartRules(MatchMode.ANY, listOf(SmartRule(RuleField.GENRE, RuleOp.IS, "Jazz"), SmartRule(RuleField.DURATION, RuleOp.BETWEEN, "90", "180")))),
        )
        assertEquals("Source is Home NAS", RuleWords.summary(SmartRules(rules = listOf(SmartRule(RuleField.SOURCE, RuleOp.IS, SourceValue.share("h")))), { if (it == "h") "Home NAS" else null }))
        assertEquals("1 min", RuleWords.minLength(60))
        assertEquals("2 min 30 s", RuleWords.minLength(150))
        assertEquals("30 s", RuleWords.minLength(30))
    }

    @Test fun `length input`() {
        assertEquals(210L, parseLength("3:30"))
        assertEquals(180L, parseLength("3"))
        assertEquals(45L, parseLength(":45"))
        assertNull(parseLength("3:75"))
        assertNull(parseLength(""))
        assertNull(parseLength("abc"))
    }
}
