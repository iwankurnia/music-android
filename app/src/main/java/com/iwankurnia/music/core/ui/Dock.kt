package com.iwankurnia.music.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.nav.LibraryRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.PlaylistsRoute
import com.iwankurnia.music.nav.RadioRoute
import com.iwankurnia.music.nav.SearchRoute

enum class MainTab(val label: String) { LIBRARY("Library"), PLAYLISTS("Playlists"), RADIO("Radio") }

/** Height a scrolling list leaves free under the dock (mini player + tabs). */
val DockPadding = 190.dp

/**
 * The bottom of every main page: a fade, the floating mini player (only while something is
 * loaded), and the tab pill in the TRUE centre with the round Search button hanging on the right
 * edge (Iwan's centred-pill rule). [current] null = no tab highlighted (Search, sub-pages).
 */
@Composable
fun MusicDock(nav: NavController, current: MainTab?, modifier: Modifier = Modifier, showTabs: Boolean = true) {
    val state by Playback.player.state.collectAsState()
    val cs = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth()) {
        BottomScrim(Modifier.align(Alignment.BottomCenter), height = if (state.isIdle) 150.dp else 200.dp)
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.isIdle) MiniPlayer(onOpen = { nav.navigate(NowPlayingRoute) })
            if (showTabs) {
                // Tall enough for the 68 dp Search circle; the tab pill (52 + 6 + 6) is 64 dp.
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(68.dp)) {
                    // The pill stays in the true centre, so it may use the width left after Search
                    // and a gap on BOTH sides. Large text or display sizes shrink the tab padding
                    // first and then the text, so the pill never reaches the Search circle.
                    val fit = fitTabs(MainTab.entries.map { it.label }, maxWidth - (SEARCH_SIZE + SEARCH_GAP) * 2)
                    FloatingPill(Modifier.align(Alignment.Center)) {
                        // The tabs are 52 dp tall, so a touch target is already there; without this
                        // each tab keeps a 48 dp minimum WIDTH and the pill outgrows its room.
                        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
                            MainTab.entries.forEach { tab ->
                                val on = tab == current
                                Surface(
                                    onClick = { if (!on) goTab(nav, tab) },
                                    shape = CircleShape,
                                    color = if (on) cs.primaryContainer else Color.Transparent,
                                    contentColor = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    modifier = Modifier.height(PILL_HEIGHT).semantics { role = Role.Tab; selected = on },
                                ) {
                                    Box(Modifier.padding(horizontal = fit.padding), contentAlignment = Alignment.Center) {
                                        Text(tab.label, style = fit.style, maxLines = 1, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                    Surface(
                        onClick = { nav.navigate(SearchRoute) },
                        shape = CircleShape,
                        color = cs.primary,
                        contentColor = cs.onPrimary,
                        modifier = Modifier.align(Alignment.CenterEnd).size(SEARCH_SIZE).shadow(10.dp, CircleShape, clip = false),
                    ) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Search, contentDescription = "Search", modifier = Modifier.size(26.dp)) }
                    }
                }
            }
        }
    }
}

private val SEARCH_SIZE = 68.dp
/** The least space between the tab pill and the Search circle. */
private val SEARCH_GAP = 8.dp
private val TAB_PADDING = 14.dp
/** Keeps labels off the rounded ends of the selected tab. */
private val TAB_PADDING_MIN = 8.dp
private val TAB_TEXT = 14.sp
/** The smallest label size, as a share of [TAB_TEXT]. */
private const val TAB_TEXT_MIN = 0.25f

/** How the tabs are drawn so the whole pill fits in [maxPill]. */
private class TabFit(val padding: Dp, val style: TextStyle)

/**
 * Measures the labels at the phone's own font and text size and picks the tab padding (14 dp,
 * down to 8 dp) and, only if that is not enough, a smaller text size, so the pill with its 6 dp
 * rim and 2 dp spacing is no wider than [maxPill].
 *
 * The smaller size is found by measuring again at each size tried (a binary search), never by
 * scaling the first measurement: Android 14+ scales large text non-linearly, so a label at a
 * third of the size can be well over a third of the width.
 */
@Composable
private fun fitTabs(labels: List<String>, maxPill: Dp): TabFit {
    val base = LocalTextStyle.current.merge(TextStyle(fontSize = TAB_TEXT, fontWeight = FontWeight.SemiBold))
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, maxPill, base, density) {
        with(density) {
            fun widthAt(style: TextStyle): Dp =
                labels.sumOf { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width }.toDp()
            fun styleAt(share: Float): TextStyle = base.copy(fontSize = TAB_TEXT * share)

            val rim = 6.dp * 2 + 2.dp * (labels.size - 1)
            val slots = labels.size * 2
            val text = widthAt(base)
            val room = maxPill - rim - TAB_PADDING_MIN * slots
            if (text <= room) {
                TabFit(((maxPill - rim - text) / slots).coerceIn(TAB_PADDING_MIN, TAB_PADDING), base)
            } else {
                // The largest share of the size whose measured labels fit; the floor if none does.
                var lo = TAB_TEXT_MIN
                var hi = 1f
                repeat(10) {
                    val mid = (lo + hi) / 2
                    if (widthAt(styleAt(mid)) <= room) lo = mid else hi = mid
                }
                TabFit(TAB_PADDING_MIN, styleAt(lo))
            }
        }
    }
}

/** The floating mini player: art, title, artist · source, play/pause, next, a thin progress line. */
@Composable
fun MiniPlayer(onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by Playback.player.state.collectAsState()
    val cs = MaterialTheme.colorScheme
    val player = Playback.player
    val title = state.song?.title ?: state.station?.name ?: ""
    // Artist · where it plays from: the share's name for a NAS song, otherwise the album.
    val sub = state.song?.let { s ->
        val where = if (s.source == com.iwankurnia.music.core.model.SourceKind.NAS) com.iwankurnia.music.core.data.Hooks.nasName(s.sourceId) ?: s.album else s.album
        listOf(s.artist, where).filter { it.isNotBlank() }.joinToString(" · ")
    }
        ?: state.streamTitle ?: "Radio"
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = cs.surfaceContainerHigh.copy(alpha = 0.97f),
        contentColor = cs.onSurface,
        modifier = modifier.padding(horizontal = 12.dp).fillMaxWidth().height(64.dp).shadow(10.dp, RoundedCornerShape(32.dp), clip = false),
    ) {
        Box {
            Row(
                Modifier.padding(horizontal = 8.dp).fillMaxWidth().height(64.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.weight(1f).clip(RoundedCornerShape(24.dp)).clickable(onClickLabel = "Open Now Playing", onClick = onOpen),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    CoverArt(state.song?.artPath ?: state.station?.favicon?.ifBlank { null }, state.song?.albumKey ?: state.station?.name ?: "", Modifier.size(48.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(sub, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Surface(onClick = { player.playPause() }, shape = CircleShape, color = cs.primary, contentColor = cs.onPrimary, modifier = Modifier.size(PILL_HEIGHT)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play")
                    }
                }
                if (state.song != null) {
                    Surface(onClick = { player.next() }, shape = CircleShape, color = Color.Transparent, contentColor = cs.onSurface, modifier = Modifier.size(PILL_HEIGHT)) {
                        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.SkipNext, "Next song") }
                    }
                }
            }
            if (state.durationMs > 0) {
                val f = (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                Box(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp).fillMaxWidth().height(3.dp).clip(CircleShape).background(cs.onSurface.copy(alpha = 0.12f))) {
                    Box(Modifier.fillMaxWidth(f).height(3.dp).clip(CircleShape).background(cs.primary))
                }
            }
        }
    }
}

/** Tabs share one back stack root (Library); switching keeps each tab's place. */
fun goTab(nav: NavController, tab: MainTab) {
    val route: Any = when (tab) {
        MainTab.LIBRARY -> LibraryRoute
        MainTab.PLAYLISTS -> PlaylistsRoute
        MainTab.RADIO -> RadioRoute()
    }
    nav.navigate(route) {
        popUpTo<LibraryRoute> { saveState = true }
        launchSingleTop = true
        restoreState = tab != MainTab.LIBRARY
    }
}
