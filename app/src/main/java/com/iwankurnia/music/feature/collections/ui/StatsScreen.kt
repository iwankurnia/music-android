package com.iwankurnia.music.feature.collections.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.data.Library
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.DockPadding
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.MainTab
import com.iwankurnia.music.core.ui.MusicDock
import com.iwankurnia.music.core.ui.NoteCard
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.Segmented
import com.iwankurnia.music.core.ui.parallaxTitle
import com.iwankurnia.music.feature.collections.stats.SourceShare
import com.iwankurnia.music.feature.collections.stats.StatsPeriod
import com.iwankurnia.music.feature.collections.stats.StatsPeriods
import com.iwankurnia.music.feature.collections.stats.StatsRepo
import com.iwankurnia.music.feature.collections.stats.StatsSnapshot
import com.iwankurnia.music.nav.ArtistRoute
import com.iwankurnia.music.nav.NowPlayingRoute

/** Listening stats (Stats.dc.html): time, bars per period, top songs, artists and sources. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(nav: NavController) {
    val cs = MaterialTheme.colorScheme
    val back = dropUnlessResumed { nav.popBackStack() }
    var period by rememberSaveable { mutableStateOf(StatsPeriod.MONTH) }
    val snap by remember(period) { Library.live { StatsRepo.snapshot(period) } }.collectAsStateWithLifecycle(initialValue = null)
    val scroll = rememberScrollState()

    Box(Modifier.fillMaxSize().background(cs.surface)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = DockPadding),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val s = snap
            Column(Modifier.fillMaxWidth().parallaxTitle(scroll), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                BackButton(onClick = back)
                val sub = if (s == null) " " else "${StatsPeriods.formatTotal(s.totalMs)} ${s.range.totalSuffix} · counted on this phone only"
                ScreenTitle("Listening", sub)
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Segmented(StatsPeriod.entries.map { it.label }, period.label, { o -> period = StatsPeriod.entries.first { it.label == o } }, Modifier.width(320.dp))
            }
            if (s == null) return@Column
            ChartCard(s)
            if (s.plays == 0 && s.totalMs == 0L) {
                NoteCard("Songs you play on this phone are counted here: time, top songs, artists and sources.", title = "Nothing played yet in this period", accent = false)
                return@Column
            }
            if (s.topSongs.isNotEmpty()) {
                SectionCap("Top songs")
                Group {
                    s.topSongs.forEachIndexed { i, t ->
                        item {
                            ListRow(
                                t.song.title,
                                subtitle = listOf(t.song.artist, playsLabel(t.plays)).filter { it.isNotBlank() }.joinToString(" · "),
                                leading = {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Rank(i + 1)
                                        CoverArt(t.song.artPath, t.song.albumKey.ifEmpty { t.song.album }, Modifier.size(44.dp), shape = RoundedCornerShape(13.dp))
                                    }
                                },
                                onClick = {
                                    Playback.player.playSongs(s.topSongs.map { it.song }, i, sourceLabel = "Top songs")
                                    nav.navigate(NowPlayingRoute)
                                },
                                contentPadding = PaddingValues(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                            )
                        }
                    }
                }
            }
            if (s.topArtists.isNotEmpty()) {
                SectionCap("Top artists")
                Group {
                    s.topArtists.forEachIndexed { i, a ->
                        item {
                            ListRow(
                                a.name,
                                subtitle = "${playsLabel(a.plays)} · ${StatsPeriods.formatTotal(a.ms)}",
                                leading = {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Rank(i + 1)
                                        CoverArt(a.artPath, a.name, Modifier.size(44.dp), shape = CircleShape)
                                    }
                                },
                                onClick = { nav.navigate(ArtistRoute(a.name)) },
                                contentPadding = PaddingValues(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                            )
                        }
                    }
                }
            }
            if (s.sources.isNotEmpty()) {
                SectionCap("Top sources")
                SourcesCard(s.sources)
            }
        }
        MusicDock(nav, MainTab.PLAYLISTS, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Rank(n: Int) {
    Text(
        n.toString(), modifier = Modifier.width(28.dp), textAlign = TextAlign.Center,
        fontSize = 15.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary,
    )
}

/** The bars, drawn: the biggest in the accent colour, the bar still filling up faded. */
@Composable
private fun ChartCard(s: StatsSnapshot) {
    val cs = MaterialTheme.colorScheme
    val r = s.range
    val max = (s.bars.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val maxIndex = s.bars.indices.maxByOrNull { s.bars[it] }?.takeIf { s.bars[it] > 0 }
    val spoken = r.chartTitle + ": " + r.buckets.mapIndexed { i, b ->
        "${b.spoken} ${StatsPeriods.spokenHours(s.bars.getOrElse(i) { 0 })}${if (b.current) " so far" else ""}"
    }.joinToString(", ")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainer).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(r.chartTitle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface, modifier = Modifier.weight(1f))
            Text(r.chartCaption, fontSize = 13.sp, color = cs.onSurfaceVariant)
        }
        val gap = if (r.buckets.size > 8) 6.dp else 14.dp
        val bars = s.bars
        val current = r.buckets.indexOfFirst { it.current }
        val accent = cs.primary
        val container = cs.primaryContainer
        val empty = cs.surfaceContainerHighest
        Canvas(Modifier.fillMaxWidth().height(120.dp).padding(horizontal = 6.dp).semantics { contentDescription = spoken }) {
            val n = bars.size.coerceAtLeast(1)
            val g = gap.toPx()
            val w = (size.width - g * (n - 1)) / n
            val radius = CornerRadius(minOf(10.dp.toPx(), w / 2))
            bars.forEachIndexed { i, v ->
                val h = if (v <= 0) 4.dp.toPx() else (size.height * v / max).coerceAtLeast(6.dp.toPx())
                val color: Color = when {
                    v <= 0 -> empty
                    i == maxIndex -> accent
                    i == current -> container.copy(alpha = 0.6f)
                    else -> container
                }
                drawRoundRect(color, Offset(i * (w + g), size.height - h), Size(w, h), radius)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            r.buckets.forEach { b ->
                Text(b.label, fontSize = 12.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, maxLines = 1, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Where the listening came from: one bar split by share, and the legend under it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourcesCard(sources: List<SourceShare>) {
    val cs = MaterialTheme.colorScheme
    val pcts = StatsPeriods.percentages(sources.map { it.ms })
    val colours = listOf(cs.primary, cs.primaryContainer, cs.onSurfaceVariant, cs.outlineVariant)
    val names = sources.map { sourceName(it.key) }
    val spoken = names.zip(pcts).joinToString(", ") { (n, p) -> "$n $p percent" }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainer).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp)).semantics { contentDescription = spoken },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            pcts.forEachIndexed { i, p ->
                if (p > 0) Box(Modifier.weight(p.toFloat()).fillMaxHeight().background(colours[i % colours.size]))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            names.forEachIndexed { i, n ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(colours[i % colours.size]))
                    Text("$n ${pcts[i]} %", fontSize = 13.sp, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

private fun sourceName(key: String): String = when {
    key.startsWith("NAS:") -> Hooks.nasName(key.removePrefix("NAS:")) ?: "Network share"
    key == "PHONE" -> "Phone"
    key == "SD" -> "SD card"
    key == "USB" -> "USB drive"
    key == "OTHER" -> "Other"
    else -> key
}
