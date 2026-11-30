package com.iwankurnia.music.feature.player

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.iwankurnia.music.MainActivity
import com.iwankurnia.music.R
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.player.MediaSources
import com.iwankurnia.music.core.player.Outputs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Playback: ExoPlayer inside a media library session, so the notification, lock screen,
 * Bluetooth and headset buttons and Android Auto all drive the same player. Also here: the sound
 * settings, ReplayGain, crossfade, the sleep timer, play logging, Keep playing, the saved queue,
 * resuming on headphones and handing songs to a network speaker.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var exo: ExoPlayer
    private lateinit var player: SessionPlayer
    private var session: MediaLibrarySession? = null
    private lateinit var audio: AudioManager
    private lateinit var store: QueueStore
    private val sound = SoundEngine()
    private var settings = AppSettings()
    private var settingsLoaded = false

    private var current: Song? = null
    private var logSong: Song? = null
    private var logPlayedMs = 0L
    private var logLastTick = 0L

    private var fadeInAfterAuto = false
    private var sleepEndsHere = false
    private var pausedByNoisyAt = 0L
    private var gapJob: Job? = null
    private var keepPlayingBusy = false
    private var lastSaveAt = 0L
    private var saveJob: Job? = null
    private var restored = false

    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        PlayerHub.init(this)
        audio = getSystemService(AudioManager::class.java)
        store = QueueStore(File(filesDir, "queue.json"))

        val sources = MediaSources.factory(this)
        exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setMediaSourceFactory(DefaultMediaSourceFactory(sources))
            .build()
        player = SessionPlayer(exo).also { p ->
            p.songForRemote = ::songForRemote
            p.onUserPlay = { pausedByNoisyAt = 0; gapJob?.cancel(); cancelResumeNotice() }
            p.onRemoteEnded = {
                finishPlay(reachedEnd = true)
                if (exo.repeatMode == Player.REPEAT_MODE_ONE) startPlay(exo.currentMediaItem)
            }
        }
        exo.addListener(listener)

        val open = PendingIntent.getActivity(
            this, 0,
            // Tapping the notification or the lock-screen player opens Now Playing.
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_NOW_PLAYING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(open)
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelName(R.string.player_notification_channel)
                .build()
                .apply { setSmallIcon(R.drawable.ic_stat_music) },
        )
        setListener(ForegroundRefused())

        sound.attach(exo.audioSessionId)
        scope.launch { SettingsStore.flow(this@PlaybackService).collect { applySettings(it) } }
        scope.launch { PlayerHub.sleep.collect { updatePauseAtEnd() } }
        scope.launch { PlayerHub.keepPlaying.collect { if (it) maybeKeepPlaying() } }
        scope.launch {
            Outputs.remote.collect { r ->
                player.setRemote(r)
                updateOutputName()
                updatePauseAtEnd()
            }
        }
        audio.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        updateOutputName()
        scope.launch { restore() }
        scope.launch { tick() }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        saveNow()
        if (!isPlaybackOngoing) pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        // Written here and now: the scope is cancelled below.
        saveNow(sync = true)
        finishPlay(reachedEnd = false, sync = true)
        audio.unregisterAudioDeviceCallback(devices)
        clearListener()
        // Cancelled before the speaker is let go, so our own collector can't hand playback back to
        // the phone (setRemote(null) resumes here) on a player that is about to be released.
        scope.cancel()
        // Let go of the network speaker: Cast closes it, so it stops polling and calling back.
        player.remote?.onEnded = null
        if (Outputs.remote.value != null) Outputs.remote.value = null
        sound.release()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }

    // ---- settings ----

    private fun applySettings(s: AppSettings) {
        val first = !settingsLoaded
        val old = settings
        settings = s
        settingsLoaded = true
        sound.apply(s)
        if (first || old.speed != s.speed) exo.playbackParameters = PlaybackParameters(s.speed.coerceIn(0.5f, 2f), 1f)
        updatePauseAtEnd()
    }

    /**
     * ExoPlayer pauses at the end of the song when the sleep timer ends there, or for the short
     * gap between songs when gapless is off (and no crossfade).
     */
    private fun updatePauseAtEnd() {
        val sleep = PlayerHub.sleep.value
        sleepEndsHere = when (sleep.mode) {
            SleepMode.END_OF_SONG -> true
            SleepMode.END_OF_ALBUM -> isLastOfAlbum()
            else -> false
        }
        val station = exo.currentMediaItem?.let { PlayerItems.stationOf(it) } != null
        val gap = !settings.gapless && settings.crossfadeSeconds == 0 && player.remote == null && !station
        exo.pauseAtEndOfMediaItems = sleepEndsHere || gap
    }

    private fun isLastOfAlbum(): Boolean {
        val cur = current ?: return true
        val next = exo.nextMediaItemIndex
        if (next == C.INDEX_UNSET) return true
        val n = PlayerItems.songOf(exo.getMediaItemAt(next)) ?: return true
        return n.albumKey != cur.albumKey || cur.albumKey.isBlank()
    }

    // ---- the player's events ----

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val auto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO || reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
            finishPlay(reachedEnd = auto)
            fadeInAfterAuto = auto
            current = mediaItem?.let { PlayerItems.songOf(it) }
            startPlay(mediaItem)
            player.onTransition()
            updatePauseAtEnd()
            maybeKeepPlaying()
            saveSoon()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                updatePauseAtEnd()
                maybeKeepPlaying()
                saveSoon()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                pausedByNoisyAt = SystemClock.elapsedRealtime()
            }
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) {
                if (sleepEndsHere) {
                    PlayerHub.setSleep(SleepMode.OFF)
                } else if (player.remote == null) {
                    // Gapless off: a breath between songs, then on to the next.
                    player.hold = true
                    gapJob?.cancel()
                    gapJob = scope.launch {
                        delay(GAP_MS)
                        if (player.hold) {
                            player.hold = false
                            exo.play()
                        }
                    }
                }
            }
            saveSoon()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                finishPlay(reachedEnd = true)
                maybeKeepPlaying()
            }
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            updatePauseAtEnd()
            saveSoon()
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            sound.attach(audioSessionId)
            sound.apply(settings)
        }

        override fun onMetadata(metadata: Metadata) {
            val item = exo.currentMediaItem ?: return
            if (PlayerItems.stationOf(item) == null) return
            var title: String? = null
            for (i in 0 until metadata.length()) {
                when (val e = metadata.get(i)) {
                    is IcyInfo -> e.title?.let { title = it }
                    is TextInformationFrame -> if (e.id == "TIT2") e.values.firstOrNull()?.let { title = it }
                }
            }
            val t = title?.trim()?.takeIf { it.isNotEmpty() } ?: return
            if (t == item.mediaMetadata.artist?.toString()) return
            val updated = item.buildUpon().setMediaMetadata(item.mediaMetadata.buildUpon().setArtist(t).build()).build()
            player.replaceMediaItem(exo.currentMediaItemIndex, updated)
        }
    }

    // ---- once a tick: volume (ReplayGain × crossfade × sleep fade), sleep timer, play time ----

    private suspend fun tick() {
        logLastTick = SystemClock.elapsedRealtime()
        while (scope.isActive) {
            val playing = player.playingAnywhere
            val now = SystemClock.elapsedRealtime()
            if (logSong != null && playing) logPlayedMs += now - logLastTick
            logLastTick = now

            var sleepFactor = 1f
            val sleep = PlayerHub.sleep.value
            if (sleep.mode == SleepMode.MINUTES && sleep.endsAt != null) {
                val left = sleep.endsAt - System.currentTimeMillis()
                if (left <= 0) {
                    PlayerHub.setSleep(SleepMode.OFF)
                    player.pause()
                } else if (settings.sleepFadeOut) {
                    sleepFactor = SoundMath.sleepFadeFactor(left)
                }
            } else if (sleepEndsHere && settings.sleepFadeOut && exo.duration != C.TIME_UNSET) {
                sleepFactor = SoundMath.sleepFadeFactor(exo.duration - exo.currentPosition)
            }

            val song = current
            val crossfade = if (song != null && player.remote == null && exo.duration != C.TIME_UNSET) {
                SoundMath.crossfadeFactor(
                    exo.currentPosition, exo.duration, settings.crossfadeSeconds * 1000L, fadeInAfterAuto,
                    fadeOut = exo.hasNextMediaItem() || exo.repeatMode != Player.REPEAT_MODE_OFF,
                )
            } else 1f
            val gain = song?.let { SoundMath.gainToVolume(SoundMath.replayGainDb(settings.replayGain, it.replayGainTrack, it.replayGainAlbum)) } ?: 1f
            val volume = (gain * crossfade * sleepFactor).coerceIn(0f, 1f)
            if (kotlin.math.abs(exo.volume - volume) > 0.001f) exo.volume = volume

            if (playing && now - lastSaveAt > 15_000) saveNow()
            delay(if (playing) 100 else 500)
        }
    }

    // ---- play logging ----

    private fun startPlay(item: MediaItem?) {
        logSong = item?.let { PlayerItems.songOf(it) }
        logPlayedMs = 0
        logLastTick = SystemClock.elapsedRealtime()
    }

    private fun finishPlay(reachedEnd: Boolean, sync: Boolean = false) {
        val s = logSong ?: return
        logSong = null
        val played = logPlayedMs
        logPlayedMs = 0
        // A file opened from another app (not in the library) has no row to log against.
        if (s.id <= 0) return
        if (!PlayRules.shouldRecord(played, reachedEnd)) return
        val o = PlayRules.classify(played, s.durationMs, reachedEnd)
        val write = { runCatching { Library.recordPlay(s.id, played, o.completed, o.skipped) } }
        if (sync) write() else scope.launch(Dispatchers.IO) { write() }
    }

    // ---- Keep playing ----

    private fun maybeKeepPlaying() {
        if (!PlayerHub.keepPlaying.value || keepPlayingBusy || !restored) return
        if (exo.mediaItemCount == 0 || exo.hasNextMediaItem() || exo.repeatMode != Player.REPEAT_MODE_OFF) return
        val cur = exo.currentMediaItem ?: return
        if (PlayerItems.stationOf(cur) != null) return
        val queue = (0 until exo.mediaItemCount).mapNotNull { PlayerItems.songOf(exo.getMediaItemAt(it)) }
        if (queue.isEmpty()) return
        keepPlayingBusy = true
        scope.launch {
            val more = withContext(Dispatchers.IO) { runCatching { SimilarSongs.pick(queue) }.getOrDefault(emptyList()) }
            if (more.isNotEmpty() && !exo.hasNextMediaItem() && exo.mediaItemCount > 0) {
                val ended = exo.playbackState == Player.STATE_ENDED
                player.addMediaItems(more.map { PlayerItems.song(it, PlayerItems.FLAG_AUTO) })
                if (ended) {
                    exo.seekTo(exo.currentMediaItemIndex + 1, 0)
                    exo.play()
                }
            }
            keepPlayingBusy = false
        }
    }

    // ---- outputs ----

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            updateOutputName()
            val headphones = addedDevices.any { it.isSink && it.type in HEADPHONE_TYPES }
            val recent = pausedByNoisyAt > 0 && SystemClock.elapsedRealtime() - pausedByNoisyAt < RESUME_WINDOW_MS
            if (headphones && recent && settings.resumeOnHeadphones && !exo.playWhenReady && player.remote == null) {
                pausedByNoisyAt = 0
                // From the background Android may refuse the foreground service that playing needs;
                // then [ForegroundRefused] pauses again and leaves a "Tap to resume" notification.
                player.play()
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = updateOutputName()
    }

    private fun updateOutputName() {
        player.remote?.let { PlayerHub.outputName.value = it.name; return }
        val outs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bt = outs.firstOrNull { it.type in BLUETOOTH_TYPES }
        val wired = outs.firstOrNull { it.type in WIRED_TYPES }
        PlayerHub.outputName.value = when {
            bt != null -> bt.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth"
            wired != null -> if (wired.type == AudioDeviceInfo.TYPE_USB_HEADSET) "USB headphones" else "Wired headphones"
            else -> "This phone"
        }
    }

    /** A network speaker plays [Song]s; a station goes as a stream "song". */
    private fun songForRemote(item: MediaItem): Song? {
        PlayerItems.songOf(item)?.let { return it }
        val st = PlayerItems.stationOf(item) ?: return null
        val url = item.localConfiguration?.uri?.toString() ?: st.url
        return Song(
            id = -st.id, uri = url, source = SourceKind.PHONE, sourceId = "", folder = "", fileName = "",
            title = st.name, artist = item.mediaMetadata.artist?.toString() ?: "", album = "Radio", albumArtist = "", albumKey = "",
            genre = st.tags, year = 0, track = 0, disc = 0, durationMs = 0,
            mime = if (st.codec.equals("AAC", true) || st.codec.contains("AAC+", true)) "audio/aac" else "audio/mpeg",
            bitrate = st.bitrate * 1000, sampleRate = 0, bitsPerSample = 0, size = 0, modified = 0, addedAt = 0,
            artPath = st.favicon.ifBlank { null }, lrcPath = null, replayGainTrack = null, replayGainAlbum = null,
        )
    }

    // ---- the saved queue ----

    private fun saveSoon() {
        if (!restored) return
        saveJob?.cancel()
        saveJob = scope.launch { delay(800); saveNow() }
    }

    private fun saveNow(sync: Boolean = false) {
        if (!restored || !::exo.isInitialized) return
        lastSaveAt = SystemClock.elapsedRealtime()
        val n = exo.mediaItemCount
        val ords = player.ords
        val items = (0 until n).map { i ->
            val it = exo.getMediaItemAt(i)
            SavedItem(it.mediaId, PlayerItems.flagOf(it), ords.getOrElse(i) { i.toDouble() }, PlayerItems.stationOf(it))
        }
        val q = SavedQueue(
            items = items, index = exo.currentMediaItemIndex.coerceAtLeast(0),
            positionMs = exo.contentPosition.coerceAtLeast(0), shuffle = player.shuffle, repeat = exo.repeatMode,
            label = exo.playlistMetadata.title?.toString() ?: "",
        )
        if (sync) store.save(q) else scope.launch(Dispatchers.IO) { store.save(q) }
    }

    private suspend fun restore() {
        try {
            val saved = withContext(Dispatchers.IO) { store.load() } ?: return
            if (saved.items.isEmpty() || exo.mediaItemCount > 0) return
            val (kept, index, position) = withContext(Dispatchers.IO) { QueueStore.resolve(saved) }
            if (kept.isEmpty() || exo.mediaItemCount > 0) return
            val items = kept.map { (s, v) ->
                when (v) {
                    is Song -> PlayerItems.song(v, s.flag)
                    is com.iwankurnia.music.core.model.Station -> PlayerItems.station(v, v.url)
                    else -> error("unknown")
                }
            }
            player.restore(items, kept.map { it.first.ord }, index, position, saved.shuffle)
            exo.repeatMode = saved.repeat
            exo.playlistMetadata = MediaMetadata.Builder().setTitle(saved.label).build()
            current = PlayerItems.songOf(items[index])
            // A station saved behind a .pls/.m3u address gets its real stream again.
            kept.forEachIndexed { i, (_, v) ->
                if (v is com.iwankurnia.music.core.model.Station && PlaylistFiles.needsResolving(v.url)) {
                    scope.launch {
                        val (url, hls) = withContext(Dispatchers.IO) { Stations.resolveStream(v.url) }
                        if (i < exo.mediaItemCount && exo.getMediaItemAt(i).mediaId == PlayerItems.STATION + v.id) {
                            player.replaceMediaItem(i, PlayerItems.station(v, url, hls = hls))
                        }
                    }
                }
            }
        } finally {
            restored = true
        }
    }

    private fun savedForResumption(): MediaSession.MediaItemsWithStartPosition? {
        val saved = store.load() ?: return null
        val (kept, index, position) = QueueStore.resolve(saved)
        if (kept.isEmpty()) return null
        val items = kept.map { (s, v) ->
            when (v) {
                is Song -> PlayerItems.song(v, s.flag)
                is com.iwankurnia.music.core.model.Station -> Stations.resolveStream(v.url).let { (u, h) -> PlayerItems.station(v, u, hls = h) }
                else -> error("unknown")
            }
        }
        return MediaSession.MediaItemsWithStartPosition(items, index, position)
    }

    // ---- resolving what controllers and browsers ask to play ----

    /** Playable items for a requested item: songs, stations (stream resolved), albums and playlists expanded. */
    private fun resolve(item: MediaItem): List<MediaItem> {
        val id = item.mediaId
        PlayerItems.stationOf(item)?.let { st ->
            val (url, hls) = Stations.resolveStream(st.url)
            return listOf(PlayerItems.station(st, url, item.mediaMetadata.artist?.toString(), hls))
        }
        PlayerItems.stationId(id)?.let { sid ->
            val st = Stations.byId(sid) ?: return emptyList()
            val (url, hls) = Stations.resolveStream(st.url)
            return listOf(PlayerItems.station(st, url, hls = hls))
        }
        PlayerItems.songId(id)?.let { songId ->
            val uri = item.requestMetadata.mediaUri
            if (uri != null && item.mediaMetadata.extras?.containsKey("s.uri") == true) return listOf(item.buildUpon().setUri(uri).build())
            return Library.song(songId)?.let { listOf(PlayerItems.song(it, PlayerItems.flagOf(item))) } ?: emptyList()
        }
        if (id.startsWith(PlayerItems.ALBUM)) {
            val songs = Library.albumSongs(id.removePrefix(PlayerItems.ALBUM))
            if (songs.isNotEmpty()) return songs.map { PlayerItems.song(it) }
        }
        if (id.startsWith(PlayerItems.PLAYLIST)) {
            id.removePrefix(PlayerItems.PLAYLIST).toLongOrNull()?.let { pl ->
                val songs = BrowseTree.playlistSongs(pl)
                if (songs.isNotEmpty()) return songs.map { PlayerItems.song(it) }
            }
        }
        BrowseTree.provider?.resolve(id)?.let { list ->
            return list.flatMap { r -> if (r.localConfiguration != null) listOf(r) else if (r.mediaId != id) resolve(r) else emptyList() }
        }
        item.requestMetadata.searchQuery?.takeIf { it.isNotBlank() }?.let { q -> return searchToPlay(q) }
        item.requestMetadata.mediaUri?.let { return listOf(item.buildUpon().setUri(it).build()) }
        return emptyList()
    }

    /** "Play <something>" by voice: the provider's search, or titles and artists in the library. */
    private fun searchToPlay(query: String): List<MediaItem> {
        BrowseTree.provider?.search(query, null)?.filter { it.mediaMetadata.isPlayable == true }?.takeIf { it.isNotEmpty() }?.let { found ->
            // Resolved by media id: the provider's items carry raw addresses (a station's .pls/.m3u
            // file, no station extras), and only resolve() makes them playable queue items.
            return found.flatMap { resolve(MediaItem.Builder().setMediaId(it.mediaId).build()) }
        }
        val like = "%${query.trim()}%"
        return Library.songs("title LIKE ? OR artist LIKE ? OR album LIKE ?", arrayOf(like, like, like), "artist COLLATE NOCASE, album_key, disc, track LIMIT 200")
            .map { PlayerItems.song(it) }
    }

    /** Runs [block] off the main thread and hands Media3 a future. */
    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val f = SettableFuture.create<T>()
        scope.launch {
            try {
                f.set(withContext(Dispatchers.IO) { block() })
            } catch (e: Throwable) {
                f.setException(e)
            }
        }
        return f
    }

    // ---- playback Android would not let start from the background ----

    /**
     * Android refused the foreground service playback needs (for example resuming on headphones
     * while the app is in the background). Rather than play on without a notification, pause and
     * leave a "Tap to resume" notification that opens the app and resumes there.
     */
    private inner class ForegroundRefused : MediaSessionService.Listener {
        override fun onForegroundServiceStartNotAllowedException() {
            player.pause()
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID) == null) {
                // The same channel the media notification uses (Media3 creates it on first use).
                nm.createNotificationChannel(
                    NotificationChannel(
                        DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID,
                        getString(R.string.player_notification_channel),
                        NotificationManager.IMPORTANCE_LOW,
                    ),
                )
            }
            val resume = PendingIntent.getActivity(
                this@PlaybackService, 1,
                Intent(this@PlaybackService, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    .putExtra(MainActivity.EXTRA_OPEN, MainActivity.OPEN_NOW_PLAYING)
                    .putExtra(MainActivity.EXTRA_RESUME, true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val title = exo.currentMediaItem?.mediaMetadata?.title?.toString()?.takeIf { it.isNotBlank() }
            val n = Notification.Builder(this@PlaybackService, DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_music)
                .setContentTitle("Tap to resume")
                .setContentText(title?.let { "Music paused: $it" } ?: "Music couldn't start playing in the background.")
                .setContentIntent(resume)
                .setAutoCancel(true)
                .build()
            runCatching { nm.notify(RESUME_NOTIFICATION_ID, n) }
        }
    }

    private fun cancelResumeNotice() {
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(RESUME_NOTIFICATION_ID) }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (!settings.androidAuto && controller.packageName in AUTO_PACKAGES) return MediaSession.ConnectionResult.reject()
            return super.onConnect(session, controller)
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = future {
            LibraryResult.ofItem(BrowseTree.provider?.getRoot(params) ?: BrowseTree.fallbackRoot, params)
        }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String, page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val list = BrowseTree.provider?.getChildren(parentId, page, pageSize, params) ?: emptyList()
            LibraryResult.ofItemList(list, params)
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = future {
            val item = BrowseTree.provider?.getItem(mediaId)
                ?: PlayerItems.songId(mediaId)?.let { Library.song(it) }?.let { PlayerItems.song(it) }
            if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> = future {
            val n = BrowseTree.provider?.search(query, params)?.size ?: 0
            withContext(Dispatchers.Main) { session.notifySearchResultChanged(browser, query, n, params) }
            LibraryResult.ofVoid()
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, page: Int, pageSize: Int, params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            val all = BrowseTree.provider?.search(query, params) ?: emptyList()
            LibraryResult.ofItemList(all.drop(page * pageSize).take(pageSize), params)
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = future { mediaItems.flatMap { resolve(it) }.toMutableList() }

        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>,
            startIndex: Int, startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
            val groups = mediaItems.map { resolve(it) }
            val flat = groups.flatten()
            val start = if (startIndex == C.INDEX_UNSET || startIndex < 0) startIndex
            else groups.take(startIndex.coerceAtMost(groups.size)).sumOf { it.size }.coerceAtMost((flat.size - 1).coerceAtLeast(0))
            if (controller.packageName != packageName) {
                val label = browseLabel(mediaItems.singleOrNull()?.mediaId)
                withContext(Dispatchers.Main) { exo.playlistMetadata = MediaMetadata.Builder().setTitle(label).build() }
            }
            MediaSession.MediaItemsWithStartPosition(flat, start, startPositionMs)
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
            savedForResumption() ?: MediaSession.MediaItemsWithStartPosition(emptyList(), 0, 0)
        }
    }

    /** "Playing from" for what Auto started: an album, a playlist, Radio. */
    private fun browseLabel(mediaId: String?): String = when {
        mediaId == null -> ""
        mediaId.startsWith(PlayerItems.ALBUM) -> Library.album(mediaId.removePrefix(PlayerItems.ALBUM))?.title ?: ""
        mediaId.startsWith(PlayerItems.PLAYLIST) -> mediaId.removePrefix(PlayerItems.PLAYLIST).toLongOrNull()?.let { BrowseTree.playlistName(it) }?.let { "Playlist · $it" } ?: ""
        mediaId.startsWith(PlayerItems.STATION) -> "Radio"
        else -> ""
    }

    companion object {
        private const val GAP_MS = 1_000L
        /** Not the media notification's id (DefaultMediaNotificationProvider uses 1001). */
        private const val RESUME_NOTIFICATION_ID = 2001
        private const val RESUME_WINDOW_MS = 30 * 60_000L
        private val AUTO_PACKAGES = setOf("com.google.android.projection.gearhead", "com.google.android.apps.automotive.media")
        private val BLUETOOTH_TYPES = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER,
            AudioDeviceInfo.TYPE_HEARING_AID,
        )
        private val WIRED_TYPES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)
        private val HEADPHONE_TYPES = BLUETOOTH_TYPES + WIRED_TYPES
    }
}

/** Keep playing: songs like the ones in the queue, from the phone's own library. */
object SimilarSongs {
    fun pick(queue: List<Song>, limit: Int = 10, now: Long = System.currentTimeMillis()): List<Song> {
        val recent = queue.takeLast(5)
        val artists = recent.map { it.artist }.filter { it.isNotBlank() }.distinct()
        val genres = recent.map { it.genre }.filter { it.isNotBlank() }.distinct()
        val inQueue = queue.map { it.id }.toSet()
        val since = now - 2 * 24 * 3_600_000L
        val notRecent = "id NOT IN (SELECT song_id FROM plays WHERE played_at > $since)"
        val found = mutableListOf<Song>()
        if (artists.isNotEmpty() || genres.isNotEmpty()) {
            val conds = buildList {
                if (artists.isNotEmpty()) add("artist IN (${artists.joinToString(",") { "?" }})")
                if (genres.isNotEmpty()) add("genre IN (${genres.joinToString(",") { "?" }})")
            }
            found += Library.songs("(${conds.joinToString(" OR ")}) AND $notRecent", (artists + genres).toTypedArray(), "RANDOM() LIMIT ${limit * 3}")
                .filter { it.id !in inQueue }.take(limit)
        }
        if (found.size < limit) {
            val have = found.map { it.id }.toSet()
            found += Library.songs(notRecent, emptyArray(), "RANDOM() LIMIT ${limit * 3}")
                .filter { it.id !in inQueue && it.id !in have }.take(limit - found.size)
        }
        return found
    }
}
