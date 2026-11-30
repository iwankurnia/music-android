package com.iwankurnia.music.feature.player

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToQueue
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.NasUri
import com.iwankurnia.music.core.model.Song
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.formatBytes
import com.iwankurnia.music.core.ui.formatWhen
import com.iwankurnia.music.core.ui.groupShape
import com.iwankurnia.music.nav.AddToPlaylistRoute
import com.iwankurnia.music.nav.AlbumRoute
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.LyricsRoute
import com.iwankurnia.music.nav.NowPlayingRoute
import com.iwankurnia.music.nav.TagEditorRoute
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** What the sheet needs that takes a database or file lookup. */
private data class MenuInfo(
    val song: Song,
    val playlists: List<String>,
    val plays: Int,
    val lastPlayed: Long,
    val where: String,
    /** A content:// uri other apps can read, or the reason there is none. */
    val share: Uri?,
    val shareReason: String,
    val downloaded: Boolean,
)

/** The song's menu: queue it, favourite, share, playlists, go to album or artist, details, hide. */
@Composable
fun SongMenuSheet(nav: NavController, songId: Long) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val player = Playback.player
    val state by player.state.collectAsState()
    val ticks by Library.ticks.collectAsState()
    val info by produceState<MenuInfo?>(null, songId, ticks) { value = Library.io { loadInfo(context, songId) } }
    val fav by remember(songId) { Library.favouriteFlow(songId) }.collectAsState(initial = false)
    var queuedNext by remember { mutableStateOf(false) }
    var queued by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    var confirmHide by remember { mutableStateOf(false) }
    var downloadAsked by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    /** Closes the sheet, then goes on to [route]; album and artist also close Now Playing. */
    fun go(route: Any, leavePlayer: Boolean = false) {
        nav.popBackStack()
        if (leavePlayer) nav.popBackStack<NowPlayingRoute>(inclusive = true)
        nav.navigate(route)
    }

    PlayerSheet(onDismiss = { nav.popBackStack() }, label = info?.song?.title ?: "Song") { close ->
        val i = info
        if (i == null) {
            Box(Modifier.fillMaxWidth().heightIn(min = 120.dp))
            return@PlayerSheet
        }
        val song = i.song
        Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            CoverArt(song.artPath, song.albumKey, Modifier.size(56.dp), shape = RoundedCornerShape(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(song.title, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.subtitle, fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Quick(Icons.Rounded.QueuePlayNext, if (queuedNext) "Plays next" else "Play next", queuedNext, Modifier.weight(1f)) {
                if (!queuedNext) { player.playNext(listOf(song)); queuedNext = true }
            }
            Quick(Icons.Rounded.AddToQueue, if (queued) "In queue" else "Add to queue", queued, Modifier.weight(1f)) {
                if (!queued) { player.addToQueue(listOf(song)); queued = true }
            }
            Quick(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, "Favourite", fav, Modifier.weight(1f)) {
                val on = !fav
                scope.launch { Library.io { Library.setFavourite(song.id, on) } }
            }
            Quick(Icons.Rounded.Share, "Share file", false, Modifier.weight(1f), enabled = i.share != null) {
                val uri = i.share
                if (uri == null) Toast.makeText(context, i.shareReason, Toast.LENGTH_LONG).show()
                else {
                    val send = Intent(Intent.ACTION_SEND)
                        .setType(song.mime.ifBlank { "audio/*" })
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching { context.startActivity(Intent.createChooser(send, "Share ${song.title}")) }
                }
            }
        }

        val isCurrent = state.song?.id == song.id
        val rows = buildList<@Composable () -> Unit> {
            add { MenuRow("Add to playlist", i.playlists.takeIf { it.isNotEmpty() }?.let { "In " + it.take(2).joinToString(", ") + if (it.size > 2) " and ${it.size - 2} more" else "" }) { go(AddToPlaylistRoute(song.id.toString())) } }
            if (song.albumKey.isNotBlank()) add { MenuRow("Go to album", song.album) { go(AlbumRoute(song.albumKey), leavePlayer = true) } }
            if (song.artist.isNotBlank()) add { MenuRow("Go to artist", song.artist) { go(ArtistRoute(song.artist), leavePlayer = true) } }
            if (isCurrent) add { MenuRow("Lyrics", if (song.lrcPath?.endsWith(".lrc", true) == true) "Synced, .lrc" else null) { go(LyricsRoute) } }
            add { MenuRow("Edit tags and art", null) { go(TagEditorRoute(songId = song.id)) } }
            if (song.source == SourceKind.NAS || NasUri.isNas(song.uri)) {
                add {
                    if (i.downloaded) MenuRow("Downloaded for offline", "Remove") { Hooks.removeDownloads(context, listOf(song.id)); close() }
                    else MenuRow("Download for offline", if (downloadAsked) "Queued" else nasName(song)?.let { "On $it" }) {
                        if (!downloadAsked) { Hooks.downloadSongs(context, listOf(song)); downloadAsked = true }
                    }
                }
            }
            add { MenuRow("Song details", if (details) "Hide" else "Show", Modifier.semantics { stateDescription = if (details) "Expanded" else "Collapsed" }) { details = !details } }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            rows.forEachIndexed { k, row -> Box(Modifier.clip(groupShape(k, rows.size)).background(cs.surfaceContainerHigh)) { row() } }
        }

        if (details) Details(i)

        Box(Modifier.clip(RoundedCornerShape(22.dp)).background(cs.surfaceContainerHigh)) {
            MenuRow("Hide from library", null, danger = true) { confirmHide = true }
        }

        if (confirmHide) {
            AlertDialog(
                onDismissRequest = { confirmHide = false },
                title = { Text("Hide “${song.title}”?") },
                text = { Text("The file stays where it is. Music just stops listing it.") },
                confirmButton = {
                    PillButton("Hide", {
                        confirmHide = false
                        // Off the main thread; the sheet closes once it is written.
                        scope.launch {
                            Library.io { Library.setHidden(listOf(song.id), true) }
                            close()
                        }
                    }, style = PillStyle.DANGER)
                },
                dismissButton = { PillButton("Cancel", { confirmHide = false }) },
                shape = RoundedCornerShape(28.dp),
                containerColor = cs.surfaceContainerHigh,
            )
        }
    }
}

@Composable
private fun Quick(icon: ImageVector, label: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(20.dp)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = if (on) cs.primaryContainer else cs.surfaceContainerHigh,
            contentColor = when { on -> cs.onPrimaryContainer; enabled -> cs.onSurface; else -> cs.onSurface.copy(alpha = 0.38f) },
            modifier = Modifier.size(56.dp),
        ) { Box(contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(24.dp)) } }
        Text(
            label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, maxLines = 1,
            color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
        )
    }
}

@Composable
private fun MenuRow(title: String, small: String?, modifier: Modifier = Modifier, danger: Boolean = false, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = if (danger) cs.error else cs.onSurface, modifier = Modifier.weight(1f))
        // The value hugs the right edge and only takes the room it needs (at most 180 dp), so the
        // title keeps the rest instead of half the row.
        if (small != null) Text(small, fontSize = 13.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.widthIn(max = 180.dp))
    }
}

@Composable
private fun Details(i: MenuInfo) {
    val cs = MaterialTheme.colorScheme
    val s = i.song
    val rows = buildList {
        add("Format" to PlayerFormat.detailsFormat(s))
        add("Bit rate" to listOfNotNull(s.bitrate.takeIf { it > 0 }?.let(PlayerFormat::bitrate), s.size.takeIf { it > 0 }?.let(::formatBytes)).joinToString(" · ").ifBlank { "Unknown" })
        add("Where" to i.where)
        add("Loudness" to PlayerFormat.loudness(s))
        add("Plays" to if (i.plays == 0) "Not played yet" else "${i.plays} · last ${lastPlayed(i.lastPlayed)}")
        if (s.addedAt > 0) add("Added" to SimpleDateFormat("d MMMM yyyy", Locale.UK).format(Date(s.addedAt)))
    }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(cs.surfaceContainerHigh).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        rows.forEach { (k, v) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(k, fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.width(92.dp))
                Text(v, fontSize = 13.sp, color = cs.onSurface, style = TextStyle(fontFeatureSettings = "tnum"), modifier = Modifier.weight(1f))
            }
        }
    }
}

/** "today at 21:40", "3 days ago at 08:10", "12 Nov at 19:02". */
private fun lastPlayed(at: Long): String {
    val day = formatWhen(at).replaceFirstChar { it.lowercase() }
    return "$day at " + SimpleDateFormat("HH:mm", Locale.UK).format(Date(at))
}

private fun nasName(song: Song): String? = NasUri.parse(song.uri)?.first?.let { Hooks.nasName(it) } ?: song.sourceId.takeIf { it.isNotBlank() }?.let { Hooks.nasName(it) }

private fun loadInfo(context: Context, songId: Long): MenuInfo? {
    val song = Library.db.rawQuery("SELECT ${Library.SONG_COLUMNS} FROM songs WHERE id = ?", arrayOf(songId.toString()))
        .use { c -> if (c.moveToFirst()) Library.songFrom(c) else null } ?: return null
    val playlists = Library.db.rawQuery(
        "SELECT DISTINCT p.name FROM playlists p JOIN playlist_songs ps ON ps.playlist_id = p.id WHERE ps.song_id = ? AND p.kind = 'OWN' ORDER BY p.name COLLATE NOCASE",
        arrayOf(songId.toString()),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    val (plays, last) = Library.db.rawQuery("SELECT COUNT(*), MAX(played_at) FROM plays WHERE song_id = ? AND skipped = 0", arrayOf(songId.toString()))
        .use { c -> if (c.moveToFirst()) c.getInt(0) to (if (c.isNull(1)) 0L else c.getLong(1)) else 0 to 0L }
    val downloaded = runCatching { Hooks.downloadedFile(songId) }.getOrNull()
    val path = localPath(context, song, downloaded?.absolutePath)
    val where = when {
        NasUri.isNas(song.uri) -> {
            val (loc, p) = NasUri.parse(song.uri) ?: ("" to song.uri)
            (Hooks.nasName(loc) ?: "Network share") + ": " + p
        }
        path != null -> path
        else -> listOf(song.folder, song.fileName).filter { it.isNotBlank() }.joinToString("/")
    }
    val (share, reason) = shareUri(context, song, downloaded?.absolutePath)
    return MenuInfo(song, playlists, plays, last, where, share, reason, downloaded != null)
}

private fun localPath(context: Context, song: Song, downloaded: String?): String? = when {
    downloaded != null && NasUri.isNas(song.uri) -> null
    song.uri.startsWith("file://") -> Uri.parse(song.uri).path
    song.uri.startsWith("content://") -> runCatching {
        context.contentResolver.query(Uri.parse(song.uri), arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()
    else -> null
}

/** A MediaStore uri for the file (no FileProvider needed), or why the file cannot be shared. */
private fun shareUri(context: Context, song: Song, downloaded: String?): Pair<Uri?, String> {
    if (song.uri.startsWith("content://")) return Uri.parse(song.uri) to ""
    val path = when {
        NasUri.isNas(song.uri) -> downloaded ?: return null to "This song is on a network share. Download it for offline to share the file."
        song.uri.startsWith("file://") -> Uri.parse(song.uri).path
        else -> null
    } ?: return null to "This file can’t be shared."
    val uri = runCatching {
        context.contentResolver.query(
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.MediaColumns.DATA} = ?", arrayOf(path), null,
        )?.use { if (it.moveToFirst()) ContentUris.withAppendedId(MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL), it.getLong(0)) else null }
    }.getOrNull()
    return if (uri != null) uri to "" else null to "This copy is private to Music, so other apps can’t open it."
}
