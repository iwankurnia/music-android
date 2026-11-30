package com.iwankurnia.music.feature.sources

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.iwankurnia.music.nav.*

/** The sources track's screens. Placeholders until built. */
fun NavGraphBuilder.sourcesGraph(nav: NavHostController) {
    composable<NetworkRoute> { Placeholder(nav, "Network") }
    composable<DownloadsRoute> { Placeholder(nav, "Downloads") }
    composable<RadioRoute> { Placeholder(nav, "Radio") }
}
