package com.iwankurnia.music.feature.extras

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import com.iwankurnia.music.MainActivity
import com.iwankurnia.music.R
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.core.player.MusicPlayer
import com.iwankurnia.music.core.player.Playback
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * The three home-screen widgets (classic RemoteViews): 4x2 Now Playing, 4x1 compact and 4x1 radio
 * favourites. While the app's process lives they follow the player; the launcher keeps the last
 * frame when it doesn't.
 */
object Widgets {
    const val ACTION_PLAY_PAUSE = "com.iwankurnia.music.widget.PLAY_PAUSE"
    const val ACTION_NEXT = "com.iwankurnia.music.widget.NEXT"
    const val ACTION_PREVIOUS = "com.iwankurnia.music.widget.PREVIOUS"
    const val ACTION_STATION = "com.iwankurnia.music.widget.STATION"
    const val EXTRA_STATION = "station_id"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val throttle = WidgetThrottle()
    @Volatile private var opacity = 70
    @Volatile private var model: NowModel = NowModel.IDLE
    @Volatile private var installed = false

    private val stationIds = intArrayOf(R.id.widget_station0, R.id.widget_station1, R.id.widget_station2, R.id.widget_station3)
    private val gapIds = intArrayOf(R.id.widget_gap0, R.id.widget_gap1, R.id.widget_gap2, R.id.widget_gap3)

    @OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        scope.launch {
            SettingsStore.flow(app).map { it.widgetOpacity }.distinctUntilChanged().collect {
                opacity = it
                throttle.reset()
                drawNow(app, model, full = true)
                drawRadio(app)
            }
        }
        scope.launch {
            // The player track may install its player after us: follow whichever is current.
            flow {
                var last: MusicPlayer? = null
                while (true) {
                    val p = Playback.player
                    if (p !== last) {
                        last = p
                        emit(p)
                    }
                    delay(1000)
                }
            }.flatMapLatest { it.state }
                .map(NowModel::of)
                .distinctUntilChanged()
                .collectLatest { m ->
                    model = m
                    var action = throttle.decide(m, System.currentTimeMillis())
                    if (action == WidgetThrottle.Action.WAIT) {
                        delay(1000)
                        action = throttle.decide(m, System.currentTimeMillis())
                    }
                    when (action) {
                        WidgetThrottle.Action.FULL -> {
                            drawNow(app, m, full = true)
                            drawRadio(app)
                        }
                        WidgetThrottle.Action.PROGRESS -> drawNow(app, m, full = false)
                        else -> Unit
                    }
                }
        }
        scope.launch {
            Library.ticks.debounce(500).map { runCatching { favouriteStations() }.getOrDefault(emptyList()) }
                .distinctUntilChanged().collect { drawRadio(app, it) }
        }
    }

    // ---- drawing ----

    private fun ids(context: Context, cls: Class<out AppWidgetProvider>): IntArray =
        runCatching { AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, cls)) }.getOrDefault(IntArray(0))

    /** Redraws every widget from what is known now (a widget was added or the launcher asked). */
    suspend fun refresh(context: Context) {
        val app = context.applicationContext
        opacity = runCatching { SettingsStore.get(app).widgetOpacity }.getOrDefault(opacity)
        model = NowModel.of(Playback.player.state.value)
        throttle.reset()
        drawNow(app, model, full = true)
        drawRadio(app)
    }

    private fun drawNow(context: Context, m: NowModel, full: Boolean) {
        val mgr = AppWidgetManager.getInstance(context)
        val big = ids(context, MusicWidgetProvider::class.java)
        val small = ids(context, CompactWidgetProvider::class.java)
        runCatching {
            if (big.isNotEmpty()) {
                if (full) mgr.updateAppWidget(big, bigViews(context, m)) else mgr.partiallyUpdateAppWidget(big, bigProgress(context, m))
            }
            if (small.isNotEmpty()) {
                if (full) mgr.updateAppWidget(small, compactViews(context, m)) else mgr.partiallyUpdateAppWidget(small, compactProgress(context, m))
            }
        }
    }

    private fun alpha(): Int = (opacity.coerceIn(0, 100) * 255 + 50) / 100

    private fun bigViews(context: Context, m: NowModel): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_now_playing)
        val d = context.resources.displayMetrics.density
        val size = (168 * d).toInt().coerceAtMost(420)
        v.setInt(R.id.widget_bg, "setImageAlpha", alpha())
        v.setImageViewBitmap(R.id.widget_art, WidgetArt.get(m.artPath, m.artSeed, size, size * 22f / 168f))
        v.setTextViewText(R.id.widget_title, m.title)
        v.setTextViewText(R.id.widget_artist, m.subtitle)
        v.setViewVisibility(R.id.widget_progress, if (m.kind == NowModel.Kind.SONG) View.VISIBLE else View.INVISIBLE)
        v.setProgressBar(R.id.widget_progress, 1000, m.progress, false)
        playButton(context, v, m)
        val open = openPending(context, m)
        v.setOnClickPendingIntent(R.id.widget_art, open)
        v.setOnClickPendingIntent(R.id.widget_open, open)
        v.setOnClickPendingIntent(R.id.widget_previous, if (m.kind == NowModel.Kind.IDLE) open else broadcast(context, ACTION_PREVIOUS, 2))
        v.setOnClickPendingIntent(R.id.widget_next, if (m.kind == NowModel.Kind.IDLE) open else broadcast(context, ACTION_NEXT, 3))
        return v
    }

    private fun bigProgress(context: Context, m: NowModel): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_now_playing).apply { setProgressBar(R.id.widget_progress, 1000, m.progress, false) }

    private fun compactViews(context: Context, m: NowModel): RemoteViews {
        val v = RemoteViews(context.packageName, R.layout.widget_compact)
        val d = context.resources.displayMetrics.density
        v.setInt(R.id.widget_bg, "setImageAlpha", alpha())
        v.setImageViewBitmap(R.id.widget_art, WidgetArt.get(m.artPath, m.artSeed, (64 * d).toInt().coerceAtMost(200), -1f))
        v.setTextViewText(R.id.widget_title, m.title)
        v.setTextViewText(R.id.widget_artist, m.compactSubtitle)
        playButton(context, v, m)
        v.setOnClickPendingIntent(R.id.widget_open, openPending(context, m))
        return v
    }

    private fun compactProgress(context: Context, m: NowModel): RemoteViews =
        RemoteViews(context.packageName, R.layout.widget_compact).apply { setTextViewText(R.id.widget_artist, m.compactSubtitle) }

    private fun playButton(context: Context, v: RemoteViews, m: NowModel) {
        v.setImageViewResource(R.id.widget_play, if (m.isPlaying) R.drawable.widget_ic_pause else R.drawable.widget_ic_play)
        v.setContentDescription(R.id.widget_play, context.getString(if (m.isPlaying) R.string.widget_pause else R.string.widget_play))
        // Nothing loaded: the button opens the app to choose something.
        v.setOnClickPendingIntent(R.id.widget_play, if (m.kind == NowModel.Kind.IDLE) openApp(context, null, 10) else broadcast(context, ACTION_PLAY_PAUSE, 1))
    }

    private fun drawRadio(context: Context, stations: List<Station>? = null) {
        val ids = ids(context, RadioWidgetProvider::class.java)
        if (ids.isEmpty()) return
        val list = stations ?: runCatching { favouriteStations() }.getOrDefault(emptyList())
        val v = RemoteViews(context.packageName, R.layout.widget_radio)
        v.setInt(R.id.widget_bg, "setImageAlpha", alpha())
        val size = (56 * context.resources.displayMetrics.density).toInt().coerceAtMost(180)
        v.setViewVisibility(R.id.widget_radio_empty, if (list.isEmpty()) View.VISIBLE else View.GONE)
        v.setOnClickPendingIntent(R.id.widget_radio_label, openApp(context, MainActivity.OPEN_RADIO, 11))
        v.setOnClickPendingIntent(R.id.widget_radio_empty, openApp(context, MainActivity.OPEN_RADIO, 11))
        for (i in stationIds.indices) {
            val st = list.getOrNull(i)
            v.setViewVisibility(stationIds[i], if (st != null) View.VISIBLE else View.GONE)
            v.setViewVisibility(gapIds[i], if (st != null) View.VISIBLE else View.GONE)
            if (st == null) continue
            v.setImageViewBitmap(stationIds[i], WidgetArt.get(null, st.name, size, -1f, WidgetArt.initial(st.name)))
            val playing = model.kind == NowModel.Kind.RADIO && model.stationId == st.id && model.isPlaying
            v.setContentDescription(stationIds[i], if (playing) "${st.name}, playing" else st.name)
            v.setOnClickPendingIntent(stationIds[i], stationPending(context, st.id))
        }
        runCatching { AppWidgetManager.getInstance(context).updateAppWidget(ids, v) }
    }

    /** Up to four favourite stations, oldest favourite first so the buttons don't move about. */
    fun favouriteStations(): List<Station> =
        Library.db.rawQuery(
            "SELECT id, uuid, name, url, homepage, favicon, tags, country, codec, bitrate, favourite, custom FROM stations " +
                "WHERE favourite = 1 ORDER BY added_at, id LIMIT 4",
            null,
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Station(
                        id = c.getLong(0), uuid = c.getString(1), name = c.getString(2), url = c.getString(3), homepage = c.getString(4),
                        favicon = c.getString(5), tags = c.getString(6), country = c.getString(7), codec = c.getString(8),
                        bitrate = c.getInt(9), favourite = c.getInt(10) != 0, custom = c.getInt(11) != 0,
                    ),
                )
            }
        }

    // ---- intents ----

    private fun broadcast(context: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code,
            Intent(context, MusicWidgetProvider::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun stationPending(context: Context, id: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context, 100,
            Intent(context, MusicWidgetProvider::class.java).setAction(ACTION_STATION)
                // A distinct data uri per station keeps the four PendingIntents apart.
                .setData(Uri.parse("music-widget://station/$id")).putExtra(EXTRA_STATION, id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun openPending(context: Context, m: NowModel): PendingIntent =
        if (m.kind == NowModel.Kind.IDLE) openApp(context, null, 10) else openApp(context, MainActivity.OPEN_NOW_PLAYING, 12)

    fun openApp(context: Context, open: String?, code: Int): PendingIntent =
        PendingIntent.getActivity(
            context, code,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { if (open != null) putExtra(MainActivity.EXTRA_OPEN, open) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
