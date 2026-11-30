package com.iwankurnia.music.feature.sources.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionTitle
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.sources.radio.ProbeResult
import com.iwankurnia.music.feature.sources.radio.RadioBrowser
import com.iwankurnia.music.feature.sources.radio.RadioQuery
import com.iwankurnia.music.feature.sources.radio.StationStore
import com.iwankurnia.music.feature.sources.radio.StationText
import com.iwankurnia.music.feature.sources.radio.StreamLinks
import com.iwankurnia.music.nav.NowPlayingRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private sealed interface Browse {
    data object Loading : Browse
    data class Ok(val stations: List<Station>) : Browse
    data class Failed(val message: String) : Browse
}

/** The browse chips and what each asks the directory. */
private val CHIPS = listOf("Near you", "Jazz", "Lo-fi", "News", "Gamelan", "Classical")
private const val SEARCH = "Search"

private fun queryFor(chip: String, search: String): RadioQuery? = when (chip) {
    "Near you" -> RadioQuery.Country(Locale.getDefault().country.ifBlank { "ID" })
    "Jazz" -> RadioQuery.Tag("jazz")
    "Lo-fi" -> RadioQuery.Tag("lofi")
    "News" -> RadioQuery.Tag("news")
    "Gamelan" -> RadioQuery.Tag("gamelan")
    "Classical" -> RadioQuery.Tag("classical")
    SEARCH -> search.trim().takeIf { it.length >= 2 }?.let { RadioQuery.Name(it) }
    else -> null
}

/** Radio (Radio.dc.html, RadioAdd.dc.html): favourites, the directory by chip, and stations added by hand. */
@Composable
fun RadioScreen(nav: NavController, addStation: Boolean) {
    val favs by remember { StationStore.favouritesFlow() }.collectAsState(initial = emptyList())
    val recent by remember { StationStore.recentFlow() }.collectAsState(initial = emptyList())
    var chip by rememberSaveable { mutableStateOf(CHIPS.first()) }
    var searchText by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var retry by remember { mutableIntStateOf(0) }
    var browse by remember { mutableStateOf<Browse>(Browse.Loading) }
    var adding by rememberSaveable { mutableStateOf(addStation) }
    val focus = LocalFocusManager.current

    val query = queryFor(chip, submitted)
    LaunchedEffect(query, retry) {
        if (query == null) {
            browse = Browse.Ok(emptyList())
            return@LaunchedEffect
        }
        browse = Browse.Loading
        browse = withContext(Dispatchers.IO) {
            runCatching { RadioBrowser.search(query) }.fold(
                { Browse.Ok(it) },
                { Browse.Failed("Can't reach the radio directory. Check your connection, then try again.") },
            )
        }
    }

    val favKeys = favs.map { it.uuid.ifBlank { it.url } }.toSet()
    fun isFav(s: Station) = s.uuid.ifBlank { s.url } in favKeys
    fun play(s: Station) {
        StationStore.play(s)
        nav.navigate(NowPlayingRoute)
    }
    fun flip(s: Station) {
        val on = !isFav(s)
        if (!on && s.custom) StationStore.delete(s) else StationStore.setFavourite(s, on)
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
                Row(
                    Modifier.parallaxTitle(list, "head").statusBarsPadding().padding(top = 12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    ScreenTitle("Radio", "Live stations, no account", Modifier.weight(1f))
                    // Level with the title line: past the gap under the block, the subtitle and half the line.
                    RoundIconButton(Icons.Rounded.Add, "Add a station by its stream address", { adding = true }, Modifier.padding(bottom = 52.dp))
                }
            }
            item(key = "favs") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("Favourites")
                    if (favs.isEmpty()) {
                        Text(
                            "Tap the heart on a station to keep it here.",
                            modifier = Modifier.padding(horizontal = 8.dp),
                            fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(favs, key = { it.id }) { s -> FavouriteTile(s, onPlay = { play(s) }) }
                        }
                    }
                }
            }
            val lately = recent.filter { !isFav(it) }.take(3)
            if (lately.isNotEmpty()) {
                item(key = "recent") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionTitle("Recently played")
                        Group { lately.forEach { s -> item { StationRow(s, isFav(s), { play(s) }, { flip(s) }) } } }
                    }
                }
            }
            item(key = "browse") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionTitle("Browse")
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CHIPS + SEARCH) { c -> BrowseChip(c, c == chip) { chip = c } }
                    }
                    if (chip == SEARCH) {
                        SearchField(searchText, { searchText = it }) {
                            submitted = searchText
                            focus.clearFocus()
                        }
                    }
                    when (val b = browse) {
                        Browse.Loading -> EmptyState("Finding stations…")
                        is Browse.Failed -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                            EmptyState(b.message)
                            PillButton("Try again", { retry++ })
                        }
                        is Browse.Ok -> when {
                            b.stations.isNotEmpty() -> Group { b.stations.forEach { s -> item { StationRow(s, isFav(s), { play(s) }, { flip(s) }) } } }
                            chip == SEARCH && submitted.isBlank() -> EmptyState("Type a station's name to look it up.")
                            else -> EmptyState("No stations found.")
                        }
                    }
                }
            }
            item(key = "foot") {
                Text(
                    "Station list from the free radio-browser.info directory. Music sends only what you search for.",
                    modifier = Modifier.padding(horizontal = 8.dp),
                    fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        MusicDock(nav, MainTab.RADIO, Modifier.align(Alignment.BottomCenter))
    }

    if (adding) AddStationSheet(onClose = { adding = false })
}

@Composable
private fun FavouriteTile(s: Station, onPlay: () -> Unit) {
    Column(
        Modifier.width(104.dp).clip(RoundedCornerShape(20.dp)).clickable(onClickLabel = "Play ${s.name}", onClick = onPlay).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        StationArt(s, 88.dp)
        Text(
            s.name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp, textAlign = TextAlign.Center,
            maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun StationRow(s: Station, favourite: Boolean, onPlay: () -> Unit, onFavourite: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(66.dp).padding(start = 8.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Play ${s.name}", onClick = onPlay),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StationArt(s, 50.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(s.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
                Text(StationText.subtitle(s), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurfaceVariant)
            }
        }
        RowAction(
            if (favourite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            if (favourite) "Remove ${s.name} from favourites" else "Favourite ${s.name}",
            onClick = onFavourite,
            content = if (favourite) cs.primary else cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun BrowseChip(label: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (on) cs.primaryContainer else cs.surfaceContainerHigh,
        contentColor = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant,
        modifier = Modifier.height(40.dp).semantics { role = Role.RadioButton; selected = on },
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (label == SEARCH) Icon(Icons.Rounded.Search, null, Modifier.size(18.dp))
            Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onSearch: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(52.dp).clip(CircleShape).background(cs.surfaceContainer).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Search, null, tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text("Station name", color = cs.onSurfaceVariant, fontSize = 16.sp)
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private sealed interface Probe {
    data object Idle : Probe
    data object Testing : Probe
    data class Done(val result: ProbeResult) : Probe
}

/** "Add a station": stream address, name, genre; Test reads .pls/.m3u links and checks the stream sends audio. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddStationSheet(onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var genre by rememberSaveable { mutableStateOf("") }
    var probe by remember { mutableStateOf<Probe>(Probe.Idle) }
    var probedFor by remember { mutableStateOf("") }
    var saveAnyway by remember { mutableStateOf(false) }

    suspend fun test(): ProbeResult {
        probe = Probe.Testing
        val r = withContext(Dispatchers.IO) { StreamLinks.probe(url) }
        probe = Probe.Done(r)
        probedFor = url
        return r
    }

    fun save(streamUrl: String) {
        val title = name.trim().ifBlank { runCatching { java.net.URI(streamUrl).host }.getOrNull().orEmpty().ifBlank { "My station" } }
        scope.launch {
            withContext(Dispatchers.IO) { StationStore.addCustom(title, streamUrl, genre.trim()) }
            sheet.hide()
            onClose()
        }
    }

    val note = when (val p = probe) {
        Probe.Idle -> "MP3, AAC, Ogg and HLS streams play, and .pls or .m3u links are read for you. Saved stations stay on this phone."
        Probe.Testing -> "Testing the stream…"
        is Probe.Done -> when (val r = p.result) {
            is ProbeResult.Plays -> "Plays fine: ${r.summary}. Saved stations stay on this phone."
            is ProbeResult.Fails -> r.message
        }
    }
    val failed = (probe as? Probe.Done)?.result is ProbeResult.Fails

    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = sheet,
        shape = RoundedCornerShape(34.dp),
        containerColor = cs.surfaceContainerLow,
        contentColor = cs.onSurface,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 22.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Add a station", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 6.dp))
            SheetField("Stream address", url, { url = it; saveAnyway = false; if (probe !is Probe.Testing) probe = Probe.Idle }, KeyboardType.Uri)
            SheetField("Name", name, { name = it })
            SheetField("Genre", genre, { genre = it })
            Text(
                note, modifier = Modifier.padding(horizontal = 6.dp), fontSize = 13.sp, lineHeight = 19.sp,
                color = if (failed) cs.error else cs.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
                PillButton("Test", { scope.launch { test() } }, big = true, enabled = url.isNotBlank() && probe !is Probe.Testing)
                PillButton(
                    if (saveAnyway) "Save anyway" else "Save",
                    {
                        scope.launch {
                            if (saveAnyway) {
                                save(url.trim())
                                return@launch
                            }
                            val done = (probe as? Probe.Done)?.result?.takeIf { probedFor == url }
                            when (val r = done ?: test()) {
                                is ProbeResult.Plays -> save(r.url)
                                is ProbeResult.Fails -> saveAnyway = StreamLinks.isHttp(url.trim())
                            }
                        }
                    },
                    style = PillStyle.ACCENT, big = true, enabled = url.isNotBlank() && probe !is Probe.Testing,
                )
            }
        }
    }
}

@Composable
private fun SheetField(label: String, value: String, onChange: (String) -> Unit, type: KeyboardType = KeyboardType.Text) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant)
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = cs.onSurface, fontSize = 16.sp),
            cursorBrush = SolidColor(cs.primary),
            keyboardOptions = KeyboardOptions(keyboardType = type, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
