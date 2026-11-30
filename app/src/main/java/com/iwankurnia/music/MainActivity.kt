package com.iwankurnia.music

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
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
import com.iwankurnia.music.nav.WelcomeRoute

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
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
                    }
                }
            }
        }
    }
}
