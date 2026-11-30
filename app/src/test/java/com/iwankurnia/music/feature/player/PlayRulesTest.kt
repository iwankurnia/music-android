package com.iwankurnia.music.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayRulesTest {
    @Test fun playedToTheEndIsComplete() {
        assertEquals(PlayRules.Outcome(completed = true, skipped = false), PlayRules.classify(5_000, 300_000, reachedEnd = true))
    }

    @Test fun leftBeforeThirtySecondsIsASkip() {
        assertTrue(PlayRules.classify(29_999, 300_000, reachedEnd = false).skipped)
        assertFalse(PlayRules.classify(30_000, 300_000, reachedEnd = false).skipped)
    }

    @Test fun shortSongsCountAfterHalf() {
        // A 40 s song: half is 20 s, sooner than 30 s.
        assertTrue(PlayRules.classify(19_000, 40_000, reachedEnd = false).skipped)
        assertFalse(PlayRules.classify(20_000, 40_000, reachedEnd = false).skipped)
        assertFalse(PlayRules.classify(20_000, 40_000, reachedEnd = false).completed)
    }

    @Test fun unknownLengthUsesThirtySeconds() {
        assertTrue(PlayRules.classify(10_000, 0, reachedEnd = false).skipped)
    }

    @Test fun tinyPlaysAreNotRecorded() {
        assertFalse(PlayRules.shouldRecord(300, reachedEnd = false))
        assertTrue(PlayRules.shouldRecord(300, reachedEnd = true))
        assertTrue(PlayRules.shouldRecord(1_000, reachedEnd = false))
    }
}
