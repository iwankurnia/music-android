package com.iwankurnia.music.feature.sources

import com.iwankurnia.music.feature.sources.nas.CachedReader
import com.iwankurnia.music.feature.sources.nas.RandomReader
import com.iwankurnia.music.feature.sources.nas.RangeHeader
import com.iwankurnia.music.feature.sources.nas.SourceRoute
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class RoutingTest {
    private val copy = File("/data/downloads/12.flac")

    @Test fun `a downloaded copy wins for a nas song`() {
        assertEquals(SourceRoute.Downloaded(copy), SourceRoute.decide("nas://loc/Music/a.flac", copy) { true })
    }

    @Test fun `a missing copy falls back to the share`() {
        assertEquals(SourceRoute.Nas, SourceRoute.decide("nas://loc/Music/a.flac", copy) { false })
        assertEquals(SourceRoute.Nas, SourceRoute.decide("nas://loc/Music/a.flac", null))
    }

    @Test fun `everything else goes to media3`() {
        assertEquals(SourceRoute.Default, SourceRoute.decide("content://media/external/audio/media/5", copy) { true })
        assertEquals(SourceRoute.Default, SourceRoute.decide("file:///sdcard/Music/a.mp3", null))
        assertEquals(SourceRoute.Default, SourceRoute.decide("https://stream.example.net/jazz.aac", null))
    }

    @Test fun `range headers`() {
        assertEquals("bytes=0-", RangeHeader.from(0))
        assertEquals("bytes=1000-", RangeHeader.from(1000))
        assertEquals("bytes=1000-1999", RangeHeader.from(1000, 1000))
    }

    private class CountingReader(private val data: ByteArray) : RandomReader {
        var calls = 0
        override val length: Long = data.size.toLong()
        override fun read(position: Long, buffer: ByteArray, offset: Int, len: Int): Int {
            calls++
            if (position >= length) return -1
            val n = minOf(len.toLong(), length - position).toInt()
            System.arraycopy(data, position.toInt(), buffer, offset, n)
            return n
        }
        override fun close() {}
    }

    @Test fun `the block cache returns the same bytes with fewer reads`() {
        val data = ByteArray(300_000) { (it % 251).toByte() }
        val inner = CountingReader(data)
        val cached = CachedReader(inner, blockSize = 65_536, maxBlocks = 4)
        val out = ByteArray(10)
        repeat(100) { i ->
            val pos = (i * 7).toLong()
            val n = cached.read(pos, out, 0, 10)
            assertEquals(10, n)
            assertArrayEquals(data.copyOfRange(pos.toInt(), pos.toInt() + 10), out)
        }
        assertEquals(1, inner.calls)
        // Across a block edge: a short read, then the rest from the next block.
        val edge = ByteArray(20)
        val first = cached.read(65_530, edge, 0, 20)
        assertEquals(6, first)
        assertEquals(-1, cached.read(300_000, edge, 0, 20))
    }
}
