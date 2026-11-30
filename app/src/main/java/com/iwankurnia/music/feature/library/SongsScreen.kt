package com.iwankurnia.music.feature.library

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.BottomScrim
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.FloatingPill
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.library.LibraryRepo.SongSort
import com.iwankurnia.music.nav.AddToPlaylistRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.SongMenuRoute
import kotlinx.coroutines.launch

/** A run of songs under one caption ("A", "B"…); [letter] null = no caption (date added, most played). */
private class SongSection(val letter: String?, val songs: List<Song>, val firstIndex: Int)

/**
 * Songs (Songs.dc.html, SongsSelect.dc.html): sort menu, letter sections with an A–Z strip, Play all /
 * Shuffle all, and select mode with Play / Playlist / Download / Delete.
 */
@Composable
fun SongsScreen(nav: NavController, startSelecting: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var sort by rememberSaveable { mutableStateOf(SongSort.TITLE) }
    var selecting by rememberSaveable { mutableStateOf(startSelecting) }
    var picked by remember { mutableStateOf(emptySet<Long>()) }
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val songs by rememberLive(sort) { LibraryRepo.songs(sort) }
    val list = rememberLazyListState()
    val back = dropUnlessResumed { nav.popBackStack() }

    fun endSelect() { selecting = false; picked = emptySet() }
    BackHandler(enabled = selecting) { endSelect() }

    val all = songs.orEmpty()
    // Picked songs that left the library meanwhile drop out of the selection.
    val ids = remember(all) { all.map { it.id }.toSet() }
    val pickedNow = picked.intersect(ids)
    val sections = remember(all, sort) { sectionsOf(all, sort) }
    val totalMs = remember(all) { all.sumOf { it.durationMs } }
    val currentLetter by remember(sections) {
        derivedStateOf {
            val top = list.firstVisibleItemIndex
            sections.lastOrNull { it.letter != null && it.firstIndex <= top }?.letter
        }
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, contentPadding = pagePadding(bottom = (if (selecting) 140.dp else DockPadding) + 20.dp), modifier = Modifier.fillMaxSize()) {
            item(key = "header") {
                val subtitle = when {
                    selecting -> "${pickedNow.size} selected"
                    songs == null -> null
                    else -> listOf(LibraryRules.count(all.size, "song"), LibraryRules.hoursLabel(totalMs), "by " + sort.label.lowercase()).joinToString(" · ")
                }
                SubPageHeader("Songs", subtitle, Modifier.parallaxTitle(list, "header")) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selecting) {
                            PillButton("Cancel", { endSelect() })
                            Spacer(Modifier.weight(1f))
                            val everything = all.isNotEmpty() && pickedNow.size == all.size
                            PillButton(if (everything) "Select none" else "Select all", { picked = if (everything) emptySet() else ids })
                        } else {
                            BackButton(back)
                            Spacer(Modifier.weight(1f))
                            Box {
                                RoundIconButton(Icons.AutoMirrored.Rounded.Sort, "Sort songs", { menu = true })
                                SortMenu(menu, { menu = false }, SongSort.entries, sort, { it.label }, { sort = it })
                            }
                            PillButton("Select", { selecting = true }, enabled = all.isNotEmpty())
                        }
                    }
                }
            }
            if (!selecting && all.isNotEmpty()) {
                item(key = "play") {
                    PlayShufflePills(
                        onPlay = { Playback.player.playSongs(all, 0, false, "Songs"); nav.navigate(NowPlayingRoute) },
                        onShuffle = { Playback.player.playSongs(all, 0, true, "Songs"); nav.navigate(NowPlayingRoute) },
                        playLabel = "Play all", shuffleLabel = "Shuffle all", height = 44.dp,
                        modifier = Modifier.padding(bottom = 16.dp),
                    )
                }
            }
            if (songs != null && all.isEmpty()) item(key = "empty") { EmptyState("No songs yet. Music finds them on this phone, SD cards, USB drives and your network shares.") }
            sections.forEach { sec ->
                if (sec.letter != null) item(key = "cap:${sec.letter}") { SectionCap(sec.letter, Modifier.padding(bottom = 10.dp)) }
                itemsIndexed(sec.songs, key = { _, s -> s.id }) { i, s ->
                    val on = s.id in pickedNow
                    SongRow(
                        song = s,
                        subtitle = AnnotatedString(s.subtitle),
                        selecting = selecting,
                        selected = on,
                        onClick = {
                            if (selecting) picked = if (on) pickedNow - s.id else pickedNow + s.id
                            else {
                                Playback.player.playSongs(all, all.indexOf(s), false, "Songs")
                                nav.navigate(NowPlayingRoute)
                            }
                        },
                        onLongClick = { if (!selecting) { selecting = true; picked = setOf(s.id) } },
                        onMore = { nav.navigate(SongMenuRoute(s.id)) },
                        modifier = Modifier
                            .semantics { if (selecting) selected = on }
                            .groupItem(i, sec.songs.size, if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer),
                    )
                }
                item(key = "gap:${sec.letter ?: "all"}") { Spacer(Modifier.height(16.dp)) }
            }
        }

        if (selecting) {
            BottomScrim(Modifier.align(Alignment.BottomCenter), height = 150.dp)
            val chosen = all.filter { it.id in pickedNow }
            val some = chosen.isNotEmpty()
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 28.dp), contentAlignment = Alignment.Center) {
                FloatingPill {
                    SelectAction(Icons.Rounded.PlayArrow, "Play", some) {
                        Playback.player.playSongs(chosen, 0, false, "Songs")
                        endSelect()
                        nav.navigate(NowPlayingRoute)
                    }
                    SelectAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Playlist", some) {
                        nav.navigate(AddToPlaylistRoute(chosen.joinToString(",") { it.id.toString() }))
                    }
                    SelectAction(Icons.Rounded.Download, "Download", some) {
                        val nas = chosen.filter { it.source == SourceKind.NAS && Hooks.downloadedFile(it.id) == null }
                        if (nas.isEmpty()) {
                            Toast.makeText(context, "These songs are already on the phone", Toast.LENGTH_SHORT).show()
                        } else {
                            Hooks.downloadSongs(context, nas)
                            Toast.makeText(context, "Downloading ${LibraryRules.count(nas.size, "song")}", Toast.LENGTH_SHORT).show()
                            endSelect()
                        }
                    }
                    SelectAction(Icons.Rounded.DeleteOutline, "Delete", some, tint = MaterialTheme.colorScheme.error) { confirmDelete = true }
                }
            }
        } else {
            val h = LocalConfiguration.current.screenHeightDp.dp
            LetterIndex(
                letters = sections.mapNotNull { it.letter },
                current = currentLetter,
                onPick = { l -> sections.firstOrNull { it.letter == l }?.let { scope.launch { list.scrollToItem(it.firstIndex) } } },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = h * 0.36f, bottom = DockPadding, end = 2.dp),
            )
            MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
        }
    }

    if (confirmDelete) {
        val n = pickedNow.size
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            shape = RoundedCornerShape(28.dp),
            title = { Text(if (n == 1) "Remove this song from the library?" else "Remove $n songs from the library?") },
            text = { Text("The files stay where they are. Music stops showing ${if (n == 1) "it" else "them"} in the library, playlists and search.") },
            confirmButton = {
                PillButton("Remove", {
                    Library.setHidden(pickedNow.toList(), true)
                    confirmDelete = false
                    endSelect()
                }, style = PillStyle.DANGER)
            },
            dismissButton = { PillButton("Cancel", { confirmDelete = false }) },
        )
    }
}

/** Letter sections in A–Z order then "#"; one plain section for date added and most played. */
private fun sectionsOf(songs: List<Song>, sort: SongSort): List<SongSection> {
    if (songs.isEmpty()) return emptyList()
    // List index: 0 header, 1 play pills.
    var index = 2
    if (sort == SongSort.ADDED || sort == SongSort.PLAYED) return listOf(SongSection(null, songs, index))
    val groups = songs.groupBy { LibraryRules.letterOf(LibraryRepo.sectionKey(it, sort).orEmpty()) }
    val order = groups.keys.sortedWith(compareBy({ it == "#" }, { it }))
    return order.map { l ->
        val rows = groups.getValue(l)
        SongSection(l, rows, index).also { index += 1 + rows.size + 1 }
    }
}

/** One action of the select bar: icon over label, 76 dp wide (the board's bar is centred, not full width). */
@Composable
private fun SelectAction(icon: ImageVector, label: String, enabled: Boolean, tint: Color = Color.Unspecified, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fg = if (tint != Color.Unspecified) tint else cs.onSurface
    Surface(
        onClick = onClick, enabled = enabled, shape = RoundedCornerShape(24.dp), color = Color.Transparent,
        contentColor = if (enabled) fg else fg.copy(alpha = 0.4f),
        modifier = Modifier.width(76.dp).height(58.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(22.dp))
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}
