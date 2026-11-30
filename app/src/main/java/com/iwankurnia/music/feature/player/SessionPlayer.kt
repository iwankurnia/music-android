package com.iwankurnia.music.feature.player

import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.player.RemoteOutput

/**
 * The player the media session sees: ExoPlayer with three things of our own on top, so the app,
 * the notification, Bluetooth buttons and Android Auto all behave the same.
 *
 * - Shuffle really reorders the queue ([QueueOrder]); ExoPlayer's own shuffle stays off. Every item
 *   keeps an "ord" (its place in the unshuffled order) in [ords], kept in step with every change.
 * - While a network speaker ([RemoteOutput]) is chosen, the phone stays paused and silent; play,
 *   pause and seek go to the speaker, and position and playing state are read back from it.
 * - [hold]: a short pause between songs (gapless off) still reads as playing.
 *
 * All calls on the main thread.
 */
@OptIn(UnstableApi::class)
class SessionPlayer(val exo: ExoPlayer) : ForwardingSimpleBasePlayer(exo) {
    private val main = Handler(Looper.getMainLooper())

    init {
        // The session sees shuffleModeEnabled = true while our own shuffle is on, so next, previous
        // and hasNext follow the timeline's shuffle order: keep it the identity, as the queue itself
        // is already reordered. UnshuffledShuffleOrder clones (insert, remove, clear) stay unshuffled.
        exo.setShuffleOrder(ShuffleOrder.UnshuffledShuffleOrder(exo.mediaItemCount))
    }

    var ords: MutableList<Double> = mutableListOf()
        private set
    var shuffle = false
        private set

    var remote: RemoteOutput? = null
        private set
    /** What the listener wants on the speaker (playing or paused). */
    var remotePlaying = false
        private set
    /** The current song has not been handed to the speaker yet (starts on the next play). */
    private var remotePending = true
    private var remoteStartPos = 0L
    private var lastRemotePositionMs = 0L

    private var holding = false

    /** Set by the service around the gap between songs; the handlers clear [holding] directly. */
    var hold: Boolean
        get() = holding
        set(v) {
            if (holding != v) { holding = v; invalidateState() }
        }

    /** The user pressed play (resume-on-headphones forgets its pause). */
    var onUserPlay: (() -> Unit)? = null

    /** The speaker finished a song (play logging), before the queue moves on. */
    var onRemoteEnded: (() -> Unit)? = null

    /** The song a network speaker gets for a queue item (stations become a stream "song"). */
    var songForRemote: (MediaItem) -> Song? = { PlayerItems.songOf(it) }

    override fun getState(): State {
        val s = super.getState()
        val b = s.buildUpon().setShuffleModeEnabled(shuffle)
        val r = remote
        if (r != null) {
            b.setPlayWhenReady(remotePlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            b.setPlaybackSuppressionReason(Player.PLAYBACK_SUPPRESSION_REASON_NONE)
            if (s.playlist.isNotEmpty()) b.setPlaybackState(Player.STATE_READY)
            b.setIsLoading(false)
            b.setContentPositionMs(
                SimpleBasePlayer.PositionSupplier {
                    if (remotePending) exo.contentPosition
                    else runCatching { r.positionMs }.getOrDefault(lastRemotePositionMs).also { lastRemotePositionMs = it }
                },
            )
        } else if (hold && s.playlist.isNotEmpty()) {
            b.setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        }
        return b.build()
    }

    // ---- play / pause / seek ----

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        val r = remote
        if (r != null) {
            runCatching { if (playWhenReady) { if (remotePending) startRemote(exo.contentPosition) else r.resume() } else r.pause() }
            remotePlaying = playWhenReady
            return Futures.immediateVoidFuture()
        }
        holding = false
        if (playWhenReady) {
            onUserPlay?.invoke()
            if (exo.playbackState == Player.STATE_IDLE && exo.mediaItemCount > 0) exo.prepare()
        }
        return super.handleSetPlayWhenReady(playWhenReady)
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val r = remote
        if (r != null) {
            val pos = if (positionMs == C.TIME_UNSET) 0 else positionMs
            if (mediaItemIndex == C.INDEX_UNSET || mediaItemIndex == exo.currentMediaItemIndex) {
                if (remotePending) exo.seekTo(pos) else runCatching { r.seekTo(pos) }
                lastRemotePositionMs = pos
            } else {
                remoteStartPos = pos
                exo.seekTo(mediaItemIndex, pos) // the transition hands the new song to the speaker
            }
            return Futures.immediateVoidFuture()
        }
        return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
    }

    // ---- shuffle ----

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        if (shuffleModeEnabled != shuffle) {
            val n = exo.mediaItemCount
            if (n > 1) {
                val cur = exo.currentMediaItemIndex.coerceAtLeast(0)
                val order = if (shuffleModeEnabled) {
                    QueueOrder.shuffleOn(n, cur, { PlayerItems.flagOf(exo.getMediaItemAt(it)) == PlayerItems.FLAG_ADDED })
                } else {
                    QueueOrder.shuffleOff(ords)
                }
                reorder(order, cur)
            }
            shuffle = shuffleModeEnabled
            if (!shuffle) renumber()
        }
        return Futures.immediateVoidFuture()
    }

    /** Puts the queue in [order] (indices into the current queue) without touching the current song. */
    private fun reorder(order: List<Int>, cur: Int) {
        val n = exo.mediaItemCount
        val items = (0 until n).map { exo.getMediaItemAt(it) }
        val oldOrds = ords.toList()
        val k = order.indexOf(cur)
        if (k < 0) return
        exo.removeMediaItems(cur + 1, n)
        exo.removeMediaItems(0, cur)
        val before = order.take(k).map { items[it] }
        val after = order.drop(k + 1).map { items[it] }
        if (before.isNotEmpty()) exo.addMediaItems(0, before)
        if (after.isNotEmpty()) exo.addMediaItems(k + 1, after)
        ords = order.map { oldOrds.getOrElse(it) { it.toDouble() } }.toMutableList()
    }

    private fun renumber() {
        ords = MutableList(exo.mediaItemCount) { it.toDouble() }
    }

    // ---- the queue (ords kept in step) ----

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        shuffle = false
        holding = false
        ords = MutableList(mediaItems.size) { it.toDouble() }
        return super.handleSetMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        val i = index.coerceIn(0, ords.size)
        val added = QueueOrder.insertOrds(ords, i, mediaItems.size, shuffle, exo.currentMediaItemIndex)
        val f = super.handleAddMediaItems(index, mediaItems)
        ords.addAll(i, added)
        if (!shuffle) renumber()
        return f
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        val to = toIndex.coerceAtMost(ords.size)
        val f = super.handleRemoveMediaItems(fromIndex, toIndex)
        if (fromIndex < to) ords.subList(fromIndex, to).clear()
        if (!shuffle) renumber()
        return f
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        val to = toIndex.coerceAtMost(ords.size)
        val f = super.handleMoveMediaItems(fromIndex, toIndex, newIndex)
        if (fromIndex < to) {
            val moved = ords.subList(fromIndex, to).toList()
            ords.subList(fromIndex, to).clear()
            ords.addAll(newIndex.coerceIn(0, ords.size), moved)
        }
        if (!shuffle) renumber()
        return f
    }

    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        val to = toIndex.coerceAtMost(ords.size)
        val old = if (fromIndex < to) ords.subList(fromIndex, to).toList() else emptyList()
        val f = super.handleReplaceMediaItems(fromIndex, toIndex, mediaItems)
        if (fromIndex < to) ords.subList(fromIndex, to).clear()
        val base = old.lastOrNull() ?: ords.getOrNull(fromIndex - 1) ?: -1.0
        val fresh = List(mediaItems.size) { old.getOrNull(it) ?: (base + (it + 1) * 1e-3) }
        ords.addAll(fromIndex.coerceIn(0, ords.size), fresh)
        if (!shuffle) renumber()
        return f
    }

    /** Puts back a saved queue (process restart) without playing it. */
    fun restore(items: List<MediaItem>, savedOrds: List<Double>, index: Int, positionMs: Long, shuffled: Boolean) {
        exo.setMediaItems(items, index.coerceIn(0, (items.size - 1).coerceAtLeast(0)), positionMs.coerceAtLeast(0))
        ords = if (savedOrds.size == items.size) savedOrds.toMutableList() else MutableList(items.size) { it.toDouble() }
        shuffle = shuffled
        invalidateState()
    }

    // ---- a network speaker ----

    /** Switch output: null = this phone. The current song carries on where it was. */
    fun setRemote(r: RemoteOutput?) {
        val old = remote
        if (old === r) return
        if (r == null) {
            val pos = runCatching { old?.positionMs }.getOrNull() ?: lastRemotePositionMs
            old?.onEnded = null
            runCatching { old?.stop() }
            remote = null
            val play = remotePlaying
            remotePlaying = false
            val cur = exo.currentMediaItem
            if (cur != null && PlayerItems.stationOf(cur) == null) exo.seekTo(pos.coerceAtLeast(0))
            if (play) {
                if (exo.playbackState == Player.STATE_IDLE) exo.prepare()
                exo.play()
            }
            invalidateState()
            return
        }
        val wasPlaying = if (old != null) remotePlaying else (exo.playWhenReady || holding)
        val pos = if (old != null) runCatching { old.positionMs }.getOrDefault(lastRemotePositionMs) else exo.contentPosition
        if (old != null) {
            old.onEnded = null
            runCatching { old.stop() }
        }
        holding = false
        exo.pause()
        if (exo.mediaItemCount > 0) exo.seekTo(pos.coerceAtLeast(0))
        remote = r
        r.onEnded = { main.post { remoteEnded(r) } }
        remotePlaying = wasPlaying
        remotePending = true
        lastRemotePositionMs = pos
        if (wasPlaying) startRemote(pos)
        invalidateState()
    }

    private fun startRemote(pos: Long) {
        val r = remote ?: return
        val item = exo.currentMediaItem ?: return
        val song = songForRemote(item) ?: return
        remotePending = false
        lastRemotePositionMs = pos.coerceAtLeast(0)
        runCatching { r.play(song, pos.coerceAtLeast(0)) }
    }

    private fun remoteEnded(r: RemoteOutput) {
        if (remote !== r) return
        onRemoteEnded?.invoke()
        when {
            exo.repeatMode == Player.REPEAT_MODE_ONE -> startRemote(0)
            exo.hasNextMediaItem() -> {
                remoteStartPos = 0
                exo.seekToNextMediaItem()
            }
            else -> {
                remotePlaying = false
                remotePending = true
                exo.seekTo(0)
                invalidateState()
            }
        }
    }

    /** PlaybackService calls this on every song change: the speaker gets the new song. */
    fun onTransition() {
        if (remote == null) return
        remotePending = true
        if (remotePlaying) startRemote(remoteStartPos)
        remoteStartPos = 0
        invalidateState()
    }

    /** True while something plays, here or on the speaker. */
    val playingAnywhere: Boolean get() = if (remote != null) remotePlaying else exo.isPlaying || holding
}
