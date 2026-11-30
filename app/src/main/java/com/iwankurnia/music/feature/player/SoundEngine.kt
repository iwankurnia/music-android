package com.iwankurnia.music.feature.player

import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import com.iwankurnia.music.core.data.AppSettings

/**
 * The phone's own audio effects on the player's audio session: the ten-band curve mapped onto
 * however many bands the device's equaliser has, and bass boost. Effects can be missing or
 * refuse (another app holds them, some Bluetooth paths); then they quietly do nothing.
 */
class SoundEngine {
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var session = 0

    /** True when the device gave us an equaliser for this session. */
    val hasEqualiser: Boolean get() = eq != null

    fun attach(audioSessionId: Int) {
        if (audioSessionId == session && eq != null) return
        release()
        session = audioSessionId
        if (audioSessionId <= 0) return
        eq = runCatching { Equalizer(0, audioSessionId) }.getOrNull()
        bass = runCatching { BassBoost(0, audioSessionId) }.getOrNull()
    }

    fun apply(s: AppSettings) {
        eq?.let { e ->
            runCatching {
                if (s.eqEnabled) {
                    val n = e.numberOfBands.toInt()
                    val centres = (0 until n).map { e.getCenterFreq(it.toShort()) / 1000f }
                    val range = e.bandLevelRange
                    SoundMath.mapBands(SoundMath.parseBands(s.eqBands), centres, range[0].toInt(), range[1].toInt())
                        .forEachIndexed { i, mb -> e.setBandLevel(i.toShort(), mb.toShort()) }
                }
                e.enabled = s.eqEnabled
            }
        }
        bass?.let { b ->
            runCatching {
                val on = s.bassBoost > 0 && b.strengthSupported
                if (on) b.setStrength((s.bassBoost.coerceIn(0, 100) * 10).toShort())
                b.enabled = on
            }
        }
    }

    fun release() {
        runCatching { eq?.release() }
        runCatching { bass?.release() }
        eq = null
        bass = null
        session = 0
    }
}
