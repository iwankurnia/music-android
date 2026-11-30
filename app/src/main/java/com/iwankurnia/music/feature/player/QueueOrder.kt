package com.iwankurnia.music.feature.player

import kotlin.random.Random

/**
 * Queue maths. Shuffle is done by really reordering the queue (so "Up next" shows the true play
 * order and Play next means next), and every item keeps an "ord": its rank in the original,
 * unshuffled order, so turning shuffle off puts things back.
 */
object QueueOrder {
    /**
     * The play order (indices into the current queue) when shuffle turns on: the current song
     * first, then the songs the user added to play next (in their order), then the rest shuffled.
     */
    fun shuffleOn(count: Int, current: Int, isAdded: (Int) -> Boolean, random: Random = Random.Default): List<Int> {
        if (count <= 0) return emptyList()
        val c = current.coerceIn(0, count - 1)
        val others = (0 until count).filter { it != c }
        val addedNext = others.filter { it > c && isAdded(it) }
        val rest = others.filterNot { it in addedNext }.shuffled(random)
        return listOf(c) + addedNext + rest
    }

    /** The play order when shuffle turns off: everything back in original (ord) order. */
    fun shuffleOff(ords: List<Double>): List<Int> = ords.indices.sortedBy { ords[it] }

    /**
     * Ords for [count] items inserted at [index]. Unshuffled, ords are just positions (callers
     * renumber). Shuffled, items appended at the very end go after everything; items inserted
     * mid-queue belong right after the current song in the original order too.
     */
    fun insertOrds(ords: List<Double>, index: Int, count: Int, shuffle: Boolean, current: Int): List<Double> {
        if (count <= 0) return emptyList()
        val max = ords.maxOrNull() ?: -1.0
        if (!shuffle || ords.isEmpty() || index >= ords.size) return List(count) { max + 1 + it }
        val a = ords.getOrNull(current) ?: (ords.minOrNull()!! - 1)
        val b = ords.filter { it > a }.minOrNull()
        return if (b == null) List(count) { a + 1 + it } else List(count) { a + (b - a) * (it + 1) / (count + 1) }
    }

    /** Ords as ranks 0..n-1 in the same relative order (keeps the gaps from shrinking). */
    fun renumber(ords: List<Double>): List<Double> {
        val rank = DoubleArray(ords.size)
        ords.indices.sortedBy { ords[it] }.forEachIndexed { r, i -> rank[i] = r.toDouble() }
        return rank.toList()
    }

    /**
     * Where Add to queue inserts: after the current song and the songs already added by the user
     * straight after it (the "Playing next" list), before the rest of the album or playlist.
     */
    fun addToQueueIndex(flags: List<Int>, current: Int): Int {
        var i = current + 1
        while (i < flags.size && flags[i] == PlayerItems.FLAG_ADDED) i++
        return i.coerceAtMost(flags.size)
    }
}
