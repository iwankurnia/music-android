package com.iwankurnia.music.feature.collections.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.WindowManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.model.Playlist
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundCheck
import com.iwankurnia.music.core.ui.groupShape
import com.iwankurnia.music.feature.collections.data.MosaicTile
import com.iwankurnia.music.feature.collections.data.PlaylistStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class SheetRow(val playlist: Playlist, val tiles: List<MosaicTile>, val holds: Boolean)
private data class SheetData(val heading: String, val rows: List<SheetRow>)

private fun loadSheet(ids: List<Long>): SheetData {
    val songs = Library.songsByIds(ids)
    val heading = when {
        songs.size == 1 -> listOf(songs[0].title, songs[0].artist).filter { it.isNotBlank() }.joinToString(" · ")
        else -> songsLabel(songs.size)
    }
    val holding = PlaylistStore.holding(ids)
    return SheetData(heading, PlaylistStore.own().map { SheetRow(it, PlaylistStore.mosaic(it.id), it.id in holding) })
}

/**
 * Add to playlist (AddToPlaylist.dc.html): a real bottom sheet over the page underneath. Ticking a
 * playlist adds the songs at once, unticking takes them out; smart playlists are not listed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(nav: NavController, songIdsArg: String) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val ids = remember(songIdsArg) { songIdsArg.split(',').mapNotNull { it.trim().toLongOrNull() } }
    val data by remember(ids) { Library.live { loadSheet(ids) } }.collectAsStateWithLifecycle(initialValue = null)
    // Which playlists held the songs when the sheet opened: they get "Already has this song".
    var before by remember { mutableStateOf<Set<Long>?>(null) }
    LaunchedEffect(data) { if (before == null) data?.let { d -> before = d.rows.filter { it.holds }.map { it.playlist.id }.toSet() } }
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val close = dropUnlessResumed { nav.popBackStack() }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // The sheet draws its own scrim; the dialog window's dim would double it (as in Files).
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        window?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setDimAmount(0f)
    }

    fun dismiss() { scope.launch { sheet.hide() }.invokeOnCompletion { close() } }
    fun create() {
        val n = name.trim()
        if (n.isEmpty()) return
        naming = false; name = ""
        scope.launch(Dispatchers.IO) {
            val id = PlaylistStore.create(n)
            PlaylistStore.add(context, id, ids)
        }
    }

    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = sheet,
        containerColor = Color.Transparent,
        contentColor = cs.onSurface,
        tonalElevation = 0.dp,
        shape = RectangleShape,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .imePadding()
                .padding(8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(34.dp))
                .background(cs.surfaceContainerLow)
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(cs.outline.copy(alpha = 0.6f)))
            Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Add to playlist", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(data?.heading ?: " ", fontSize = 14.sp, color = cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (naming) {
                val focus = remember { FocusRequester() }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh).padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        if (name.isEmpty()) Text("New playlist name", fontSize = 16.sp, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
                        BasicTextField(
                            name, { name = it }, singleLine = true,
                            textStyle = TextStyle(fontSize = 16.sp, color = cs.onSurface),
                            cursorBrush = SolidColor(cs.primary),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { create() }),
                            modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "New playlist name" },
                        )
                    }
                    PillButton("Create", ::create, style = PillStyle.ACCENT, enabled = name.isNotBlank())
                }
            } else {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .clip(CircleShape)
                        .background(cs.surfaceContainerHigh)
                        .clickable(role = Role.Button) { naming = true }
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Rounded.Add, null)
                    Text("New playlist", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            val d = data
            if (d != null && d.rows.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    d.rows.forEachIndexed { i, r ->
                        val on = r.holds
                        val already = before?.contains(r.playlist.id) == true && on
                        val sub = listOfNotNull(
                            if (already) (if (ids.size == 1) "Already has this song" else "Already has these songs") else null,
                            songsLabel(r.playlist.songCount),
                            if (r.playlist.keepDownloaded) "downloaded" else null,
                        ).joinToString(" · ")
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(groupShape(i, d.rows.size))
                                .background(if (on) cs.primaryContainer else cs.surfaceContainerHigh)
                                .clickable(role = Role.Checkbox, onClickLabel = if (on) "Take out of ${r.playlist.name}" else "Add to ${r.playlist.name}") {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            if (on) PlaylistStore.remove(r.playlist.id, ids) else PlaylistStore.add(context, r.playlist.id, ids)
                                        }
                                    }
                                }
                                .heightIn(min = 66.dp)
                                .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Mosaic(r.tiles, Modifier.size(50.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(r.playlist.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (on) cs.onPrimaryContainer else cs.onSurface)
                                Text(sub, fontSize = 13.sp, color = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            RoundCheck(on)
                        }
                    }
                }
            } else if (d != null) {
                Text(
                    "You have no playlists of your own yet. Start one with New playlist.",
                    fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            Text(
                "Smart playlists fill themselves from their rules, so they aren't listed here.",
                fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
            )
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PillButton("Done", ::dismiss, style = PillStyle.ACCENT, big = true, modifier = Modifier.width(140.dp))
            }
        }
    }
}
