package com.iwankurnia.music.feature.player

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import com.iwankurnia.music.nav.*

/** The player track's screens. Placeholders until built. */
fun NavGraphBuilder.playerGraph(nav: NavHostController) {
    composable<NowPlayingRoute> { Placeholder(nav, "NowPlaying") }
    composable<LyricsRoute> { Placeholder(nav, "Lyrics") }
    composable<QueueRoute> { Placeholder(nav, "Queue") }
    composable<SleepRoute> { Placeholder(nav, "Sleep") }
    composable<SoundRoute> { Placeholder(nav, "Sound") }
    composable<SongMenuRoute> { Placeholder(nav, "SongMenu") }
}
