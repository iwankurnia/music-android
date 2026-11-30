package com.iwankurnia.music.core.player

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import com.iwankurnia.music.core.model.RepeatMode
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.Station
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** What the UI shows about playback. Position updates at least twice a second while playing. */
data class PlayerState(
    /** The song playing (or paused), null when idle or playing radio. */
    val song: Song? = null,
    /** The station playing, null unless playing radio. */
    val station: Station? = null,
    /** ICY / HLS "now playing" text from a radio stream. */
    val streamTitle: String? = null,
    val isPlaying: Boolean = false,
    /** True while buffering a network song or stream. */
    val isBuffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** The whole play order (shuffled order when shuffle is on). */
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    /** "Home NAS · Monsoon Static", "Playlist · Commute", "Radio · Favourites". */
    val sourceLabel: String = "",
    /** Sleep timer: wall-clock end, or null; [sleepEndOfTrack] stops after the current song. */
    val sleepAt: Long? = null,
    val sleepEndOfTrack: Boolean = false,
    /** "This phone", "Buds", or the network speaker's name. */
    val outputName: String = "This phone",
    val error: String? = null,
) {
    val isIdle: Boolean get() = song == null && station == null
    val upNext: List<Song> get() = if (index in queue.indices) queue.drop(index + 1) else emptyList()
}

/**
 * Playback, as the screens see it. The player track implements it on top of a Media3
 * MediaController bound to PlaybackService and installs it in [Playback.player].
 */
interface MusicPlayer {
    val state: StateFlow<PlayerState>
    fun playSongs(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false, sourceLabel: String = "")
    fun playStation(station: Station)
    fun playPause()
    fun next()
    fun previous()
    fun seekTo(positionMs: Long)
    fun skipTo(queueIndex: Int)
    fun setShuffle(on: Boolean)
    fun setRepeat(mode: RepeatMode)
    fun playNext(songs: List<Song>)
    fun addToQueue(songs: List<Song>)
    fun removeFromQueue(queueIndex: Int)
    fun moveInQueue(from: Int, to: Int)
    fun clearUpNext()
    /** [minutes] null = off. [endOfTrack] stops when the current song ends (minutes ignored). */
    fun setSleepTimer(minutes: Int?, endOfTrack: Boolean = false)
}

object Playback {
    @Volatile
    var player: MusicPlayer = NoPlayer
}

/** Until the player track installs the real one: shows nothing, does nothing. */
object NoPlayer : MusicPlayer {
    override val state: StateFlow<PlayerState> = MutableStateFlow(PlayerState())
    override fun playSongs(songs: List<Song>, startIndex: Int, shuffle: Boolean, sourceLabel: String) {}
    override fun playStation(station: Station) {}
    override fun playPause() {}
    override fun next() {}
    override fun previous() {}
    override fun seekTo(positionMs: Long) {}
    override fun skipTo(queueIndex: Int) {}
    override fun setShuffle(on: Boolean) {}
    override fun setRepeat(mode: RepeatMode) {}
    override fun playNext(songs: List<Song>) {}
    override fun addToQueue(songs: List<Song>) {}
    override fun removeFromQueue(queueIndex: Int) {}
    override fun moveInQueue(from: Int, to: Int) {}
    override fun clearUpNext() {}
    override fun setSleepTimer(minutes: Int?, endOfTrack: Boolean) {}
}

/**
 * How the player opens a song uri. The sources track installs a factory that routes `nas://`
 * (and downloaded copies) itself and hands everything else to the default.
 */
object MediaSources {
    @Volatile
    var factory: (Context) -> DataSource.Factory = { DefaultDataSource.Factory(it) }
}
