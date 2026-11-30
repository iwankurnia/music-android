package com.iwankurnia.music.core.player

import com.iwankurnia.music.core.model.Song
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A speaker or TV on the network (DLNA/UPnP) that plays instead of the phone. The extras track
 * implements it ("Play on" sheet); the player track honours [Outputs.remote]: while it is set,
 * the phone stays silent, the player hands each song and every transport command to it, and reads
 * position and playing state back from it. Null = this phone.
 */
interface RemoteOutput {
    val name: String
    /** Start [song] from [positionMs]. */
    fun play(song: Song, positionMs: Long)
    fun pause()
    fun resume()
    fun seekTo(positionMs: Long)
    fun stop()
    /** 0..100 on the device itself. */
    fun setVolume(percent: Int)
    /** Last known position (polled by the implementation). */
    val positionMs: Long
    val isPlaying: Boolean
    /** Called by the implementation when the device finished the song (player moves to the next). */
    var onEnded: (() -> Unit)?
}

object Outputs {
    val remote = MutableStateFlow<RemoteOutput?>(null)
}
