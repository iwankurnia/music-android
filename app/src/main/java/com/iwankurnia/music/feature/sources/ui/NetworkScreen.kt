package com.iwankurnia.music.feature.sources.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderShared
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.ToggleOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.formatBytes
import com.iwankurnia.music.core.ui.formatCount
import com.iwankurnia.music.core.ui.formatDuration
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.sources.ShareScan
import com.iwankurnia.music.feature.sources.SourcesModule
import com.iwankurnia.music.feature.sources.SourcesPrefs
import com.iwankurnia.music.feature.sources.downloads.DlState
import com.iwankurnia.music.feature.sources.downloads.Downloads
import com.iwankurnia.music.feature.sources.nas.NasShare
import com.iwankurnia.music.feature.sources.scan.NasScanner
import com.iwankurnia.music.feature.sources.shares.FilesShares
import com.iwankurnia.music.feature.sources.shares.SharesStatus
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.DownloadsRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Files' leaf colours for its icon (the Files app's tile in the family). */
private val FilesLeaf = Color(0xFFE8F5E1)
private val FilesInk = Color(0xFF2F6A2B)

/** Network shares (Nas.dc.html, NasNeedsFiles.dc.html): shares from Files, which go in the library, and their music by folder. */
@Composable
fun NetworkScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by FilesShares.status.collectAsState()
    val settings by SettingsStore.flow(context).collectAsState(initial = null)
    val scans by SourcesPrefs.scansFlow(context).collectAsState()
    val scanState by ScanRegistry.state.collectAsState()
    val counts by remember { Library.live { SourcesModule.songCounts() } }.collectAsState(initial = emptyMap())
    val access = rememberLocalNetworkAccess { ok -> if (ok) NasScanner.rescan(context) }
    LaunchedEffect(Unit) { FilesShares.refresh(context) }

    val shares = (status as? SharesStatus.Ready)?.shares.orEmpty()
    val included = settings?.nasLocations.orEmpty()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var folder by rememberSaveable { mutableStateOf("") }
    val browse = shares.firstOrNull { it.id == selected && it.id in included } ?: shares.firstOrNull { it.id in included }

    BackHandler(enabled = folder.isNotEmpty()) { folder = folder.substringBeforeLast('/', "") }

    val subtitle = when (val s = status) {
        SharesStatus.Loading -> "Asking Files for your shares"
        SharesStatus.Missing -> "Needs the Files app"
        SharesStatus.TooOld -> "Needs a newer Files app"
        is SharesStatus.Off -> "Switched off in Files"
        is SharesStatus.Failed -> "Files didn't answer"
        is SharesStatus.Ready -> if (s.shares.isEmpty()) "No shares in Files yet" else {
            val n = s.shares.size
            val k = s.shares.count { it.id in included }
            "${if (n == 1) "1 share" else "$n shares"} from Files · $k in the library"
        }
    }

    val list = rememberLazyListState()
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
                    ScreenTitle("Network shares", subtitle)
                }
            }
            when (val s = status) {
                SharesStatus.Loading -> item(key = "loading") { EmptyState("Asking Files for your shares…") }
                SharesStatus.Missing -> item(key = "missing") {
                    Hero(
                        icon = Icons.Rounded.FolderShared, cookieColor = FilesLeaf, iconColor = FilesInk,
                        title = "Shares live in Files",
                        body = "Music plays from your NAS with the logins you saved in the Files app, so you only add each share once. " +
                            "Install Files, add a share, and it appears here.",
                        action = "Get Files", onAction = { FilesShares.getFiles(context) },
                        note = "Music on the phone, SD card and USB keeps working without it.",
                    )
                }
                SharesStatus.TooOld -> item(key = "old") {
                    Hero(
                        icon = Icons.Rounded.SystemUpdate, cookieColor = FilesLeaf, iconColor = FilesInk,
                        title = "Files needs an update",
                        body = "Music reads your shares from Files 1.0.10 or newer. Update Files, then come back here.",
                        action = "Get Files", onAction = { FilesShares.getFiles(context) },
                        note = "Music on the phone, SD card and USB keeps working without it.",
                    )
                }
                is SharesStatus.Off -> item(key = "off") {
                    Hero(
                        icon = Icons.Rounded.ToggleOff, cookieColor = FilesLeaf, iconColor = FilesInk,
                        title = "Shares are switched off",
                        body = s.message,
                        action = "Open Files", onAction = { FilesShares.openFiles(context) },
                        note = "Turn on \"Let Music use your network shares\" there and they come back here.",
                    )
                }
                is SharesStatus.Failed -> item(key = "failed") {
                    Hero(
                        icon = Icons.Rounded.WarningAmber, cookieColor = FilesLeaf, iconColor = FilesInk,
                        title = "Files didn't share",
                        body = s.message,
                        action = "Try again", onAction = { scope.launch { FilesShares.refresh(context) } },
                    )
                }
                is SharesStatus.Ready -> if (s.shares.isEmpty()) {
                    item(key = "empty") {
                        Hero(
                            icon = Icons.Rounded.Dns, cookieColor = FilesLeaf, iconColor = FilesInk,
                            title = "No shares yet",
                            body = "Add your NAS in Files once, with its login, and it shows up here, ready for your library.",
                            action = "Add a share in Files", onAction = { FilesShares.openAddLocation(context) },
                            note = "SMB, SFTP and WebDAV shares all work.",
                        )
                    }
                } else {
                    item(key = "note") { FilesNote { FilesShares.openAddLocation(context) } }
                    if (!access.granted) item(key = "access") { AccessCard(access) }
                    item(key = "cap-shares") { SectionCap("Shares from Files") }
                    item(key = "shares") {
                        Group {
                            s.shares.forEach { share ->
                                item {
                                    ShareRow(
                                        share = share,
                                        on = share.id in included,
                                        count = counts[share.id] ?: 0,
                                        scan = scans[share.id] ?: ShareScan(),
                                        scanning = scanState.running && scanState.stage == share.name,
                                        onOpen = { selected = share.id; folder = "" },
                                        onEdit = { FilesShares.openAddLocation(context, share.id) },
                                        onToggle = { on ->
                                            scope.launch {
                                                SettingsStore.update(context) {
                                                    it.copy(nasLocations = if (on) it.nasLocations + share.id else it.nasLocations - share.id)
                                                }
                                                if (on) NasScanner.rescan(context, setOf(share.id)) else NasScanner.purgeLater(context)
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                    if (browse != null) {
                        browseItems(this, nav, browse, folder, { folder = it }, scans[browse.id], scanState.running && scanState.stage == browse.name)
                    }
                }
            }
        }
        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}

/** The accent note at the top: logins come from Files. */
@Composable
private fun FilesNote(onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.primaryContainer).padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Info, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(22.dp))
        Text(
            "Logins come from the Files app. Add or change a share there and it shows up here.",
            color = cs.onPrimaryContainer, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.weight(1f),
        )
        PillButton("Open Files", onOpen, style = PillStyle.ACCENT)
    }
}

@Composable
private fun AccessCard(access: LocalNetworkAccess) {
    val cs = MaterialTheme.colorScheme
    var asked by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.errorContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.Lan, null, tint = cs.onErrorContainer, modifier = Modifier.size(22.dp))
            Text(
                "Music needs \"Nearby devices\" to reach your shares on the home network.",
                color = cs.onErrorContainer, fontSize = 14.sp, lineHeight = 20.sp,
            )
        }
        Box(Modifier.fillMaxWidth()) {
            PillButton(
                if (asked) "Open settings" else "Allow", { if (asked) access.openSettings() else { asked = true; access.request() } },
                style = PillStyle.ACCENT, modifier = Modifier.align(Alignment.CenterEnd),
            )
        }
    }
}

@Composable
private fun ShareRow(
    share: NasShare,
    on: Boolean,
    count: Int,
    scan: ShareScan,
    scanning: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    val state = when {
        !on -> "Not used for music"
        scanning || scan.running -> if (count > 0) "${formatCount(count)} songs · reading the share…" else "Reading the share…"
        scan.error != null -> (if (count > 0) "${songs(count)} kept · " else "") + scan.error
        scan.finishedAt > 0 -> "${songs(count)} · scanned ${agoLabel(scan.finishedAt)}"
        count > 0 -> songs(count)
        else -> "Not scanned yet"
    }
    ListRow(
        title = share.name,
        subtitle = share.address + "\n" + state,
        leading = { IconTile(Icons.Rounded.Dns) },
        trailing = { RowSwitch(on) { onToggle(it) } },
        onClick = if (on) onOpen else ({ onToggle(true) }),
        onLongClick = onEdit,
    )
}

private fun songs(n: Int) = if (n == 1) "1 song" else "${formatCount(n)} songs"

/** The share's music by folder: albums and artists open their pages; every folder can be downloaded. */
private fun browseItems(
    scope: androidx.compose.foundation.lazy.LazyListScope,
    nav: NavController,
    share: NasShare,
    folder: String,
    setFolder: (String) -> Unit,
    scan: ShareScan?,
    scanning: Boolean,
) {
    scope.item(key = "browse-${share.id}-$folder") {
        BrowseSection(nav, share, folder, setFolder, scan, scanning)
    }
}

@Composable
private fun BrowseSection(nav: NavController, share: NasShare, folder: String, setFolder: (String) -> Unit, scan: ShareScan?, scanning: Boolean) {
    val context = LocalContext.current
    val songs by remember(share.id) {
        Library.songsFlow("source = 'NAS' AND source_id = ?", arrayOf(share.id), "folder, disc, track, title COLLATE NOCASE")
    }.collectAsState(initial = null)
    val tick by Downloads.ticks.collectAsState()
    val all = songs
    val states by produceState(emptyMap<Long, DlState>(), all, tick) {
        value = withContext(Dispatchers.IO) { Downloads.statesFor(all.orEmpty().map { it.id }) }
    }
    val rootName = share.displayPath.trimEnd('/').substringAfterLast('/')
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCap(FolderView.breadcrumb(share.name, rootName, folder))
        when {
            all == null -> Spacer(Modifier.height(1.dp))
            all.isEmpty() -> Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                EmptyState(
                    when {
                        scanning || scan?.running == true -> "Reading ${share.name}… songs appear here as they are found."
                        scan?.error != null -> scan.error
                        else -> "No songs found in ${share.displayPath} yet."
                    },
                )
                if (!(scanning || scan?.running == true)) PillButton("Scan again", { NasScanner.rescan(context, setOf(share.id)) })
            }
            else -> {
                val children = FolderView.children(folder, all)
                val here = FolderView.songsIn(folder, all)
                Group {
                    if (folder.isNotEmpty()) item {
                        val parent = folder.substringBeforeLast('/', "")
                        ListRow(
                            title = "Back to ${parent.substringAfterLast('/').ifEmpty { rootName.ifEmpty { share.name } }}",
                            leading = { IconTile(Icons.Rounded.ArrowUpward) },
                            onClick = { setFolder(parent) },
                        )
                    }
                    children.forEach { f ->
                        item {
                            val done = f.songs.all { states[it.id] == DlState.DONE }
                            ListRow(
                                title = f.name,
                                subtitle = FolderView.albumsLabel(f) + " · " + formatBytes(f.size) + if (done) " · on phone" else "",
                                leading = { IconTile(Icons.Rounded.Folder, accent = true) },
                                trailing = { DownloadButton(f.name, f.songs, states) { nav.navigate(DownloadsRoute) } },
                                onClick = {
                                    when (val t = FolderView.target(f)) {
                                        is FolderTarget.Album -> nav.navigate(AlbumRoute(t.albumKey))
                                        is FolderTarget.Artist -> nav.navigate(ArtistRoute(t.name))
                                        is FolderTarget.Inside -> setFolder(t.path)
                                    }
                                },
                                onLongClick = { setFolder(f.path) },
                            )
                        }
                    }
                    here.forEachIndexed { i, song ->
                        item {
                            ListRow(
                                title = song.title,
                                subtitle = listOf(song.artist, formatDuration(song.durationMs)).filter { it.isNotBlank() }.joinToString(" · "),
                                leading = { CoverArt(song.artPath, song.albumKey, Modifier.size(44.dp)) },
                                trailing = { DownloadButton(song.title, listOf(song), states) { nav.navigate(DownloadsRoute) } },
                                onClick = {
                                    val label = share.name + " · " + (folder.substringAfterLast('/').ifEmpty { rootName.ifEmpty { share.name } })
                                    Playback.player.playSongs(here, i, sourceLabel = label)
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Download, downloading (with progress) or downloaded, for a folder, an album or a song. */
@Composable
private fun DownloadButton(name: String, songs: List<Song>, states: Map<Long, DlState>, onOpenDownloads: () -> Unit) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val st = songs.map { states[it.id] }
    val done = st.count { it == DlState.DONE }
    when {
        songs.isNotEmpty() && done == songs.size ->
            RowAction(Icons.Rounded.DownloadDone, "Downloaded", onClick = null, container = cs.primaryContainer, content = cs.onPrimaryContainer)
        st.any { it == DlState.QUEUED || it == DlState.RUNNING } ->
            RowAction(Icons.Rounded.Download, "Downloading $name", onClick = onOpenDownloads, progress = done.toFloat() / songs.size.coerceAtLeast(1))
        else -> RowAction(Icons.Rounded.Download, "Download $name", onClick = { Downloads.enqueue(context, songs) })
    }
}
