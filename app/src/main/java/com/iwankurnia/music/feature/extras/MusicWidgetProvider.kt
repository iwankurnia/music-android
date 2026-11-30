package com.iwankurnia.music.feature.extras

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.iwankurnia.music.core.player.NoPlayer
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.feature.player.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Shared by the three widgets: redraw on request. */
abstract class BaseWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        WidgetCommands.scope.launch {
            try {
                Widgets.refresh(context)
            } finally {
                pending.finish()
            }
        }
    }
}

/** The 4x2 Now Playing widget; also receives every widget button press. */
class MusicWidgetProvider : BaseWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Widgets.ACTION_PLAY_PAUSE, Widgets.ACTION_NEXT, Widgets.ACTION_PREVIOUS, Widgets.ACTION_STATION -> {
                val pending = goAsync()
                WidgetCommands.scope.launch {
                    try {
                        WidgetCommands.run(context.applicationContext, intent)
                    } finally {
                        pending.finish()
                    }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }
}

/** The 4x1 compact widget. */
class CompactWidgetProvider : BaseWidgetProvider()

/** The 4x1 radio favourites widget. */
class RadioWidgetProvider : BaseWidgetProvider()

/**
 * What a widget button does. With the player loaded it goes through [Playback.player] (so a
 * speaker in use gets the command too); otherwise a short-lived MediaController on
 * PlaybackService's session.
 */
object WidgetCommands {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    suspend fun run(context: Context, intent: Intent) {
        val player = Playback.player
        val loaded = player !== NoPlayer && !player.state.value.isIdle
        when (intent.action) {
            Widgets.ACTION_STATION -> {
                val id = intent.getLongExtra(Widgets.EXTRA_STATION, 0)
                val station = withContext(Dispatchers.IO) { runCatching { Widgets.favouriteStations() }.getOrDefault(emptyList()) }
                    .firstOrNull { it.id == id } ?: return
                if (player !== NoPlayer) player.playStation(station)
            }
            Widgets.ACTION_PLAY_PAUSE -> if (loaded) player.playPause() else withController(context) { c ->
                if (c.isPlaying) c.pause() else {
                    if (c.playbackState == androidx.media3.common.Player.STATE_IDLE) c.prepare()
                    c.play()
                }
            }
            Widgets.ACTION_NEXT -> if (loaded) player.next() else withController(context) { it.seekToNext() }
            Widgets.ACTION_PREVIOUS -> if (loaded) player.previous() else withController(context) { it.seekToPrevious() }
        }
    }

    private suspend fun withController(context: Context, block: (MediaController) -> Unit) {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        try {
            val controller = withTimeout(5000) { future.await() }
            try {
                block(controller)
                // Let the command reach the session before letting go.
                delay(400)
            } finally {
                controller.release()
            }
        } catch (e: Exception) {
            MediaController.releaseFuture(future)
        }
    }

    private suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { cont ->
        addListener({
            try {
                cont.resume(get())
            } catch (e: Exception) {
                cont.resumeWithException(e.cause ?: e)
            }
        }, { it.run() })
        cont.invokeOnCancellation { cancel(false) }
    }
}
