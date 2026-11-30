package com.iwankurnia.music.feature.collections

import android.app.Application
import com.iwankurnia.music.feature.collections.art.MissingArtPass
import com.iwankurnia.music.feature.collections.data.PlaylistStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Called once from MusicApp.onCreate: the collections track's start-up wiring. */
object CollectionsModule {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun install(app: Application) {
        // The four built-in smart playlists, once per install.
        scope.launch { runCatching { PlaylistStore.seedSmartOnce(app) } }
        // Art for albums without any, while "Find missing album art" is on.
        MissingArtPass.install(app, scope)
        // Android Auto lists smart playlists through the extras track's browse tree.
        com.iwankurnia.music.feature.extras.AutoBrowse.smartSongs = { id ->
            com.iwankurnia.music.feature.collections.smart.SmartPlaylists.songs(id)
        }
    }
}
