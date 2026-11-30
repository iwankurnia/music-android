package com.iwankurnia.music.feature.player

import com.iwankurnia.music.core.data.ReplayGainMode
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** The pure sums behind the Sound screen and the player's volume. */
object SoundMath {
    /** The ten bands of the Sound screen, in Hz. */
    val EQ_FREQS = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val EQ_LABELS = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    const val EQ_MIN_DB = -12
    const val EQ_MAX_DB = 12

    /** The canvas's presets; "Custom" is whatever the sliders say. */
    val PRESETS: Map<String, List<Int>> = linkedMapOf(
        "Flat" to listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
        "Bass" to listOf(7, 6, 4, 2, 0, 0, 0, 0, 0, 0),
        "Vocal" to listOf(-2, -1, 0, 2, 4, 4, 3, 1, 0, -1),
        "Jazz" to listOf(4, 3, 1, 0, -1, -1, 0, 2, 3, 4),
        "Rock" to listOf(5, 3, 1, -1, -2, 0, 2, 4, 5, 5),
    )
    val PRESET_NAMES = PRESETS.keys.toList() + "Custom"

    /** Playback speeds in the order the Speed pill cycles through them. */
    val SPEEDS = listOf(1f, 1.25f, 1.5f, 0.75f)

    fun nextSpeed(current: Float): Float {
        val i = SPEEDS.indexOfFirst { kotlin.math.abs(it - current) < 0.01f }
        return SPEEDS[(i + 1).mod(SPEEDS.size)]
    }

    /** "1×", "1.25×", "0.75×". */
    fun speedLabel(speed: Float): String {
        val s = if (speed % 1f == 0f) speed.toInt().toString() else speed.toString().trimEnd('0')
        return "$s×"
    }

    /** The stored "0,0,..." string as exactly ten values in range. */
    fun parseBands(s: String): List<Int> {
        val v = s.split(',').map { it.trim().toFloatOrNull()?.roundToInt() ?: 0 }
        return List(10) { (v.getOrNull(it) ?: 0).coerceIn(EQ_MIN_DB, EQ_MAX_DB) }
    }

    fun formatBands(bands: List<Int>): String = bands.joinToString(",")

    /** The preset whose curve [bands] match, or "Custom". */
    fun presetFor(bands: List<Int>): String = PRESETS.entries.firstOrNull { it.value == bands }?.key ?: "Custom"

    /**
     * The gain (dB) of the ten-band curve at [hz]: straight lines between the band centres on a
     * log-frequency axis, flat beyond the first and last band.
     */
    fun curveAt(bands: List<Int>, hz: Float): Float {
        val f = EQ_FREQS
        if (hz <= f.first()) return bands.first().toFloat()
        if (hz >= f.last()) return bands.last().toFloat()
        for (i in 0 until f.size - 1) {
            if (hz <= f[i + 1]) {
                val t = (ln(hz / f[i]) / ln(f[i + 1] / f[i])).toFloat()
                return bands[i] + (bands[i + 1] - bands[i]) * t
            }
        }
        return bands.last().toFloat()
    }

    /**
     * Levels in millibels for a device equaliser whose bands sit at [centresHz], read off our
     * ten-band curve and clamped to the device's range.
     */
    fun mapBands(bands: List<Int>, centresHz: List<Float>, minMb: Int, maxMb: Int): List<Int> =
        centresHz.map { hz -> (curveAt(bands, hz) * 100).roundToInt().coerceIn(minMb, maxMb) }

    /** The ReplayGain to apply in dB for [mode]: the chosen tag, falling back to the other one. */
    fun replayGainDb(mode: ReplayGainMode, track: Float?, album: Float?): Float = when (mode) {
        ReplayGainMode.OFF -> 0f
        ReplayGainMode.TRACK -> track ?: album ?: 0f
        ReplayGainMode.ALBUM -> album ?: track ?: 0f
    }

    /**
     * Player volume for a gain in dB. The player cannot go above full volume, so positive gains
     * clamp to 1; very quiet results clamp to a floor so a bad tag never silences a song.
     */
    fun gainToVolume(db: Float): Float = 10f.pow(db / 20f).coerceIn(0.05f, 1f)

    /** Equal-power fade: 0 → 0, 1 → 1, quick at first and gentle at the end. */
    fun fadeCurve(x: Float): Float = sin(x.coerceIn(0f, 1f) * PI.toFloat() / 2f)

    /**
     * Crossfade volume factor. [fadeMs] 0 = off. Fades out over the last [fadeMs] of the song when
     * [fadeOut] (something follows), and fades in over the first [fadeMs] when [fadeIn] (the song
     * followed another automatically).
     */
    fun crossfadeFactor(positionMs: Long, durationMs: Long, fadeMs: Long, fadeIn: Boolean, fadeOut: Boolean): Float {
        if (fadeMs <= 0) return 1f
        var f = 1f
        if (fadeOut && durationMs > fadeMs * 2) {
            val left = durationMs - positionMs
            if (left < fadeMs) f = minOf(f, fadeCurve(left.toFloat() / fadeMs))
        }
        if (fadeIn && positionMs < fadeMs) f = minOf(f, fadeCurve(positionMs.toFloat() / fadeMs))
        return f
    }

    /** Sleep fade: full volume until the last [fadeMs], then down to silence. */
    fun sleepFadeFactor(remainingMs: Long, fadeMs: Long = 60_000): Float =
        if (remainingMs >= fadeMs) 1f else (remainingMs.toFloat() / fadeMs).coerceIn(0f, 1f)
}

/** When a play counts as completed or skipped (stats and smart playlists read these). */
object PlayRules {
    const val SKIP_BEFORE_MS = 30_000L

    data class Outcome(val completed: Boolean, val skipped: Boolean)

    /**
     * [reachedEnd] = the song played to its end. Otherwise it was left: a skip when it was left
     * before 30 seconds or before half of it, whichever comes first.
     */
    fun classify(msPlayed: Long, durationMs: Long, reachedEnd: Boolean): Outcome {
        if (reachedEnd) return Outcome(completed = true, skipped = false)
        val threshold = if (durationMs > 0) minOf(SKIP_BEFORE_MS, durationMs / 2) else SKIP_BEFORE_MS
        return Outcome(completed = false, skipped = msPlayed < threshold)
    }

    /** Plays shorter than a second that did not finish are noise (restores, quick taps). */
    fun shouldRecord(msPlayed: Long, reachedEnd: Boolean): Boolean = reachedEnd || msPlayed >= 1000
}
