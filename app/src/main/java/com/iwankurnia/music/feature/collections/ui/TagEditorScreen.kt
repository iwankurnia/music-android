package com.iwankurnia.music.feature.collections.ui

import android.app.Activity
import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.NavDestination.Companion.hasRoute
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.EmptyState
import com.iwankurnia.music.core.ui.NoteCard
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.RoundIconButton
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.groupShape
import com.iwankurnia.music.feature.collections.tags.Field
import com.iwankurnia.music.feature.collections.tags.TagEditorVm
import com.iwankurnia.music.nav.AlbumRoute

/** Edit tags and art (TagEditor.dc.html): album fields for the whole album, song fields for one song. */
@Composable
fun TagEditorScreen(nav: NavController, songId: Long, albumKey: String) {
    val context = LocalContext.current
    val app = context.applicationContext as Application
    val vm: TagEditorVm = viewModel(key = "tags:$songId:$albumKey") { TagEditorVm(app, songId, albumKey) }
    val cs = MaterialTheme.colorScheme
    val cancel = dropUnlessResumed { nav.popBackStack() }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) vm.usePhonePicture(uri) }
    val askWrite = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r -> vm.consentDone(r.resultCode == Activity.RESULT_OK) }
    val consent = vm.consent
    LaunchedEffect(consent) {
        if (consent != null) {
            runCatching { askWrite.launch(IntentSenderRequest.Builder(consent.intentSender).build()) }.onFailure { vm.consentDone(false) }
        }
    }
    // Saved: back to where we came from; an album whose key changed reopens under its new key.
    LaunchedEffect(vm.savedAlbumKey) {
        val key = vm.savedAlbumKey ?: return@LaunchedEffect
        val prev = nav.previousBackStackEntry?.destination
        val cameFromAlbum = prev?.hasRoute<AlbumRoute>() == true
        nav.popBackStack()
        if (cameFromAlbum && vm.isAlbumMode && key.isNotEmpty() && key != albumKey) {
            nav.navigate(AlbumRoute(key)) { popUpTo<AlbumRoute> { inclusive = true } }
        }
    }

    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .background(cs.surface)
            .verticalScroll(scroll)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 60.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.fillMaxWidth()) {
            RoundIconButton(Icons.Rounded.Close, "Cancel", { if (vm.dirty && !vm.saving) confirmLeave = true else cancel() }, Modifier.align(Alignment.CenterStart))
            Text(
                if (vm.isAlbumMode) "Edit album" else "Edit song", fontSize = 18.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.Center), color = cs.onSurface,
            )
            PillButton(
                if (vm.saving) "Saving" else "Save", vm::save, Modifier.align(Alignment.CenterEnd),
                style = PillStyle.ACCENT, enabled = !vm.loading && vm.loadError == null && !vm.saving,
            )
        }
        if (vm.loading) {
            Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        vm.loadError?.let { EmptyState(it); return@Column }
        if (vm.saving && vm.progress.isNotEmpty()) Text(vm.progress, fontSize = 14.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp))
        vm.saveError?.let { NoteCard(it, title = "Some songs were not saved", accent = true) }

        // Art and where it comes from.
        Row(Modifier.padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.Bottom) {
            CoverArt(vm.pickedPreview ?: vm.artPath, vm.artSeed, Modifier.size(150.dp), shape = RoundedCornerShape(26.dp), contentDescription = "Album art")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("From the phone", { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, icon = Icons.Rounded.Image)
                PillButton(
                    if (vm.finding) "Searching…" else "Find online", vm::findOnline, style = PillStyle.CONTAINER, icon = Icons.Rounded.Search,
                    enabled = vm.artOnline && !vm.finding,
                )
            }
        }
        if (!vm.artOnline) {
            Text(
                "Find online is off: turn on Find missing album art in Settings to search MusicBrainz.",
                fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        vm.artNote?.let { Text(it, fontSize = 13.sp, color = cs.error, modifier = Modifier.padding(horizontal = 8.dp)) }
        val covers = vm.covers
        if (!covers.isNullOrEmpty()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainer).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("From MusicBrainz and the Cover Art Archive · pick one", fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item(key = "current") {
                        CoverChoice(vm.artPath, vm.artSeed, "Current art", vm.chosenCover == -1) { vm.chooseCover(-1) }
                    }
                    itemsIndexed(covers, key = { _, c -> c.release.id }) { i, c ->
                        val r = c.release
                        val what = listOf(r.date.take(4), r.country, r.format).filter { it.isNotBlank() }.joinToString(", ")
                        CoverChoice(c.thumbFile.absolutePath, r.id, "Front cover of ${r.title}" + if (what.isNotEmpty()) " ($what)" else "", vm.chosenCover == i) { vm.chooseCover(i) }
                    }
                }
            }
        }

        SectionCap("Album")
        val a = vm
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            FieldBox("Album", a.album, groupShape(0, 4))
            FieldBox("Album artist", a.albumArtist, groupShape(1, 4))
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                FieldBox("Year", a.year, RoundedCornerShape(6.dp), Modifier.weight(1f), number = true)
                FieldBox("Genre", a.genre, RoundedCornerShape(6.dp), Modifier.weight(1f))
            }
            FieldBox("Disc", a.disc, groupShape(3, 4), placeholder = "1 of 1")
        }
        if (vm.albumSongs.size > 1) {
            Text(
                "Album fields go to all ${vm.albumSongs.size} songs of the album.",
                fontSize = 13.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
            )
        }

        vm.song?.let { s ->
            SectionCap(if (s.track > 0) "Song ${s.track} · ${s.title}" else "Song · ${s.title}")
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FieldBox("Title", vm.title, groupShape(0, 4))
                FieldBox("Artist", vm.artist, groupShape(1, 4))
                FieldBox("Track", vm.track, groupShape(2, 4), number = true)
                FieldBox(
                    if (vm.lyricsLoading) "Lyrics · reading the file…" else "Lyrics", vm.lyrics, groupShape(3, 4),
                    singleLine = false, placeholder = if (vm.lyricsLoading) "" else "Plain lines, or timed like [00:12.40] a line",
                )
            }
        }
        val share = vm.shareName()
        Text(
            if (vm.hasNas) "Tags are written into the files. Songs on ${share ?: "your network share"} are saved back to the share, so other players see the change too."
            else "Tags are written into the files. Android may ask once to let Music change them.",
            fontSize = 13.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
        )
    }

    if (confirmLeave) {
        PillDialog("Leave without saving?", { confirmLeave = false }, "Leave", { confirmLeave = false; cancel() }, dismiss = "Keep editing", danger = true) {
            Text("Your changes to the tags and art are not written yet.", fontSize = 15.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }
}

@Composable
private fun FieldBox(
    label: String,
    field: Field,
    shape: Shape,
    modifier: Modifier = Modifier,
    number: Boolean = false,
    singleLine: Boolean = true,
    placeholder: String = "",
) {
    LabelledField(
        label, field.text, { field.text = it }, modifier,
        placeholder = if (field.several) "Several" else placeholder,
        number = number, singleLine = singleLine, minLines = if (singleLine) 1 else 3, shape = shape,
    )
}

@Composable
private fun CoverChoice(path: String?, seed: String, label: String, on: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(96.dp)
            .then(if (on) Modifier.border(3.dp, cs.primary, RoundedCornerShape(20.dp)) else Modifier)
            .padding(5.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = label; selected = on },
    ) {
        CoverArt(path, seed, Modifier.fillMaxSize(), shape = RoundedCornerShape(16.dp))
    }
}
