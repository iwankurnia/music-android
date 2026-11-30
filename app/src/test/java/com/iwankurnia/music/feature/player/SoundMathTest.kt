package com.iwankurnia.music.feature.player

import com.iwankurnia.music.core.data.ReplayGainMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundMathTest {
    private val jazz = listOf(4, 3, 1, 0, -1, -1, 0, 2, 3, 4)

    @Test fun bandsParseClampAndPad() {
        assertEquals(listOf(12, -12, 3, 0, 0, 0, 0, 0, 0, 0), SoundMath.parseBands("20,-30,3"))
        assertEquals(List(10) { 0 }, SoundMath.parseBands("junk"))
        assertEquals("4,3,1,0,-1,-1,0,2,3,4", SoundMath.formatBands(jazz))
    }

    @Test fun presetsMatchTheCanvas() {
        assertEquals("Jazz", SoundMath.presetFor(jazz))
        assertEquals("Custom", SoundMath.presetFor(listOf(1, 0, 0, 0, 0, 0, 0, 0, 0, 0)))
        assertEquals(listOf("Flat", "Bass", "Vocal", "Jazz", "Rock", "Custom"), SoundMath.PRESET_NAMES)
    }

    @Test fun curveHitsBandCentresAndInterpolatesOnLogFrequency() {
        assertEquals(4f, SoundMath.curveAt(jazz, 31f), 0.001f)
        assertEquals(-1f, SoundMath.curveAt(jazz, 1000f), 0.001f)
        // Halfway between 1 kHz (-1) and 2 kHz (0) on a log scale is about 1414 Hz.
        assertEquals(-0.5f, SoundMath.curveAt(jazz, 1414.2f), 0.01f)
        // Flat beyond the ends.
        assertEquals(4f, SoundMath.curveAt(jazz, 10f), 0.001f)
        assertEquals(4f, SoundMath.curveAt(jazz, 20000f), 0.001f)
    }

    @Test fun mapsOntoAFiveBandDeviceInMillibels() {
        // A typical device: 60, 230, 910, 3600, 14000 Hz, plus or minus 15 dB.
        val mb = SoundMath.mapBands(jazz, listOf(60f, 230f, 910f, 3600f, 14000f), -1500, 1500)
        assertEquals(5, mb.size)
        assertTrue("60 Hz sits just under the 62 Hz band", mb[0] in 300..310)
        assertTrue("230 Hz sits between 125 and 250 Hz", mb[1] in 0..20)
        assertTrue("910 Hz is close to the 1 kHz band", mb[2] in -100..-80)
        assertTrue("14 kHz sits between 8 and 16 kHz", mb[4] in 380..400)
    }

    @Test fun mappingClampsToTheDeviceRange() {
        val loud = List(10) { 12 }
        assertEquals(listOf(1000, 1000), SoundMath.mapBands(loud, listOf(100f, 1000f), -1000, 1000))
    }

    @Test fun replayGainPicksTheTagAndFallsBack() {
        assertEquals(0f, SoundMath.replayGainDb(ReplayGainMode.OFF, -7f, -6f))
        assertEquals(-7f, SoundMath.replayGainDb(ReplayGainMode.TRACK, -7f, -6f))
        assertEquals(-6f, SoundMath.replayGainDb(ReplayGainMode.ALBUM, -7f, -6f))
        assertEquals(-7f, SoundMath.replayGainDb(ReplayGainMode.ALBUM, -7f, null))
        assertEquals(-6f, SoundMath.replayGainDb(ReplayGainMode.TRACK, null, -6f))
        assertEquals(0f, SoundMath.replayGainDb(ReplayGainMode.TRACK, null, null))
    }

    @Test fun gainToVolumeIsClamped() {
        assertEquals(1f, SoundMath.gainToVolume(0f), 0.0001f)
        assertEquals(0.5012f, SoundMath.gainToVolume(-6f), 0.001f)
        assertEquals(1f, SoundMath.gainToVolume(4f), 0.0001f)
        assertEquals(0.05f, SoundMath.gainToVolume(-60f), 0.0001f)
    }

    @Test fun crossfadeCurve() {
        val fade = 4000L
        assertEquals(1f, SoundMath.crossfadeFactor(100_000, 200_000, fade, fadeIn = true, fadeOut = true), 0.0001f)
        assertEquals(0f, SoundMath.crossfadeFactor(200_000, 200_000, fade, fadeIn = false, fadeOut = true), 0.0001f)
        // Equal power: half way through the fade is about 0.707.
        assertEquals(0.7071f, SoundMath.crossfadeFactor(198_000, 200_000, fade, fadeIn = false, fadeOut = true), 0.001f)
        assertEquals(0.7071f, SoundMath.crossfadeFactor(2_000, 200_000, fade, fadeIn = true, fadeOut = true), 0.001f)
        // No fade-in after a song the user picked, no fade-out when nothing follows, off at 0 s.
        assertEquals(1f, SoundMath.crossfadeFactor(0, 200_000, fade, fadeIn = false, fadeOut = true), 0.0001f)
        assertEquals(1f, SoundMath.crossfadeFactor(199_500, 200_000, fade, fadeIn = false, fadeOut = false), 0.0001f)
        assertEquals(1f, SoundMath.crossfadeFactor(199_500, 200_000, 0, fadeIn = true, fadeOut = true), 0.0001f)
        // Songs shorter than two fades are left alone at the end.
        assertEquals(1f, SoundMath.crossfadeFactor(7_000, 7_500, fade, fadeIn = false, fadeOut = true), 0.0001f)
    }

    @Test fun sleepFade() {
        assertEquals(1f, SoundMath.sleepFadeFactor(120_000), 0.0001f)
        assertEquals(0.5f, SoundMath.sleepFadeFactor(30_000), 0.0001f)
        assertEquals(0f, SoundMath.sleepFadeFactor(-5), 0.0001f)
    }

    @Test fun speedsCycleAsOnTheCanvas() {
        assertEquals(1.25f, SoundMath.nextSpeed(1f))
        assertEquals(1.5f, SoundMath.nextSpeed(1.25f))
        assertEquals(0.75f, SoundMath.nextSpeed(1.5f))
        assertEquals(1f, SoundMath.nextSpeed(0.75f))
        // An odd stored speed starts the cycle again.
        assertEquals(1f, SoundMath.nextSpeed(1.1f))
        assertEquals("1×", SoundMath.speedLabel(1f))
        assertEquals("1.25×", SoundMath.speedLabel(1.25f))
        assertEquals("0.75×", SoundMath.speedLabel(0.75f))
    }
}
