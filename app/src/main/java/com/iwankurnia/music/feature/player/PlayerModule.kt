package com.iwankurnia.music.feature.player

import android.app.Application
import com.iwankurnia.music.core.player.Playback

/** Called once from MusicApp.onCreate: the player track's start-up wiring. */
object PlayerModule {
    fun install(app: Application) {
        PlayerItems.appContext = app
        PlayerHub.init(app)
        val controller = PlayerController(app)
        Playback.player = controller
        controller.start()
    }
}
