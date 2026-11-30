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
import com.iwankurnia.music.nav.Placeholder
import com.iwankurnia.music.nav.SearchRoute
import com.iwankurnia.music.nav.SongsRoute
import com.iwankurnia.music.nav.WelcomeRoute

/** The library track's screens. */
fun NavGraphBuilder.libraryGraph(nav: NavHostController) {
    composable<WelcomeRoute> { WelcomeScreen(nav) }
    composable<LibraryRoute> { LibraryScreen(nav) }
    composable<AlbumsRoute> { Placeholder(nav, "Albums") }
    composable<AlbumRoute> { Placeholder(nav, "Album") }
    composable<ArtistsRoute> { Placeholder(nav, "Artists") }
    composable<ArtistRoute> { Placeholder(nav, "Artist") }
    composable<SongsRoute> { Placeholder(nav, "Songs") }
    composable<FoldersRoute> { Placeholder(nav, "Folders") }
    composable<SearchRoute> { Placeholder(nav, "Search") }
}
