package com.iwankurnia.music.feature.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.feature.library.LibraryRepo.AlbumSort

/** What the chips above the grid show. NAS chips carry the location id. */
private sealed interface AlbumFilter {
    data object All : AlbumFilter
    data object Local : AlbumFilter
    data class Nas(val id: String) : AlbumFilter
    data object Downloaded : AlbumFilter
}

private fun AlbumFilter.save(): String = when (this) {
    AlbumFilter.All -> "all"
    AlbumFilter.Local -> "local"
    AlbumFilter.Downloaded -> "downloaded"
    is AlbumFilter.Nas -> "nas:$id"
}

private fun filterOf(s: String): AlbumFilter = when {
    s == "local" -> AlbumFilter.Local
    s == "downloaded" -> AlbumFilter.Downloaded
    s.startsWith("nas:") -> AlbumFilter.Nas(s.removePrefix("nas:"))
    else -> AlbumFilter.All
}

/** Albums (Albums.dc.html): sort menu, source chips, a two-column grid. */
@Composable
fun AlbumsScreen(nav: NavController) {
    var sort by rememberSaveable { mutableStateOf(AlbumSort.TITLE) }
    var reversed by rememberSaveable { mutableStateOf(false) }
    var filterKey by rememberSaveable { mutableStateOf("all") }
    var menu by remember { mutableStateOf(false) }
    val filter = filterOf(filterKey)

    val albums by rememberLive(sort, reversed) { Library.albums(orderBy = LibraryRepo.albumOrder(sort, reversed)) }
    // Album keys per network share, and the ones with downloaded songs.
    val nasAlbums by rememberLive {
        Library.db.rawQuery("SELECT DISTINCT source_id, album_key FROM songs WHERE hidden = 0 AND source = 'NAS' AND album_key != ''", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0) to c.getString(1)) }
        }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
    }
    val downloaded by rememberLive { LibraryRepo.downloadedAlbumKeys() }

    val all = albums
    val shown: List<Album>? = all?.filter { a ->
        when (filter) {
            AlbumFilter.All -> true
            AlbumFilter.Local -> a.sources.any { it != SourceKind.NAS }
            is AlbumFilter.Nas -> a.key in nasAlbums?.get(filter.id).orEmpty()
            AlbumFilter.Downloaded -> a.key in downloaded.orEmpty()
        }
    }
    val nasIds = nasAlbums?.keys?.sorted().orEmpty()
    val chips = buildList {
        add(AlbumFilter.All to "All")
        add(AlbumFilter.Local to "On this phone")
        nasIds.forEach { add(AlbumFilter.Nas(it) to (Hooks.nasName(it) ?: if (nasIds.size == 1) "Network" else "Network share")) }
        if (nasIds.isNotEmpty()) add(AlbumFilter.Downloaded to "Downloaded")
    }

    val grid = rememberLazyGridState()
    val back = dropUnlessResumed { nav.popBackStack() }
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            state = grid,
            contentPadding = pagePadding(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                val n = shown?.size
                val subtitle = if (n == null) null else LibraryRules.count(n, "album") + " · sorted by " + sort.label.lowercase() + if (reversed) ", reversed" else ""
                SubPageHeader("Albums", subtitle, Modifier.parallaxTitle(grid, "header")) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        BackButton(back)
                        Spacer(Modifier.weight(1f))
                        Box {
                            val cs = MaterialTheme.colorScheme
                            RoundIconButton(Icons.AutoMirrored.Rounded.Sort, "Sort albums", { menu = true }, container = cs.primaryContainer, content = cs.onPrimaryContainer)
                            SortMenu(
                                expanded = menu, onDismiss = { menu = false },
                                options = AlbumSort.entries, selected = sort, label = { it.label }, onPick = { sort = it },
                                reversed = reversed, onReverse = { reversed = !reversed },
                            )
                        }
                    }
                }
            }
            if (chips.size > 2 || filter != AlbumFilter.All) {
                item(key = "chips", span = { GridItemSpan(maxLineSpan) }) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 0.dp)) {
                        items(chips, key = { it.first.save() }) { (f, label) ->
                            val on = f == filter
                            FilterChipPill(label, on, { filterKey = f.save() }, Modifier.semantics { role = Role.Tab; selected = on })
                        }
                    }
                }
            }
            when {
                shown == null -> Unit
                shown.isEmpty() -> item(key = "empty", span = { GridItemSpan(maxLineSpan) }) {
                    EmptyState(
                        when (filter) {
                            AlbumFilter.All -> "No albums yet. Songs with an album tag show up here."
                            AlbumFilter.Downloaded -> "No downloaded albums. Download an album from a network share to play it offline."
                            else -> "No albums here."
                        },
                    )
                }
                else -> items(shown, key = { it.key }) { a ->
                    val line = listOf(a.artist, if (a.year > 0) a.year.toString() else "").filter { it.isNotBlank() }.joinToString(" · ")
                    AlbumTile(a, line, { nav.navigate(AlbumRoute(a.key)) }, Modifier.padding(bottom = 0.dp))
                }
            }
        }
        MusicDock(nav, MainTab.LIBRARY, Modifier.align(Alignment.BottomCenter))
    }
}
