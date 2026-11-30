package com.iwankurnia.music.feature.player

import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.model.Station
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerFormatTest {
    private fun song(mime: String, file: String, bitrate: Int = 0, rate: Int = 0, bits: Int = 0, rgT: Float? = null, rgA: Float? = null) = Song(
        id = 1, uri = "content://x", source = SourceKind.PHONE, sourceId = "", folder = "", fileName = file, title = "t", artist = "a",
        album = "b", albumArtist = "", albumKey = "k", genre = "", year = 0, track = 0, disc = 0, durationMs = 0, mime = mime,
        bitrate = bitrate, sampleRate = rate, bitsPerSample = bits, size = 0, modified = 0, addedAt = 0, artPath = null, lrcPath = null,
        replayGainTrack = rgT, replayGainAlbum = rgA,
    )

    @Test fun losslessBadge() {
        assertEquals("FLAC · 24-bit · 48 kHz", PlayerFormat.badge(song("audio/flac", "a.flac", 1_712_000, 48_000, 24)))
        assertEquals("FLAC · 16-bit · 44.1 kHz", PlayerFormat.badge(song("", "a.flac", 0, 44_100, 16)))
    }

    @Test fun lossyBadge() {
        assertEquals("MP3 · 320 kbps", PlayerFormat.badge(song("audio/mpeg", "a.mp3", 320_000, 44_100)))
        assertEquals("AAC · 256 kbps", PlayerFormat.badge(song("audio/mp4", "a.m4a", 256)))
        assertEquals("OPUS", PlayerFormat.badge(song("audio/ogg; codecs=opus", "a.opus")))
    }

    @Test fun stationBadge() {
        assertEquals("AAC · 128 kbps", PlayerFormat.stationBadge(Station(name = "K", url = "u", codec = "aac", bitrate = 128)))
        assertEquals("Stream", PlayerFormat.stationBadge(Station(name = "K", url = "u")))
    }

    @Test fun loudnessWords() {
        assertEquals("ReplayGain −7.2 dB (album)", PlayerFormat.loudness(song("", "a.mp3", rgA = -7.2f)))
        assertEquals("ReplayGain +1.5 dB (track)", PlayerFormat.loudness(song("", "a.mp3", rgT = 1.5f)))
        assertEquals("No ReplayGain tags", PlayerFormat.loudness(song("", "a.mp3")))
    }

    @Test fun liveFor() {
        assertEquals("Live", PlayerFormat.liveFor(20_000))
        assertEquals("Live for 42 min", PlayerFormat.liveFor(42 * 60_000L))
        assertEquals("Live for 1 h 5 min", PlayerFormat.liveFor(65 * 60_000L))
    }

    @Test fun sleepStatusWords() {
        assertEquals("Off", sleepStatus(SleepState(), 0))
        assertEquals("Stops at the end of the song", sleepStatus(SleepState(SleepMode.END_OF_SONG), 0))
        assertEquals("Stops at the end of the album", sleepStatus(SleepState(SleepMode.END_OF_ALBUM), 0))
        assertTrue(sleepStatus(SleepState(SleepMode.MINUTES, endsAt = 30 * 60_000L, minutes = 30), 6 * 60_000L).startsWith("Stops in 24 min · at "))
        assertTrue(sleepStatus(SleepState(SleepMode.MINUTES, endsAt = 3_600_000L, minutes = 60), 0).startsWith("Stops in 1 h 0 min · at "))
        assertTrue(sleepStatus(SleepState(SleepMode.MINUTES, endsAt = 45_000L, minutes = 1), 0).startsWith("Stops in 45 s · at "))
    }
}
