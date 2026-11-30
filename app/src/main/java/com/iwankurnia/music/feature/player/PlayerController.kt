package com.iwankurnia.music.feature.player

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import android.provider.OpenableColumns
import android.os.Looper
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.RepeatMode
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.core.player.MusicPlayer
import com.iwankurnia.music.core.player.PlayerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * [MusicPlayer] for the screens, on a Media3 MediaController bound to [PlaybackService].
 * Commands sent before the controller is connected wait and go out once it is.
 */
@OptIn(UnstableApi::class)
class PlayerController(private val app: Application) : MusicPlayer {
    private val _state = MutableStateFlow(PlayerState())
    override val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Queue flags in step with [PlayerState.queue]: [PlayerItems.FLAG_ADDED], [PlayerItems.FLAG_AUTO]. */
    private val _flags = MutableStateFlow<List<Int>>(emptyList())
    val flags: StateFlow<List<Int>> = _flags.asStateFlow()

    /** True once the controller is connected to the service (and its first state is published). */
    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    /** When the current station started (Now Playing's "Live for 42 min"). */
    var stationStartedAt = 0L
        private set

    private var controller: MediaController? = null
    private var connecting: ListenableFuture<MediaController>? = null
    private val pending = ArrayDeque<(MediaController) -> Unit>()
    private val scope = MainScope()
    private var ticker: Job? = null
    private var error: String? = null
    private var lastStationId = Long.MIN_VALUE
    private var queue: List<Song> = emptyList()
    private var inForeground = false

    fun start() {
        scope.launch { PlayerHub.sleep.collect { publish() } }
        scope.launch { PlayerHub.outputName.collect { publish() } }
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            LifecycleEventObserver { _, e ->
                when (e) {
                    Lifecycle.Event.ON_START -> { inForeground = true; connect() }
                    Lifecycle.Event.ON_STOP -> {
                        inForeground = false
                        // Let the service stop when nothing plays and nobody looks.
                        scope.launch {
                            delay(10_000)
                            val c = controller
                            if (!inForeground && c != null && !c.playWhenReady) disconnect()
                        }
                    }
                    else -> Unit
                }
            },
        )
    }

    private fun connect() {
        if (controller != null || connecting != null) return
        val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
        val f = MediaController.Builder(app, token).setApplicationLooper(Looper.getMainLooper()).buildAsync()
        connecting = f
        f.addListener({
            connecting = null
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            controller = c
            c.addListener(listener)
            rebuildQueue(c)
            publish()
            updateTicker()
            _connected.value = true
            while (pending.isNotEmpty()) pending.removeFirst().invoke(c)
        }, ContextCompat.getMainExecutor(app))
    }

    private fun disconnect() {
        val c = controller ?: return
        c.removeListener(listener)
        c.release()
        controller = null
        _connected.value = false
        ticker?.cancel()
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null && c.isConnected) block(c) else {
            if (c != null) controller = null
            pending.addLast(block)
            connect()
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val c = controller ?: return
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) error = null
            if (events.contains(Player.EVENT_IS_PLAYING_CHANGED) && c.isPlaying) error = null
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED)) rebuildQueue(c)
            publish()
            updateTicker()
        }

        override fun onPlayerError(e: PlaybackException) {
            error = friendly(e)
            publish()
        }
    }

    private fun updateTicker() {
        val c = controller
        if (c != null && c.isPlaying) {
            if (ticker?.isActive == true) return
            ticker = scope.launch {
                while (isActive) {
                    val cc = controller ?: break
                    _state.value = _state.value.copy(positionMs = cc.currentPosition.coerceAtLeast(0), durationMs = duration(cc))
                    delay(250)
                }
            }
        } else {
            ticker?.cancel()
            ticker = null
        }
    }

    private fun rebuildQueue(c: MediaController) {
        val items = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
        val station = c.currentMediaItem?.let { PlayerItems.stationOf(it) }
        queue = if (station != null) emptyList() else items.map { PlayerItems.songOf(it) ?: placeholder(it) }
        _flags.value = if (station != null) emptyList() else items.map { PlayerItems.flagOf(it) }
    }

    private fun duration(c: MediaController): Long {
        val d = c.duration
        if (d != C.TIME_UNSET && d > 0) return d
        return queue.getOrNull(c.currentMediaItemIndex)?.durationMs ?: 0
    }

    private fun publish() {
        val c = controller ?: run {
            val s = PlayerHub.sleep.value
            _state.value = _state.value.copy(sleepAt = s.endsAt, sleepEndOfTrack = s.mode == SleepMode.END_OF_SONG || s.mode == SleepMode.END_OF_ALBUM, outputName = PlayerHub.outputName.value)
            return
        }
        val cur = c.currentMediaItem
        val station = cur?.let { PlayerItems.stationOf(it) }
        if (station != null && station.id != lastStationId) {
            lastStationId = station.id
            stationStartedAt = System.currentTimeMillis()
        } else if (station == null) lastStationId = Long.MIN_VALUE
        val idx = if (station != null || cur == null) -1 else c.currentMediaItemIndex
        val sleep = PlayerHub.sleep.value
        val ps = c.playbackState
        _state.value = PlayerState(
            song = queue.getOrNull(idx),
            station = station,
            streamTitle = if (station != null) cur.mediaMetadata.artist?.toString()?.takeIf { it.isNotBlank() } else null,
            isPlaying = c.playWhenReady && ps != Player.STATE_IDLE && ps != Player.STATE_ENDED,
            isBuffering = ps == Player.STATE_BUFFERING,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = duration(c),
            queue = queue,
            index = idx,
            shuffle = c.shuffleModeEnabled,
            repeat = when (c.repeatMode) {
                Player.REPEAT_MODE_ONE -> RepeatMode.ONE
                Player.REPEAT_MODE_ALL -> RepeatMode.ALL
                else -> RepeatMode.OFF
            },
            sourceLabel = c.playlistMetadata.title?.toString() ?: "",
            sleepAt = sleep.endsAt,
            sleepEndOfTrack = sleep.mode == SleepMode.END_OF_SONG || sleep.mode == SleepMode.END_OF_ALBUM,
            outputName = PlayerHub.outputName.value,
            error = error,
        )
    }

    /** Words for a failed song or station; a share that cannot be reached says which. */
    private fun friendly(e: PlaybackException): String {
        val item = controller?.currentMediaItem
        val station = item?.let { PlayerItems.stationOf(it) }
        val song = item?.let { PlayerItems.songOf(it) }
        if (station != null) return "${station.name} isn’t answering. Try again in a moment."
        if (song != null && (song.source == SourceKind.NAS || NasUri.isNas(song.uri))) {
            val name = NasUri.parse(song.uri)?.first?.let { Hooks.nasName(it) } ?: "the network share"
            return "Can’t reach $name. Check that the phone is on the same network."
        }
        return when (e.errorCode) {
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND, PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE -> "This song’s file is missing or can’t be read."
            in 3000..4999 -> "This file’s format can’t be played on this phone."
            in 2000..2999 -> "Couldn’t read this song. Check the connection and try again."
            else -> "Couldn’t play this song."
        }
    }

    private fun placeholder(item: MediaItem): Song = Song(
        id = -1, uri = item.requestMetadata.mediaUri?.toString() ?: "", source = SourceKind.PHONE, sourceId = "", folder = "", fileName = "",
        title = item.mediaMetadata.title?.toString() ?: "", artist = item.mediaMetadata.artist?.toString() ?: "", album = "", albumArtist = "",
        albumKey = "", genre = "", year = 0, track = 0, disc = 0, durationMs = 0, mime = "", bitrate = 0, sampleRate = 0, bitsPerSample = 0,
        size = 0, modified = 0, addedAt = 0, artPath = null, lrcPath = null, replayGainTrack = null, replayGainAlbum = null,
    )

    // ---- MusicPlayer ----

    override fun playSongs(songs: List<Song>, startIndex: Int, shuffle: Boolean, sourceLabel: String) {
        if (songs.isEmpty()) return
        val start = if (shuffle && startIndex == 0) Random.nextInt(songs.size) else startIndex.coerceIn(0, songs.lastIndex)
        error = null
        withController { c ->
            c.setMediaItems(songs.map { PlayerItems.song(it) }, start, 0)
            c.playlistMetadata = MediaMetadata.Builder().setTitle(sourceLabel).build()
            c.shuffleModeEnabled = shuffle
            c.prepare()
            c.play()
        }
    }

    override fun playStation(station: Station) {
        error = null
        withController { c ->
            c.setMediaItem(PlayerItems.stationRequest(station))
            c.playlistMetadata = MediaMetadata.Builder().setTitle(if (station.favourite) "Radio · Favourites" else "Radio").build()
            c.shuffleModeEnabled = false
            c.repeatMode = Player.REPEAT_MODE_OFF
            c.prepare()
            c.play()
        }
        scope.launch(Dispatchers.IO) { runCatching { Stations.markPlayed(station.id) } }
    }

    override fun playPause() = withController { c ->
        if (c.playWhenReady && c.playbackState != Player.STATE_ENDED && c.playbackState != Player.STATE_IDLE) c.pause()
        else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
            error = null
            c.play()
        }
    }

    override fun next() {
        val st = _state.value.station
        if (st != null) { stepStation(st, +1); return }
        withController { c -> if (c.hasNextMediaItem()) c.seekToNextMediaItem() }
    }

    override fun previous() {
        val st = _state.value.station
        if (st != null) { stepStation(st, -1); return }
        withController { c -> c.seekToPrevious() }
    }

    /** Previous/Next station on the Radio screen's favourites (or all stations). */
    private fun stepStation(current: Station, step: Int) {
        scope.launch {
            val ring = withContext(Dispatchers.IO) { runCatching { Stations.ring() }.getOrDefault(emptyList()) }
            if (ring.isEmpty()) return@launch
            val i = ring.indexOfFirst { it.id == current.id }
            val next = ring[if (i < 0) 0 else (i + step).mod(ring.size)]
            if (next.id != current.id || ring.size == 1) playStation(next)
        }
    }

    /** Play (never pause): the "Tap to resume" notification. */
    fun resume() = withController { c ->
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition()
        error = null
        c.play()
    }

    /**
     * Plays one file another app opened with Music ([android.content.Intent.ACTION_VIEW]): the
     * library's own song when it knows that uri, else a song made from the file's name.
     */
    fun playUri(uri: Uri) {
        scope.launch {
            val song = withContext(Dispatchers.IO) { songForUri(uri) }
            playSongs(listOf(song), 0, false, "")
        }
    }

    private fun songForUri(uri: Uri): Song {
        val text = uri.toString()
        runCatching { com.iwankurnia.music.core.data.Library.songs("uri = ?", arrayOf(text)).firstOrNull() }.getOrNull()?.let { return it }
        val name = when (uri.scheme) {
            "content" -> runCatching {
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) c.getString(0) else null
                }
            }.getOrNull()
            else -> uri.lastPathSegment
        } ?: uri.lastPathSegment ?: "Song"
        val mime = runCatching { app.contentResolver.getType(uri) }.getOrNull().orEmpty()
        return Song(
            // Not in the library: no id of its own (play logging and favourites skip it).
            id = -1, uri = text, source = SourceKind.PHONE, sourceId = "", folder = "", fileName = name,
            title = name.substringBeforeLast('.').ifBlank { name }, artist = "", album = "", albumArtist = "",
            albumKey = "", genre = "", year = 0, track = 0, disc = 0, durationMs = 0, mime = mime, bitrate = 0, sampleRate = 0,
            bitsPerSample = 0, size = 0, modified = 0, addedAt = 0, artPath = null, lrcPath = null,
            replayGainTrack = null, replayGainAlbum = null,
        )
    }

    override fun seekTo(positionMs: Long) = withController { c ->
        c.seekTo(positionMs.coerceAtLeast(0))
        _state.value = _state.value.copy(positionMs = positionMs.coerceAtLeast(0))
    }

    override fun skipTo(queueIndex: Int) = withController { c ->
        if (queueIndex in 0 until c.mediaItemCount) {
            c.seekTo(queueIndex, 0)
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    override fun setShuffle(on: Boolean) = withController { it.shuffleModeEnabled = on }

    override fun setRepeat(mode: RepeatMode) = withController {
        it.repeatMode = when (mode) {
            RepeatMode.OFF -> Player.REPEAT_MODE_OFF
            RepeatMode.ALL -> Player.REPEAT_MODE_ALL
            RepeatMode.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    override fun playNext(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (_state.value.isIdle || _state.value.station != null) { playSongs(songs); return }
        withController { c ->
            c.addMediaItems((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), songs.map { PlayerItems.song(it, PlayerItems.FLAG_ADDED) })
        }
    }

    override fun addToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (_state.value.isIdle || _state.value.station != null) { playSongs(songs); return }
        withController { c ->
            val flags = (0 until c.mediaItemCount).map { PlayerItems.flagOf(c.getMediaItemAt(it)) }
            c.addMediaItems(QueueOrder.addToQueueIndex(flags, c.currentMediaItemIndex), songs.map { PlayerItems.song(it, PlayerItems.FLAG_ADDED) })
        }
    }

    override fun removeFromQueue(queueIndex: Int) = withController { c ->
        if (queueIndex in 0 until c.mediaItemCount) c.removeMediaItem(queueIndex)
    }

    override fun moveInQueue(from: Int, to: Int) = withController { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) c.moveMediaItem(from, to)
    }

    override fun clearUpNext() = withController { c ->
        val cur = c.currentMediaItemIndex
        for (i in c.mediaItemCount - 1 downTo cur + 1) {
            if (PlayerItems.flagOf(c.getMediaItemAt(i)) == PlayerItems.FLAG_ADDED) c.removeMediaItem(i)
        }
    }

    override fun setSleepTimer(minutes: Int?, endOfTrack: Boolean) {
        when {
            endOfTrack -> PlayerHub.setSleep(SleepMode.END_OF_SONG)
            minutes == null || minutes <= 0 -> PlayerHub.setSleep(SleepMode.OFF)
            else -> PlayerHub.setSleep(SleepMode.MINUTES, minutes)
        }
    }

    /** Sleep timer: stop when the current album ends (the sheet's "End of album"). */
    fun setSleepEndOfAlbum() = PlayerHub.setSleep(SleepMode.END_OF_ALBUM)
}
