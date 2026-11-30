package com.iwankurnia.music.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtColoursTest {
    private fun hue(argb: Int) = ArtColours.hsl(argb)[0]

    @Test fun picksTheVividColourOverAGreyBackground() {
        val grey = 0xFF808080.toInt()
        val orange = 0xFFEE8A5F.toInt()
        val px = IntArray(100) { if (it < 70) grey else orange }
        val c = ArtColours.pick(px)!!
        assertEquals(hue(orange), hue(c), 2f)
    }

    @Test fun greyArtGivesItsAverage() {
        val px = IntArray(10) { 0xFF404040.toInt() }
        assertEquals(0xFF404040.toInt(), ArtColours.pick(px))
    }

    @Test fun transparentOrEmptyGivesNothing() {
        assertNull(ArtColours.pick(IntArray(0)))
        assertNull(ArtColours.pick(IntArray(4) { 0x00FF0000 }))
    }

    @Test fun hslRoundTrips() {
        listOf(0xFF7A3F5E.toInt(), 0xFF3F7FB0.toInt(), 0xFF5FA548.toInt()).forEach { c ->
            val h = ArtColours.hsl(c)
            val back = ArtColours.fromHsl(h[0], h[1], h[2])
            listOf(16, 8, 0).forEach { shift -> assertTrue(kotlin.math.abs(((c shr shift) and 0xFF) - ((back shr shift) and 0xFF)) <= 2) }
        }
    }

    @Test fun glowIsDeepInDarkAndPaleInLight() {
        val seed = 0xFFEE8A5F.toInt()
        val (darkTop, _) = ArtColours.glow(seed, dark = true)
        val (lightTop, _) = ArtColours.glow(seed, dark = false)
        assertTrue(ArtColours.hsl(darkTop)[2] < 0.4f)
        assertTrue(ArtColours.hsl(lightTop)[2] > 0.8f)
    }
}
