package com.iwankurnia.music.feature.collections

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.iwankurnia.music.nav.*

/** The collections track's screens. Placeholders until built. */
fun NavGraphBuilder.collectionsGraph(nav: NavHostController) {
    composable<PlaylistsRoute> { Placeholder(nav, "Playlists") }
    composable<PlaylistRoute> { Placeholder(nav, "Playlist") }
    composable<SmartPlaylistEditRoute> { Placeholder(nav, "SmartPlaylistEdit") }
    composable<StatsRoute> { Placeholder(nav, "Stats") }
    composable<TagEditorRoute> { Placeholder(nav, "TagEditor") }
    composable<SettingsRoute> { Placeholder(nav, "Settings") }
    composable<AddToPlaylistRoute> { Placeholder(nav, "AddToPlaylist") }
}
