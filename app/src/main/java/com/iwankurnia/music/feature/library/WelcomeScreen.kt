package com.iwankurnia.music.feature.library

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavController
import com.iwankurnia.music.R
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.NasSource
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.NoteCard
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SwitchRow
import com.iwankurnia.music.core.ui.ThinBar
import com.iwankurnia.music.core.ui.formatCount
import com.iwankurnia.music.feature.sources.shares.NasInclusion
import com.iwankurnia.music.nav.LibraryRoute
import com.iwankurnia.music.nav.WelcomeRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One switch on the "Your music" step. */
private data class SourceItem(val id: String, val name: String, val sub: String, val kind: SourceKind, val sourceId: String)

/**
 * First run (Welcome.dc.html), three steps on one screen: permissions, the sources to read, then
 * the scan with live counters and the two online look-ups.
 */
@Composable
fun WelcomeScreen(nav: NavController) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = step == 1) { step = 0 }

    var audio by remember { mutableStateOf(granted(context, Manifest.permission.READ_MEDIA_AUDIO)) }
    var notes by remember { mutableStateOf(granted(context, Manifest.permission.POST_NOTIFICATIONS)) }
    var audioRefused by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        audio = granted(context, Manifest.permission.READ_MEDIA_AUDIO)
        notes = granted(context, Manifest.permission.POST_NOTIFICATIONS)
    }
    val askAudio = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        audio = ok
        if (!ok) audioRefused = true
    }
    val askNotes = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> notes = ok }

    // "Your music": the volumes and network shares, with switches.
    val sources = remember { mutableStateOf<List<SourceItem>?>(null) }
    val on = remember { mutableStateMapOf<String, Boolean>() }
    LaunchedEffect(step, audio) {
        if (step != 1) return@LaunchedEffect
        val settings = SettingsStore.get(context)
        val list = withContext(Dispatchers.IO) { loadSources(context, audio) }
        list.forEach { s ->
            if (s.id !in on) on[s.id] = when (s.kind) {
                SourceKind.NAS -> NasInclusion.isOn(settings, s.sourceId)
                else -> !LibraryRules.isSourceOff(settings.excludedFolders, s.kind, s.sourceId)
            }
        }
        sources.value = list
    }

    // "Building your library": the scan runs in the app's scope; this only watches it.
    val scan by ScanRegistry.state.collectAsStateWithLifecycle()
    var startedAt by rememberSaveable { mutableLongStateOf(0L) }

    // Step 2's Continue: save the choices, then scan.
    val startScan: () -> Unit = {
        val list = sources.value.orEmpty()
        scope.launch {
            SettingsStore.update(context) { s ->
                val local = list.filter { it.kind != SourceKind.NAS }
                val roots = local.map { LibraryRules.exclusionKey(it.kind, it.sourceId, "") }.toSet()
                val off = local.filter { on[it.id] == false }.map { LibraryRules.exclusionKey(it.kind, it.sourceId, "") }
                // Shares: the ones left on are listed, and each one switched off gets NasInclusion's
                // off marker (an emptied nasLocations alone would read as "all shares on").
                val shares = list.filter { it.kind == SourceKind.NAS }
                val base = s.copy(
                    excludedFolders = (s.excludedFolders - roots) + off,
                    nasLocations = if (shares.isEmpty()) s.nasLocations else shares.filter { on[it.id] != false }.map { it.sourceId }.toSet(),
                )
                shares.fold(base) { acc, share -> NasInclusion.set(acc, share.sourceId, on[share.id] != false) }
            }
            startedAt = System.currentTimeMillis()
            step = 2
            LibraryModule.scanNow(context)
        }
    }
    val localNetwork = com.iwankurnia.music.feature.sources.ui.rememberLocalNetworkAccess(onResult = { startScan() })
    val overview by rememberLive { LibraryRepo.overview() }
    val settings by SettingsStore.flow(context).collectAsStateWithLifecycle(initialValue = AppSettings())
    val finished = startedAt > 0 && !scan.running && scan.finishedAt >= startedAt
    val pct = when {
        finished -> 100
        scan.running && scan.total > 0 -> (scan.done * 100 / scan.total).coerceIn(0, 99)
        else -> 0
    }

    val title = listOf("Music", "Your music", "Building your library")[step]
    val subtitle = when (step) {
        0 -> "Your songs, your NAS and live radio"
        1 -> "Found on this phone and in Files"
        else -> if (finished) "Done · ${LibraryRules.count(overview?.songs ?: 0, "song")} ready" else "Reading tags and artwork · $pct %"
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .padding(start = 12.dp, end = 12.dp, top = 40.dp)
                .navigationBarsPadding()
                .padding(bottom = 170.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AppMark()
            ScreenTitle(title, subtitle)
            when (step) {
                0 -> PermissionsStep(
                    audio = audio, notes = notes, audioRefused = audioRefused && !audio,
                    onAudio = { askAudio.launch(Manifest.permission.READ_MEDIA_AUDIO) },
                    onNotes = { askNotes.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    onSettings = { openAppSettings(context) },
                )
                1 -> SourcesStep(sources.value, on, audio)
                else -> ScanStep(
                    pct = pct, overview = overview ?: LibraryRepo.Overview(), settings = settings, error = if (finished) scan.error else null,
                    onArt = { v -> scope.launch { SettingsStore.update(context) { it.copy(artOnline = v) } } },
                    onLyrics = { v -> scope.launch { SettingsStore.update(context) { it.copy(lyricsOnline = v) } } },
                )
            }
        }

        // Dots and the one big button, over a fade.
        val bg = MaterialTheme.colorScheme.surface
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to bg.copy(alpha = 0f), 0.3f to bg))
                .navigationBarsPadding()
                .padding(top = 30.dp, bottom = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StepDots(step)
            val cs = MaterialTheme.colorScheme
            when (step) {
                0 -> BigPill(
                    "Continue", null, cs.primary, cs.onPrimary, height = 56.dp,
                    onClick = {
                        // Without the permission the first tap asks; after a refusal it moves on (network shares still work).
                        if (!audio && !audioRefused) askAudio.launch(Manifest.permission.READ_MEDIA_AUDIO) else step = 1
                    },
                    enabled = true,
                )
                1 -> BigPill("Continue", null, cs.primary, cs.onPrimary, height = 56.dp, onClick = {
                    // Android 17 asks before an app may reach the home network: ask now, while the
                    // shares are on screen, so the scan can read them (Music carries on either way).
                    val wantsNas = sources.value.orEmpty().any { it.kind == SourceKind.NAS && on[it.id] != false }
                    if (wantsNas && !localNetwork.granted) localNetwork.request() else startScan()
                })
                else -> BigPill(
                    if (finished) "Open library" else "Start listening", null, cs.primary, cs.onPrimary, height = 56.dp,
                    onClick = {
                        scope.launch {
                            SettingsStore.update(context) { it.copy(onboarded = true) }
                            nav.navigate(LibraryRoute) { popUpTo<WelcomeRoute> { inclusive = true } }
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PermissionsStep(audio: Boolean, notes: Boolean, audioRefused: Boolean, onAudio: () -> Unit, onNotes: () -> Unit, onSettings: () -> Unit) {
    Group {
        item { AllowRow("Music and audio", "So Music can find songs on the phone, SD card and USB drive.", audio, onAudio) }
        item { AllowRow("Notifications", "For the player on the lock screen and in the notification shade.", notes, onNotes) }
    }
    if (audioRefused) {
        NoteCard(
            "Without it Music can't see the songs on this phone, SD card or USB drive. Network shares and radio still work. You can allow it in the app's settings at any time.",
            title = "Music and audio is not allowed",
        )
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { PillButton("Open app settings", onSettings, style = PillStyle.CONTAINER) }
    }
    Text(
        "No account and no cloud. Music only goes online for radio, and for lyrics and album art if you turn those on.",
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp),
        fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AllowRow(title: String, sub: String, allowed: Boolean, onAllow: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
            Text(sub, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant)
        }
        Surface(
            onClick = onAllow,
            enabled = !allowed,
            shape = CircleShape,
            color = if (allowed) cs.primaryContainer else cs.primary,
            contentColor = if (allowed) cs.onPrimaryContainer else cs.onPrimary,
            modifier = Modifier.heightIn(min = 40.dp),
        ) {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (allowed) Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                Text(if (allowed) "Allowed" else "Allow", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun SourcesStep(list: List<SourceItem>?, on: MutableMap<String, Boolean>, audio: Boolean) {
    if (list == null) {
        Box(Modifier.fillMaxWidth().heightIn(min = 120.dp))
        return
    }
    Group {
        list.forEach { s ->
            item { SwitchRow(s.name, on[s.id] != false, { on[s.id] = it }, subtitle = s.sub) }
        }
    }
    val hasNas = list.any { it.kind == SourceKind.NAS }
    Text(
        when {
            hasNas -> "Network shares are the ones you saved in the Files app. Add more there at any time."
            else -> "Network shares you saved in the Files app can be added later, in Library › Network shares."
        } + if (!audio) " Songs on this phone show up once Music and audio is allowed." else "",
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp),
        fontSize = 13.sp, lineHeight = 19.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ScanStep(pct: Int, overview: LibraryRepo.Overview, settings: AppSettings, error: String?, onArt: (Boolean) -> Unit, onLyrics: (Boolean) -> Unit) {
    ThinBar(pct / 100f, Modifier.semantics { contentDescription = "Library scan, $pct %" }, height = 10.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(formatCount(overview.songs), "Songs", Modifier.weight(1f))
            Stat(formatCount(overview.albums), "Albums", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Stat(formatCount(overview.artists), "Artists", Modifier.weight(1f))
            Stat(formatCount(overview.lrcFiles), "Synced lyrics files", Modifier.weight(1f))
        }
    }
    if (error != null) NoteCard(error, title = "Some songs could not be read", accent = false)
    val missing = overview.albumsWithoutArt
    Group {
        item {
            SwitchRow(
                "Find missing album art", settings.artOnline, onArt,
                subtitle = (if (missing == 1) "1 album has none" else "${formatCount(missing)} albums have none") + " · from MusicBrainz, no account",
            )
        }
        item { SwitchRow("Look up lyrics", settings.lyricsOnline, onLyrics, subtitle = "For songs without them · from LRCLIB, no account") }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(RoundedCornerShape(22.dp)).background(cs.surfaceContainer).padding(horizontal = 16.dp, vertical = 14.dp).animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(value, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
        Text(label, fontSize = 13.sp, color = cs.onSurfaceVariant)
    }
}

@Composable
private fun StepDots(step: Int) {
    val cs = MaterialTheme.colorScheme
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(3) { i ->
            val active = i == step
            Box(
                Modifier
                    .size(width = if (active) 24.dp else 8.dp, height = 8.dp)
                    .clip(CircleShape)
                    .background(if (active) cs.primary else cs.outline.copy(alpha = 0.5f)),
            )
        }
    }
}

/**
 * The app's mark, drawn from the launcher icon itself: its white background in a circle with the
 * adaptive foreground on top. The foreground is 108 dp with the visible part in the middle 72 dp,
 * so it is laid out at 108 dp and the circle crops it, as a launcher mask would.
 */
@Composable
private fun AppMark() {
    Box(
        Modifier
            .padding(start = 4.dp)
            .size(72.dp)
            .clip(CircleShape)
            .background(Color.White)
            .semantics { contentDescription = "Music icon" },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_launcher_foreground),
            contentDescription = null,
            modifier = Modifier.requiredSize(108.dp),
        )
    }
}

private fun granted(context: Context, permission: String): Boolean =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Volumes with their song counts, then the network shares the sources track offers. */
private suspend fun loadSources(context: Context, audio: Boolean): List<SourceItem> {
    val local = LibraryScanner.volumes(context).map { v ->
        val sub = if (!audio) {
            "Waiting for Music and audio"
        } else {
            val s = LibraryScanner.summary(context, v)
            when {
                s.songs == 0 -> "No songs found yet"
                s.topFolders.isEmpty() -> LibraryRules.count(s.songs, "song")
                else -> s.topFolders.joinToString(", ") + " · " + LibraryRules.count(s.songs, "song")
            }
        }
        SourceItem("${v.kind.name}:${v.sourceId}", v.label, sub, v.kind, v.sourceId)
    }
    val nas: List<NasSource> = runCatching { ScanRegistry.nasSources(context) }.getOrDefault(emptyList())
    return local + nas.map { SourceItem("NAS:${it.id}", it.name, it.detail, SourceKind.NAS, it.id) }
}
