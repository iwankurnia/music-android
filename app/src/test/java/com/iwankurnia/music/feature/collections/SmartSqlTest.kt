package com.iwankurnia.music.feature.collections

import com.iwankurnia.music.feature.collections.smart.DAY_MS
import com.iwankurnia.music.feature.collections.smart.MatchMode
import com.iwankurnia.music.feature.collections.smart.RuleField
import com.iwankurnia.music.feature.collections.smart.RuleOp
import com.iwankurnia.music.feature.collections.smart.SmartOrder
import com.iwankurnia.music.feature.collections.smart.SmartRule
import com.iwankurnia.music.feature.collections.smart.SmartRules
import com.iwankurnia.music.feature.collections.smart.SmartSql
import com.iwankurnia.music.feature.collections.smart.SourceValue
import com.iwankurnia.music.feature.collections.smart.SqlQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartSqlTest {
    private val now = 1_800_000_000_000L
    private val cols = "id, uri, title"

    private fun cond(field: RuleField, op: RuleOp, value: String = "", value2: String = ""): SqlQuery =
        SmartSql.condition(SmartRule(field, op, value, value2), now)!!

    @Test fun `text is and is not compare without case`() {
        assertEquals(SqlQuery("s.title = ? COLLATE NOCASE", listOf("Low Tide FM")), cond(RuleField.TITLE, RuleOp.IS, "  Low Tide FM "))
        assertEquals(SqlQuery("s.artist <> ? COLLATE NOCASE", listOf("Kite Radio")), cond(RuleField.ARTIST, RuleOp.IS_NOT, "Kite Radio"))
        assertEquals("s.album_artist = ? COLLATE NOCASE", cond(RuleField.ALBUM_ARTIST, RuleOp.IS, "x").sql)
        assertEquals("s.genre = ? COLLATE NOCASE", cond(RuleField.GENRE, RuleOp.IS, "x").sql)
        assertEquals("s.album = ? COLLATE NOCASE", cond(RuleField.ALBUM, RuleOp.IS, "x").sql)
    }

    @Test fun `contains and starts with escape LIKE wildcards`() {
        assertEquals(SqlQuery("s.title LIKE ? ESCAPE '\\'", listOf("%Tide%")), cond(RuleField.TITLE, RuleOp.CONTAINS, "Tide"))
        assertEquals(listOf("%100\\%\\_a\\\\b%"), cond(RuleField.TITLE, RuleOp.CONTAINS, "100%_a\\b").args)
        assertEquals(SqlQuery("s.title NOT LIKE ? ESCAPE '\\'", listOf("%live%")), cond(RuleField.TITLE, RuleOp.NOT_CONTAINS, "live"))
        assertEquals(SqlQuery("s.artist LIKE ? ESCAPE '\\'", listOf("The%")), cond(RuleField.ARTIST, RuleOp.STARTS_WITH, "The"))
    }

    @Test fun `user values never reach the SQL text`() {
        val evil = "x'); DROP TABLE songs; --"
        val q = cond(RuleField.TITLE, RuleOp.IS, evil)
        assertFalse(q.sql.contains("DROP"))
        assertEquals(listOf(evil), q.args)
        val plan = SmartSql.plan(SmartRules(rules = listOf(SmartRule(RuleField.GENRE, RuleOp.CONTAINS, evil))), cols, now, 1)
        assertFalse(plan.query.sql.contains("DROP"))
        assertTrue(plan.query.args.any { it.contains("DROP") })
    }

    @Test fun `numbers bind through CAST so expressions compare as integers`() {
        assertEquals(SqlQuery("COALESCE(p.plays, 0) >= CAST(? AS INTEGER)", listOf("10")), cond(RuleField.PLAY_COUNT, RuleOp.AT_LEAST, "10"))
        assertEquals(SqlQuery("COALESCE(p.skips, 0) > CAST(? AS INTEGER)", listOf("3")), cond(RuleField.SKIPS, RuleOp.GT, "3"))
        assertEquals(SqlQuery("s.year < CAST(? AS INTEGER)", listOf("2000")), cond(RuleField.YEAR, RuleOp.LT, "2000"))
        assertEquals(SqlQuery("s.bits = CAST(? AS INTEGER)", listOf("24")), cond(RuleField.BIT_DEPTH, RuleOp.EQ, "24"))
        assertEquals(SqlQuery("s.bits <> CAST(? AS INTEGER)", listOf("16")), cond(RuleField.BIT_DEPTH, RuleOp.NE, "16"))
        assertEquals(SqlQuery("(s.duration_ms / 1000) <= CAST(? AS INTEGER)", listOf("120")), cond(RuleField.DURATION, RuleOp.AT_MOST, "120"))
        // Leading zeros and spaces are normalised.
        assertEquals(listOf("7"), cond(RuleField.PLAY_COUNT, RuleOp.EQ, " 007 ").args)
    }

    @Test fun `between orders its bounds`() {
        assertEquals(
            SqlQuery("s.year BETWEEN CAST(? AS INTEGER) AND CAST(? AS INTEGER)", listOf("1990", "1999")),
            cond(RuleField.YEAR, RuleOp.BETWEEN, "1999", "1990"),
        )
    }

    @Test fun `dates compare against a cutoff N days back`() {
        val cutoff = (now - 30 * DAY_MS).toString()
        assertEquals(SqlQuery("s.added_at >= CAST(? AS INTEGER)", listOf(cutoff)), cond(RuleField.ADDED, RuleOp.WITHIN, "30"))
        assertEquals(SqlQuery("s.added_at < CAST(? AS INTEGER)", listOf(cutoff)), cond(RuleField.ADDED, RuleOp.NOT_WITHIN, "30"))
        // Never played counts as long ago: COALESCE keeps NULL out of the comparison.
        assertEquals(SqlQuery("COALESCE(p.last_played, 0) < CAST(? AS INTEGER)", listOf(cutoff)), cond(RuleField.LAST_PLAYED, RuleOp.NOT_WITHIN, "30"))
        assertEquals("COALESCE(p.last_played, 0) >= CAST(? AS INTEGER)", cond(RuleField.LAST_PLAYED, RuleOp.WITHIN, "30").sql)
    }

    @Test fun `favourite source and format`() {
        assertEquals(SqlQuery("f.song_id IS NOT NULL", emptyList()), cond(RuleField.FAVOURITE, RuleOp.IS_TRUE))
        assertEquals(SqlQuery("f.song_id IS NULL", emptyList()), cond(RuleField.FAVOURITE, RuleOp.IS_FALSE))
        assertEquals(SqlQuery("s.source = ?", listOf("SD")), cond(RuleField.SOURCE, RuleOp.IS, "SD"))
        assertEquals(SqlQuery("NOT (s.source = ?)", listOf("PHONE")), cond(RuleField.SOURCE, RuleOp.IS_NOT, "PHONE"))
        assertEquals(SqlQuery("(s.source = 'NAS' AND s.source_id = ?)", listOf("home")), cond(RuleField.SOURCE, RuleOp.IS, SourceValue.share("home")))
        assertEquals(SqlQuery("(d.state IS NOT NULL AND d.state = 'DONE')", emptyList()), cond(RuleField.SOURCE, RuleOp.IS, SourceValue.DOWNLOADED))
        assertEquals(SqlQuery("LOWER(s.mime) IN (?, ?)", listOf("audio/flac", "audio/x-flac")), cond(RuleField.FORMAT, RuleOp.IS, "FLAC"))
        assertTrue(cond(RuleField.FORMAT, RuleOp.IS_NOT, "MP3").sql.startsWith("LOWER(s.mime) NOT IN ("))
    }

    @Test fun `incomplete rules give no condition`() {
        assertNull(SmartSql.condition(SmartRule(RuleField.TITLE, RuleOp.IS, "  "), now))
        assertNull(SmartSql.condition(SmartRule(RuleField.YEAR, RuleOp.EQ, "abc"), now))
        assertNull(SmartSql.condition(SmartRule(RuleField.YEAR, RuleOp.BETWEEN, "1990"), now))
        assertNull(SmartSql.condition(SmartRule(RuleField.ADDED, RuleOp.WITHIN, "0"), now))
        assertNull(SmartSql.condition(SmartRule(RuleField.SOURCE, RuleOp.IS, "MOON"), now))
        assertNull(SmartSql.condition(SmartRule(RuleField.FORMAT, RuleOp.IS, "XYZ"), now))
        // An operator from another kind of field.
        assertNull(SmartSql.condition(SmartRule(RuleField.TITLE, RuleOp.AT_LEAST, "3"), now))
    }

    @Test fun `plan joins rules with AND, orders and limits in SQL`() {
        val rules = SmartRules(
            match = MatchMode.ALL,
            rules = listOf(SmartRule(RuleField.GENRE, RuleOp.IS, "Jazz"), SmartRule(RuleField.PLAY_COUNT, RuleOp.AT_LEAST, "5"), SmartRule(RuleField.TITLE, RuleOp.IS, "")),
            limit = 50, order = SmartOrder.MOST_PLAYED,
        )
        val p = SmartSql.plan(rules, cols, now, 7)
        assertTrue(p.orderedInSql)
        assertTrue(p.kotlinRules.isEmpty())
        assertEquals(
            "SELECT s.id, s.uri, s.title, ${SmartSql.FACT_EXTRA} ${SmartSql.FROM} " +
                "WHERE s.hidden = 0 AND ((s.genre = ? COLLATE NOCASE) AND (COALESCE(p.plays, 0) >= CAST(? AS INTEGER))) " +
                "ORDER BY ${SmartSql.orderBy(SmartOrder.MOST_PLAYED)} LIMIT CAST(? AS INTEGER)",
            p.query.sql,
        )
        assertEquals(listOf("Jazz", "5", "50"), p.query.args)
    }

    @Test fun `plan with any rule uses OR and the minimum length always applies`() {
        val rules = SmartRules(
            match = MatchMode.ANY,
            rules = listOf(SmartRule(RuleField.FAVOURITE, RuleOp.IS_TRUE), SmartRule(RuleField.YEAR, RuleOp.GT, "2020")),
            minSeconds = 60, order = SmartOrder.TITLE,
        )
        val p = SmartSql.plan(rules, cols, now, 7)
        assertTrue(p.query.sql.contains("WHERE s.hidden = 0 AND s.duration_ms >= CAST(? AS INTEGER) AND ((f.song_id IS NOT NULL) OR (s.year > CAST(? AS INTEGER)))"))
        assertFalse(p.query.sql.contains("LIMIT"))
        assertEquals(listOf("60000", "2020"), p.query.args)
    }

    @Test fun `random order binds its factors before the limit`() {
        val p = SmartSql.plan(SmartRules(limit = 10, order = SmartOrder.RANDOM), cols, now, 4242)
        val m = SmartSql.RANDOM_MOD
        assertTrue(p.query.sql.contains("ORDER BY ((((s.id * s.id) % $m) * CAST(? AS INTEGER) + s.id * CAST(? AS INTEGER)) % $m), s.id LIMIT CAST(? AS INTEGER)"))
        val (a, b) = SmartSql.randomFactors(4242)
        assertEquals(listOf(b.toString(), a.toString(), "10"), p.query.args)
        assertTrue(a in 1 until m && b in 1 until m)
    }

    @Test fun `non-ASCII text goes to Kotlin, the rest stays in SQL`() {
        val bjork = SmartRule(RuleField.ARTIST, RuleOp.IS, "Björk")
        val year = SmartRule(RuleField.YEAR, RuleOp.AT_LEAST, "1990")
        val all = SmartSql.plan(SmartRules(match = MatchMode.ALL, rules = listOf(bjork, year), limit = 5), cols, now, 1)
        assertFalse(all.orderedInSql)
        assertEquals(listOf(bjork), all.kotlinRules)
        assertEquals(MatchMode.ALL, all.kotlinMatch)
        assertTrue(all.query.sql.contains("((s.year >= CAST(? AS INTEGER)))"))
        assertFalse(all.query.sql.contains("LIMIT"))
        assertEquals(listOf("1990"), all.query.args)

        val any = SmartSql.plan(SmartRules(match = MatchMode.ANY, rules = listOf(bjork, year)), cols, now, 1)
        assertEquals(listOf(bjork, year), any.kotlinRules)
        assertTrue(any.query.sql.contains("WHERE s.hidden = 0 ORDER BY"))
        assertTrue(any.query.args.isEmpty())
    }

    @Test fun `count query only when SQL can answer everything`() {
        val q = SmartSql.countQuery(SmartRules(rules = listOf(SmartRule(RuleField.GENRE, RuleOp.IS, "Jazz"))), now)!!
        assertEquals("SELECT COUNT(*) ${SmartSql.FROM} WHERE s.hidden = 0 AND ((s.genre = ? COLLATE NOCASE))", q.sql)
        assertEquals(listOf("Jazz"), q.args)
        assertNull(SmartSql.countQuery(SmartRules(rules = listOf(SmartRule(RuleField.GENRE, RuleOp.IS, "Música"))), now))
    }

    @Test fun `columns are prefixed and followed by the facts`() {
        assertEquals("s.id, s.uri, s.title, ${SmartSql.FACT_EXTRA}", SmartSql.columns("id,  uri,title"))
    }
}
