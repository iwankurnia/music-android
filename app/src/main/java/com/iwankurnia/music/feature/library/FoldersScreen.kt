package com.iwankurnia.music.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.NoteCard
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.formatBytes
import com.iwankurnia.music.core.ui.formatDuration
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.nav.FoldersRoute
import com.iwankurnia.music.nav.LyricsRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.SongMenuRoute
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A storage the Folders chips switch between. */
private data class Root(val kind: SourceKind, val sourceId: String, val label: String)

/** A subfolder row: songs and albums below it. */
private data class Sub(val folder: String, val songs: Int, val albums: Int)

/**
 * Folders (Folders.dc.html): the phone, SD card and USB drive as chips, then the folder's
 * subfolders (tap opens, ▶ plays everything below), folders left out of the library (greyed, can
 * come back), and its own songs with their `.lrc` files. Network shares have their own screen.
 */
@Composable
fun FoldersScreen(nav: NavController, route: FoldersRoute) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by SettingsStore.flow(context).collectAsStateWithLifecycle(initialValue = AppSettings())
    val dbRoots by rememberLive { LibraryRepo.localSources() }
    val mounted by produceState(emptyList<LibraryScanner.LocalVolume>()) { value = withContext(Dispatchers.IO) { LibraryScanner.volumes(context) } }

    // Chips: mounted volumes, plus sources that still have songs while unplugged.
    val roots = remember(dbRoots, mounted) {
        val m = mounted.map { Root(it.kind, it.sourceId, LibraryScanner.shortName(it.kind)) }
        val d = dbRoots.orEmpty().map { (k, id) -> Root(k, id, LibraryScanner.shortName(k)) }
        (m + d).distinctBy { it.kind to it.sourceId }.ifEmpty { listOf(Root(SourceKind.PHONE, "", "Phone")) }
            .sortedWith(compareBy({ it.kind.ordinal }, { it.sourceId }))
    }
    val kind = route.source?.let { runCatching { SourceKind.valueOf(it) }.getOrNull() } ?: roots.first().kind
    val sourceId = route.sourceId ?: roots.firstOrNull { it.kind == kind }?.sourceId ?: ""
    val folder = LibraryRules.folderOf(route.folder)
    val rootLabel = roots.firstOrNull { it.kind == kind && it.sourceId == sourceId }?.label ?: LibraryScanner.shortName(kind)

    val below by rememberLive(kind, sourceId, folder) { LibraryRepo.songsBelow(kind, sourceId, folder) }
    val songsBelow = below.orEmpty()
    val subs = remember(songsBelow, folder) {
        songsBelow.filter { it.folder != folder }
            .groupBy { LibraryRules.childOf(folder, it.folder) }
            .filterKeys { it != null }
            .map { (child, l) -> Sub(child!!, l.size, l.map { it.albumKey }.filter { it.isNotEmpty() }.distinct().size) }
            .sortedBy { LibraryRules.folderName(it.folder).lowercase() }
    }
    val here = remember(songsBelow, folder) { songsBelow.filter { it.folder == folder }.sortedWith(compareBy({ it.disc }, { it.track }, { it.fileName.lowercase() })) }

    // Folders left out of the library that sit directly in this one.
    val excludedHere = remember(settings.excludedFolders, kind, sourceId, folder) {
        settings.excludedFolders.mapNotNull { LibraryRules.parseExclusion(it) }
            .filter { it.source == kind && it.sourceId == sourceId && it.folder.isNotEmpty() && LibraryRules.childOf(folder, it.folder) == it.folder }
            .map { it.folder }.sortedBy { it.lowercase() }
    }
    val excludedCounts by produceState(emptyMap<String, Int>(), excludedHere, mounted) {
        val vol = mounted.firstOrNull { it.kind == kind && it.sourceId == sourceId }
        if (vol == null || excludedHere.isEmpty()) return@produceState
        value = withContext(Dispatchers.IO) {
            val paths = LibraryScanner.relativePaths(context, vol)
            excludedHere.associateWith { ex -> paths.count { LibraryRules.isWithin(it, ex) } }
        }
    }
    val sourceOff = LibraryRules.isSourceOff(settings.excludedFolders, kind, sourceId)

    fun setExcluded(target: String, out: Boolean) {
        val key = LibraryRules.exclusionKey(kind, sourceId, target)
        scope.launch {
            SettingsStore.update(context) { s -> s.copy(excludedFolders = if (out) s.excludedFolders + key else s.excludedFolders - key) }
            LibraryModule.rescanLocal(context)
        }
    }

    val placeName = if (folder.isEmpty()) rootLabel else LibraryRules.folderName(folder)
    val playLabel = "Folder · $placeName"
    val list = rememberLazyListState()
    val back = dropUnlessResumed { nav.popBackStack() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, contentPadding = pagePadding(), modifier = Modifier.fillMaxSize()) {
            item(key = "header") {
                SubPageHeader("Folders", crumbs(rootLabel, folder), Modifier.parallaxTitle(list, "header")) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BackButton(back)
                        Spacer(Modifier.weight(1f))
                        val cs = MaterialTheme.colorScheme
                        RoundIconButton(
                            Icons.Rounded.PlayArrow, "Play everything in this folder",
                            { Playback.player.playSongs(songsBelow, 0, false, playLabel); nav.navigate(NowPlayingRoute) },
                            container = cs.primary, content = cs.onPrimary, enabled = songsBelow.isNotEmpty(),
                        )
                    }
                }
            }
            if (roots.size > 1) {
                item(key = "roots") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                        items(roots, key = { "${it.kind}:${it.sourceId}" }) { r ->
                            val on = r.kind == kind && r.sourceId == sourceId
                            FilterChipPill(
                                if (roots.count { it.kind == r.kind } > 1) "${r.label} · ${r.sourceId}" else r.label, on,
                                {
                                    if (!on) nav.navigate(FoldersRoute(r.kind.name, r.sourceId, "")) {
                                        popUpTo<FoldersRoute> { inclusive = true }
                                        launchSingleTop = true
                                    }
                                },
                                Modifier.semantics { role = Role.RadioButton; selected = on },
                            )
                        }
                    }
                }
            }
            if (sourceOff) {
                item(key = "off") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(bottom = 16.dp)) {
                        NoteCard("Songs on the ${rootLabel.lowercase()} are left out of the library.", title = "Left out")
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            PillButton("Add to the library", { setExcluded("", false) }, style = PillStyle.ACCENT)
                        }
                    }
                }
            }

            // Subfolders, then the ones left out.
            val folderRows = subs.size + excludedHere.size
            itemsIndexed(subs, key = { _, s -> "f:" + s.folder }) { i, s ->
                FolderRow(
                    s,
                    onOpen = { nav.navigate(FoldersRoute(kind.name, sourceId, s.folder)) },
                    onPlay = {
                        val songs = songsBelow.filter { LibraryRules.isWithin(it.folder, s.folder) }
                        Playback.player.playSongs(songs, 0, false, "Folder · " + LibraryRules.folderName(s.folder))
                        nav.navigate(NowPlayingRoute)
                    },
                    onExclude = { setExcluded(s.folder, true) },
                    modifier = Modifier.groupItem(i, folderRows, MaterialTheme.colorScheme.surfaceContainer),
                )
            }
            itemsIndexed(excludedHere, key = { _, f -> "x:$f" }) { i, f ->
                ExcludedRow(
                    f, excludedCounts[f],
                    onInclude = { setExcluded(f, false) },
                    modifier = Modifier.groupItem(subs.size + i, folderRows, MaterialTheme.colorScheme.surfaceContainer),
                )
            }
            if (folderRows > 0 && here.isNotEmpty()) item(key = "gap") { Spacer(Modifier.height(16.dp)) }

            // This folder's own songs, each followed by its .lrc.
            val fileRows: List<Pair<Song, Boolean>> = here.flatMap { s -> listOfNotNull(s to false, if (s.lrcPath != null) s to true else null) }
            itemsIndexed(fileRows, key = { _, (s, lrc) -> (if (lrc) "l:" else "s:") + s.id }) { i, (s, lrc) ->
                val mod = Modifier.groupItem(i, fileRows.size, MaterialTheme.colorScheme.surfaceContainer)
                if (lrc) {
                    FileRow(
                        badge = "LRC", title = s.lrcPath?.let { File(it).name } ?: LibraryRules.lrcNameFor(s.fileName),
                        subtitle = "Synced lyrics for the song above",
                        onClick = {
                            Playback.player.playSongs(here, here.indexOf(s), false, playLabel)
                            nav.navigate(LyricsRoute)
                        },
                        onLongClick = null, modifier = mod,
                    )
                } else {
                    FileRow(
                        badge = LibraryRules.extensionBadge(s.fileName), title = s.fileName.ifBlank { s.title },
                        subtitle = listOf(formatDuration(s.durationMs), formatBytes(s.size)).joinToString(" · "),
                        onClick = {
                            Playback.player.playSongs(here, here.indexOf(s), false, playLabel)
                            nav.navigate(NowPlayingRoute)
                        },
                        onLongClick = { nav.navigate(SongMenuRoute(s.id)) }, modifier = mod,
                    )
                }
            }
            if (below != null && songsBelow.isEmpty() && excludedHere.isEmpty() && !sourceOff) {
                item(key = "empty") { EmptyState(if (folder.isEmpty()) "No songs on the ${rootLabel.lowercase()} yet." else "No songs in this folder.") }
            }
            if (subs.isNotEmpty()) {
                item(key = "hint") {
                    Text(
                        "Touch and hold a folder to leave it out of the library.",
                        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 14.dp),
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}

/** "Phone › Music › Kite Radio", shortened in the middle when deep. */
private fun crumbs(root: String, folder: String): String {
    val parts = LibraryRules.folderOf(folder).split('/').filter { it.isNotEmpty() }
    val shown = if (parts.size > 3) listOf("…") + parts.takeLast(2) else parts
    return (listOf(root) + shown).joinToString(" › ")
}

@Composable
private fun FolderIcon(alpha: Float = 1f) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.alpha(alpha).size(44.dp).clip(RoundedCornerShape(14.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Folder, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun FolderRow(s: Sub, onOpen: () -> Unit, onPlay: () -> Unit, onExclude: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val name = LibraryRules.folderName(s.folder)
    Box(modifier) {
        Row(
            Modifier.fillMaxWidth().combinedClickable(onClick = onOpen, onLongClick = { menu = true }, role = Role.Button)
                .heightIn(min = 64.dp).padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FolderIcon()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val line = listOfNotNull(if (s.albums > 0) LibraryRules.count(s.albums, "album") else null, LibraryRules.count(s.songs, "song")).joinToString(" · ")
                Text(line, fontSize = 13.sp, color = cs.onSurfaceVariant)
            }
            RoundIconButton(Icons.Rounded.PlayArrow, "Play $name", onPlay, container = Color.Transparent, content = cs.onSurface)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, shape = RoundedCornerShape(20.dp), containerColor = cs.surfaceContainerHigh) {
            DropdownMenuItem(
                text = { Text("Leave out of the library") },
                leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                onClick = { menu = false; onExclude() },
            )
        }
    }
}

@Composable
private fun ExcludedRow(folder: String, files: Int?, onInclude: () -> Unit, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val name = LibraryRules.folderName(folder)
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 10.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FolderIcon(alpha = 0.5f)
        Column(Modifier.weight(1f).alpha(0.6f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "Left out of the library" + (files?.let { " · " + LibraryRules.count(it, "file") } ?: ""),
                fontSize = 13.sp, color = cs.onSurfaceVariant,
            )
        }
        RoundIconButton(Icons.Rounded.VisibilityOff, "Bring $name back into the library", onInclude, container = Color.Transparent, content = cs.onSurfaceVariant)
    }
}

@Composable
private fun FileRow(badge: String, title: String, subtitle: String, onClick: () -> Unit, onLongClick: (() -> Unit)?, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick, role = Role.Button)
            .heightIn(min = 64.dp).padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(cs.surfaceContainerHigh), contentAlignment = Alignment.Center) {
            Text(badge, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.4.sp, color = cs.onSurfaceVariant, maxLines = 1)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
