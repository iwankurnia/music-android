package com.iwankurnia.music.feature.collections

import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.toRoute
import com.iwankurnia.music.feature.collections.ui.AddToPlaylistSheet
import com.iwankurnia.music.feature.collections.ui.PlaylistScreen
import com.iwankurnia.music.feature.collections.ui.PlaylistsScreen
import com.iwankurnia.music.feature.collections.ui.SettingsScreen
import com.iwankurnia.music.feature.collections.ui.SmartEditScreen
import com.iwankurnia.music.feature.collections.ui.StatsScreen
import com.iwankurnia.music.feature.collections.ui.TagEditorScreen
import com.iwankurnia.music.nav.page
import com.iwankurnia.music.nav.AddToPlaylistRoute
import com.iwankurnia.music.nav.PlaylistRoute
import com.iwankurnia.music.nav.PlaylistsRoute
import com.iwankurnia.music.nav.SettingsRoute
import com.iwankurnia.music.nav.SmartPlaylistEditRoute
import com.iwankurnia.music.nav.StatsRoute
import com.iwankurnia.music.nav.TagEditorRoute

/** The collections track's screens: playlists, smart playlists, stats, the tag editor, Settings, Add to playlist. */
fun NavGraphBuilder.collectionsGraph(nav: NavHostController) {
    page<PlaylistsRoute> { PlaylistsScreen(nav) }
    page<PlaylistRoute> { PlaylistScreen(nav, it.toRoute<PlaylistRoute>().id) }
    composable<SmartPlaylistEditRoute> { SmartEditScreen(nav, it.toRoute<SmartPlaylistEditRoute>().id) }
    page<StatsRoute> { StatsScreen(nav) }
    composable<TagEditorRoute> { val r = it.toRoute<TagEditorRoute>(); TagEditorScreen(nav, r.songId, r.albumKey) }
    composable<SettingsRoute> { SettingsScreen(nav) }
    // A real bottom sheet over the page underneath (like Files' audio sheet).
    dialog<AddToPlaylistRoute>(dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        AddToPlaylistSheet(nav, it.toRoute<AddToPlaylistRoute>().songIds)
    }
}
