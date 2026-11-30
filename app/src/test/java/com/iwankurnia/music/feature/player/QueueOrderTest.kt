package com.iwankurnia.music.feature.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QueueOrderTest {
    @Test fun shuffleKeepsTheCurrentSongFirstAndAddedSongsNext() {
        val added = setOf(3, 4)
        val order = QueueOrder.shuffleOn(10, current = 2, isAdded = { it in added }, random = Random(7))
        assertEquals(10, order.size)
        assertEquals((0 until 10).toSet(), order.toSet())
        assertEquals(listOf(2, 3, 4), order.take(3))
    }

    @Test fun addedSongsBeforeTheCurrentOneAreShuffledWithTheRest() {
        val order = QueueOrder.shuffleOn(5, current = 3, isAdded = { it == 1 }, random = Random(1))
        assertEquals(3, order.first())
        assertEquals(5, order.toSet().size)
    }

    @Test fun shuffleOffRestoresTheOriginalOrder() {
        val ords = listOf(4.0, 0.0, 2.0, 1.0, 3.0)
        assertEquals(listOf(1, 3, 2, 4, 0), QueueOrder.shuffleOff(ords))
    }

    @Test fun insertsWhileShuffledGoRightAfterTheCurrentSong() {
        val ords = listOf(5.0, 1.0, 3.0, 0.0)
        val ins = QueueOrder.insertOrds(ords, index = 1, count = 2, shuffle = true, current = 0)
        assertEquals(2, ins.size)
        assertTrue(ins.all { it > 5.0 })
        val ins2 = QueueOrder.insertOrds(ords, index = 1, count = 3, shuffle = true, current = 1)
        assertTrue(ins2.all { it > 1.0 && it < 3.0 })
        assertEquals(ins2, ins2.sorted())
    }

    @Test fun appendsGoAfterEverything() {
        val ins = QueueOrder.insertOrds(listOf(2.0, 0.0, 1.0), index = 3, count = 2, shuffle = true, current = 0)
        assertEquals(listOf(3.0, 4.0), ins)
    }

    @Test fun renumberKeepsRelativeOrder() {
        assertEquals(listOf(2.0, 0.0, 1.0), QueueOrder.renumber(listOf(0.9, 0.1, 0.5)))
    }

    @Test fun addToQueueGoesAfterThePlayingNextList() {
        val f = PlayerItems.FLAG_ADDED
        assertEquals(3, QueueOrder.addToQueueIndex(listOf(0, 0, 0, 0), 2))
        assertEquals(5, QueueOrder.addToQueueIndex(listOf(0, 0, 0, f, f, 0), 2))
        assertEquals(4, QueueOrder.addToQueueIndex(listOf(0, f, f, f), 0))
    }
}
