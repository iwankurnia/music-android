package com.iwankurnia.music.nav

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import com.iwankurnia.music.core.ui.TabSwitch
import com.iwankurnia.music.feature.collections.collectionsGraph
import com.iwankurnia.music.feature.extras.extrasGraph
import com.iwankurnia.music.feature.library.libraryGraph
import com.iwankurnia.music.feature.player.playerGraph
import com.iwankurnia.music.feature.sources.sourcesGraph

@Composable
fun AppNavHost(nav: NavHostController, start: Any) {
    NavHost(
        navController = nav,
        startDestination = start,
        // Switching tabs is instant (see TabSwitch), as in Files. Opening and closing other pages
        // fades, and only the page on top animates while the one underneath stays solid, as in
        // Gallery: when both faded at once, each was half see-through mid-way and the two titles
        // showed over each other. Going forward the new page is on top; going back the page that
        // closes is. The dock is not part of any page (AppDock), so it never fades with them.
        enterTransition = { if (isTabChange()) EnterTransition.None else fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.97f) },
        exitTransition = { if (isTabChange()) ExitTransition.None else ExitTransition.KeepUntilTransitionsFinished },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { if (isTabChange()) ExitTransition.None else fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.97f) },
    ) {
        libraryGraph(nav)
        playerGraph(nav)
        extrasGraph(nav)
        sourcesGraph(nav)
        collectionsGraph(nav)
    }
}

/** A tab's own page: Library, Playlists or Radio. */
private fun NavBackStackEntry.isTabRoot(): Boolean =
    destination.hasRoute<LibraryRoute>() || destination.hasRoute<PlaylistsRoute>() || destination.hasRoute<RadioRoute>()

/** A tab tap (which may restore a page deep in a tab), or Back from one tab's page to another's. */
private fun AnimatedContentTransitionScope<NavBackStackEntry>.isTabChange(): Boolean =
    TabSwitch.active() || (initialState.isTabRoot() && targetState.isTabRoot())
