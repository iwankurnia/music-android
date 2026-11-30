package com.iwankurnia.music.feature.collections.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Playlist
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.NoteCard
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.TitleSpace
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.collections.data.MosaicTile
import com.iwankurnia.music.feature.collections.data.PlaylistStore
import com.iwankurnia.music.feature.collections.smart.RuleField
import com.iwankurnia.music.feature.collections.smart.RuleOp
import com.iwankurnia.music.feature.collections.smart.RuleWords
import com.iwankurnia.music.feature.collections.smart.SmartRules
import com.iwankurnia.music.feature.collections.stats.StatsPeriod
import com.iwankurnia.music.feature.collections.stats.StatsPeriods
import com.iwankurnia.music.feature.collections.stats.StatsRepo
import com.iwankurnia.music.feature.collections.stats.StatsSnapshot
import com.iwankurnia.music.nav.PlaylistRoute
import com.iwankurnia.music.nav.SmartPlaylistEditRoute
import com.iwankurnia.music.nav.StatsRoute
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SmartItem(val playlist: Playlist, val rules: SmartRules?, val summary: String)
private data class OwnItem(val playlist: Playlist, val tiles: List<MosaicTile>)
private data class PlaylistsData(val smart: List<SmartItem>, val own: List<OwnItem>, val month: StatsSnapshot)

private fun loadPlaylists(): PlaylistsData {
    val all = PlaylistStore.all()
    val smart = all.filter { it.kind == com.iwankurnia.music.core.model.PlaylistKind.SMART }.sortedBy { it.id }.map { p ->
        val r = SmartRules.fromJson(p.rulesJson)
        SmartItem(p, r, if (r == null) "Rules unreadable" else RuleWords.summary(r, Hooks.nasName))
    }
    val own = all.filter { it.kind == com.iwankurnia.music.core.model.PlaylistKind.OWN }.map { OwnItem(it, PlaylistStore.mosaic(it.id)) }
    return PlaylistsData(smart, own, StatsRepo.snapshot(StatsPeriod.MONTH, top = 1))
}

/** Playlists (Playlists.dc.html): the month's listening, smart playlists, then yours. */
@Composable
fun PlaylistsScreen(nav: NavController) {
    val data by remember { Library.live { loadPlaylists() } }.collectAsStateWithLifecycle(initialValue = null)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var naming by rememberSaveable { mutableStateOf(false) }
    val cs = MaterialTheme.colorScheme

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = DockPadding),
            verticalArrangement = Arrangement.spacedBy(TitleSpace.GAP),
        ) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().parallaxTitle(list, "head")) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        val d = data
                        val sub = if (d == null) " " else listOf(
                            if (d.smart.isNotEmpty()) "${d.smart.size} smart" else null,
                            if (d.own.isEmpty()) "none of yours yet" else "${d.own.size} of yours",
                        ).filterNotNull().joinToString(" · ")
                        ScreenTitle("Playlists", sub, Modifier.weight(1f), gapBelow = TitleSpace.AFTER + TitleSpace.GAP)
                        Box {
                            RoundIconButton(
                                Icons.Rounded.Add, "New playlist", { menu = true },
                                container = cs.primary, content = cs.onPrimary,
                            )
                            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(28.dp), containerColor = cs.surfaceContainerHigh) {
                                MenuRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Playlist", { menu = false; naming = true })
                                MenuRow(Icons.Rounded.AutoAwesome, "Smart playlist from rules", { menu = false; nav.navigate(SmartPlaylistEditRoute()) })
                            }
                        }
                    }
                    Spacer(Modifier.height(TitleSpace.AFTER))
                }
            }
            val d = data ?: return@LazyColumn
            item(key = "month") { MonthCard(d.month) { nav.navigate(StatsRoute) } }

            if (d.smart.isNotEmpty()) {
                item(key = "smartCap") { SectionCap("Smart") }
                item(key = "smart") {
                    Group {
                        d.smart.forEach { s ->
                            item {
                                ListRow(
                                    s.playlist.name,
                                    subtitle = "${s.summary} · ${songsLabel(s.playlist.songCount)}",
                                    leading = { SmartIcon(s.rules) },
                                    onClick = { nav.navigate(PlaylistRoute(s.playlist.id)) },
                                    contentPadding = PaddingValues(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "ownCap") { SectionCap("Yours") }
            if (d.own.isEmpty()) {
                item(key = "ownEmpty") {
                    NoteCard(
                        "Tap + to start one, or use Add to playlist in a song's menu.",
                        title = "No playlists of yours yet", accent = false,
                    )
                }
            } else {
                item(key = "own") {
                    Group {
                        d.own.forEach { o ->
                            item {
                                val p = o.playlist
                                ListRow(
                                    p.name,
                                    subtitle = listOfNotNull(songsLabel(p.songCount), if (p.songCount > 0) lengthLabel(p.durationMs) else null, if (p.keepDownloaded) "downloaded" else null)
                                        .joinToString(" · "),
                                    leading = { Mosaic(o.tiles, Modifier.size(50.dp)) },
                                    onClick = { nav.navigate(PlaylistRoute(p.id)) },
                                    contentPadding = PaddingValues(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
        MusicDock(nav, MainTab.PLAYLISTS, Modifier.align(Alignment.BottomCenter))
    }

    if (naming) {
        NameDialog("New playlist", "", "Create", onDismiss = { naming = false }) { name ->
            naming = false
            scope.launch {
                val id = withContext(Dispatchers.IO) { PlaylistStore.create(name) }
                nav.navigate(PlaylistRoute(id))
            }
        }
    }
}

/** The icon of a smart playlist, from what its first rule is about. */
@Composable
fun SmartIcon(rules: SmartRules?, size: androidx.compose.ui.unit.Dp = 50.dp) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(size).clip(RoundedCornerShape(16.dp)).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(smartIcon(rules), null, tint = cs.onPrimaryContainer, modifier = Modifier.size(24.dp))
    }
}

fun smartIcon(rules: SmartRules?): ImageVector {
    val r = rules?.rules?.firstOrNull() ?: return Icons.Rounded.AutoAwesome
    return when {
        r.field == RuleField.FAVOURITE -> Icons.Rounded.Favorite
        r.field == RuleField.ADDED -> Icons.Rounded.Schedule
        r.field == RuleField.LAST_PLAYED -> Icons.Rounded.History
        r.field == RuleField.PLAY_COUNT && (r.op == RuleOp.EQ && r.value.trim() == "0") -> Icons.Rounded.Block
        r.field == RuleField.PLAY_COUNT -> Icons.Rounded.Star
        else -> Icons.Rounded.AutoAwesome
    }
}

/** "This month": total time, top artist, songs played, and the weeks as small bars (→ Stats). */
@Composable
private fun MonthCard(s: StatsSnapshot, onOpen: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val played = s.plays > 0 || s.totalMs > 0
    val total = if (played) StatsPeriods.formatTotal(s.totalMs) else "Nothing yet"
    val line = if (!played) "Songs you play show up here" else listOfNotNull(
        s.topArtists.firstOrNull()?.let { "Top artist ${it.name}" },
        if (s.plays == 1) "1 song played" else String.format(Locale.UK, "%,d songs played", s.plays),
    ).joinToString(" · ")
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(cs.primaryContainer)
            .clickable(role = Role.Button, onClickLabel = "Open listening stats", onClick = onOpen)
            .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("THIS MONTH", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp, color = cs.onPrimaryContainer)
            Text(total, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = cs.onPrimaryContainer)
            Text(line, fontSize = 13.sp, color = cs.onPrimaryContainer)
        }
        val bars = s.bars
        val max = (bars.maxOrNull() ?: 0L).coerceAtLeast(1L)
        Row(
            Modifier.height(56.dp).semantics { contentDescription = "Weeks of this month" },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEachIndexed { i, v ->
                val last = i == bars.lastIndex
                Box(
                    Modifier
                        .width(8.dp)
                        .fillMaxHeight((v.toFloat() / max).coerceIn(0.08f, 1f))
                        .clip(RoundedCornerShape(4.dp))
                        .background(cs.primary.copy(alpha = if (last) 1f else 0.6f)),
                )
            }
        }
    }
}
