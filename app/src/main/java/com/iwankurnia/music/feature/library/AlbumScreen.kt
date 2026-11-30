package com.iwankurnia.music.feature.library

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.formatDuration
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.library.LibraryRepo.DownloadState
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.DownloadsRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.SongMenuRoute
import com.iwankurnia.music.nav.TagEditorRoute
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One album (Album.dc.html): hero art, Play / Shuffle, numbered songs, where it lives. */
@Composable
fun AlbumScreen(nav: NavController, albumKey: String) {
    val context = LocalContext.current
    val album by rememberLive(albumKey) { Library.album(albumKey) }
    val songs by rememberLive(albumKey) { Library.albumSongs(albumKey) }
    val download by rememberLive(albumKey) { LibraryRepo.downloadState(Library.albumSongs(albumKey)) }
    val playing by Playback.player.state.collectAsState()
    val list = rememberLazyListState()
    val back = dropUnlessResumed { nav.popBackStack() }

    val a = album
    val tracks = songs.orEmpty()
    val label = "Album · ${a?.title ?: ""}"
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, contentPadding = pagePadding(), modifier = Modifier.fillMaxSize()) {
            item(key = "header") {
                Column(
                    Modifier.parallaxTitle(list, "header").fillMaxWidth().padding(bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BackButton(back)
                        Spacer(Modifier.weight(1f))
                        if (tracks.any { it.source == SourceKind.NAS }) {
                            DownloadCircle(download ?: DownloadState.NONE) {
                                if (download == DownloadState.DONE || download == DownloadState.RUNNING) {
                                    nav.navigate(DownloadsRoute)
                                } else {
                                    val todo = tracks.filter { it.source == SourceKind.NAS && Hooks.downloadedFile(it.id) == null }
                                    Hooks.downloadSongs(context, todo)
                                    Toast.makeText(context, "Downloading ${LibraryRules.count(todo.size, "song")}", Toast.LENGTH_SHORT).show()
                                    Library.changed()
                                }
                            }
                        }
                        if (a != null) RoundIconButton(Icons.Rounded.Edit, "Edit tags and art", { nav.navigate(TagEditorRoute(albumKey = albumKey)) })
                    }
                    if (a != null) AlbumHero(a, tracks, onArtist = { if (a.artist.isNotBlank()) nav.navigate(ArtistRoute(a.artist)) })
                }
            }
            when {
                songs != null && tracks.isEmpty() -> item(key = "gone") { EmptyState("This album is no longer in the library.") }
                tracks.isNotEmpty() -> {
                    item(key = "play") {
                        PlayShufflePills(
                            onPlay = { Playback.player.playSongs(tracks, 0, false, label); nav.navigate(NowPlayingRoute) },
                            onShuffle = { Playback.player.playSongs(tracks, 0, true, label); nav.navigate(NowPlayingRoute) },
                            modifier = Modifier.padding(bottom = 18.dp),
                        )
                    }
                    val discs = tracks.map { it.disc }.distinct()
                    val multiDisc = discs.size > 1
                    discs.forEach { disc ->
                        val group = tracks.filter { it.disc == disc }
                        if (multiDisc) item(key = "disc$disc") { SectionCap(if (disc > 0) "Disc $disc" else "Other", Modifier.padding(top = 4.dp, bottom = 10.dp)) }
                        itemsIndexed(group, key = { _, s -> s.id }) { i, s ->
                            val cs = MaterialTheme.colorScheme
                            val cur = playing.song?.id == s.id
                            TrackRow(
                                number = if (s.track > 0) s.track else tracks.indexOf(s) + 1,
                                song = s, current = cur,
                                onClick = { Playback.player.playSongs(tracks, tracks.indexOf(s), false, label) },
                                onMore = { nav.navigate(SongMenuRoute(s.id)) },
                                modifier = Modifier
                                    .groupItem(i, group.size, if (cur) cs.primaryContainer else cs.surfaceContainer)
                                    .padding(bottom = if (multiDisc && i == group.lastIndex) 16.dp else 0.dp),
                            )
                        }
                    }
                    item(key = "footer") {
                        Text(
                            footer(a, tracks),
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 18.dp),
                            fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun AlbumHero(a: Album, tracks: List<Song>, onArtist: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        CoverArt(
            a.artPath, a.key,
            Modifier.size(250.dp).shadow(16.dp, RoundedCornerShape(30.dp), clip = false),
            RoundedCornerShape(30.dp), contentDescription = "Album art: ${a.title}",
        )
        Column(Modifier.padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                a.title.ifBlank { "Unknown album" }, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold,
                color = cs.onSurface, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
            if (a.artist.isNotBlank()) {
                Text(
                    a.artist, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = cs.primary, textAlign = TextAlign.Center,
                    modifier = Modifier.clickable(role = Role.Button, onClickLabel = "Open artist", onClick = onArtist),
                )
            }
            val info = infoLine(a, tracks)
            if (info.isNotEmpty()) Text(info, fontSize = 14.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

/** "Indie pop · 2024 · FLAC 24-bit". */
private fun infoLine(a: Album, tracks: List<Song>): String {
    val genre = tracks.map { it.genre }.filter { it.isNotBlank() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
    val format = tracks.map { LibraryRules.formatLabel(it.mime, it.fileName, it.bitrate, it.bitsPerSample) }
        .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
    return listOf(genre, if (a.year > 0) a.year.toString() else "", format).filter { it.isNotBlank() }.joinToString(" · ")
}

/** "8 songs, 35 minutes · From Home NAS, /Music/Kite Radio/Monsoon Static · Added 26 Nov 2026". */
private fun footer(a: Album?, tracks: List<Song>): String {
    val first = tracks.firstOrNull() ?: return ""
    val total = tracks.sumOf { it.durationMs }
    val where = when (first.source) {
        SourceKind.PHONE -> "this phone"
        SourceKind.SD -> "the SD card"
        SourceKind.USB -> "the USB drive"
        SourceKind.NAS -> Hooks.nasName(first.sourceId) ?: "a network share"
    }
    val folder = if (first.source == SourceKind.NAS) "/" + first.folder else first.folder
    val added = (a?.addedAt ?: first.addedAt).takeIf { it > 0 }?.let { SimpleDateFormat("d MMM yyyy", Locale.UK).format(Date(it)) }
    return listOfNotNull(
        "${LibraryRules.count(tracks.size, "song")}, ${LibraryRules.minutesLabel(total)}",
        "From $where" + if (folder.isNotBlank() && folder != "/") ", $folder" else "",
        added?.let { "Added $it" },
    ).joinToString(" · ")
}

@Composable
private fun TrackRow(number: Int, song: Song, current: Boolean, onClick: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val fg = if (current) cs.onPrimaryContainer else cs.onSurface
    val fg2 = if (current) cs.onPrimaryContainer else cs.onSurfaceVariant
    Row(
        modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 58.dp)
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(number.toString(), Modifier.width(22.dp), fontSize = 14.sp, color = fg2, textAlign = TextAlign.Center)
        Text(song.title, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(formatDuration(song.durationMs), fontSize = 13.sp, color = fg2)
        MoreButton(song.title, onMore, fg2)
    }
}

@Composable
private fun DownloadCircle(state: DownloadState, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    when (state) {
        DownloadState.DONE -> RoundIconButton(Icons.Rounded.DownloadDone, "Downloaded, open Downloads", onClick, container = cs.primaryContainer, content = cs.onPrimaryContainer)
        DownloadState.RUNNING -> RoundIconButton(Icons.Rounded.Downloading, "Downloading, open Downloads", onClick, container = cs.primaryContainer, content = cs.onPrimaryContainer)
        DownloadState.PARTLY -> RoundIconButton(Icons.Rounded.Download, "Download the rest for offline", onClick)
        DownloadState.NONE -> RoundIconButton(Icons.Rounded.Download, "Download album for offline", onClick)
    }
}
