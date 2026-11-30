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
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.SettingsStore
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
        if (savedInstanceState == null) openRequest.value = intent?.getStringExtra(EXTRA_OPEN)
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
    }

    companion object {
        /** Intent extra naming a page to open: [OPEN_NOW_PLAYING] or [OPEN_RADIO]. */
        const val EXTRA_OPEN = "open"
        const val OPEN_NOW_PLAYING = "now_playing"
        const val OPEN_RADIO = "radio"

        private val openRequest = MutableStateFlow<String?>(null)
    }
}
