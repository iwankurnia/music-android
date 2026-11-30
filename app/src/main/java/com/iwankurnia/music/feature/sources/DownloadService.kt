package com.iwankurnia.music.feature.sources

import android.app.Service
import android.content.Intent
import android.os.IBinder

/** Stub so the manifest resolves; the sources track replaces it. */
class DownloadService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
