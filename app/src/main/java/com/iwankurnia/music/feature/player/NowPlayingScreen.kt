package com.iwankurnia.music.feature.player

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.RepeatMode
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.Cookie9
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.formatDuration
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.CastRoute
import com.iwankurnia.music.nav.LyricsRoute
import com.iwankurnia.music.nav.QueueRoute
import com.iwankurnia.music.nav.RadioRoute
import com.iwankurnia.music.nav.SleepRoute
import com.iwankurnia.music.nav.SongMenuRoute
import com.iwankurnia.music.nav.SoundRoute
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val tnum = TextStyle(fontFeatureSettings = "tnum")

/** Now Playing (song and radio), full screen without the dock; swipe down or the chevron closes it. */
@Composable
fun NowPlayingScreen(nav: NavController) {
    val player = Playback.player
    val state by player.state.collectAsState()
    val song = state.song
    val station = state.station
    val cs = MaterialTheme.colorScheme

    // Nothing loaded any more (queue cleared elsewhere): nothing to show. On a cold start (widget,
    // notification, a file opened from another app) the controller connects and the saved queue
    // comes back first, so wait for the connection and then give it a generous grace.
    LaunchedEffect(state.isIdle) {
        if (!state.isIdle) return@LaunchedEffect
        (Playback.player as? PlayerController)?.let { pc -> withTimeoutOrNull(10_000) { pc.connected.first { it } } }
        delay(3_000)
        if (Playback.player.state.value.isIdle) nav.popBackStack()
    }

    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val drag = remember { Animatable(0f) }
    val closeAt = with(density) { 140.dp.toPx() }
    val dragState = rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } }

    PlayerBackdrop(song?.artPath) {
        Column(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(0, drag.value.roundToInt()) }
                .draggable(
                    dragState, Orientation.Vertical,
                    onDragStopped = { v ->
                        if (drag.value > closeAt || v > 2500f) nav.popBackStack() else drag.animateTo(0f)
                    },
                )
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = 16.dp, bottom = 24.dp),
        ) {
            TopRow(nav, state.sourceLabel, station != null, song?.albumKey, song?.id, station)
            // Art takes the room that is left, square, as big as the width allows.
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 32.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
                val side = minOf(maxWidth, maxHeight)
                if (station != null) {
                    Box(Modifier.size(side * 0.92f)) {
                        Box(Modifier.fillMaxSize().clip(Cookie9).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Radio, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(side * 0.3f))
                            if (station.favicon.isNotBlank()) CoverArt(station.favicon, station.name, Modifier.fillMaxSize(), shape = Cookie9, contentDescription = "Station logo: ${station.name}")
                        }
                        Surface(
                            shape = CircleShape, color = Color(0xFFBA1A1A), contentColor = Color.White,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp).height(30.dp),
                        ) {
                            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Color.White))
                                Text("LIVE", fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                            }
                        }
                    }
                } else {
                    Box(Modifier.size(side).shadow(24.dp, RoundedCornerShape(32.dp), clip = false)) {
                        CoverArt(song?.artPath, song?.albumKey ?: song?.album ?: "", Modifier.fillMaxSize(), shape = RoundedCornerShape(32.dp), contentDescription = song?.let { "Album art: ${it.album.ifBlank { it.title }}" })
                    }
                }
            }
            TitleRow(state.song?.title ?: station?.name ?: "", subtitle(state), song?.id, station?.id)
            if (state.error != null) {
                Text(
                    state.error!!, color = cs.error, fontSize = 14.sp, lineHeight = 19.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
            if (station != null) LiveBar(station, state.isBuffering) else SeekBar(state.positionMs, state.durationMs, song?.let(PlayerFormat::badge) ?: "", state.isBuffering)
            Spacer(Modifier.height(12.dp))
            Transport(state.isPlaying, station != null, state.shuffle, state.repeat)
            Spacer(Modifier.height(20.dp))
            Tools(nav, sleepOn = state.sleepAt != null || state.sleepEndOfTrack, radio = station != null)
        }
    }
}

private fun subtitle(s: com.iwankurnia.music.core.player.PlayerState): String = when {
    s.station != null -> s.streamTitle?.let { "Now: $it" } ?: s.station.country.ifBlank { "Live radio" }
    else -> s.song?.artist?.ifBlank { s.song.albumArtist }.orEmpty()
}

@Composable
private fun TopRow(nav: NavController, sourceLabel: String, radio: Boolean, albumKey: String?, songId: Long?, station: com.iwankurnia.music.core.model.Station?) {
    val cs = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(52.dp)) {
        GlassCircle(Icons.Rounded.ExpandMore, "Close Now Playing", { nav.popBackStack() }, Modifier.align(Alignment.CenterStart))
        val label = sourceLabel.ifBlank { if (radio) "Radio" else "Library" }
        Surface(
            onClick = {
                when {
                    radio -> nav.navigate(RadioRoute())
                    !albumKey.isNullOrBlank() -> nav.navigate(AlbumRoute(albumKey))
                }
            },
            shape = CircleShape, color = glass(), contentColor = cs.onSurface,
            modifier = Modifier.align(Alignment.Center).height(52.dp).padding(horizontal = 56.dp).semantics { contentDescription = "Playing from $label" },
        ) {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (radio) Icons.Rounded.Radio else Icons.Rounded.Album, null, Modifier.size(16.dp))
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.align(Alignment.CenterEnd)) {
            GlassCircle(Icons.Rounded.MoreVert, if (radio) "More for this station" else "More for this song", {
                if (songId != null) nav.navigate(SongMenuRoute(songId)) else menu = true
            })
            if (station != null) {
                DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(28.dp), containerColor = cs.surfaceContainerHigh) {
                    if (station.homepage.startsWith("http")) {
                        DropdownMenuItem(text = { Text("Station website") }, onClick = {
                            menu = false
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(station.homepage))) }
                        })
                    }
                    DropdownMenuItem(text = { Text("Go to Radio") }, onClick = { menu = false; nav.navigate(RadioRoute()) })
                }
            }
        }
    }
}

@Composable
private fun TitleRow(title: String, subtitle: String, songId: Long?, stationId: Long?) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val fav by remember(songId, stationId) {
        when {
            songId != null -> Library.favouriteFlow(songId)
            stationId != null -> Library.live { Stations.isFavourite(stationId) }
            else -> kotlinx.coroutines.flow.flowOf(false)
        }
    }.collectAsState(initial = false)
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 28.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface, style = MaterialTheme.typography.headlineSmall)
            Text(subtitle, fontSize = 17.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // A file opened from another app (id <= 0) isn't in the library and can't be a favourite.
        if ((songId != null && songId > 0) || (songId == null && stationId != null && stationId > 0)) {
            Surface(
                onClick = {
                    val on = !fav
                    scope.launch {
                        Library.io { if (songId != null) Library.setFavourite(songId, on) else if (stationId != null) Stations.setFavourite(stationId, on) }
                    }
                },
                shape = CircleShape,
                color = if (fav) cs.primaryContainer else glass(),
                contentColor = if (fav) cs.onPrimaryContainer else cs.onSurfaceVariant,
                modifier = Modifier.size(52.dp).semantics { stateDescription = if (fav) "In favourites" else "Not in favourites" },
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favourite", Modifier.size(22.dp)) }
            }
        }
    }
}

@Composable
private fun SeekBar(positionMs: Long, durationMs: Long, badge: String, buffering: Boolean) {
    val cs = MaterialTheme.colorScheme
    var dragging by remember { mutableStateOf<Float?>(null) }
    // Keep the thumb where it was let go until the player reports the new position.
    var settledAt by remember { mutableLongStateOf(-1L) }
    val shownMs = dragging?.let { (it * durationMs).toLong() } ?: if (settledAt >= 0) settledAt else positionMs
    LaunchedEffect(positionMs) { if (settledAt >= 0 && kotlin.math.abs(positionMs - settledAt) < 1500) settledAt = -1 }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Slider(
            value = if (durationMs > 0) (shownMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f,
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                dragging?.let { f -> val ms = (f * durationMs).toLong(); settledAt = ms; Playback.player.seekTo(ms) }
                dragging = null
            },
            enabled = durationMs > 0,
            colors = SliderDefaults.colors(thumbColor = cs.primary, activeTrackColor = cs.primary, inactiveTrackColor = cs.onSurface.copy(alpha = 0.18f)),
            modifier = Modifier.fillMaxWidth().height(28.dp).semantics { contentDescription = "Position" },
        )
        Box(Modifier.fillMaxWidth()) {
            Text(formatDuration(shownMs), fontSize = 12.sp, color = cs.onSurfaceVariant, style = tnum, modifier = Modifier.align(Alignment.CenterStart))
            if (buffering) {
                CircularProgressIndicator(Modifier.align(Alignment.Center).size(18.dp), strokeWidth = 2.dp, color = cs.onSurfaceVariant)
            } else if (badge.isNotBlank()) {
                Badge(badge, Modifier.align(Alignment.Center))
            }
            Text("-" + formatDuration((durationMs - shownMs).coerceAtLeast(0)), fontSize = 12.sp, color = cs.onSurfaceVariant, style = tnum, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun Badge(text: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = glass(), contentColor = cs.onSurfaceVariant, modifier = modifier.height(24.dp)) {
        Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.3.sp, maxLines = 1)
        }
    }
}

@Composable
private fun LiveBar(station: com.iwankurnia.music.core.model.Station, buffering: Boolean) {
    val cs = MaterialTheme.colorScheme
    val since = (Playback.player as? PlayerController)?.stationStartedAt ?: 0L
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(cs.primary.copy(alpha = 0.9f)))
        Box(Modifier.fillMaxWidth()) {
            Text(if (since > 0) PlayerFormat.liveFor(now - since) else "Live", fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.align(Alignment.CenterStart))
            if (buffering) CircularProgressIndicator(Modifier.align(Alignment.Center).size(18.dp), strokeWidth = 2.dp, color = cs.onSurfaceVariant)
            else Badge(PlayerFormat.stationBadge(station), Modifier.align(Alignment.Center))
            Text(station.country, fontSize = 12.sp, color = cs.onSurfaceVariant, maxLines = 1, modifier = Modifier.align(Alignment.CenterEnd))
        }
    }
}

@Composable
private fun Transport(playing: Boolean, radio: Boolean, shuffle: Boolean, repeat: RepeatMode) {
    val cs = MaterialTheme.colorScheme
    val player = Playback.player
    val radius by animateDpAsState(if (playing) 28.dp else 40.dp, label = "play shape")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(80.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (radio) Spacer(Modifier.width(44.dp)) else ToggleCircle(Icons.Rounded.Shuffle, "Shuffle", shuffle) { player.setShuffle(!shuffle) }
        GlassCircle(Icons.Rounded.SkipPrevious, if (radio) "Previous station" else "Previous song", { player.previous() }, size = 64.dp, iconSize = 30.dp)
        Surface(
            onClick = { player.playPause() },
            shape = RoundedCornerShape(radius),
            color = cs.primary, contentColor = cs.onPrimary,
            modifier = Modifier.width(108.dp).height(80.dp).semantics { contentDescription = if (playing) "Pause" else "Play" },
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(38.dp)) }
        }
        GlassCircle(Icons.Rounded.SkipNext, if (radio) "Next station" else "Next song", { player.next() }, size = 64.dp, iconSize = 30.dp)
        if (radio) Spacer(Modifier.width(44.dp)) else {
            val label = when (repeat) { RepeatMode.OFF -> "Repeat off"; RepeatMode.ALL -> "Repeat all"; RepeatMode.ONE -> "Repeat one" }
            ToggleCircle(if (repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat, label, repeat != RepeatMode.OFF) {
                player.setRepeat(when (repeat) { RepeatMode.OFF -> RepeatMode.ALL; RepeatMode.ALL -> RepeatMode.ONE; RepeatMode.ONE -> RepeatMode.OFF })
            }
        }
    }
}

@Composable
private fun ToggleCircle(icon: ImageVector, label: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = CircleShape,
        color = if (on) cs.primaryContainer else Color.Transparent,
        contentColor = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant,
        modifier = Modifier.size(52.dp).semantics { contentDescription = label; stateDescription = if (on) "On" else "Off" },
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(22.dp)) }
    }
}

@Composable
private fun Tools(nav: NavController, sleepOn: Boolean, radio: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(shape = CircleShape, color = glass(), contentColor = cs.onSurface) {
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ToolButton(Icons.Rounded.Lyrics, "Lyrics", enabled = !radio) { nav.navigate(LyricsRoute) }
                ToolButton(Icons.AutoMirrored.Rounded.QueueMusic, "Up next", enabled = !radio) { nav.navigate(QueueRoute) }
                ToolButton(Icons.Rounded.Cast, "Play on a speaker or TV") { nav.navigate(CastRoute) }
                ToolButton(Icons.Rounded.Bedtime, if (sleepOn) "Sleep timer, on" else "Sleep timer", on = sleepOn) { nav.navigate(SleepRoute) }
                ToolButton(Icons.Rounded.Tune, "Sound and equaliser") { nav.navigate(SoundRoute) }
            }
        }
    }
}

@Composable
private fun ToolButton(icon: ImageVector, label: String, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape,
        color = if (on) cs.primaryContainer else Color.Transparent,
        contentColor = when { on -> cs.onPrimaryContainer; enabled -> cs.onSurface; else -> cs.onSurface.copy(alpha = 0.35f) },
        modifier = Modifier.size(52.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(22.dp)) }
    }
}
