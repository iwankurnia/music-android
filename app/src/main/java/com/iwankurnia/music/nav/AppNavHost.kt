package com.iwankurnia.music.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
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
        enterTransition = { fadeIn(tween(220)) + scaleIn(tween(220), initialScale = 0.97f) },
        exitTransition = { fadeOut(tween(160)) },
        popEnterTransition = { fadeIn(tween(220)) },
        popExitTransition = { fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 0.97f) },
    ) {
        libraryGraph(nav)
        playerGraph(nav)
        extrasGraph(nav)
        sourcesGraph(nav)
        collectionsGraph(nav)
    }
}
