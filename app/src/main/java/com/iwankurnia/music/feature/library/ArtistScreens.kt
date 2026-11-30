package com.iwankurnia.music.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Artist
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.formatDuration
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.SongMenuRoute
import kotlinx.coroutines.launch

/** Every artist, A to Z, with their cookie picture and counts. */
@Composable
fun ArtistsScreen(nav: NavController) {
    val artists by rememberLive { Library.artists() }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val back = dropUnlessResumed { nav.popBackStack() }
    val all = artists.orEmpty()
    val sections = remember(all) { all.groupBy { LibraryRules.letterOf(it.name) }.toList() }
    // List index of each letter's caption: header, then per section a caption and its rows.
    val firstIndex = remember(sections) {
        var i = 1
        sections.associate { (l, rows) -> (l to i).also { i += 1 + rows.size } }
    }
    val currentLetter by remember(sections) {
        derivedStateOf {
            val top = list.firstVisibleItemIndex
            firstIndex.entries.lastOrNull { it.value <= top }?.key
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, contentPadding = pagePadding(), modifier = Modifier.fillMaxSize()) {
            item(key = "header") {
                SubPageHeader("Artists", artists?.let { LibraryRules.count(it.size, "artist") }, Modifier.parallaxTitle(list, "header")) {
                    Row(Modifier.fillMaxWidth()) { BackButton(back) }
                }
            }
            if (artists != null && all.isEmpty()) item(key = "empty") { EmptyState("No artists yet. Songs with an artist tag show up here.") }
            sections.forEach { (letter, rows) ->
                item(key = "cap:$letter") { SectionCap(letter, Modifier.padding(top = 6.dp, bottom = 10.dp)) }
                itemsIndexed(rows, key = { _, a -> "a:" + a.name.lowercase() }) { i, a ->
                    ArtistRow(a, Modifier.groupItem(i, rows.size, MaterialTheme.colorScheme.surfaceContainer)) { nav.navigate(ArtistRoute(a.name)) }
                }
                item(key = "gap:$letter") { Spacer(Modifier.padding(bottom = 10.dp)) }
            }
        }
        LetterIndex(
            letters = sections.map { it.first },
            current = currentLetter,
            onPick = { l -> firstIndex[l]?.let { scope.launch { list.scrollToItem(it) } } },
            modifier = Modifier.align(Alignment.CenterEnd).padding(top = 300.dp, bottom = DockPadding, end = 2.dp),
        )
        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun ArtistRow(a: Artist, modifier: Modifier, onClick: () -> Unit) {
    ListRow(
        title = a.name,
        subtitle = "${LibraryRules.count(a.albumCount, "album")} · ${LibraryRules.count(a.songCount, "song")}",
        leading = { ArtistPicture(a.artPath, a.name, 48.dp) },
        onClick = onClick,
        modifier = modifier,
        contentPadding = PaddingValues(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
    )
}

/** One artist (Artist.dc.html): cookie picture, counts, Play / Shuffle, most played, albums. */
@Composable
fun ArtistScreen(nav: NavController, name: String) {
    val info by rememberLive(name) { LibraryRepo.artist(name) }
    val list = rememberLazyListState()
    val back = dropUnlessResumed { nav.popBackStack() }
    val a = info
    val label = "Artist · $name"

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list, contentPadding = pagePadding(), modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "header") {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Column(Modifier.parallaxTitle(list, "header").fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                            BackButton(back)
                            Spacer(Modifier.weight(1f))
                            ArtistPicture(a?.pictureArt, a?.pictureSeed ?: name, 112.dp, Modifier.padding(top = 4.dp))
                        }
                        ScreenTitle(name, a?.let { subtitle(it) })
                    }
                }
            }
            when {
                a == null -> Unit
                a.songs.isEmpty() -> item(key = "empty") { EmptyState("No songs by $name in the library now.") }
                else -> {
                    item(key = "play") {
                        PlayShufflePills(
                            onPlay = { Playback.player.playSongs(a.songs, 0, false, label); nav.navigate(NowPlayingRoute) },
                            onShuffle = { Playback.player.playSongs(a.songs, 0, true, label); nav.navigate(NowPlayingRoute) },
                            modifier = Modifier.padding(bottom = 22.dp),
                        )
                    }
                    // Most played, or (before anything was played) the first few songs.
                    val played = a.mostPlayed.take(5)
                    val rows: List<Pair<Song, String>> = if (played.isNotEmpty()) {
                        played.map { (s, n) -> s to listOf(s.album, LibraryRules.count(n, "play")).filter { it.isNotBlank() }.joinToString(" · ") }
                    } else {
                        a.songs.take(5).map { s -> s to listOf(s.album, formatDuration(s.durationMs)).filter { it.isNotBlank() }.joinToString(" · ") }
                    }
                    item(key = "mp-title") {
                        Text(
                            if (played.isNotEmpty()) "Most played" else "Songs",
                            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 10.dp),
                        )
                    }
                    val queue = rows.map { it.first }
                    itemsIndexed(rows, key = { _, r -> "s:" + r.first.id }) { i, (s, line) ->
                        SongRow(
                            s, AnnotatedString(line),
                            onClick = { Playback.player.playSongs(queue, i, false, label); nav.navigate(NowPlayingRoute) },
                            onMore = { nav.navigate(SongMenuRoute(s.id)) },
                            showBadge = false,
                            modifier = Modifier.groupItem(i, rows.size, MaterialTheme.colorScheme.surfaceContainer),
                        )
                    }
                    if (a.albums.isNotEmpty() || a.appearsOn.isNotEmpty()) {
                        item(key = "al-title") {
                            Text(
                                "Albums", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 22.dp, bottom = 10.dp),
                            )
                        }
                        item(key = "albums") {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                items(a.albums, key = { "own:" + it.key }) { al ->
                                    val line = listOf(if (al.year > 0) al.year.toString() else "", LibraryRules.count(al.songCount, "song")).filter { it.isNotEmpty() }.joinToString(" · ")
                                    AlbumTile(al, line, { nav.navigate(AlbumRoute(al.key)) }, Modifier.width(150.dp))
                                }
                                items(a.appearsOn, key = { "on:" + it.first.key }) { (al, n) ->
                                    AlbumTile(
                                        al, "Appears on · ${LibraryRules.count(n, "song")}", { nav.navigate(AlbumRoute(al.key)) }, Modifier.width(150.dp),
                                        title = "On ${al.title}",
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}

/** "2 albums · 19 songs · 6 h played". */
private fun subtitle(a: LibraryRepo.ArtistInfo): String {
    val albums = (a.albums.size).let { if (it > 0) LibraryRules.count(it, "album") else null }
    val played = when {
        a.msPlayed >= 3_600_000 -> "${a.msPlayed / 3_600_000} h played"
        a.msPlayed >= 60_000 -> "${a.msPlayed / 60_000} min played"
        else -> null
    }
    return listOfNotNull(albums, LibraryRules.count(a.songs.size, "song"), played).joinToString(" · ")
}
