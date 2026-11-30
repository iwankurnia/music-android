package com.iwankurnia.music.feature.collections.smart

import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind

/** A song plus what smart rules need about it beyond the songs table. */
data class SongFacts(
    val song: Song,
    /** Plays that were not skips. */
    val plays: Int = 0,
    val skips: Int = 0,
    /** Last time it was played (skips included), or null if never. */
    val lastPlayed: Long? = null,
    val favourite: Boolean = false,
    /** A downloaded copy of a NAS song is on the phone. */
    val downloaded: Boolean = false,
)

/** SQL with its bound arguments. User values only ever travel in [args]. */
data class SqlQuery(val sql: String, val args: List<String>)

/**
 * How one rule set is evaluated: [query] fetches candidate rows (song columns followed by the
 * [SmartSql.FACT_EXTRA] columns); [kotlinRules] are left for [SmartEval] with [kotlinMatch];
 * when [orderedInSql] is false, ordering and the limit are applied in Kotlin as well.
 */
data class SmartPlan(
    val query: SqlQuery,
    val kotlinRules: List<SmartRule>,
    val kotlinMatch: MatchMode,
    val orderedInSql: Boolean,
)

const val DAY_MS = 86_400_000L

/**
 * Rules → parameterised SQL. Every rule SQLite can answer exactly is answered there; a text rule
 * whose value has letters outside ASCII is left to Kotlin, because SQLite's NOCASE and LIKE only
 * fold ASCII case ("Björk" must match "BJÖRK").
 */
object SmartSql {
    /** The songs table plus play counts, skips, last play, favourite and download state. */
    const val FROM = "FROM songs s " +
        "LEFT JOIN (SELECT song_id, SUM(CASE WHEN skipped = 0 THEN 1 ELSE 0 END) AS plays, " +
        "SUM(CASE WHEN skipped = 1 THEN 1 ELSE 0 END) AS skips, MAX(played_at) AS last_played " +
        "FROM plays GROUP BY song_id) p ON p.song_id = s.id " +
        "LEFT JOIN favourites f ON f.song_id = s.id " +
        "LEFT JOIN downloads d ON d.song_id = s.id"

    const val PLAYS = "COALESCE(p.plays, 0)"
    const val SKIPS = "COALESCE(p.skips, 0)"
    const val LAST_PLAYED = "COALESCE(p.last_played, 0)"
    const val FAVOURITE = "f.song_id IS NOT NULL"
    const val DOWNLOADED = "(d.state IS NOT NULL AND d.state = 'DONE')"

    /** Columns after the song columns, read back in this order by the repository. */
    const val FACT_EXTRA = "$PLAYS, $SKIPS, p.last_played, CASE WHEN $FAVOURITE THEN 1 ELSE 0 END, CASE WHEN $DOWNLOADED THEN 1 ELSE 0 END"

    /**
     * The stable daily shuffle (the same in SQL and Kotlin): key = (id² · b + id · a) mod P, where
     * a and b come from the seed. A quadratic in the id, so every seed gives a different order
     * (adding a seed to a linear key would only rotate the same order).
     */
    const val RANDOM_MOD = 1000003L

    fun randomFactors(seed: Long): Pair<Long, Long> {
        val a = 1 + Math.floorMod(seed * 2654435761L, RANDOM_MOD - 1)
        val b = 1 + Math.floorMod(seed * 40503L + 12345L, RANDOM_MOD - 1)
        return a to b
    }

    /** [songColumns] is the song column list (Library.SONG_COLUMNS); it is prefixed with `s.`. */
    fun columns(songColumns: String): String =
        songColumns.split(',').joinToString(", ") { "s." + it.trim() } + ", " + FACT_EXTRA

    /** True when SQLite can evaluate [rule] exactly. */
    fun inSql(rule: SmartRule): Boolean =
        rule.field.kind != ValueKind.TEXT || rule.value.trim().all { it.code < 128 }

    /** LIKE pattern text with `\`, `%` and `_` escaped (used with ESCAPE '\'). */
    fun escapeLike(v: String): String = buildString {
        v.forEach { c -> if (c == '\\' || c == '%' || c == '_') append('\\'); append(c) }
    }

    private fun textColumn(f: RuleField) = when (f) {
        RuleField.TITLE -> "s.title"
        RuleField.ARTIST -> "s.artist"
        RuleField.ALBUM -> "s.album"
        RuleField.ALBUM_ARTIST -> "s.album_artist"
        RuleField.GENRE -> "s.genre"
        else -> error("not a text field: $f")
    }

    private fun numberExpr(f: RuleField) = when (f) {
        RuleField.YEAR -> "s.year"
        RuleField.PLAY_COUNT -> PLAYS
        RuleField.SKIPS -> SKIPS
        RuleField.BIT_DEPTH -> "s.bits"
        RuleField.DURATION -> "(s.duration_ms / 1000)"
        else -> error("not a number field: $f")
    }

    /** Integer comparisons bind through CAST: expressions have no affinity, so '10' would stay text. */
    private const val INT = "CAST(? AS INTEGER)"

    /** One complete rule as an SQL condition, or null when it is incomplete. */
    fun condition(rule: SmartRule, now: Long): SqlQuery? {
        if (!rule.isComplete) return null
        val v = rule.value.trim()
        return when (rule.field.kind) {
            ValueKind.TEXT -> {
                val col = textColumn(rule.field)
                when (rule.op) {
                    RuleOp.IS -> SqlQuery("$col = ? COLLATE NOCASE", listOf(v))
                    RuleOp.IS_NOT -> SqlQuery("$col <> ? COLLATE NOCASE", listOf(v))
                    RuleOp.CONTAINS -> SqlQuery("$col LIKE ? ESCAPE '\\'", listOf("%${escapeLike(v)}%"))
                    RuleOp.NOT_CONTAINS -> SqlQuery("$col NOT LIKE ? ESCAPE '\\'", listOf("%${escapeLike(v)}%"))
                    RuleOp.STARTS_WITH -> SqlQuery("$col LIKE ? ESCAPE '\\'", listOf("${escapeLike(v)}%"))
                    else -> null
                }
            }
            ValueKind.NUMBER -> {
                val e = numberExpr(rule.field)
                val n = v.toLong().toString()
                when (rule.op) {
                    RuleOp.EQ -> SqlQuery("$e = $INT", listOf(n))
                    RuleOp.NE -> SqlQuery("$e <> $INT", listOf(n))
                    RuleOp.LT -> SqlQuery("$e < $INT", listOf(n))
                    RuleOp.GT -> SqlQuery("$e > $INT", listOf(n))
                    RuleOp.AT_LEAST -> SqlQuery("$e >= $INT", listOf(n))
                    RuleOp.AT_MOST -> SqlQuery("$e <= $INT", listOf(n))
                    RuleOp.BETWEEN -> {
                        val (lo, hi) = bounds(rule)
                        SqlQuery("$e BETWEEN $INT AND $INT", listOf(lo.toString(), hi.toString()))
                    }
                    else -> null
                }
            }
            ValueKind.DAYS -> {
                val col = if (rule.field == RuleField.ADDED) "s.added_at" else LAST_PLAYED
                val cutoff = (now - v.toLong() * DAY_MS).toString()
                when (rule.op) {
                    RuleOp.WITHIN -> SqlQuery("$col >= $INT", listOf(cutoff))
                    RuleOp.NOT_WITHIN -> SqlQuery("$col < $INT", listOf(cutoff))
                    else -> null
                }
            }
            ValueKind.BOOL -> when (rule.op) {
                RuleOp.IS_TRUE -> SqlQuery(FAVOURITE, emptyList())
                RuleOp.IS_FALSE -> SqlQuery("f.song_id IS NULL", emptyList())
                else -> null
            }
            ValueKind.SOURCE -> {
                val share = SourceValue.shareId(v)
                val base = when {
                    v == SourceValue.DOWNLOADED -> SqlQuery(DOWNLOADED, emptyList())
                    share != null -> SqlQuery("(s.source = 'NAS' AND s.source_id = ?)", listOf(share))
                    else -> SqlQuery("s.source = ?", listOf(SourceValue.kind(v)!!.name))
                }
                if (rule.op == RuleOp.IS_NOT) SqlQuery("NOT (${base.sql})", base.args) else base
            }
            ValueKind.FORMAT -> {
                val mimes = AudioFormat.byName(v)!!.mimes
                val list = mimes.joinToString(", ") { "?" }
                SqlQuery("LOWER(s.mime) ${if (rule.op == RuleOp.IS_NOT) "NOT IN" else "IN"} ($list)", mimes)
            }
        }
    }

    fun bounds(rule: SmartRule): Pair<Long, Long> {
        val a = rule.value.trim().toLong()
        val b = rule.value2.trim().toLong()
        return minOf(a, b) to maxOf(a, b)
    }

    fun orderBy(order: SmartOrder): String = when (order) {
        SmartOrder.MOST_PLAYED -> "$PLAYS DESC, $LAST_PLAYED DESC, s.title COLLATE NOCASE, s.id"
        SmartOrder.LEAST_PLAYED -> "$PLAYS ASC, s.title COLLATE NOCASE, s.id"
        SmartOrder.RECENTLY_ADDED -> "s.added_at DESC, s.id DESC"
        SmartOrder.RECENTLY_PLAYED -> "$LAST_PLAYED DESC, s.title COLLATE NOCASE, s.id"
        SmartOrder.RANDOM -> "((((s.id * s.id) % $RANDOM_MOD) * $INT + s.id * $INT) % $RANDOM_MOD), s.id"
        SmartOrder.TITLE -> "s.title COLLATE NOCASE, s.id"
    }

    private fun where(base: List<SqlQuery>, rules: List<SqlQuery>, match: MatchMode): SqlQuery {
        val parts = base.toMutableList()
        if (rules.isNotEmpty()) {
            val joiner = if (match == MatchMode.ALL) " AND " else " OR "
            parts += SqlQuery("(" + rules.joinToString(joiner) { "(${it.sql})" } + ")", rules.flatMap { it.args })
        }
        return SqlQuery(parts.joinToString(" AND ") { it.sql }, parts.flatMap { it.args })
    }

    /**
     * The plan for [rules]: [songColumns] = Library.SONG_COLUMNS, [seed] steadies Random order
     * (the same seed gives the same order).
     */
    fun plan(rules: SmartRules, songColumns: String, now: Long, seed: Long): SmartPlan {
        val complete = rules.rules.filter { it.isComplete }
        val sqlRules = complete.filter { inSql(it) }
        val kotlinRules = complete.filterNot { inSql(it) }
        val base = buildList {
            add(SqlQuery("s.hidden = 0", emptyList()))
            if (rules.minSeconds > 0) add(SqlQuery("s.duration_ms >= $INT", listOf((rules.minSeconds * 1000L).toString())))
        }
        // With "any rule" and a rule only Kotlin can answer, SQL cannot narrow the rows down at all.
        val anyNeedsKotlin = rules.match == MatchMode.ANY && kotlinRules.isNotEmpty()
        val inSqlNow = if (anyNeedsKotlin) emptyList() else sqlRules.mapNotNull { condition(it, now) }
        val w = where(base, inSqlNow, rules.match)
        val leftForKotlin = if (anyNeedsKotlin) complete else kotlinRules
        val orderedInSql = leftForKotlin.isEmpty()
        val sb = StringBuilder("SELECT ${columns(songColumns)} $FROM WHERE ${w.sql} ORDER BY ${orderBy(rules.order)}")
        val args = w.args.toMutableList()
        if (rules.order == SmartOrder.RANDOM) randomFactors(seed).let { (a, b) -> args += b.toString(); args += a.toString() }
        if (orderedInSql && rules.limit > 0) {
            sb.append(" LIMIT $INT")
            args += rules.limit.toString()
        }
        return SmartPlan(SqlQuery(sb.toString(), args), leftForKotlin, rules.match, orderedInSql)
    }

    /** Counts the matches (before the limit) when SQL can answer every rule; null otherwise. */
    fun countQuery(rules: SmartRules, now: Long): SqlQuery? {
        val complete = rules.rules.filter { it.isComplete }
        if (complete.any { !inSql(it) }) return null
        val base = buildList {
            add(SqlQuery("s.hidden = 0", emptyList()))
            if (rules.minSeconds > 0) add(SqlQuery("s.duration_ms >= $INT", listOf((rules.minSeconds * 1000L).toString())))
        }
        val w = where(base, complete.mapNotNull { condition(it, now) }, rules.match)
        return SqlQuery("SELECT COUNT(*) $FROM WHERE ${w.sql}", w.args)
    }
}

/** The same rules in Kotlin: the fallback for what SQL cannot answer, and the reference for tests. */
object SmartEval {
    fun matches(rule: SmartRule, f: SongFacts, now: Long): Boolean {
        val s = f.song
        val v = rule.value.trim()
        return when (rule.field.kind) {
            ValueKind.TEXT -> {
                val text = when (rule.field) {
                    RuleField.TITLE -> s.title
                    RuleField.ARTIST -> s.artist
                    RuleField.ALBUM -> s.album
                    RuleField.ALBUM_ARTIST -> s.albumArtist
                    else -> s.genre
                }
                when (rule.op) {
                    RuleOp.IS -> text.equals(v, ignoreCase = true)
                    RuleOp.IS_NOT -> !text.equals(v, ignoreCase = true)
                    RuleOp.CONTAINS -> text.contains(v, ignoreCase = true)
                    RuleOp.NOT_CONTAINS -> !text.contains(v, ignoreCase = true)
                    RuleOp.STARTS_WITH -> text.startsWith(v, ignoreCase = true)
                    else -> false
                }
            }
            ValueKind.NUMBER -> {
                val x: Long = when (rule.field) {
                    RuleField.YEAR -> s.year.toLong()
                    RuleField.PLAY_COUNT -> f.plays.toLong()
                    RuleField.SKIPS -> f.skips.toLong()
                    RuleField.BIT_DEPTH -> s.bitsPerSample.toLong()
                    else -> s.durationMs / 1000
                }
                val n = v.toLong()
                when (rule.op) {
                    RuleOp.EQ -> x == n
                    RuleOp.NE -> x != n
                    RuleOp.LT -> x < n
                    RuleOp.GT -> x > n
                    RuleOp.AT_LEAST -> x >= n
                    RuleOp.AT_MOST -> x <= n
                    RuleOp.BETWEEN -> SmartSql.bounds(rule).let { (lo, hi) -> x in lo..hi }
                    else -> false
                }
            }
            ValueKind.DAYS -> {
                val at = if (rule.field == RuleField.ADDED) s.addedAt else (f.lastPlayed ?: 0)
                val cutoff = now - v.toLong() * DAY_MS
                when (rule.op) {
                    RuleOp.WITHIN -> at >= cutoff
                    RuleOp.NOT_WITHIN -> at < cutoff
                    else -> false
                }
            }
            ValueKind.BOOL -> if (rule.op == RuleOp.IS_TRUE) f.favourite else !f.favourite
            ValueKind.SOURCE -> {
                val share = SourceValue.shareId(v)
                val hit = when {
                    v == SourceValue.DOWNLOADED -> f.downloaded
                    share != null -> s.source == SourceKind.NAS && s.sourceId == share
                    else -> s.source == SourceValue.kind(v)
                }
                if (rule.op == RuleOp.IS_NOT) !hit else hit
            }
            ValueKind.FORMAT -> {
                val hit = s.mime.lowercase() in AudioFormat.byName(v)!!.mimes
                if (rule.op == RuleOp.IS_NOT) !hit else hit
            }
        }
    }

    /** Whether [f] passes [rules] (incomplete rules ignored; no rules = every song). */
    fun passes(rules: List<SmartRule>, match: MatchMode, f: SongFacts, now: Long): Boolean {
        val complete = rules.filter { it.isComplete }
        if (complete.isEmpty()) return true
        return if (match == MatchMode.ALL) complete.all { matches(it, f, now) } else complete.any { matches(it, f, now) }
    }

    fun comparator(order: SmartOrder, seed: Long): Comparator<SongFacts> {
        val title = compareBy<SongFacts, String>(String.CASE_INSENSITIVE_ORDER) { it.song.title }
        return when (order) {
            SmartOrder.MOST_PLAYED -> compareByDescending<SongFacts> { it.plays }.thenByDescending { it.lastPlayed ?: 0 }.then(title).thenBy { it.song.id }
            SmartOrder.LEAST_PLAYED -> compareBy<SongFacts> { it.plays }.then(title).thenBy { it.song.id }
            SmartOrder.RECENTLY_ADDED -> compareByDescending<SongFacts> { it.song.addedAt }.thenByDescending { it.song.id }
            SmartOrder.RECENTLY_PLAYED -> compareByDescending<SongFacts> { it.lastPlayed ?: 0 }.then(title).thenBy { it.song.id }
            SmartOrder.RANDOM -> compareBy<SongFacts> { randomKey(it.song.id, seed) }.thenBy { it.song.id }
            SmartOrder.TITLE -> title.thenBy { it.song.id }
        }
    }

    fun randomKey(id: Long, seed: Long): Long {
        val (a, b) = SmartSql.randomFactors(seed)
        val p = SmartSql.RANDOM_MOD
        return ((id * id % p) * b + id * a) % p
    }

    /** Everything in Kotlin: filter, order, minimum length and limit over [all]. */
    fun evaluate(rules: SmartRules, all: List<SongFacts>, now: Long, seed: Long): List<SongFacts> =
        finish(rules, all.filter { it.song.durationMs >= rules.minSeconds * 1000L && passes(rules.rules, rules.match, it, now) }, seed)

    /** Orders [matched] and applies the limit. */
    fun finish(rules: SmartRules, matched: List<SongFacts>, seed: Long): List<SongFacts> {
        val sorted = matched.sortedWith(comparator(rules.order, seed))
        return if (rules.limit > 0) sorted.take(rules.limit) else sorted
    }
}
