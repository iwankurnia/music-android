package com.iwankurnia.music.feature.library

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.AlbumsRoute
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.ArtistsRoute
import com.iwankurnia.music.nav.FoldersRoute
import com.iwankurnia.music.nav.LibraryRoute
import com.iwankurnia.music.nav.SearchRoute
import com.iwankurnia.music.nav.SongsRoute
import com.iwankurnia.music.nav.WelcomeRoute

/** The library track's screens. */
fun NavGraphBuilder.libraryGraph(nav: NavHostController) {
    composable<WelcomeRoute> { WelcomeScreen(nav) }
    composable<LibraryRoute> { LibraryScreen(nav) }
    composable<AlbumsRoute> { AlbumsScreen(nav) }
    composable<AlbumRoute> { AlbumScreen(nav, it.toRoute<AlbumRoute>().albumKey) }
    composable<ArtistsRoute> { ArtistsScreen(nav) }
    composable<ArtistRoute> { ArtistScreen(nav, it.toRoute<ArtistRoute>().name) }
    composable<SongsRoute> { SongsScreen(nav, it.toRoute<SongsRoute>().select) }
    composable<FoldersRoute> { FoldersScreen(nav, it.toRoute<FoldersRoute>()) }
    composable<SearchRoute> { SearchScreen(nav) }
}
