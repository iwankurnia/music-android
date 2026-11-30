package com.iwankurnia.music.feature.sources

import com.iwankurnia.music.feature.sources.downloads.DlEvent
import com.iwankurnia.music.feature.sources.downloads.DlState
import com.iwankurnia.music.feature.sources.downloads.DownloadMachine
import com.iwankurnia.music.feature.sources.downloads.DownloadPolicy
import com.iwankurnia.music.feature.sources.downloads.Downloads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadMachineTest {
    private fun next(s: DlState?, e: DlEvent) = DownloadMachine.next(s, e)

    @Test fun `the happy path`() {
        var s = next(null, DlEvent.ENQUEUE)
        assertEquals(DlState.QUEUED, s)
        s = next(s, DlEvent.START)
        assertEquals(DlState.RUNNING, s)
        s = next(s, DlEvent.COMPLETE)
        assertEquals(DlState.DONE, s)
    }

    @Test fun `asking again never redoes a finished copy`() {
        assertEquals(DlState.DONE, next(DlState.DONE, DlEvent.ENQUEUE))
        assertEquals(DlState.RUNNING, next(DlState.RUNNING, DlEvent.ENQUEUE))
        assertEquals(DlState.QUEUED, next(DlState.FAILED, DlEvent.ENQUEUE))
        assertEquals(DlState.QUEUED, next(DlState.PAUSED, DlEvent.ENQUEUE))
    }

    @Test fun `pause, resume and retry`() {
        assertEquals(DlState.PAUSED, next(DlState.RUNNING, DlEvent.PAUSE))
        assertEquals(DlState.PAUSED, next(DlState.QUEUED, DlEvent.PAUSE))
        assertEquals(DlState.DONE, next(DlState.DONE, DlEvent.PAUSE))
        assertEquals(DlState.QUEUED, next(DlState.PAUSED, DlEvent.RESUME))
        assertEquals(DlState.QUEUED, next(DlState.FAILED, DlEvent.RESUME))
        assertEquals(DlState.DONE, next(DlState.DONE, DlEvent.RESUME))
    }

    @Test fun `a lost network puts it back in the queue, a refusal fails it`() {
        assertEquals(DlState.QUEUED, next(DlState.RUNNING, DlEvent.INTERRUPT))
        assertEquals(DlState.PAUSED, next(DlState.PAUSED, DlEvent.INTERRUPT))
        assertEquals(DlState.FAILED, next(DlState.RUNNING, DlEvent.FAIL))
        assertEquals(DlState.PAUSED, next(DlState.PAUSED, DlEvent.FAIL))
    }

    @Test fun `completing something no longer running changes nothing`() {
        assertEquals(DlState.PAUSED, next(DlState.PAUSED, DlEvent.COMPLETE))
        assertNull(next(null, DlEvent.COMPLETE))
        assertNull(next(null, DlEvent.START))
    }

    @Test fun `remove always drops the row`() {
        DlState.entries.forEach { assertNull(next(it, DlEvent.REMOVE)) }
    }

    @Test fun `resume offsets`() {
        assertEquals(0L, DownloadMachine.resumeFrom(0, 1000))
        assertEquals(400L, DownloadMachine.resumeFrom(400, 1000))
        assertEquals(0L, DownloadMachine.resumeFrom(1000, 1000))
        assertEquals(0L, DownloadMachine.resumeFrom(1500, 1000))
    }

    @Test fun `an album shows its most active state`() {
        assertEquals(DlState.RUNNING, DownloadMachine.groupState(listOf(DlState.DONE, DlState.RUNNING, DlState.FAILED)))
        assertEquals(DlState.QUEUED, DownloadMachine.groupState(listOf(DlState.DONE, DlState.QUEUED, DlState.PAUSED)))
        assertEquals(DlState.PAUSED, DownloadMachine.groupState(listOf(DlState.DONE, DlState.PAUSED)))
        assertEquals(DlState.FAILED, DownloadMachine.groupState(listOf(DlState.DONE, DlState.FAILED)))
        assertEquals(DlState.DONE, DownloadMachine.groupState(listOf(DlState.DONE)))
    }

    @Test fun `only on wi-fi waits on metered networks`() {
        assertEquals(DownloadPolicy.Verdict.GO, DownloadPolicy.verdict(connected = true, metered = false, wifiOnly = true))
        assertEquals(DownloadPolicy.Verdict.WAIT_FOR_WIFI, DownloadPolicy.verdict(connected = true, metered = true, wifiOnly = true))
        assertEquals(DownloadPolicy.Verdict.GO, DownloadPolicy.verdict(connected = true, metered = true, wifiOnly = false))
        assertEquals(DownloadPolicy.Verdict.NO_NETWORK, DownloadPolicy.verdict(connected = false, metered = false, wifiOnly = false))
        assertEquals("Waiting for Wi-Fi", DownloadPolicy.label(DownloadPolicy.Verdict.WAIT_FOR_WIFI))
    }

    @Test fun `formats for the downloaded list`() {
        assertEquals("FLAC", Downloads.formatOf("audio/flac", "a.flac"))
        assertEquals("MP3", Downloads.formatOf("audio/mpeg", "a.mp3"))
        assertEquals("AAC", Downloads.formatOf("audio/mp4", "a.m4a"))
        assertEquals("OPUS", Downloads.formatOf("", "a.opus"))
    }
}
