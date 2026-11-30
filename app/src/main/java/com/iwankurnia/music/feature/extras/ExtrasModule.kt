package com.iwankurnia.music.feature.extras

import android.app.Application
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.player.Outputs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Called once from MusicApp.onCreate: the extras track's start-up wiring. */
object ExtrasModule {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun install(app: Application) {
        // Widgets follow the player and the settings while the process lives.
        Widgets.install(app)

        // Android Auto browse tree.
        AutoBrowse.init(app)
        scope.launch {
            SettingsStore.flow(app).map { it.androidAuto }.distinctUntilChanged().collect { AutoBrowse.enabled = it }
        }
        // Android Auto: the player's library session asks this tree for everything.
        com.iwankurnia.music.feature.player.BrowseTree.provider = object : com.iwankurnia.music.feature.player.BrowseProvider {
            override fun getRoot(params: androidx.media3.session.MediaLibraryService.LibraryParams?) = AutoBrowse.root()
            override fun getChildren(parentId: String, page: Int, pageSize: Int, params: androidx.media3.session.MediaLibraryService.LibraryParams?) =
                AutoBrowse.children(parentId, page, pageSize)
            override fun getItem(mediaId: String) = AutoBrowse.item(mediaId)
            override fun search(query: String, params: androidx.media3.session.MediaLibraryService.LibraryParams?) = AutoBrowse.search(query)
            /** Smart playlists and artists, which the player does not expand itself. */
            override fun resolve(mediaId: String): List<androidx.media3.common.MediaItem>? {
                val songs = when {
                    mediaId.startsWith("playlist:") -> mediaId.removePrefix("playlist:").toLongOrNull()?.let { AutoBrowse.playlistSongs(it) }
                    mediaId.startsWith("artist:") -> mediaId.removePrefix("artist:").let { name ->
                        com.iwankurnia.music.core.data.Library.songs("artist = ? COLLATE NOCASE", arrayOf(name), "album_key, disc, track")
                    }
                    else -> null
                } ?: return null
                return songs.map { com.iwankurnia.music.feature.player.PlayerItems.song(it) }
            }
        }

        // Someone else (the player) dropped the speaker: free it here too.
        scope.launch {
            Outputs.remote.collect { remote ->
                val cur = Cast.current.value
                if (remote == null && cur != null) Cast.choose(app, null)
            }
        }
    }
}
