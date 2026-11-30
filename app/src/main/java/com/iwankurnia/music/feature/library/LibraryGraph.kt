package com.iwankurnia.music.feature.library

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.iwankurnia.music.nav.page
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
    page<LibraryRoute> { LibraryScreen(nav) }
    page<AlbumsRoute> { AlbumsScreen(nav) }
    page<AlbumRoute> { AlbumScreen(nav, it.toRoute<AlbumRoute>().albumKey) }
    page<ArtistsRoute> { ArtistsScreen(nav) }
    page<ArtistRoute> { ArtistScreen(nav, it.toRoute<ArtistRoute>().name) }
    page<SongsRoute> { SongsScreen(nav, it.toRoute<SongsRoute>().select) }
    page<FoldersRoute> { FoldersScreen(nav, it.toRoute<FoldersRoute>()) }
    page<SearchRoute> { SearchScreen(nav) }
}
