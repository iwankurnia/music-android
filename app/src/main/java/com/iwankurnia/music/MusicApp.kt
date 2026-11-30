package com.iwankurnia.music

import android.app.Application
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.feature.collections.CollectionsModule
import com.iwankurnia.music.feature.extras.ExtrasModule
import com.iwankurnia.music.feature.library.LibraryModule
import com.iwankurnia.music.feature.player.PlayerModule
import com.iwankurnia.music.feature.sources.SourcesModule

class MusicApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        // Sources first: the player opens songs through the factory it installs.
        SourcesModule.install(this)
        PlayerModule.install(this)
        LibraryModule.install(this)
        CollectionsModule.install(this)
        ExtrasModule.install(this)
    }
}
