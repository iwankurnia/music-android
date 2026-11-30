package com.iwankurnia.music.feature.sources

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.iwankurnia.music.feature.sources.ui.DownloadsScreen
import com.iwankurnia.music.feature.sources.ui.NetworkScreen
import com.iwankurnia.music.feature.sources.ui.RadioScreen
import com.iwankurnia.music.nav.page
import com.iwankurnia.music.nav.DownloadsRoute
import com.iwankurnia.music.nav.NetworkRoute
import com.iwankurnia.music.nav.RadioRoute

/** The sources track's screens: Network shares, Downloaded and Radio. */
fun NavGraphBuilder.sourcesGraph(nav: NavHostController) {
    page<NetworkRoute> { NetworkScreen(nav) }
    page<DownloadsRoute> { DownloadsScreen(nav) }
    page<RadioRoute> { entry -> RadioScreen(nav, entry.toRoute<RadioRoute>().addStation) }
}
