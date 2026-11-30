package com.iwankurnia.music.feature.collections.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Playlist
import com.iwankurnia.music.core.model.PlaylistKind
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.Cookie9
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.formatDuration
import com.iwankurnia.music.core.ui.groupShape
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.collections.data.MosaicTile
import com.iwankurnia.music.feature.collections.data.PlaylistStore
import com.iwankurnia.music.feature.collections.smart.RuleWords
import com.iwankurnia.music.feature.collections.smart.SmartPlaylists
import com.iwankurnia.music.feature.collections.smart.SmartRules
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.SmartPlaylistEditRoute
import com.iwankurnia.music.nav.SongMenuRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One row: the song and, for smart playlists, its play count. */
private data class Entry(val song: Song, val plays: Int?)

private data class PlaylistData(val playlist: Playlist, val entries: List<Entry>, val tiles: List<MosaicTile>, val rules: SmartRules?)

private fun loadPlaylist(id: Long): PlaylistData? {
    val p = PlaylistStore.row(id) ?: return null
    return if (p.kind == PlaylistKind.SMART) {
        PlaylistData(p, SmartPlaylists.entries(id).map { Entry(it.song, it.plays) }, emptyList(), SmartRules.fromJson(p.rulesJson))
    } else {
        PlaylistData(p, PlaylistStore.songs(id).map { Entry(it, null) }, PlaylistStore.mosaic(id), null)
    }
}

/** A playlist (Playlist.dc.html, PlaylistSmart.dc.html): own ones edit and download, smart ones show plays. */
@Composable
fun PlaylistScreen(nav: NavController, id: Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val data by remember(id) { Library.live { loadPlaylist(id) ?: GONE } }.collectAsStateWithLifecycle(initialValue = null)
    val settings by SettingsStore.flow(context).collectAsStateWithLifecycle(initialValue = null)
    val back = dropUnlessResumed { nav.popBackStack() }
    val list = rememberLazyListState()

    var editing by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    // Edit mode works on its own copy, so a drag is smooth; every change is saved at once.
    val working = remember { mutableStateListOf<Song>() }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    val d = data
    if (d === GONE) {
        LaunchedEffect(Unit) { nav.popBackStack() }
        return
    }
    LaunchedEffect(editing, d?.entries) {
        if (editing && draggingId == null && d != null) {
            working.clear(); working.addAll(d.entries.map { it.song })
        }
    }

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        if (d == null) return@Box
        val p = d.playlist
        val smart = p.kind == PlaylistKind.SMART
        val songs = d.entries.map { it.song }
        val rows: List<Entry> = if (editing && !smart) working.map { Entry(it, null) } else d.entries

        fun play(start: Int, shuffle: Boolean) {
            if (songs.isEmpty()) return
            Playback.player.playSongs(songs, start, shuffle = shuffle, sourceLabel = "Playlist · ${p.name}")
            nav.navigate(NowPlayingRoute)
        }

        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = DockPadding),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "head") {
                Column(
                    Modifier.fillMaxWidth().parallaxTitle(list, "head").padding(bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    Box(Modifier.fillMaxWidth()) {
                        BackButton(onClick = back, modifier = Modifier.align(Alignment.CenterStart))
                        Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (!smart) {
                                val on = p.keepDownloaded
                                Surface(
                                    onClick = { scope.launch { withContext(Dispatchers.IO) { PlaylistStore.setKeepDownloaded(context, p.id, !on) } } },
                                    shape = CircleShape,
                                    color = if (on) cs.primaryContainer else cs.surfaceContainerHigh,
                                    contentColor = if (on) cs.onPrimaryContainer else cs.onSurface,
                                    modifier = Modifier.size(44.dp).semantics {
                                        role = Role.Switch
                                        contentDescription = "Keep downloaded"
                                        stateDescription = if (on) "On" else "Off"
                                    },
                                ) { Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Download, null) } }
                                PillButton(
                                    if (editing) "Done" else "Edit",
                                    { editing = !editing },
                                    style = if (editing) PillStyle.ACCENT else PillStyle.TONAL,
                                    enabled = editing || songs.isNotEmpty(),
                                )
                            } else {
                                PillButton("Edit rules", { nav.navigate(SmartPlaylistEditRoute(p.id)) })
                            }
                            Box {
                                RoundIconButton(Icons.Rounded.MoreVert, "More for ${p.name}", { menu = true })
                                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(28.dp), containerColor = cs.surfaceContainerHigh) {
                                    if (!smart) MenuRow(Icons.Rounded.DriveFileRenameOutline, "Rename", { menu = false; renaming = true })
                                    MenuRow(Icons.Rounded.Delete, "Delete playlist", { menu = false; deleting = true }, danger = true)
                                }
                            }
                        }
                    }
                    if (smart) {
                        Box(
                            Modifier.align(Alignment.CenterHorizontally).size(210.dp).clip(Cookie9).background(cs.primaryContainer)
                                .semantics { contentDescription = "Smart playlist" },
                            contentAlignment = Alignment.Center,
                        ) { Icon(smartIcon(d.rules), null, tint = cs.onPrimaryContainer, modifier = Modifier.size(84.dp)) }
                    } else {
                        Mosaic(
                            d.tiles,
                            Modifier.align(Alignment.CenterHorizontally).size(230.dp).shadow(24.dp, RoundedCornerShape(30.dp), clip = false)
                                .semantics { contentDescription = "Playlist cover made from its albums" },
                            shape = RoundedCornerShape(30.dp), gap = 2.dp,
                        )
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(p.name, fontSize = 30.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, color = cs.onSurface)
                        Text(info(d), fontSize = 14.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
                    }
                }
            }
            item(key = "actions") {
                Box(Modifier.fillMaxWidth().padding(bottom = 18.dp), contentAlignment = Alignment.Center) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PillButton("Play", { play(0, false) }, style = PillStyle.ACCENT, icon = Icons.Rounded.PlayArrow, big = true, enabled = songs.isNotEmpty())
                        PillButton("Shuffle", { play(0, true) }, style = PillStyle.CONTAINER, icon = Icons.Rounded.Shuffle, big = true, enabled = songs.isNotEmpty())
                    }
                }
            }
            if (rows.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        if (smart) "No songs match these rules right now. They fill in as you add and play music."
                        else "No songs yet. Add some with Add to playlist in a song's menu, or from an album.",
                    )
                }
            }
            itemsIndexed(rows, key = { _, e -> "s${e.song.id}" }) { i, e ->
                val dragging = draggingId == e.song.id
                Box(
                    Modifier
                        .then(if (dragging) Modifier.zIndex(1f).graphicsLayer { translationY = dragOffset; shadowElevation = 12f } else Modifier.animateItem())
                        .fillMaxWidth()
                        .clip(groupShape(i, rows.size))
                        .background(if (dragging) cs.surfaceContainerHigh else cs.surfaceContainer),
                ) {
                    SongLine(
                        e,
                        editing = editing && !smart,
                        onPlay = { play(i, false) },
                        onMore = { nav.navigate(SongMenuRoute(e.song.id)) },
                        onRemove = {
                            working.removeAll { it.id == e.song.id }
                            scope.launch(Dispatchers.IO) { PlaylistStore.remove(p.id, listOf(e.song.id)) }
                        },
                        handle = Modifier.pointerInput(e.song.id) {
                            detectDragGestures(
                                onDragStart = { draggingId = e.song.id; dragOffset = 0f },
                                onDragEnd = {
                                    draggingId = null; dragOffset = 0f
                                    val order = working.map { it.id }
                                    scope.launch(Dispatchers.IO) { PlaylistStore.reorder(p.id, order) }
                                },
                                onDragCancel = { draggingId = null; dragOffset = 0f },
                                onDrag = { change, amount ->
                                    change.consume()
                                    dragOffset += amount.y
                                    val visible = list.layoutInfo.visibleItemsInfo
                                    val cur = visible.firstOrNull { it.key == "s${e.song.id}" } ?: return@detectDragGestures
                                    val centre = cur.offset + dragOffset + cur.size / 2f
                                    val target = visible.firstOrNull {
                                        val k = it.key as? String
                                        k != null && k.startsWith("s") && k != cur.key && centre >= it.offset && centre < it.offset + it.size
                                    } ?: return@detectDragGestures
                                    val from = working.indexOfFirst { it.id == e.song.id }
                                    val to = working.indexOfFirst { "s${it.id}" == target.key }
                                    if (from >= 0 && to >= 0) {
                                        working.add(to, working.removeAt(from))
                                        dragOffset += (cur.offset - target.offset)
                                    }
                                },
                            )
                        },
                    )
                }
            }
            footer(d, settings?.downloadsWifiOnly ?: true)?.let { text ->
                item(key = "foot") {
                    Text(text, fontSize = 13.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp))
                }
            }
        }
        MusicDock(nav, MainTab.PLAYLISTS, Modifier.align(Alignment.BottomCenter))

        if (renaming) {
            NameDialog("Rename playlist", p.name, "Rename", onDismiss = { renaming = false }) { name ->
                renaming = false
                scope.launch(Dispatchers.IO) { PlaylistStore.rename(p.id, name) }
            }
        }
        if (deleting) {
            PillDialog(
                "Delete ${p.name}?", { deleting = false }, "Delete",
                onConfirm = {
                    deleting = false
                    scope.launch {
                        withContext(Dispatchers.IO) { PlaylistStore.delete(p.id) }
                        nav.popBackStack()
                    }
                },
                dismiss = "Keep", danger = true,
            ) {
                Text(
                    if (smart) "The rules go; the songs stay in your library." else "The playlist goes; its songs stay in your library and on your shares.",
                    fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

/** Marks a playlist that was deleted while open. */
private val GONE = PlaylistData(Playlist(-1, "", PlaylistKind.OWN, null, 0, 0, false, 0), emptyList(), emptyList(), null)

private fun info(d: PlaylistData): String {
    val p = d.playlist
    return if (p.kind == PlaylistKind.SMART) {
        val what = d.rules?.let { RuleWords.summary(it, Hooks.nasName).replaceFirstChar { c -> c.lowercase() } } ?: "rules unreadable"
        "Updates itself · $what · ${songsLabel(d.entries.size)}"
    } else {
        listOfNotNull(
            songsLabel(d.entries.size),
            if (d.entries.isNotEmpty()) lengthLabel(d.entries.sumOf { it.song.durationMs }) else null,
            if (p.keepDownloaded) "downloaded" else null,
        ).joinToString(" · ")
    }
}

private fun footer(d: PlaylistData, wifiOnly: Boolean): String? {
    val p = d.playlist
    if (p.kind == PlaylistKind.SMART) {
        val rules = d.rules ?: return "These rules could not be read. Edit rules to set them again."
        return "Rules: ${RuleWords.details(rules, Hooks.nasName)}. It changes as you listen."
    }
    val hasNas = d.entries.any { it.song.source == SourceKind.NAS }
    return when {
        p.keepDownloaded -> "Kept on this phone and in sync: songs you add to ${p.name} download" + (if (wifiOnly) " on Wi-Fi." else ".")
        hasNas -> "Songs from your network shares stream. The download button keeps them on this phone."
        else -> null
    }
}

@Composable
private fun SongLine(e: Entry, editing: Boolean, onPlay: () -> Unit, onMore: () -> Unit, onRemove: () -> Unit, handle: Modifier) {
    val cs = MaterialTheme.colorScheme
    val s = e.song
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (editing) Modifier else Modifier.clickable(onClick = onPlay, onClickLabel = "Play"))
            .heightIn(min = 62.dp)
            .padding(start = if (editing) 2.dp else 8.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (editing) {
            RoundIconButton(Icons.Rounded.RemoveCircleOutline, "Remove ${s.title}", onRemove, container = androidx.compose.ui.graphics.Color.Transparent, content = cs.primary, size = 40.dp)
        }
        CoverArt(s.artPath, s.albumKey.ifEmpty { s.album }, Modifier.size(46.dp), shape = RoundedCornerShape(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
            val sub = listOf(s.artist, if (e.plays != null) playsLabel(e.plays) else formatDuration(s.durationMs)).filter { it.isNotBlank() }.joinToString(" · ")
            Text(sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurfaceVariant)
        }
        if (editing) {
            Box(
                handle.size(40.dp).semantics { contentDescription = "Drag to move ${s.title}" },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.DragIndicator, null, tint = cs.onSurfaceVariant) }
        } else {
            RoundIconButton(Icons.Rounded.MoreVert, "More for ${s.title}", onMore, container = androidx.compose.ui.graphics.Color.Transparent, content = cs.onSurfaceVariant, size = 40.dp)
        }
    }
}
