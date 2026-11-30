package com.iwankurnia.music.feature.extras

import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.dialog
import com.iwankurnia.music.nav.CastRoute

/** The extras track's screens: the "Play on" sheet over the page it was opened from. */
fun NavGraphBuilder.extrasGraph(nav: NavHostController) {
    dialog<CastRoute>(dialogProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        CastSheet(nav)
    }
}
