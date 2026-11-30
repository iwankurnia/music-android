package com.iwankurnia.music.feature.library

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.NoteCard
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.TitleSpace
import com.iwankurnia.music.core.ui.formatBytes
import com.iwankurnia.music.core.ui.formatCount
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.AlbumsRoute
import com.iwankurnia.music.nav.ArtistsRoute
import com.iwankurnia.music.nav.DownloadsRoute
import com.iwankurnia.music.nav.FoldersRoute
import com.iwankurnia.music.nav.NetworkRoute
import com.iwankurnia.music.nav.PlaylistsRoute
import com.iwankurnia.music.nav.SettingsRoute
import com.iwankurnia.music.nav.SongsRoute

/** The Library tab (Main.dc.html): sections with counts, recently added albums, played lately. */
@Composable
fun LibraryScreen(nav: NavController) {
    val context = LocalContext.current
    val overview by rememberLive { LibraryRepo.overview() }
    val recent by rememberLive { LibraryRepo.recentlyAdded(4) }
    val lately by rememberLive { LibraryRepo.playedLately(12) }
    val scan by ScanRegistry.state.collectAsStateWithLifecycle()
    val settings by SettingsStore.flow(context).collectAsStateWithLifecycle(initialValue = AppSettings())

    var hasAudio by remember { mutableStateOf(LibraryScanner.hasPermission(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { hasAudio = LibraryScanner.hasPermission(context) }
    var refused by remember { mutableStateOf(false) }
    val askAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        hasAudio = ok
        refused = !ok
        if (ok) LibraryModule.scanNow(context)
    }

    val o = overview
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .statusBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 16.dp)
                .navigationBarsPadding()
                .padding(bottom = DockPadding),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            val subtitle = when {
                o == null -> null
                o.songs == 0 && scan.running -> "Looking for music · ${LibraryRules.count(scan.found, "song")} so far"
                o.songs == 0 -> "No songs yet"
                else -> listOf(
                    LibraryRules.count(o.songs, "song"),
                    LibraryRules.count(o.albums, "album"),
                    LibraryRepo.sourcesLabel(o),
                ).filter { it.isNotEmpty() }.joinToString(" · ")
            }
            // Settings stays level with the title text (Files' Home header).
            Row(
                Modifier.parallaxTitle(scroll).fillMaxWidth().padding(end = 8.dp, bottom = TitleSpace.AFTER + TitleSpace.GAP - 22.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                ScreenTitle("Library", subtitle, Modifier.weight(1f), gapBelow = TitleSpace.AFTER + TitleSpace.GAP)
                RoundIconButton(Icons.Rounded.Settings, "Settings", { nav.navigate(SettingsRoute) })
            }

            if (!hasAudio) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NoteCard(
                        "Allow Music and audio so the songs on this phone, SD card and USB drive show up here.",
                        title = "Music can't see this phone's songs",
                    )
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        if (refused) PillButton("Open app settings", { openAppSettings(context) }, style = PillStyle.CONTAINER)
                        else PillButton("Allow", { askAudio.launch(Manifest.permission.READ_MEDIA_AUDIO) }, style = PillStyle.ACCENT)
                    }
                }
            }

            if (o != null && o.songs == 0) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    EmptyState(
                        if (scan.running) "Reading your music… songs appear here as they are found."
                        else "No songs yet. Put music in the Music folder on this phone or an SD card, or add a network share.",
                    )
                    if (!scan.running) PillButton("Scan for music", { LibraryModule.scanNow(context) }, style = PillStyle.ACCENT)
                }
            }

            val nasCount = maxOf(settings.nasLocations.size, o?.nasIds?.size ?: 0)
            Group {
                item { SectionRow(Icons.AutoMirrored.Rounded.QueueMusic, "Playlists", o?.playlists?.let { formatCount(it) }) { nav.navigate(PlaylistsRoute) } }
                item { SectionRow(Icons.Rounded.Mic, "Artists", o?.artists?.let { formatCount(it) }) { nav.navigate(ArtistsRoute) } }
                item { SectionRow(Icons.Rounded.Album, "Albums", o?.albums?.let { formatCount(it) }) { nav.navigate(AlbumsRoute) } }
                item { SectionRow(Icons.Rounded.MusicNote, "Songs", o?.songs?.let { formatCount(it) }) { nav.navigate(SongsRoute()) } }
                item {
                    val kinds = o?.localKinds.orEmpty().ifEmpty { listOf(com.iwankurnia.music.core.model.SourceKind.PHONE) }
                    SectionRow(Icons.Rounded.Folder, "Folders", kinds.joinToString(", ") { it.short }) { nav.navigate(FoldersRoute()) }
                }
                item { SectionRow(Icons.Rounded.Dns, "Network shares", formatCount(nasCount)) { nav.navigate(NetworkRoute) } }
                item {
                    val bytes = o?.downloadedBytes ?: 0
                    SectionRow(Icons.Rounded.DownloadDone, "Downloaded", if (bytes > 0) formatBytes(bytes) else "None") { nav.navigate(DownloadsRoute) }
                }
            }

            val r = recent.orEmpty()
            if (r.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Recently added", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
                        PillButton("See all", { nav.navigate(AlbumsRoute) })
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        r.chunked(2).forEach { pair ->
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                pair.forEach { a -> AlbumTile(a, a.artist, { nav.navigate(AlbumRoute(a.key)) }, Modifier.weight(1f)) }
                                if (pair.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            val l = lately.orEmpty()
            if (l.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Played lately", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 8.dp),
                    )
                    PlayedLatelyRow(l) { nav.navigate(AlbumRoute(it.key)) }
                }
            }
        }

        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun SectionRow(icon: ImageVector, title: String, count: String?, onClick: () -> Unit) {
    ListRow(
        title = title,
        leading = { SectionIcon(icon) },
        trailing = { if (count != null) Text(count, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        onClick = onClick,
        contentPadding = PaddingValues(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
    )
}

@Composable
private fun PlayedLatelyRow(albums: List<Album>, onOpen: (Album) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(albums, key = { it.key }) { a ->
            AlbumTile(a, a.artist, { onOpen(a) }, Modifier.width(120.dp), corner = 20.dp)
        }
    }
}
