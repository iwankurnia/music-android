package com.iwankurnia.music.feature.player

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import com.iwankurnia.music.core.model.RepeatMode
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.formatDuration
import com.iwankurnia.music.core.ui.groupShape

/** Up next: the songs added to play next (remove, drag to reorder), then the rest of the source. */
@Composable
fun QueueScreen(nav: NavController) {
    val player = Playback.player
    val state by player.state.collectAsState()
    val controller = player as? PlayerController
    val flags by (controller?.flags ?: remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<Int>()) }).collectAsState()
    val keepPlaying by PlayerHub.keepPlaying.collectAsState()
    val cs = MaterialTheme.colorScheme
    val song = state.song

    LaunchedEffect(state.isIdle, state.station) { if (state.station != null) nav.popBackStack() }

    val upcoming = if (state.index >= 0) (state.index + 1 until state.queue.size).toList() else emptyList()
    val added = upcoming.filter { flags.getOrNull(it) == PlayerItems.FLAG_ADDED }
    val auto = upcoming.filter { flags.getOrNull(it) == PlayerItems.FLAG_AUTO }
    val rest = upcoming.filter { it !in added && it !in auto }
    val from = state.sourceLabel.substringAfterLast(" · ").ifBlank { null }

    PlayerBackdrop(song?.artPath) {
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 60.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(key = "head") {
                Column(Modifier.statusBarsPadding().padding(top = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlassCircle(Icons.AutoMirrored.Rounded.ArrowBack, "Back to Now Playing", { nav.popBackStack() })
                        CoverArt(song?.artPath, song?.albumKey ?: "", Modifier.size(44.dp), shape = RoundedCornerShape(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(song?.title ?: "Nothing playing", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (song != null) {
                                Text(
                                    listOf(song.artist, PlayerFormat.progress(state.positionMs, state.durationMs)).filter { it.isNotBlank() }.joinToString(" · "),
                                    fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlassToggle("Shuffle", state.shuffle, { player.setShuffle(!state.shuffle) }, icon = Icons.Rounded.Shuffle)
                            GlassToggle(
                                if (state.repeat == RepeatMode.ONE) "Repeat one" else "Repeat", state.repeat != RepeatMode.OFF,
                                { player.setRepeat(when (state.repeat) { RepeatMode.OFF -> RepeatMode.ALL; RepeatMode.ALL -> RepeatMode.ONE; RepeatMode.ONE -> RepeatMode.OFF }) },
                                icon = if (state.repeat == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            )
                            GlassToggle("Keep playing", keepPlaying, { PlayerHub.setKeepPlaying(!keepPlaying) }, icon = Icons.Rounded.AllInclusive)
                        }
                    }
                }
            }

            if (added.isNotEmpty()) {
                item(key = "nextCap") {
                    Row(Modifier.fillMaxWidth().padding(end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SectionCap("Playing next", Modifier.weight(1f))
                        GlassToggle("Clear", false, { player.clearUpNext() }, height = 36.dp)
                    }
                }
                item(key = "nextList") { PlayingNext(added, state.queue) }
            }

            if (rest.isNotEmpty()) {
                item(key = "restCap") { SectionCap(if (from != null) "Then from $from" else "Then", Modifier.padding(top = 16.dp, bottom = 8.dp)) }
                itemsIndexed(rest, key = { _, qi -> "r$qi" }) { i, qi ->
                    val s = state.queue[qi]
                    QueueRow(s, Modifier.clip(groupShape(i, rest.size)), onClick = { player.skipTo(qi) })
                }
            }

            if (auto.isNotEmpty()) {
                item(key = "autoCap") { SectionCap("Keep playing", Modifier.padding(top = 16.dp, bottom = 8.dp)) }
                itemsIndexed(auto, key = { _, qi -> "a$qi" }) { i, qi ->
                    val s = state.queue[qi]
                    QueueRow(s, Modifier.clip(groupShape(i, auto.size)), onClick = { player.skipTo(qi) }, onRemove = { player.removeFromQueue(qi) })
                }
            }

            if (upcoming.isEmpty()) {
                item(key = "empty") {
                    EmptyState(if (keepPlaying) "Nothing else queued. Keep playing will add songs like this one when it ends." else "Nothing else queued.")
                }
            }

            item(key = "note") {
                Text(
                    "Keep playing adds songs like these from your own library when the queue runs out. Nothing leaves the phone.",
                    fontSize = 13.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 16.dp).navigationBarsPadding(),
                )
            }
        }
    }
}

/** The "Playing next" group: remove, and drag the handle to reorder. */
@Composable
private fun PlayingNext(indices: List<Int>, queue: List<Song>) {
    val player = Playback.player
    val density = LocalDensity.current
    val rowPx = with(density) { 64.dp.toPx() }
    var order by remember(indices) { mutableStateOf(indices) }
    var dragging by remember { mutableStateOf<Int?>(null) }
    var dy by remember { mutableFloatStateOf(0f) }
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        order.forEachIndexed { pos, qi ->
            val s = queue.getOrNull(qi) ?: return@forEachIndexed
            val isDragged = dragging == qi
            QueueRow(
                s,
                Modifier
                    .zIndex(if (isDragged) 1f else 0f)
                    .graphicsLayer { translationY = if (isDragged) dy else 0f; shadowElevation = if (isDragged) 12f else 0f; shape = groupShape(pos, order.size); clip = true },
                onClick = { player.skipTo(qi) },
                onRemove = { player.removeFromQueue(qi) },
                handle = Modifier.pointerInput(qi, indices) {
                    detectDragGestures(
                        onDragStart = { dragging = qi; dy = 0f },
                        onDrag = { change, amount ->
                            change.consume()
                            dy += amount.y
                            val p = order.indexOf(qi)
                            if (dy > rowPx / 2 && p < order.lastIndex) {
                                order = order.toMutableList().apply { add(p + 1, removeAt(p)) }
                                dy -= rowPx
                            } else if (dy < -rowPx / 2 && p > 0) {
                                order = order.toMutableList().apply { add(p - 1, removeAt(p)) }
                                dy += rowPx
                            }
                        },
                        onDragEnd = {
                            val target = indices[order.indexOf(qi)]
                            if (target != qi) player.moveInQueue(qi, target)
                            dragging = null; dy = 0f
                        },
                        onDragCancel = { order = indices; dragging = null; dy = 0f },
                    )
                },
            )
        }
    }
}

@Composable
private fun QueueRow(song: Song, modifier: Modifier = Modifier, onClick: () -> Unit, onRemove: (() -> Unit)? = null, handle: Modifier? = null) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .background(cs.surfaceContainer.copy(alpha = 0.85f))
            .clickable(onClickLabel = "Play ${song.title}", onClick = onClick)
            .heightIn(min = 62.dp)
            .padding(start = 8.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArt(song.artPath, song.albumKey, Modifier.size(46.dp), shape = RoundedCornerShape(13.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(song.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = cs.onSurface)
            Text(
                listOf(song.artist, if (song.durationMs > 0) formatDuration(song.durationMs) else "").filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (onRemove != null) {
            Surface(onClick = onRemove, shape = CircleShape, color = Color.Transparent, contentColor = cs.onSurfaceVariant, modifier = Modifier.size(40.dp)) {
                Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Close, "Remove ${song.title}", Modifier.size(20.dp)) }
            }
        }
        if (handle != null) {
            Box(handle.size(40.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.DragIndicator, "Drag to reorder ${song.title}", tint = cs.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}
