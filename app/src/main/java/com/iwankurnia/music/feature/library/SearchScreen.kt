package com.iwankurnia.music.feature.library

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.model.Artist
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.Cookie9
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.LyricsRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private enum class SearchFilter(val label: String) { ALL("All"), SONGS("Songs"), ALBUMS("Albums"), ARTISTS("Artists"), LYRICS("Lyrics"), RADIO("Radio") }

private sealed interface TopHit {
    data class OfArtist(val artist: Artist) : TopHit
    data class OfAlbum(val album: Album) : TopHit
    data class OfSong(val song: Song) : TopHit
}

private class Results(
    val top: TopHit?,
    val songs: List<Song>,
    val albums: List<Album>,
    val artists: List<Artist>,
    val lyrics: List<Pair<Song, String>>,
    val stations: List<Station>,
) {
    val isEmpty get() = top == null && songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && lyrics.isEmpty() && stations.isEmpty()
}

/** Search (Search.dc.html): one field, filter chips, a top result, highlighted matches, recent searches. */
@Composable
fun SearchScreen(nav: NavController) {
    val context = LocalContext.current
    var q by rememberSaveable { mutableStateOf("") }
    var filterName by rememberSaveable { mutableStateOf(SearchFilter.ALL.name) }
    val filter = SearchFilter.valueOf(filterName)
    var recents by remember { mutableStateOf(RecentSearches.load(context)) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val ticks by Library.ticks.collectAsState()
    val results by produceState<Results?>(null, q, filter, ticks) {
        val query = q.trim()
        if (query.isEmpty()) { value = null; return@produceState }
        delay(150) // let typing settle
        if (filter == SearchFilter.LYRICS) value = null // shows the reading progress
        value = withContext(Dispatchers.IO) { search(context, query, filter) }
    }
    val lyricProgress by LyricsIndex.progress.collectAsState()
    val back = dropUnlessResumed { nav.popBackStack() }
    fun keep(query: String) { recents = RecentSearches.add(context, query) }

    val query = q.trim()
    val r = results
    val label = "Search · $query"
    Box(Modifier.fillMaxSize()) {
        LazyColumn(contentPadding = pagePadding(top = 8.dp), modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            item(key = "field") {
                Row(Modifier.fillMaxWidth().padding(bottom = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BackButton(back)
                    SearchField(q, { q = it }, focus, Modifier.weight(1f), onSearch = { if (query.isNotEmpty()) keep(query); keyboard?.hide() })
                }
            }
            item(key = "chips") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 18.dp)) {
                    items(SearchFilter.entries, key = { it.name }) { f ->
                        val on = f == filter
                        FilterChipPill(f.label, on, { filterName = f.name }, Modifier.semantics { role = Role.Tab; selected = on })
                    }
                }
            }

            when {
                query.isEmpty() -> recentSection(recents, onPick = { q = it }, onClear = { RecentSearches.clear(context); recents = emptyList() })
                r == null -> item(key = "wait") {
                    if (filter == SearchFilter.LYRICS && lyricProgress.second > 0 && lyricProgress.first < lyricProgress.second) {
                        EmptyState("Reading lyrics… ${lyricProgress.first} of ${lyricProgress.second} songs")
                    } else {
                        Spacer(Modifier.height(80.dp))
                    }
                }
                r.isEmpty -> item(key = "none") {
                    EmptyState(if (filter == SearchFilter.LYRICS) "No lyrics hold “$query”." else "Nothing matches “$query”.")
                }
                else -> {
                    r.top?.let { top ->
                        item(key = "top-cap") { SectionCap("Top result", Modifier.padding(bottom = 10.dp)) }
                        item(key = "top") {
                            TopCard(top, query) {
                                keep(query)
                                when (top) {
                                    is TopHit.OfArtist -> nav.navigate(ArtistRoute(top.artist.name))
                                    is TopHit.OfAlbum -> nav.navigate(AlbumRoute(top.album.key))
                                    is TopHit.OfSong -> { Playback.player.playSongs(listOf(top.song), 0, false, label); nav.navigate(NowPlayingRoute) }
                                }
                            }
                        }
                    }
                    if (r.songs.isNotEmpty() || r.lyrics.isNotEmpty()) {
                        item(key = "songs-cap") { SectionCap(if (filter == SearchFilter.LYRICS) "Lyrics" else "Songs", Modifier.padding(top = 18.dp, bottom = 10.dp)) }
                        val n = r.songs.size + r.lyrics.size
                        itemsIndexed(r.songs, key = { _, s -> "s:" + s.id }) { i, s ->
                            SongRow(
                                s, highlighted(s.subtitle, query), title = highlighted(s.title, query),
                                onClick = { keep(query); Playback.player.playSongs(r.songs, i, false, label); nav.navigate(NowPlayingRoute) },
                                showBadge = true,
                                modifier = Modifier.groupItem(i, n, MaterialTheme.colorScheme.surfaceContainer),
                            )
                        }
                        itemsIndexed(r.lyrics, key = { _, (s, _) -> "l:" + s.id }) { i, (s, snippet) ->
                            SongRow(
                                s, lyricLine(snippet, query),
                                onClick = {
                                    keep(query)
                                    Playback.player.playSongs(listOf(s), 0, false, label)
                                    nav.navigate(LyricsRoute)
                                },
                                showBadge = false,
                                modifier = Modifier.groupItem(r.songs.size + i, n, MaterialTheme.colorScheme.surfaceContainer),
                            )
                        }
                    }
                    if (r.albums.isNotEmpty()) {
                        item(key = "albums-cap") { SectionCap("Albums", Modifier.padding(top = 18.dp, bottom = 10.dp)) }
                        itemsIndexed(r.albums, key = { _, a -> "a:" + a.key }) { i, a ->
                            ListRow(
                                title = a.title,
                                subtitle = listOf(a.artist, if (a.year > 0) a.year.toString() else "").filter { it.isNotBlank() }.joinToString(" · "),
                                leading = { CoverArt(a.artPath, a.key, Modifier.size(48.dp), RoundedCornerShape(14.dp)) },
                                onClick = { keep(query); nav.navigate(AlbumRoute(a.key)) },
                                contentPadding = PaddingValues(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                                modifier = Modifier.groupItem(i, r.albums.size, MaterialTheme.colorScheme.surfaceContainer),
                            )
                        }
                    }
                    if (r.artists.isNotEmpty()) {
                        item(key = "artists-cap") { SectionCap("Artists", Modifier.padding(top = 18.dp, bottom = 10.dp)) }
                        itemsIndexed(r.artists, key = { _, a -> "r:" + a.name.lowercase() }) { i, a ->
                            ListRow(
                                title = a.name,
                                subtitle = "${LibraryRules.count(a.albumCount, "album")} · ${LibraryRules.count(a.songCount, "song")}",
                                leading = { ArtistPicture(a.artPath, a.name, 48.dp) },
                                onClick = { keep(query); nav.navigate(ArtistRoute(a.name)) },
                                contentPadding = PaddingValues(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                                modifier = Modifier.groupItem(i, r.artists.size, MaterialTheme.colorScheme.surfaceContainer),
                            )
                        }
                    }
                    if (r.stations.isNotEmpty()) {
                        item(key = "radio-cap") { SectionCap("Radio", Modifier.padding(top = 18.dp, bottom = 10.dp)) }
                        itemsIndexed(r.stations, key = { _, st -> "t:" + st.id }) { i, st ->
                            StationRow(st, query, Modifier.groupItem(i, r.stations.size, MaterialTheme.colorScheme.surfaceContainer)) {
                                keep(query)
                                Playback.player.playStation(st)
                                nav.navigate(NowPlayingRoute)
                            }
                        }
                    }
                }
            }
        }
        MusicDock(nav, null, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, focus: FocusRequester, modifier: Modifier, onSearch: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.height(56.dp).clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainerHigh).padding(start = 18.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text("Songs, albums, artists, lyrics", fontSize = 17.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(fontSize = 17.sp, color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Search songs, albums, artists, radio and lyrics" },
            )
        }
        if (value.isNotEmpty()) {
            Surface(onClick = { onChange("") }, shape = CircleShape, color = Color.Transparent, contentColor = cs.onSurfaceVariant, modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, "Clear", Modifier.size(20.dp)) }
            }
        }
    }
}

private fun LazyListScope.recentSection(recents: List<String>, onPick: (String) -> Unit, onClear: () -> Unit) {
    if (recents.isEmpty()) {
        item(key = "hint") { EmptyState("Search your songs, albums, artists, lyrics and radio stations.") }
        return
    }
    item(key = "recent-cap") {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            SectionCap("Recent searches", Modifier.weight(1f))
            PillButton("Clear", onClear)
        }
    }
    itemsIndexed(recents, key = { _, s -> "recent:$s" }) { i, s ->
        ListRow(
            title = s,
            leading = { Icon(Icons.Rounded.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp)) },
            onClick = { onPick(s) },
            modifier = Modifier.groupItem(i, recents.size, MaterialTheme.colorScheme.surfaceContainer),
        )
    }
}

@Composable
private fun TopCard(top: TopHit, query: String, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val (title, line) = when (top) {
        is TopHit.OfArtist -> top.artist.name to "Artist · ${LibraryRules.count(top.artist.albumCount, "album")} · ${LibraryRules.count(top.artist.songCount, "song")}"
        is TopHit.OfAlbum -> top.album.title to listOf("Album", top.album.artist).filter { it.isNotBlank() }.joinToString(" · ")
        is TopHit.OfSong -> top.song.title to listOf("Song", top.song.artist).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Surface(onClick = onClick, shape = RoundedCornerShape(28.dp), color = cs.primaryContainer, contentColor = cs.onPrimaryContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            when (top) {
                is TopHit.OfArtist -> ArtistPicture(top.artist.artPath, top.artist.name, 76.dp)
                is TopHit.OfAlbum -> CoverArt(top.album.artPath, top.album.key, Modifier.size(76.dp), RoundedCornerShape(20.dp))
                is TopHit.OfSong -> CoverArt(top.song.artPath, top.song.albumKey, Modifier.size(76.dp), RoundedCornerShape(20.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    highlight(title, query, SpanStyle(textDecoration = TextDecoration.Underline)),
                    fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                Text(line, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun lyricLine(snippet: String, query: String): AnnotatedString {
    val inner = highlighted(snippet, query)
    return buildAnnotatedString {
        append("In the lyrics: “")
        append(inner)
        append("”")
    }
}

@Composable
private fun StationRow(st: Station, query: String, modifier: Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val line = listOf(
        st.country,
        st.tags.split(',').firstOrNull { it.isNotBlank() }?.trim()?.replaceFirstChar { it.uppercase() }.orEmpty(),
        listOf(st.codec, if (st.bitrate > 0) "${st.bitrate} kbps" else "").filter { it.isNotBlank() }.joinToString(" "),
    ).filter { it.isNotBlank() }.joinToString(" · ")
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(48.dp).clip(Cookie9).background(Brush.linearGradient(listOf(Color(0xFF9FD0FF), Color(0xFF415F91))))) {
            if (st.favicon.isNotBlank()) CoverArt(st.favicon, st.name, Modifier.fillMaxSize(), Cookie9)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(highlighted(st.name, query), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ---- the search itself ----

private fun like(q: String): String = "%" + q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%"

private suspend fun search(context: Context, q: String, filter: SearchFilter): Results {
    val arg = like(q)
    fun songs(limit: Int): List<Song> {
        val found = Library.songs(
            "title LIKE ? ESCAPE '\\' OR artist LIKE ? ESCAPE '\\' OR album LIKE ? ESCAPE '\\' OR genre LIKE ? ESCAPE '\\' OR album_artist LIKE ? ESCAPE '\\'",
            arrayOf(arg, arg, arg, arg, arg),
        )
        // Title hits first, those starting with the query before the rest.
        return found.sortedWith(
            compareBy<Song>(
                { !it.title.startsWith(q, ignoreCase = true) },
                { !it.title.contains(q, ignoreCase = true) },
            ),
        ).take(limit)
    }
    fun albums(limit: Int): List<Album> =
        Library.albums("album LIKE ? ESCAPE '\\' OR album_artist LIKE ? ESCAPE '\\' OR artist LIKE ? ESCAPE '\\'", arrayOf(arg, arg, arg))
            .sortedBy { !it.title.contains(q, ignoreCase = true) }.take(limit)
    fun artists(limit: Int): List<Artist> =
        Library.artists().filter { it.name.contains(q, ignoreCase = true) }.sortedBy { !it.name.startsWith(q, ignoreCase = true) }.take(limit)

    return when (filter) {
        SearchFilter.ALL -> {
            val ar = artists(6)
            val al = albums(8)
            val so = songs(30)
            val top: TopHit? = ar.firstOrNull { it.name.startsWith(q, ignoreCase = true) }?.let { TopHit.OfArtist(it) }
                ?: al.firstOrNull { it.title.startsWith(q, ignoreCase = true) }?.let { TopHit.OfAlbum(it) }
                ?: so.firstOrNull { it.title.startsWith(q, ignoreCase = true) }?.let { TopHit.OfSong(it) }
                ?: ar.firstOrNull()?.let { TopHit.OfArtist(it) }
            Results(top, so, al, ar.filterNot { top is TopHit.OfArtist && it == top.artist }, emptyList(), LibraryRepo.searchStations(q, 5))
        }
        SearchFilter.SONGS -> Results(null, songs(300), emptyList(), emptyList(), emptyList(), emptyList())
        SearchFilter.ALBUMS -> Results(null, emptyList(), albums(200), emptyList(), emptyList(), emptyList())
        SearchFilter.ARTISTS -> Results(null, emptyList(), emptyList(), artists(200), emptyList(), emptyList())
        SearchFilter.RADIO -> Results(null, emptyList(), emptyList(), emptyList(), emptyList(), LibraryRepo.searchStations(q, 100))
        SearchFilter.LYRICS -> {
            val all = Library.songs()
            val lines = LyricsIndex.linesFor(context, all)
            val hits = all.mapNotNull { s -> lines[s.id]?.let { LibraryRules.lyricSnippet(it, q) }?.let { s to it } }.take(200)
            Results(null, emptyList(), emptyList(), emptyList(), hits, emptyList())
        }
    }
}

/** The last few searches, newest first, kept on this phone only. */
private object RecentSearches {
    private const val PREFS = "library_search"
    private const val KEY = "recent"
    private const val MAX = 8

    fun load(context: Context): List<String> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }

    fun add(context: Context, q: String): List<String> {
        val next = (listOf(q) + load(context).filterNot { it.equals(q, ignoreCase = true) }).take(MAX)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next.joinToString("\n")).apply()
        return next
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
