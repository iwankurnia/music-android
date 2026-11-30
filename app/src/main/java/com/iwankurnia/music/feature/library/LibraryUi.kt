package com.iwankurnia.music.feature.library

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.iwankurnia.music.core.data.Library
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iwankurnia.music.core.model.Album
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.ui.Cookie9
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.RoundCheck
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.groupShape

/*
 * Pieces the library screens share. The look follows the canvas boards (the .dc.html files in docs/design):
 * 2 dp between grouped rows, 22 dp outer corners, 24 dp album art corners, every button a pill
 * or a circle.
 */

/** Padding for a scrolling page: 12 dp sides, below the status bar, room for the dock at the bottom. */
@Composable
fun pagePadding(top: Dp = 8.dp, bottom: Dp = DockPadding + 20.dp): PaddingValues {
    val st = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    return PaddingValues(start = 12.dp, end = 12.dp, top = st + top, bottom = nav + bottom)
}

/**
 * A sub-page header: the top row (Back and actions) above the tall title, one block so they drift
 * and fade together (pass the parallax modifier as [modifier]).
 */
@Composable
fun SubPageHeader(
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    topRow: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            topRow()
            ScreenTitle(title, subtitle)
        }
    }
}

/** One row of a grouped list inside a lazy list: its own corners, 2 dp under it unless it is the last. */
fun Modifier.groupItem(index: Int, count: Int, color: Color): Modifier =
    this
        .padding(bottom = if (index < count - 1) 2.dp else 0.dp)
        .clip(groupShape(index, count))
        .background(color)

/** The coloured 42 dp circle at the start of Library's section rows. */
@Composable
fun SectionIcon(icon: ImageVector, size: Dp = 42.dp) {
    val cs = MaterialTheme.colorScheme
    Box(Modifier.size(size).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(22.dp))
    }
}

/** An album in a grid or a row: square art (24 dp corners), title, one line under it. */
@Composable
fun AlbumTile(
    album: Album,
    line: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    corner: Dp = 24.dp,
    title: String = album.title,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(corner)).combinedClickable(onClick = onClick, role = Role.Button),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CoverArt(album.artPath, album.key, Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(corner), contentDescription = null)
        Column(Modifier.padding(horizontal = 4.dp)) {
            Text(title.ifBlank { "Unknown album" }, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (line.isNotEmpty()) Text(line, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** NAS / SD / USB badge on song rows; nothing for the phone. */
@Composable
fun SourceBadge(kind: SourceKind) {
    if (kind == SourceKind.PHONE) return
    val cs = MaterialTheme.colorScheme
    Box(Modifier.clip(RoundedCornerShape(8.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 7.dp, vertical = 3.dp)) {
        Text(kind.short, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.4.sp, color = cs.onSurfaceVariant)
    }
}

/** The ⋮ button at the end of a song row. */
@Composable
fun MoreButton(title: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Surface(onClick = onClick, shape = CircleShape, color = Color.Transparent, contentColor = tint, modifier = Modifier.size(40.dp)) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MoreVert, contentDescription = "More for $title", modifier = Modifier.size(22.dp)) }
    }
}

/**
 * A song row: thumbnail, title, a line under it, a source badge and ⋮. In select mode a round
 * check leads and the row fills with the accent container when picked.
 */
@Composable
fun SongRow(
    song: Song,
    subtitle: AnnotatedString,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    title: AnnotatedString = AnnotatedString(song.title),
    onLongClick: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    selecting: Boolean = false,
    selected: Boolean = false,
    current: Boolean = false,
    showBadge: Boolean = true,
) {
    val cs = MaterialTheme.colorScheme
    val on = selected || current
    val fg = if (on) cs.onPrimaryContainer else cs.onSurface
    val fg2 = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant
    Row(
        modifier
            .fillMaxWidth()
            .background(if (on) cs.primaryContainer else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, role = if (selecting) Role.Checkbox else Role.Button)
            .heightIn(min = 64.dp)
            .padding(start = 8.dp, end = if (onMore != null && !selecting) 6.dp else 14.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (selecting) Box(Modifier.padding(horizontal = 4.dp)) { RoundCheck(selected) }
        CoverArt(song.artPath, song.albumKey.ifEmpty { song.title }, Modifier.size(48.dp), RoundedCornerShape(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotEmpty()) Text(subtitle, fontSize = 13.sp, color = fg2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (!selecting) {
            if (showBadge) SourceBadge(song.source)
            if (onMore != null) MoreButton(song.title, onMore, fg2)
        }
    }
}

/** "Kite Radio · Monsoon Static" with the query highlighted. */
@Composable
fun highlighted(text: String, query: String, bold: Boolean = true): AnnotatedString {
    val accent = MaterialTheme.colorScheme.primary
    return highlight(text, query, SpanStyle(color = accent, fontWeight = if (bold) FontWeight.ExtraBold else null))
}

fun highlight(text: String, query: String, style: SpanStyle): AnnotatedString {
    val ranges = LibraryRules.matchRanges(text, query)
    if (ranges.isEmpty()) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text)
        ranges.forEach { addStyle(style, it.first, it.last + 1) }
    }
}

/** Play and Shuffle, a centred pair of big pills. */
@Composable
fun PlayShufflePills(onPlay: () -> Unit, onShuffle: () -> Unit, modifier: Modifier = Modifier, playLabel: String = "Play", shuffleLabel: String = "Shuffle", height: Dp = 52.dp) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally)) {
        BigPill(playLabel, Icons.Rounded.PlayArrow, cs.primary, cs.onPrimary, onPlay, height)
        BigPill(shuffleLabel, Icons.Rounded.Shuffle, cs.primaryContainer, cs.onPrimaryContainer, onShuffle, height)
    }
}

@Composable
fun BigPill(text: String, icon: ImageVector?, bg: Color, fg: Color, onClick: () -> Unit, height: Dp = 52.dp, enabled: Boolean = true) {
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape,
        color = if (enabled) bg else bg.copy(alpha = 0.5f), contentColor = if (enabled) fg else fg.copy(alpha = 0.5f),
        modifier = Modifier.height(height),
    ) {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(20.dp))
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/**
 * The sort menu of the boards: a rounded sheet with one radio item per key (the picked one
 * filled), and an optional "Reverse order" item under a hairline.
 */
@Composable
fun <T> SortMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onPick: (T) -> Unit,
    reversed: Boolean? = null,
    onReverse: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = cs.surfaceContainerHigh,
        modifier = Modifier.width(236.dp).padding(horizontal = 8.dp),
    ) {
        options.forEach { o ->
            val on = o == selected
            DropdownMenuItem(
                text = { Text(label(o), fontSize = 15.sp, fontWeight = FontWeight.Medium) },
                onClick = { onPick(o); onDismiss() },
                colors = MenuDefaults.itemColors(textColor = if (on) cs.onPrimaryContainer else cs.onSurface),
                modifier = Modifier
                    .padding(vertical = 1.dp)
                    .clip(CircleShape)
                    .background(if (on) cs.primaryContainer else Color.Transparent)
                    .height(48.dp),
            )
        }
        if (onReverse != null && reversed != null) {
            HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = cs.surfaceContainerHighest)
            DropdownMenuItem(
                text = { Text(if (reversed) "Usual order" else "Reverse order", fontSize = 15.sp, fontWeight = FontWeight.Medium) },
                onClick = { onReverse(); onDismiss() },
                colors = MenuDefaults.itemColors(textColor = cs.onSurface),
                modifier = Modifier.clip(CircleShape).height(48.dp),
            )
        }
    }
}

/**
 * The A–Z strip on the right edge of Songs: tap or drag over it to jump to a letter.
 * [letters] are the sections present, in list order.
 */
@Composable
fun LetterIndex(letters: List<String>, current: String?, onPick: (String) -> Unit, modifier: Modifier = Modifier) {
    if (letters.size < 2) return
    val cs = MaterialTheme.colorScheme
    // Long alphabets are thinned out so the strip stays readable; every letter still answers a drag.
    val shown = if (letters.size <= 14) letters else letters.filterIndexed { i, _ -> i % 2 == 0 || i == letters.lastIndex }
    var heightPx by remember { mutableStateOf(1f) }
    fun pick(y: Float) {
        val i = ((y / heightPx) * letters.size).toInt().coerceIn(0, letters.lastIndex)
        onPick(letters[i])
    }
    Column(
        modifier
            .width(22.dp)
            .fillMaxHeight()
            .semantics { contentDescription = "Jump to letter" }
            .pointerInput(letters) {
                heightPx = size.height.toFloat().coerceAtLeast(1f)
                detectTapGestures { pick(it.y) }
            }
            .pointerInput(letters) {
                heightPx = size.height.toFloat().coerceAtLeast(1f)
                detectVerticalDragGestures { change, _ -> pick(change.position.y) }
            },
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        shown.forEach { l ->
            Text(
                l, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = if (l == current) cs.primary else cs.onSurfaceVariant,
            )
        }
    }
}

/** The artist's cookie-shaped picture: art of their most-played album. */
@Composable
fun ArtistPicture(artPath: String?, seed: String, size: Dp, modifier: Modifier = Modifier) {
    CoverArt(artPath, seed, modifier.size(size), Cookie9, contentDescription = null)
}

/** A live query (re-run after every Library.changed()), null until the first result. */
@Composable
fun <T> rememberLive(vararg keys: Any?, query: () -> T): State<T?> {
    val flow = remember(*keys) { Library.live(query) }
    return flow.collectAsStateWithLifecycle(initialValue = null)
}

/** A 40 dp filter chip as on the boards: the picked one in the accent container. */
@Composable
fun FilterChipPill(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
        contentColor = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
        modifier = modifier.height(40.dp),
    ) {
        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}
