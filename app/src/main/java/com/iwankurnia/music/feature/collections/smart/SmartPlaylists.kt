package com.iwankurnia.music.feature.collections.smart

import android.database.Cursor
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Song
import java.time.LocalDate

/**
 * Smart playlist contents, for every track: Android Auto, the player, widgets.
 *
 *     SmartPlaylists.songs(playlistId)   // the songs, in the playlist's order and limit
 *
 * Call it off the main thread (it queries the database). An unknown id or an own playlist
 * gives an empty list.
 */
object SmartPlaylists {
    private val SONG_FIELDS = Library.SONG_COLUMNS.split(',').size

    /** The songs of smart playlist [playlistId], in its order, limited as its rules say. */
    fun songs(playlistId: Long): List<Song> = entries(playlistId).map { it.song }

    /** The same with play counts and the rest of the facts (the playlist screen shows plays). */
    fun entries(playlistId: Long): List<SongFacts> {
        val rules = rules(playlistId) ?: return emptyList()
        return evaluate(rules, seed(playlistId))
    }

    /** The rules of smart playlist [playlistId], or null (missing, own playlist, unreadable). */
    fun rules(playlistId: Long): SmartRules? =
        Library.db.rawQuery("SELECT rules_json FROM playlists WHERE id = ? AND kind = 'SMART'", arrayOf(playlistId.toString())).use { c ->
            if (c.moveToFirst()) SmartRules.fromJson(c.getString(0)) else null
        }

    /** Random order changes once a day and differs between playlists. */
    fun seed(playlistId: Long, day: Long = LocalDate.now().toEpochDay()): Long = day * 31 + playlistId

    fun evaluate(rules: SmartRules, seed: Long, now: Long = System.currentTimeMillis()): List<SongFacts> {
        val plan = SmartSql.plan(rules, Library.SONG_COLUMNS, now, seed)
        val rows = Library.db.rawQuery(plan.query.sql, plan.query.args.toTypedArray()).use { c ->
            buildList { while (c.moveToNext()) add(facts(c)) }
        }
        if (plan.orderedInSql) return rows
        val matched = rows.filter { SmartEval.passes(plan.kotlinRules, plan.kotlinMatch, it, now) }
        return SmartEval.finish(rules, matched, seed)
    }

    /** How many songs match [rules] right now, before the limit. */
    fun count(rules: SmartRules, now: Long = System.currentTimeMillis()): Int {
        val q = SmartSql.countQuery(rules, now)
        if (q != null) return Library.db.rawQuery(q.sql, q.args.toTypedArray()).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        return evaluate(rules.copy(limit = 0), 0, now).size
    }

    private fun facts(c: Cursor): SongFacts {
        val n = SONG_FIELDS
        return SongFacts(
            song = Library.songFrom(c),
            plays = c.getInt(n),
            skips = c.getInt(n + 1),
            lastPlayed = if (c.isNull(n + 2)) null else c.getLong(n + 2),
            favourite = c.getInt(n + 3) == 1,
            downloaded = c.getInt(n + 4) == 1,
        )
    }
}
