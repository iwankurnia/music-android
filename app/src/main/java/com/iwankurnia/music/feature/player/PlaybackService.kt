package com.iwankurnia.music.feature.player

import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession

/** Stub so the manifest resolves; the player track replaces it with the real service. */
class PlaybackService : MediaLibraryService() {
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = null
}
