package com.iwankurnia.music.nav

import kotlinx.serialization.Serializable

/*
 * Every screen, typed. Owners (one feature track each) register them in their own graph file:
 * library  -> feature/library/LibraryGraph.kt
 * player   -> feature/player/PlayerGraph.kt
 * extras   -> feature/extras/ExtrasGraph.kt
 * sources  -> feature/sources/SourcesGraph.kt
 * collections -> feature/collections/CollectionsGraph.kt
 * Lists of ids travel as comma-separated strings.
 */

// library
@Serializable object WelcomeRoute
@Serializable object LibraryRoute
@Serializable object AlbumsRoute
@Serializable data class AlbumRoute(val albumKey: String)
@Serializable object ArtistsRoute
@Serializable data class ArtistRoute(val name: String)
@Serializable data class SongsRoute(val select: Boolean = false)
/** [source] a SourceKind name, [sourceId] its id, [folder] relative path; all null = the roots. */
@Serializable data class FoldersRoute(val source: String? = null, val sourceId: String? = null, val folder: String? = null)
@Serializable object SearchRoute

// player
@Serializable object NowPlayingRoute
@Serializable object LyricsRoute
@Serializable object QueueRoute
@Serializable object SleepRoute
@Serializable object SoundRoute
@Serializable data class SongMenuRoute(val songId: Long)

// extras
@Serializable object CastRoute

// sources
@Serializable object NetworkRoute
@Serializable object DownloadsRoute
@Serializable data class RadioRoute(val addStation: Boolean = false)

// collections
@Serializable object PlaylistsRoute
@Serializable data class PlaylistRoute(val id: Long)
/** id 0 = a new smart playlist. */
@Serializable data class SmartPlaylistEditRoute(val id: Long = 0)
@Serializable object StatsRoute
/** One song ([songId]) or a whole album ([albumKey]). */
@Serializable data class TagEditorRoute(val songId: Long = 0, val albumKey: String = "")
@Serializable object SettingsRoute
/** Comma-separated song ids. */
@Serializable data class AddToPlaylistRoute(val songIds: String)
