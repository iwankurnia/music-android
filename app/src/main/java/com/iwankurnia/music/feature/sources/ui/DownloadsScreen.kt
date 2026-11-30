package com.iwankurnia.music.feature.sources.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.SwitchRow
import com.iwankurnia.music.core.ui.ThinBar
import com.iwankurnia.music.core.ui.formatBytes
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.sources.SourcesPrefs
import com.iwankurnia.music.feature.sources.downloads.DlState
import com.iwankurnia.music.feature.sources.downloads.DownloadGroup
import com.iwankurnia.music.feature.sources.downloads.Downloads
import com.iwankurnia.music.feature.sources.downloads.DownloadsScreenState
import com.iwankurnia.music.feature.sources.downloads.KeptPlaylist
import com.iwankurnia.music.feature.sources.shares.FilesShares
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.NetworkRoute
import com.iwankurnia.music.nav.PlaylistRoute
import kotlinx.coroutines.launch

/** Downloaded (Downloads.dc.html): what is coming, what is on the phone, and the two download rules. */
@Composable
fun DownloadsScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by remember { Downloads.screenFlow(context) }.collectAsState(initial = DownloadsScreenState())
    val list = rememberLazyListState()
    val active = state.groups.filter { it.state != DlState.DONE }
    val done = state.groups.filter { it.state == DlState.DONE }
    val (used, free) = state.storage

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = DockPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "head") {
                Column(Modifier.parallaxTitle(list, "head").statusBarsPadding().padding(top = 12.dp)) {
                    Box(Modifier.fillMaxWidth()) { BackButton(onClick = { nav.popBackStack() }) }
                    ScreenTitle("Downloaded", "${formatBytes(used)} on this phone · ${formatBytes(free)} free")
                }
            }
            if (state.loaded && active.isEmpty() && done.isEmpty() && state.playlists.isEmpty()) {
                item(key = "empty") {
                    Hero(
                        icon = Icons.Rounded.DownloadForOffline,
                        title = "Nothing downloaded yet",
                        body = "Download an album or a playlist from your network shares and it plays here even when the NAS is out of reach.",
                        action = "Network shares",
                        onAction = { nav.navigate(NetworkRoute) },
                    )
                }
            }
            if (active.isNotEmpty()) {
                item(key = "cap-active") { SectionCap("Downloading") }
                item(key = "active") {
                    Group { active.forEach { g -> item { ActiveRow(g, state.waiting) } } }
                }
            }
            if (done.isNotEmpty() || state.playlists.isNotEmpty()) {
                item(key = "cap-done") { SectionCap("On this phone") }
                item(key = "done") {
                    Group {
                        done.forEach { g ->
                            item {
                                ListRow(
                                    title = g.title,
                                    subtitle = listOfNotNull(
                                        g.artist.ifBlank { null },
                                        if (g.songCount == 1) "1 song" else "${g.songCount} songs",
                                        formatBytes(g.bytesTotal),
                                        g.format,
                                    ).joinToString(" · "),
                                    leading = { CoverArt(g.artPath, g.albumKey.ifBlank { g.title }, Modifier.size(52.dp), RoundedCornerShape(14.dp)) },
                                    trailing = {
                                        RowAction(Icons.Rounded.DeleteOutline, "Remove download of ${g.title}", onClick = { Downloads.remove(context, g.songIds) })
                                    },
                                    onClick = if (g.albumKey.isNotBlank()) ({ nav.navigate(AlbumRoute(g.albumKey)) }) else null,
                                )
                            }
                        }
                        state.playlists.forEach { p -> item { PlaylistRow(p, state.keepSynced, onOpen = { nav.navigate(PlaylistRoute(p.id)) }) { Downloads.removePlaylist(context, p.id) } } }
                    }
                }
            }
            item(key = "rules") {
                Group {
                    item {
                        SwitchRow(
                            "Only on Wi-Fi", state.wifiOnly,
                            { on -> scope.launch { SettingsStore.update(context) { it.copy(downloadsWifiOnly = on) }; Downloads.kick(context) } },
                            subtitle = "Downloads wait for your home network",
                        )
                    }
                    item {
                        SwitchRow(
                            "Keep playlists in sync", state.keepSynced,
                            { on ->
                                scope.launch {
                                    SettingsStore.update(context) { it.copy(keepPlaylistsSynced = on) }
                                    if (on) Downloads.syncPlaylists(context)
                                }
                            },
                            subtitle = "New songs in a downloaded playlist download too",
                        )
                    }
                }
            }
            item(key = "foot") {
                Text(
                    "Downloads are copies kept inside Music. They play when the NAS is out of reach and are removed if you remove Music. A queue that is waiting for a network starts again when Music is open.",
                    modifier = Modifier.padding(horizontal = 8.dp),
                    fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}

/** An album on its way: progress bar, counts, where from, pause/resume and cancel. */
@Composable
private fun ActiveRow(g: DownloadGroup, waiting: String?) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val from = g.sourceIds.mapNotNull { FilesShares.find(it)?.name ?: SourcesPrefs.name(context, it) }.distinct().joinToString(", ")
    val counts = "${g.doneCount} of ${g.songCount} songs"
    val line = when (g.state) {
        DlState.PAUSED -> "Paused · $counts"
        DlState.FAILED -> "Couldn't download ${g.songCount - g.doneCount} · ${g.error ?: "try again"}"
        DlState.QUEUED -> (waiting ?: "Waiting") + " · $counts"
        else -> "$counts · ${formatBytes(g.bytesDone)} of ${formatBytes(g.bytesTotal)}"
    } + if (from.isNotEmpty() && g.state != DlState.FAILED) " · from $from" else ""
    Row(
        Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(g.artPath, g.albumKey.ifBlank { g.title }, Modifier.size(52.dp), RoundedCornerShape(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(g.title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            ThinBar(g.fraction, height = 6.dp, color = if (g.state == DlState.FAILED) cs.error else cs.primary)
            Text(line, fontSize = 13.sp, lineHeight = 17.sp, color = if (g.state == DlState.FAILED) cs.error else cs.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        val pending = g.songIds
        when (g.state) {
            DlState.PAUSED -> RowAction(Icons.Rounded.PlayArrow, "Resume download", { Downloads.resume(context, pending) }, cs.surfaceContainerHigh, cs.onSurface)
            DlState.FAILED -> RowAction(Icons.Rounded.Refresh, "Try again", { Downloads.resume(context, pending) }, cs.surfaceContainerHigh, cs.onSurface)
            else -> RowAction(Icons.Rounded.Pause, "Pause download", { Downloads.pause(pending) }, cs.surfaceContainerHigh, cs.onSurface)
        }
        RowAction(Icons.Rounded.Close, "Cancel download of ${g.title}", {
            // Songs already on the phone stay; only what is still coming is cancelled.
            Downloads.remove(context, g.songIds.filter { id -> Downloads.fileFor(id) == null })
        })
    }
}

@Composable
private fun PlaylistRow(p: KeptPlaylist, synced: Boolean, onOpen: () -> Unit, onRemove: () -> Unit) {
    ListRow(
        title = p.name,
        subtitle = listOf(
            "Playlist",
            if (p.songCount == 1) "1 song" else "${p.songCount} songs",
            formatBytes(p.bytes),
            when {
                p.doneCount < p.songCount -> "${p.doneCount} on the phone"
                synced -> "kept in sync"
                else -> "downloaded"
            },
        ).joinToString(" · "),
        leading = { IconTile(Icons.Rounded.QueueMusic, accent = true, size = 52.dp) },
        trailing = { RowAction(Icons.Rounded.DeleteOutline, "Remove download of ${p.name}", onClick = onRemove) },
        onClick = onOpen,
    )
}
