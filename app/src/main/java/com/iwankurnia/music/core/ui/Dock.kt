package com.iwankurnia.music.core.ui

import android.os.SystemClock
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.AlbumsRoute
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.ArtistsRoute
import com.iwankurnia.music.nav.DownloadsRoute
import com.iwankurnia.music.nav.FoldersRoute
import com.iwankurnia.music.nav.LibraryRoute
import com.iwankurnia.music.nav.NetworkRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.PlaylistRoute
import com.iwankurnia.music.nav.PlaylistsRoute
import com.iwankurnia.music.nav.RadioRoute
import com.iwankurnia.music.nav.SearchRoute
import com.iwankurnia.music.nav.SongsRoute
import com.iwankurnia.music.nav.StatsRoute

enum class MainTab(val label: String) { LIBRARY("Library"), PLAYLISTS("Playlists"), RADIO("Radio") }

/** Height a scrolling list leaves free under the dock (mini player + tabs). */
val DockPadding = 190.dp

/** Which tab a page belongs to; [tab] null = the dock shows with no tab lit (Search). */
private data class DockFor(val tab: MainTab?)

/** The pages that show the dock, and the tab each one lights. Every other page has no dock. */
private fun dockFor(entry: NavBackStackEntry): DockFor? {
    val d = entry.destination
    return when {
        d.hasRoute<LibraryRoute>() || d.hasRoute<AlbumsRoute>() || d.hasRoute<AlbumRoute>() ||
            d.hasRoute<ArtistsRoute>() || d.hasRoute<ArtistRoute>() || d.hasRoute<SongsRoute>() ||
            d.hasRoute<FoldersRoute>() || d.hasRoute<NetworkRoute>() || d.hasRoute<DownloadsRoute>() -> DockFor(MainTab.LIBRARY)
        d.hasRoute<PlaylistsRoute>() || d.hasRoute<PlaylistRoute>() || d.hasRoute<StatsRoute>() -> DockFor(MainTab.PLAYLISTS)
        d.hasRoute<RadioRoute>() -> DockFor(MainTab.RADIO)
        d.hasRoute<SearchRoute>() -> DockFor(null)
        else -> null
    }
}

/** Lets a page hide the dock while it shows its own bottom bar (Songs in select mode). */
object DockControl {
    /** The back-stack entry that asked for no dock, if any. */
    var hiddenFor by mutableStateOf<String?>(null)
}

/** Hides the dock while [hidden], for as long as this page is on screen. */
@Composable
fun HideDock(hidden: Boolean) {
    val id = (LocalViewModelStoreOwner.current as? NavBackStackEntry)?.id ?: return
    DisposableEffect(id, hidden) {
        if (hidden) DockControl.hiddenFor = id
        onDispose { if (DockControl.hiddenFor == id) DockControl.hiddenFor = null }
    }
}

/**
 * The one dock of the app, drawn ABOVE the pages (in MainActivity) rather than inside each one,
 * so it stays put while pages fade and grow in and out; a copy per page faded out and back in on
 * every move, which read as a blink. It follows the page on top: sheets and dialogs open over a
 * page, so the dock belongs to the page under them.
 */
@Composable
fun AppDock(nav: NavController, modifier: Modifier = Modifier) {
    val stack by nav.currentBackStack.collectAsState()
    val page = stack.lastOrNull { it.destination.navigatorName != "dialog" }
    val mode = page?.let(::dockFor)
    val hidden = page != null && DockControl.hiddenFor == page.id
    // The last page's tab, so the dock keeps its look while it fades out.
    val last = remember { arrayOfNulls<DockFor>(1) }
    if (mode != null) last[0] = mode
    AnimatedVisibility(
        visible = mode != null && !hidden,
        enter = fadeIn(tween(220, delayMillis = 60)),
        exit = fadeOut(tween(160)),
        modifier = modifier,
    ) {
        MusicDock(nav, (mode ?: last[0])?.tab)
    }
}

/**
 * The dock itself: a fade, the floating mini player (only while something is loaded), and the
 * tab pill in the TRUE centre with the round Search button hanging on the right edge (Iwan's
 * centred-pill rule). Search is the tab pill's height, 64 dp. [current] null = no tab lit.
 */
@Composable
private fun MusicDock(nav: NavController, current: MainTab?) {
    val state by Playback.player.state.collectAsState()
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        BottomScrim(Modifier.align(Alignment.BottomCenter), height = if (state.isIdle) 150.dp else 200.dp)
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.isIdle) MiniPlayer(onOpen = { nav.navigate(NowPlayingRoute) })
            run {
                // The tab pill (52 + 6 + 6) and the Search circle are both 64 dp.
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(SEARCH_SIZE)) {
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

/** The Search circle: the same height as the tab pill. */
private val SEARCH_SIZE = 64.dp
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
/** Marks a tab tap, so the page change it starts is instant (no fade); as Files does. */
object TabSwitch {
    @Volatile private var at = 0L
    fun mark() { at = SystemClock.uptimeMillis() }
    /** True while the transition a tab tap just started is being set up. */
    fun active(): Boolean = SystemClock.uptimeMillis() - at < 500
}

fun goTab(nav: NavController, tab: MainTab) {
    TabSwitch.mark()
    if (tab == MainTab.LIBRARY) {
        // Library is the start page, always at the bottom of the stack: go back down to it,
        // saving the other tab's pages so that tab reopens where it was. Navigating to it with
        // launchSingleTop instead swapped in a new copy of the page that never started, so its
        // counts and lists stayed empty until the app was restarted.
        if (nav.popBackStack<LibraryRoute>(inclusive = false, saveState = true)) return
    }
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
