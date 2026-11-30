package com.iwankurnia.music.feature.player

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.compose.dialog
import androidx.navigation.toRoute
import com.iwankurnia.music.nav.page
import com.iwankurnia.music.nav.PageSurface
import com.iwankurnia.music.nav.LyricsRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.QueueRoute
import com.iwankurnia.music.nav.SleepRoute
import com.iwankurnia.music.nav.SongMenuRoute
import com.iwankurnia.music.nav.SoundRoute

/** The player track's screens. Now Playing slides up from the mini player; sheets are real pop-ups. */
fun NavGraphBuilder.playerGraph(nav: NavHostController) {
    composable<NowPlayingRoute>(
        enterTransition = { slideInVertically(tween(320)) { it } + fadeIn(tween(200)) },
        popExitTransition = { slideOutVertically(tween(260)) { it } + fadeOut(tween(260)) },
    ) { PageSurface { NowPlayingScreen(nav) } }
    page<LyricsRoute> { LyricsScreen(nav) }
    page<QueueRoute> { QueueScreen(nav) }
    page<SoundRoute> { SoundScreen(nav) }
    dialog<SleepRoute>(dialogProperties = sheetProperties) { SleepSheet(nav) }
    dialog<SongMenuRoute>(dialogProperties = sheetProperties) { SongMenuSheet(nav, it.toRoute<SongMenuRoute>().songId) }
}

private val sheetProperties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
