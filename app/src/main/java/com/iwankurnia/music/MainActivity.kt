package com.iwankurnia.music

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.feature.player.PlayerController
import com.iwankurnia.music.core.ui.AppDock
import com.iwankurnia.music.core.ui.MusicTheme
import com.iwankurnia.music.nav.AppNavHost
import com.iwankurnia.music.nav.LibraryRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.RadioRoute
import com.iwankurnia.music.nav.WelcomeRoute
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            openRequest.value = intent?.getStringExtra(EXTRA_OPEN)
            handlePlayback(intent)
        }
        setContent {
            val settings by SettingsStore.flow(this).collectAsState(initial = null)
            val s = settings
            MusicTheme(s?.theme ?: AppSettings().theme) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    if (s != null) {
                        val nav = rememberNavController()
                        // Decided once per launch: finishing Welcome navigates on by itself.
                        val start = remember { if (s.onboarded) LibraryRoute else WelcomeRoute }
                        AppNavHost(nav, start)
                        // One dock above every page, so it never fades with them.
                        AppDock(nav, Modifier.align(Alignment.BottomCenter))
                        // Widgets open a page directly (extra "open").
                        val open by openRequest.collectAsState()
                        LaunchedEffect(open) {
                            val o = open ?: return@LaunchedEffect
                            openRequest.value = null
                            if (!s.onboarded) return@LaunchedEffect
                            when (o) {
                                OPEN_NOW_PLAYING -> nav.navigate(NowPlayingRoute) { launchSingleTop = true }
                                OPEN_RADIO -> nav.navigate(RadioRoute()) { launchSingleTop = true }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_OPEN)?.let { openRequest.value = it }
        handlePlayback(intent)
    }

    /**
     * An audio file opened with Music from another app (VIEW): play it and show Now Playing.
     * The "Tap to resume" notification (extra [EXTRA_RESUME]): resume, now the app is in front.
     */
    private fun handlePlayback(intent: Intent?) {
        if (intent == null) return
        // Reopened from Recents: the old request has been handled already.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val controller = Playback.player as? PlayerController ?: return
        if (intent.getBooleanExtra(EXTRA_RESUME, false)) {
            intent.removeExtra(EXTRA_RESUME)
            controller.resume()
            return
        }
        val uri = intent.data
        if (intent.action == Intent.ACTION_VIEW && uri != null && (uri.scheme == "content" || uri.scheme == "file")) {
            // Handled once: a configuration change or a later onNewIntent won't play it again.
            intent.action = null
            controller.playUri(uri)
            openRequest.value = OPEN_NOW_PLAYING
        }
    }

    companion object {
        /** Intent extra naming a page to open: [OPEN_NOW_PLAYING] or [OPEN_RADIO]. */
        const val EXTRA_OPEN = "open"
        const val OPEN_NOW_PLAYING = "now_playing"
        const val OPEN_RADIO = "radio"
        /** Boolean extra: resume playback (the service's "Tap to resume" notification). */
        const val EXTRA_RESUME = "resume"

        private val openRequest = MutableStateFlow<String?>(null)
    }
}
