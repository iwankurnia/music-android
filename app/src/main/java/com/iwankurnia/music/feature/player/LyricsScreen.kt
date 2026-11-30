package com.iwankurnia.music.feature.player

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.nav.TagEditorRoute
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Lyrics for the song playing: synced lines follow the song; tap a line to go there. */
@Composable
fun LyricsScreen(nav: NavController) {
    val context = LocalContext.current
    val player = Playback.player
    val state by player.state.collectAsState()
    val song = state.song
    val cs = MaterialTheme.colorScheme
    val large by PlayerHub.lyricsLarge.collectAsState()
    val scope = rememberCoroutineScope()

    var loaded by remember(song?.id) { mutableStateOf<LoadedLyrics?>(null) }
    var loading by remember(song?.id) { mutableStateOf(true) }
    var lookedUp by remember(song?.id) { mutableStateOf(false) }
    var offset by remember(song?.id) { mutableLongStateOf(0L) }
    var menu by remember { mutableStateOf(false) }
    var lookupNote by remember(song?.id) { mutableStateOf<String?>(null) }
    // Coming back from the tag editor (Edit lyrics) reloads.
    val ticks by Library.ticks.collectAsState()

    LaunchedEffect(song?.id, ticks) {
        val s = song ?: return@LaunchedEffect
        loading = loaded == null
        val online = SettingsStore.flow(context).first().lyricsOnline
        offset = Library.io { LyricsRepo.offset(s.id) }
        loaded = LyricsRepo.load(context, s, online)
        loading = false
    }
    LaunchedEffect(state.station, state.isIdle) { if (state.station != null || state.isIdle) nav.popBackStack() }

    val lyrics = loaded?.lyrics
    val lines = lyrics?.lines.orEmpty()
    val synced = lyrics?.synced == true
    // Negative offset = show lines earlier: look further ahead in the song.
    val current = if (synced) Lrc.indexAt(lines, state.positionMs - offset) else -1
    val list = rememberLazyListState()
    LaunchedEffect(current, synced) {
        if (synced && current >= 0) list.animateScrollToItem(current, scrollOffset = -list.layoutInfo.viewportSize.height / 3)
    }

    fun lookUp() {
        val s = song ?: return
        lookedUp = true
        loading = true
        lookupNote = null
        scope.launch {
            val r = LyricsRepo.lookUp(context, s)
            if (r != null) loaded = r else lookupNote = "LRCLIB has no lyrics for this song, or it can’t be reached."
            loading = false
        }
    }

    fun setOffset(v: Long) {
        val s = song ?: return
        offset = v
        scope.launch { Library.io { LyricsRepo.setOffset(s.id, v) } }
    }

    PlayerBackdrop(song?.artPath) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 16.dp, bottom = 24.dp)) {
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassCircle(Icons.AutoMirrored.Rounded.ArrowBack, "Back to Now Playing", { nav.popBackStack() })
                CoverArt(song?.artPath, song?.albumKey ?: "", Modifier.size(44.dp), shape = RoundedCornerShape(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(song?.title ?: "", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song?.artist ?: "", fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box {
                    GlassCircle(Icons.Rounded.MoreVert, "Lyrics options", { menu = true })
                    DropdownMenu(
                        expanded = menu, onDismissRequest = { menu = false },
                        shape = RoundedCornerShape(28.dp), containerColor = cs.surfaceContainerHigh,
                        modifier = Modifier.width(260.dp),
                    ) {
                        Row(Modifier.padding(start = 14.dp, end = 6.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Timing", fontSize = 15.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            MenuChip("−0.5 s", "Show lyrics half a second earlier", enabled = synced) { setOffset(offset - 500) }
                            MenuChip("+0.5 s", "Show lyrics half a second later", enabled = synced) { setOffset(offset + 500) }
                        }
                        Text(Lrc.offsetLabel(offset), fontSize = 12.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp))
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = cs.outlineVariant.copy(alpha = 0.5f))
                        MenuRow("Text size: ${if (large) "large" else "small"}") { PlayerHub.setLyricsLarge(!large) }
                        MenuRow("Look up online (LRCLIB)") { menu = false; lookUp() }
                        MenuRow("Edit lyrics") { menu = false; song?.let { nav.navigate(TagEditorRoute(songId = it.id)) } }
                    }
                }
            }

            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = 18.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            Brush.verticalGradient(0f to Color.Transparent, 0.12f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                when {
                    loading && lyrics == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = cs.primary)
                    }
                    lyrics == null || lyrics.isEmpty -> NoLyrics(
                        note = lookupNote,
                        canLookUp = !lookedUp,
                        onLookUp = ::lookUp,
                        onAdd = { song?.let { nav.navigate(TagEditorRoute(songId = it.id)) } },
                    )
                    else -> {
                        val size = if (large) 28.sp else 21.sp
                        val lh = if (large) 36.sp else 28.sp
                        LazyColumn(
                            state = list,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 80.dp, bottom = 240.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            itemsIndexed(lines) { i, line ->
                                val colour = when {
                                    !synced -> cs.onSurface
                                    i == current -> cs.onSurface
                                    i > current -> cs.onSurfaceVariant.copy(alpha = 0.6f)
                                    else -> cs.onSurface.copy(alpha = 0.38f)
                                }
                                Text(
                                    line.text.ifBlank { if (synced) "♪" else "" },
                                    fontSize = size, lineHeight = lh,
                                    fontWeight = if (synced) FontWeight.ExtraBold else FontWeight.Bold,
                                    letterSpacing = (-0.3).sp,
                                    color = colour,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(if (synced) Modifier.clickable(onClickLabel = "Play from this line") { player.seekTo((line.timeMs + offset).coerceAtLeast(0)) } else Modifier),
                                )
                            }
                        }
                    }
                }
            }

            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                loaded?.let { l ->
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Surface(shape = CircleShape, color = glass(), contentColor = cs.onSurfaceVariant, modifier = Modifier.height(30.dp)) {
                            Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                                Text(l.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(64.dp)) {
                    if (synced) {
                        GlassCircle(Icons.Rounded.KeyboardArrowUp, "Previous line", {
                            val target = lines.getOrNull((current - 1).coerceAtLeast(0)) ?: return@GlassCircle
                            player.seekTo((target.timeMs + offset).coerceAtLeast(0))
                        }, Modifier.align(Alignment.CenterStart))
                    }
                    Surface(
                        onClick = { player.playPause() },
                        shape = RoundedCornerShape(26.dp), color = cs.primary, contentColor = cs.onPrimary,
                        modifier = Modifier.align(Alignment.Center).width(92.dp).height(64.dp).semantics { contentDescription = if (state.isPlaying) "Pause" else "Play" },
                    ) {
                        Box(contentAlignment = Alignment.Center) { Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, null, Modifier.size(32.dp)) }
                    }
                    if (synced) {
                        GlassCircle(Icons.Rounded.KeyboardArrowDown, "Next line", {
                            val target = lines.getOrNull(current + 1) ?: return@GlassCircle
                            player.seekTo((target.timeMs + offset).coerceAtLeast(0))
                        }, Modifier.align(Alignment.CenterEnd))
                    }
                }
            }
        }
    }
}

@Composable
private fun NoLyrics(note: String?, canLookUp: Boolean, onLookUp: () -> Unit, onAdd: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().padding(horizontal = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("No lyrics for this song", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
        Text(
            note ?: "Music looks for an .lrc file beside the song, then lyrics saved in the file’s tags.",
            fontSize = 15.sp, lineHeight = 21.sp, color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(4.dp))
        if (canLookUp) PillButton("Look up online (LRCLIB)", onLookUp, style = PillStyle.ACCENT)
        PillButton("Add lyrics", onAdd)
    }
}

@Composable
private fun MenuChip(text: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape, color = cs.surfaceContainerHighest,
        contentColor = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f),
        modifier = Modifier.height(36.dp).semantics { contentDescription = description },
    ) {
        Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun MenuRow(text: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(48.dp).clip(CircleShape).clickable(onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
