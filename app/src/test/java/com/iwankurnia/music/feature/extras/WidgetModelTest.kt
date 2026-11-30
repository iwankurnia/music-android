package com.iwankurnia.music.feature.extras

import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.core.player.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun song(title: String = "Low Tide FM", artist: String = "Kite Radio", album: String = "Monsoon Static", duration: Long = 240_000) = Song(
    id = 7, uri = "content://media/external/audio/media/7", source = SourceKind.PHONE, sourceId = "", folder = "Music", fileName = "low tide.mp3",
    title = title, artist = artist, album = album, albumArtist = artist, albumKey = "kite radio|monsoon static", genre = "", year = 2024,
    track = 1, disc = 1, durationMs = duration, mime = "audio/mpeg", bitrate = 320, sampleRate = 44100, bitsPerSample = 16, size = 1,
    modified = 0, addedAt = 0, artPath = "/data/art/1.jpg", lrcPath = null, replayGainTrack = null, replayGainAlbum = null,
)

class WidgetModelTest {
    @Test fun `idle shows the invitation`() {
        val m = NowModel.of(PlayerState())
        assertEquals(NowModel.Kind.IDLE, m.kind)
        assertEquals("Nothing playing", m.title)
        assertEquals("Tap to choose music", m.subtitle)
        assertEquals(0, m.progress)
    }

    @Test fun `a song shows title, artist, art and progress`() {
        val m = NowModel.of(PlayerState(song = song(), isPlaying = true, positionMs = 115_000, durationMs = 240_000))
        assertEquals(NowModel.Kind.SONG, m.kind)
        assertEquals("Low Tide FM", m.title)
        assertEquals("Kite Radio", m.subtitle)
        assertEquals("/data/art/1.jpg", m.artPath)
        assertEquals("Monsoon Static", m.artSeed)
        assertEquals(479, m.progress)
        assertEquals("Kite Radio · 1:55", m.compactSubtitle)
    }

    @Test fun `missing tags fall back`() {
        val m = NowModel.of(PlayerState(song = song(title = "", artist = "", duration = 0), durationMs = 0, positionMs = 5_000))
        assertEquals("low tide.mp3", m.title)
        assertEquals("Monsoon Static", m.subtitle)
        assertEquals(0, m.progress)
        assertEquals("Monsoon Static · 0:05", m.compactSubtitle)
    }

    @Test fun `player duration wins, song duration fills in, progress is clamped`() {
        assertEquals(240_000L, NowModel.of(PlayerState(song = song(), durationMs = 0)).durationMs)
        assertEquals(1000, NowModel.of(PlayerState(song = song(), positionMs = 999_999, durationMs = 240_000)).progress)
    }

    @Test fun `radio shows the station and stream title`() {
        val st = Station(id = 3, name = "Ombak FM", url = "http://ombak/stream")
        val m = NowModel.of(PlayerState(station = st, streamTitle = "Sari Wening - Slow Fern", isPlaying = true))
        assertEquals(NowModel.Kind.RADIO, m.kind)
        assertEquals("Ombak FM", m.title)
        assertEquals("Sari Wening - Slow Fern", m.subtitle)
        assertEquals("Sari Wening - Slow Fern", m.compactSubtitle)
        assertEquals(3L, m.stationId)
        assertEquals(0, m.progress)
        assertEquals("Radio", NowModel.of(PlayerState(station = st)).subtitle)
    }

    @Test fun clock() {
        assertEquals("0:00", NowModel.clock(-1))
        assertEquals("0:59", NowModel.clock(59_999))
        assertEquals("12:03", NowModel.clock(723_000))
        assertEquals("1:02:09", NowModel.clock(3_729_000))
    }
}

class WidgetThrottleTest {
    private val playing = NowModel.of(PlayerState(song = song(), isPlaying = true, positionMs = 10_000, durationMs = 240_000))

    @Test fun `first frame and face changes are full and immediate`() {
        val t = WidgetThrottle()
        assertEquals(WidgetThrottle.Action.FULL, t.decide(playing, 0))
        assertEquals(WidgetThrottle.Action.FULL, t.decide(playing.copy(isPlaying = false), 10))
        assertEquals(WidgetThrottle.Action.FULL, t.decide(playing.copy(title = "Next"), 20))
    }

    @Test fun `progress is limited to once a second`() {
        val t = WidgetThrottle()
        t.decide(playing, 0)
        assertEquals(WidgetThrottle.Action.SKIP, t.decide(playing.copy(positionMs = 10_050), 400))
        assertEquals(WidgetThrottle.Action.WAIT, t.decide(playing.copy(positionMs = 11_000), 500))
        assertEquals(WidgetThrottle.Action.PROGRESS, t.decide(playing.copy(positionMs = 11_000), 1_000))
        assertEquals(WidgetThrottle.Action.SKIP, t.decide(playing.copy(positionMs = 11_000), 5_000))
        assertEquals(WidgetThrottle.Action.PROGRESS, t.decide(playing.copy(positionMs = 12_000), 5_000))
    }

    @Test fun `reset redraws everything`() {
        val t = WidgetThrottle()
        t.decide(playing, 0)
        t.reset()
        assertEquals(WidgetThrottle.Action.FULL, t.decide(playing, 1))
    }

    @Test fun `face leaves the clock out`() {
        assertTrue(playing.face == playing.copy(positionMs = 99_000).face)
    }
}

class AutoIdsTest {
    @Test fun `ids split at the first colon`() {
        assertEquals("song" to "42", AutoIds.split("song:42"))
        assertEquals("album" to "kite radio:live|monsoon", AutoIds.split("album:kite radio:live|monsoon"))
        assertEquals(null, AutoIds.split("root"))
        assertEquals(null, AutoIds.split(":x"))
        assertEquals("song:9", AutoIds.song(9))
        assertEquals("station:4", AutoIds.station(4))
        assertEquals("playlist:2", AutoIds.playlist(2))
    }

    @Test fun pages() {
        val list = (1..10).toList()
        assertEquals(list, AutoIds.page(list, 0, Int.MAX_VALUE))
        assertEquals(emptyList<Int>(), AutoIds.page(list, 1, Int.MAX_VALUE))
        assertEquals(listOf(1, 2, 3, 4), AutoIds.page(list, 0, 4))
        assertEquals(listOf(9, 10), AutoIds.page(list, 2, 4))
        assertEquals(emptyList<Int>(), AutoIds.page(list, 3, 4))
        assertEquals(emptyList<Int>(), AutoIds.page(list, -1, 4))
    }
}
