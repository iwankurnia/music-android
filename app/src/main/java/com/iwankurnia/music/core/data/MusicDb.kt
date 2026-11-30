package com.iwankurnia.music.core.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * The one local database. Android's own SQLite (no Room, no code generation): small schema,
 * plain SQL. Every track reads and writes it through [Library] and its own repositories; table
 * changes go here, with a version bump and an upgrade step.
 */
class MusicDb(context: Context) : SQLiteOpenHelper(context, "music.db", null, VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        SCHEMA.forEach(db::execSQL)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the first release; add migrations here as `if (oldVersion < N) { ... }`.
    }

    companion object {
        const val VERSION = 1

        val SCHEMA = listOf(
            """CREATE TABLE songs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uri TEXT NOT NULL UNIQUE,
                source TEXT NOT NULL,
                source_id TEXT NOT NULL DEFAULT '',
                folder TEXT NOT NULL DEFAULT '',
                file_name TEXT NOT NULL DEFAULT '',
                title TEXT NOT NULL,
                artist TEXT NOT NULL DEFAULT '',
                album TEXT NOT NULL DEFAULT '',
                album_artist TEXT NOT NULL DEFAULT '',
                album_key TEXT NOT NULL DEFAULT '',
                genre TEXT NOT NULL DEFAULT '',
                year INTEGER NOT NULL DEFAULT 0,
                track INTEGER NOT NULL DEFAULT 0,
                disc INTEGER NOT NULL DEFAULT 0,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                mime TEXT NOT NULL DEFAULT '',
                bitrate INTEGER NOT NULL DEFAULT 0,
                sample_rate INTEGER NOT NULL DEFAULT 0,
                bits INTEGER NOT NULL DEFAULT 0,
                size INTEGER NOT NULL DEFAULT 0,
                modified INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL DEFAULT 0,
                art_path TEXT,
                lrc_path TEXT,
                rg_track REAL,
                rg_album REAL,
                hidden INTEGER NOT NULL DEFAULT 0
            )""",
            "CREATE INDEX songs_album ON songs(album_key)",
            "CREATE INDEX songs_artist ON songs(artist)",
            "CREATE INDEX songs_source ON songs(source, source_id)",
            "CREATE INDEX songs_folder ON songs(source, source_id, folder)",
            // One row per play; completed = played to the end, skipped = left before 30 s / half.
            """CREATE TABLE plays (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                song_id INTEGER NOT NULL REFERENCES songs(id) ON DELETE CASCADE,
                played_at INTEGER NOT NULL,
                ms_played INTEGER NOT NULL DEFAULT 0,
                completed INTEGER NOT NULL DEFAULT 0,
                skipped INTEGER NOT NULL DEFAULT 0
            )""",
            "CREATE INDEX plays_song ON plays(song_id)",
            "CREATE INDEX plays_at ON plays(played_at)",
            """CREATE TABLE favourites (
                song_id INTEGER PRIMARY KEY REFERENCES songs(id) ON DELETE CASCADE,
                at INTEGER NOT NULL
            )""",
            """CREATE TABLE playlists (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                kind TEXT NOT NULL,
                rules_json TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                keep_downloaded INTEGER NOT NULL DEFAULT 0
            )""",
            """CREATE TABLE playlist_songs (
                playlist_id INTEGER NOT NULL REFERENCES playlists(id) ON DELETE CASCADE,
                position INTEGER NOT NULL,
                song_id INTEGER NOT NULL REFERENCES songs(id) ON DELETE CASCADE,
                PRIMARY KEY (playlist_id, position)
            )""",
            """CREATE TABLE stations (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                uuid TEXT NOT NULL DEFAULT '',
                name TEXT NOT NULL,
                url TEXT NOT NULL,
                homepage TEXT NOT NULL DEFAULT '',
                favicon TEXT NOT NULL DEFAULT '',
                tags TEXT NOT NULL DEFAULT '',
                country TEXT NOT NULL DEFAULT '',
                codec TEXT NOT NULL DEFAULT '',
                bitrate INTEGER NOT NULL DEFAULT 0,
                favourite INTEGER NOT NULL DEFAULT 0,
                custom INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL DEFAULT 0,
                last_played INTEGER NOT NULL DEFAULT 0
            )""",
            // Copies of NAS songs kept on the phone; state: QUEUED, RUNNING, DONE, FAILED, PAUSED.
            """CREATE TABLE downloads (
                song_id INTEGER PRIMARY KEY REFERENCES songs(id) ON DELETE CASCADE,
                local_path TEXT,
                state TEXT NOT NULL,
                bytes INTEGER NOT NULL DEFAULT 0,
                total INTEGER NOT NULL DEFAULT 0,
                error TEXT,
                updated_at INTEGER NOT NULL
            )""",
            // Per-song lyrics timing shift chosen in the Lyrics menu.
            """CREATE TABLE lyrics_offsets (
                song_id INTEGER PRIMARY KEY REFERENCES songs(id) ON DELETE CASCADE,
                offset_ms INTEGER NOT NULL
            )""",
        )
    }
}
