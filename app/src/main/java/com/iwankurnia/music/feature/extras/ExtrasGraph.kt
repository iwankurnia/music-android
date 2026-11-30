package com.iwankurnia.music.feature.extras

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.iwankurnia.music.nav.*

/** The extras track's screens. Placeholders until built. */
fun NavGraphBuilder.extrasGraph(nav: NavHostController) {
    composable<CastRoute> { Placeholder(nav, "Cast") }
}
