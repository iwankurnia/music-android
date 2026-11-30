package com.iwankurnia.music.feature.extras

import com.iwankurnia.music.core.player.PlayerState
import java.util.Locale

/*
 * What the widgets show, worked out from the player's state without Android types so the JVM
 * tests can check it: the words, the artwork key, the progress and when to redraw.
 */

/** One frame of the Now Playing widgets. */
data class NowModel(
    val kind: Kind,
    val title: String,
    val subtitle: String,
    /** Cached art file, or null for the gradient. */
    val artPath: String?,
    /** Picks the gradient when there is no art (album or station name). */
    val artSeed: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    /** Station id while radio plays (the favourites widget marks it). */
    val stationId: Long = 0,
) {
    enum class Kind { IDLE, SONG, RADIO }

    /** Everything but the clock: a change here redraws the whole widget (and its artwork). */
    val face: NowModel get() = copy(positionMs = 0)

    /** 0..1000 for the progress bar; 0 for radio and unknown lengths. */
    val progress: Int get() = if (kind != Kind.SONG || durationMs <= 0) 0 else (positionMs.coerceIn(0, durationMs) * 1000 / durationMs).toInt()

    /** "Kite Radio · 1:55" on the compact widget. */
    val compactSubtitle: String
        get() = when (kind) {
            Kind.SONG -> listOf(subtitle, clock(positionMs)).filter { it.isNotBlank() }.joinToString(" · ")
            else -> subtitle
        }

    companion object {
        val IDLE = NowModel(Kind.IDLE, "Nothing playing", "Tap to choose music", null, "Music", false, 0, 0)

        fun of(s: PlayerState): NowModel {
            val song = s.song
            val station = s.station
            return when {
                song != null -> NowModel(
                    Kind.SONG,
                    title = song.title.ifBlank { song.fileName },
                    subtitle = song.artist.ifBlank { song.album },
                    artPath = song.artPath,
                    artSeed = song.album.ifBlank { song.title },
                    isPlaying = s.isPlaying,
                    positionMs = s.positionMs.coerceAtLeast(0),
                    durationMs = s.durationMs.takeIf { it > 0 } ?: song.durationMs,
                )
                station != null -> NowModel(
                    Kind.RADIO,
                    title = station.name,
                    subtitle = s.streamTitle?.takeIf { it.isNotBlank() } ?: "Radio",
                    artPath = null,
                    artSeed = station.name,
                    isPlaying = s.isPlaying,
                    positionMs = 0,
                    durationMs = 0,
                    stationId = station.id,
                )
                else -> IDLE
            }
        }

        /** "1:55", "12:03", "1:02:09". */
        fun clock(ms: Long): String {
            val t = ms.coerceAtLeast(0) / 1000
            val h = t / 3600
            val m = (t / 60) % 60
            val sec = t % 60
            return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) else String.format(Locale.ROOT, "%d:%02d", m, sec)
        }
    }
}

/**
 * When to redraw: the face at once when it changes, the progress and clock at most once every
 * [minGapMs], never when nothing visible changed.
 */
class WidgetThrottle(private val minGapMs: Long = 1000) {
    /** WAIT: a visible change came too soon; ask again after [minGapMs] unless a newer frame comes. */
    enum class Action { FULL, PROGRESS, SKIP, WAIT }

    private var lastFace: NowModel? = null
    private var lastShown: NowModel? = null
    private var lastProgressAt = 0L

    fun decide(next: NowModel, now: Long): Action {
        val face = next.face
        if (face != lastFace) {
            lastFace = face
            lastShown = next
            lastProgressAt = now
            return Action.FULL
        }
        val shown = lastShown
        val sameVisible = shown != null && shown.progress == next.progress && NowModel.clock(shown.positionMs) == NowModel.clock(next.positionMs)
        if (sameVisible) return Action.SKIP
        if (now - lastProgressAt < minGapMs) return Action.WAIT
        lastShown = next
        lastProgressAt = now
        return Action.PROGRESS
    }

    /** Forget what was drawn (opacity changed, a widget was added): the next frame is FULL. */
    fun reset() {
        lastFace = null
        lastShown = null
    }
}
