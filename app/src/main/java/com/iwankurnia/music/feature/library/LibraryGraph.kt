package com.iwankurnia.music.feature.library

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.iwankurnia.music.nav.*

/** The library track's screens. Placeholders until built. */
fun NavGraphBuilder.libraryGraph(nav: NavHostController) {
    composable<WelcomeRoute> { Placeholder(nav, "Welcome") }
    composable<LibraryRoute> { Placeholder(nav, "Library") }
    composable<AlbumsRoute> { Placeholder(nav, "Albums") }
    composable<AlbumRoute> { Placeholder(nav, "Album") }
    composable<ArtistsRoute> { Placeholder(nav, "Artists") }
    composable<ArtistRoute> { Placeholder(nav, "Artist") }
    composable<SongsRoute> { Placeholder(nav, "Songs") }
    composable<FoldersRoute> { Placeholder(nav, "Folders") }
    composable<SearchRoute> { Placeholder(nav, "Search") }
}
