package com.iwankurnia.music.feature.collections.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.BuildConfig
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.ScanRegistry
import com.iwankurnia.music.core.data.ScanState
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.data.ThemeMode
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.Segmented
import com.iwankurnia.music.core.ui.SwitchRow
import com.iwankurnia.music.core.ui.ThinBar
import com.iwankurnia.music.core.ui.formatCount
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.sources.shares.NasInclusion
import com.iwankurnia.music.nav.FoldersRoute
import com.iwankurnia.music.nav.NetworkRoute
import com.iwankurnia.music.nav.SoundRoute
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

const val SOURCE_URL = "https://github.com/iwankurnia/music-android"

/** A scan keeps going if Settings closes. */
private val scanScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/** Settings (Settings.dc.html). Every choice writes through SettingsStore at once; there is no Save. */
@Composable
fun SettingsScreen(nav: NavController) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val settings by SettingsStore.flow(context).collectAsStateWithLifecycle(initialValue = null)
    val scan by ScanRegistry.state.collectAsStateWithLifecycle()
    val back = dropUnlessResumed { nav.popBackStack() }
    fun update(change: (AppSettings) -> AppSettings) { scope.launch { SettingsStore.update(context, change) } }
    val chevron: @Composable () -> Unit = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    val marketing = BuildConfig.VERSION_NAME.split('.').take(2).joinToString(".")

    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(scroll)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 60.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.fillMaxWidth().parallaxTitle(scroll), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            BackButton(onClick = back)
            ScreenTitle("Settings", "Music $marketing", gapBelow = 12.dp)
        }
        val s = settings ?: return@Column

        Heading("Library")
        Group {
            item {
                val left = s.excludedFolders.size
                ListRow(
                    "Folders in the library",
                    subtitle = "Music on the phone, SD card and USB" + when (left) { 0 -> ""; 1 -> " · 1 folder left out"; else -> " · $left folders left out" },
                    trailing = chevron, onClick = { nav.navigate(FoldersRoute()) },
                    contentPadding = ROW_PADDING,
                )
            }
            item {
                // Listed shares that are still on (a share switched off keeps its id but gains a marker).
                val names = s.nasLocations.filter { NasInclusion.isOn(s, it) }.map { Hooks.nasName(it) ?: "a share" }
                ListRow(
                    "Network shares",
                    subtitle = "From Files · " + when (names.size) {
                        0 -> "none in the library yet"
                        1 -> "${names[0]} in the library"
                        else -> "${names.size} shares in the library"
                    },
                    trailing = chevron, onClick = { nav.navigate(NetworkRoute) },
                    contentPadding = ROW_PADDING,
                )
            }
            item { SwitchRow("Skip short files", s.skipShortFiles, { on -> update { it.copy(skipShortFiles = on) } }, subtitle = "Leave out anything under 30 seconds") }
            item {
                ListRow(
                    "Scan again",
                    subtitle = scanLine(scan, s.lastScanAt),
                    trailing = if (scan.running) null else chevron,
                    onClick = { if (!scan.running) scanScope.launch { runCatching { ScanRegistry.fullScan(app) } } },
                    contentPadding = ROW_PADDING,
                )
            }
            if (scan.running && scan.total > 0) {
                item { ThinBar(scan.done.toFloat() / scan.total, Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) }
            }
        }

        Heading("Playback")
        Group {
            item {
                ListRow(
                    "Sound", subtitle = "Equaliser, crossfade, gapless, ReplayGain",
                    trailing = chevron, onClick = { nav.navigate(SoundRoute) }, contentPadding = ROW_PADDING,
                )
            }
            item { SwitchRow("Resume on headphones", s.resumeOnHeadphones, { on -> update { it.copy(resumeOnHeadphones = on) } }, subtitle = "Carry on when Bluetooth or a cable connects") }
            item { SwitchRow("Android Auto", s.androidAuto, { on -> update { it.copy(androidAuto = on) } }, subtitle = "Show the library, playlists and radio in the car") }
        }

        Heading("Online, without an account")
        Group {
            item { SwitchRow("Look up lyrics", s.lyricsOnline, { on -> update { it.copy(lyricsOnline = on) } }, subtitle = "From LRCLIB when a song has none · sends title, artist and length") }
            item { SwitchRow("Find missing album art", s.artOnline, { on -> update { it.copy(artOnline = on) } }, subtitle = "From MusicBrainz and the Cover Art Archive · sends album and artist") }
            item { ListRow("Radio directory", subtitle = "radio-browser.info · only your searches are sent", contentPadding = ROW_PADDING) }
        }

        Heading("Look")
        Group {
            item {
                Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Colours", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text("Follow the wallpaper; pick light or dark, or let the phone decide", fontSize = 13.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Segmented(
                        listOf("System", "Light", "Dark"),
                        when (s.theme) { ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark" },
                        { o -> update { it.copy(theme = when (o) { "Light" -> ThemeMode.LIGHT; "Dark" -> ThemeMode.DARK; else -> ThemeMode.SYSTEM }) } },
                        Modifier.fillMaxWidth(),
                    )
                }
            }
            item {
                var local by remember(s.widgetOpacity) { mutableFloatStateOf(s.widgetOpacity.toFloat()) }
                Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 14.dp, top = 12.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("Widget", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text("Background ${local.toInt()} %", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Slider(
                        value = local,
                        onValueChange = { local = it },
                        onValueChangeFinished = { val v = local.toInt(); update { it.copy(widgetOpacity = v) } },
                        valueRange = 0f..100f,
                        steps = 9,
                        colors = SliderDefaults.colors(activeTrackColor = MaterialTheme.colorScheme.primary, thumbColor = MaterialTheme.colorScheme.primary),
                        modifier = Modifier.semantics { stateDescription = "${local.toInt()} percent" },
                    )
                }
            }
        }

        Heading("About")
        Group {
            item { ListRow("Version", subtitle = "Music ${BuildConfig.VERSION_NAME} · no accounts, no tracking", contentPadding = ROW_PADDING) }
            item {
                ListRow(
                    "Source code", subtitle = SOURCE_URL.removePrefix("https://"),
                    trailing = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                    onClick = {
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE_URL)))
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "No browser on this phone", Toast.LENGTH_SHORT).show()
                        }
                    },
                    contentPadding = ROW_PADDING,
                )
            }
        }
    }
}

private val ROW_PADDING = androidx.compose.foundation.layout.PaddingValues(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp)

@Composable
private fun Heading(text: String) = SectionCap(text, Modifier.padding(top = 8.dp).semantics { heading() })

/** "Scanning This phone · 120 of 400", or when the last scan was. */
fun scanLine(scan: ScanState, lastScanAt: Long, now: Long = System.currentTimeMillis()): String {
    if (scan.running) {
        val where = scan.stage.ifBlank { "the library" }
        return if (scan.total > 0) "Scanning $where · ${formatCount(scan.done)} of ${formatCount(scan.total)}"
        else "Scanning $where · ${formatCount(scan.found)} found"
    }
    if (scan.error != null) return "The last scan stopped: ${scan.error}"
    val last = maxOf(lastScanAt, scan.finishedAt)
    return "Look for new songs on the phone and your shares" + if (last > 0) " · last scan ${ago(now - last)}" else ""
}

/** "just now", "10 min ago", "3 h ago", "2 days ago". */
fun ago(ms: Long): String {
    val min = TimeUnit.MILLISECONDS.toMinutes(ms.coerceAtLeast(0))
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 60 * 24 -> "${min / 60} h ago"
        min < 60 * 48 -> "yesterday"
        else -> "${min / (60 * 24)} days ago"
    }
}
