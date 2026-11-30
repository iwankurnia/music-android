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
        // MERGE WIRING (main session): connect the player's BrowseTree hook to AutoBrowse, e.g.
        // BrowseTree.provider = object : BrowseProvider { root() = AutoBrowse.root(); getChildren(id, page, size) = AutoBrowse.children(id, page, size); getItem(id) = AutoBrowse.item(id); search(q) = AutoBrowse.search(q) }

        // Someone else (the player) dropped the speaker: free it here too.
        scope.launch {
            Outputs.remote.collect { remote ->
                val cur = Cast.current.value
                if (remote == null && cur != null) Cast.choose(app, null)
            }
        }
    }
}
