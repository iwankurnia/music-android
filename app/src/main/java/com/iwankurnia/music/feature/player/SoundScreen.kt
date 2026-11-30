package com.iwankurnia.music.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.AppSettings
import com.iwankurnia.music.core.data.ReplayGainMode
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.ui.BackButton
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ScreenTitle
import com.iwankurnia.music.core.ui.SectionCap
import com.iwankurnia.music.core.ui.SwitchRow
import com.iwankurnia.music.core.ui.parallaxTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlin.math.roundToInt

private val tnum = TextStyle(fontFeatureSettings = "tnum")

/** Sound: the equaliser and its presets, bass boost, crossfade, gapless, ReplayGain and speed. */
@Composable
fun SoundScreen(nav: NavController) {
    val context = LocalContext.current
    val stored by SettingsStore.flow(context).collectAsState(initial = null)
    val output by PlayerHub.outputName.collectAsState()
    var local by remember { mutableStateOf<AppSettings?>(null) }
    LaunchedEffect(stored) { if (local == null) local = stored }
    // Writes go out at most every 60 ms while a slider moves; the player applies each as it lands.
    val pending = remember { MutableStateFlow<AppSettings?>(null) }
    LaunchedEffect(Unit) {
        pending.filterNotNull().conflate().collect { v ->
            SettingsStore.update(context) {
                it.copy(
                    eqEnabled = v.eqEnabled, eqPreset = v.eqPreset, eqBands = v.eqBands, bassBoost = v.bassBoost,
                    crossfadeSeconds = v.crossfadeSeconds, gapless = v.gapless, replayGain = v.replayGain, speed = v.speed,
                )
            }
            delay(60)
        }
    }
    val s = local ?: run { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)); return }
    fun update(change: (AppSettings) -> AppSettings) {
        val n = change(s)
        local = n
        pending.value = n
    }

    val cs = MaterialTheme.colorScheme
    val bands = SoundMath.parseBands(s.eqBands)
    val scroll = rememberScrollState()
    Column(
        Modifier
            .fillMaxSize()
            .background(cs.surface)
            .verticalScroll(scroll)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 60.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.parallaxTitle(scroll)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BackButton(onClick = { nav.popBackStack() })
                Box(Modifier.weight(1f))
                Switch(
                    checked = s.eqEnabled, onCheckedChange = { on -> update { it.copy(eqEnabled = on) } },
                    modifier = Modifier.semantics { contentDescription = "Equaliser" },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = cs.onPrimary, checkedTrackColor = cs.primary,
                        uncheckedThumbColor = cs.outline, uncheckedTrackColor = cs.surfaceContainerHigh, uncheckedBorderColor = cs.outline,
                    ),
                )
            }
            ScreenTitle("Sound", if (s.eqEnabled) "Equaliser on · ${s.eqPreset} · $output" else "Equaliser off · $output")
        }

        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SoundMath.PRESET_NAMES.forEach { name ->
                val on = s.eqPreset == name
                Chip(name, on, Modifier.semantics { role = Role.RadioButton; selected = on }) {
                    update { cur ->
                        val curve = SoundMath.PRESETS[name]
                        if (curve != null) cur.copy(eqPreset = name, eqBands = SoundMath.formatBands(curve), eqEnabled = true)
                        else cur.copy(eqPreset = name, eqEnabled = true)
                    }
                }
            }
        }

        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(cs.surfaceContainer)
                .alpha(if (s.eqEnabled) 1f else 0.45f)
                .padding(start = 12.dp, end = 12.dp, top = 16.dp, bottom = 12.dp)
                .semantics { contentDescription = "Ten-band equaliser" },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                bands.forEachIndexed { i, v ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text((if (v > 0) "+" else "") + v, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, style = tnum, color = cs.onSurface)
                        VerticalSlider(v, "${SoundMath.EQ_LABELS[i]} hertz", enabled = s.eqEnabled) { nv ->
                            if (nv != v) update { cur ->
                                val nb = SoundMath.parseBands(cur.eqBands).toMutableList().also { it[i] = nv }
                                cur.copy(eqBands = SoundMath.formatBands(nb), eqPreset = SoundMath.presetFor(nb))
                            }
                        }
                        Text(SoundMath.EQ_LABELS[i], fontSize = 11.sp, color = cs.onSurfaceVariant, style = tnum)
                    }
                }
            }
        }

        SectionCap("Effects")
        Group {
            item {
                SliderRow("Bass boost", "${s.bassBoost} %", s.bassBoost.toFloat(), 0f..100f, 0) { v -> update { it.copy(bassBoost = v.roundToInt()) } }
            }
            item {
                SliderRow(
                    "Crossfade", if (s.crossfadeSeconds > 0) "${s.crossfadeSeconds} seconds" else "Off",
                    s.crossfadeSeconds.toFloat(), 0f..12f, 11,
                ) { v -> update { it.copy(crossfadeSeconds = v.roundToInt()) } }
            }
            item {
                SwitchRow("Gapless playback", s.gapless, { on -> update { it.copy(gapless = on) } }, subtitle = "Live albums run on without a pause")
            }
            item {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("ReplayGain", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                        Text("Evens out loudness", fontSize = 13.sp, color = cs.onSurfaceVariant)
                    }
                    Row(Modifier.clip(CircleShape).background(cs.surfaceContainerHigh).padding(4.dp)) {
                        listOf("Off" to ReplayGainMode.OFF, "Track" to ReplayGainMode.TRACK, "Album" to ReplayGainMode.ALBUM).forEach { (label, mode) ->
                            val on = s.replayGain == mode
                            Surface(
                                onClick = { update { it.copy(replayGain = mode) } }, shape = CircleShape,
                                color = if (on) cs.primaryContainer else androidx.compose.ui.graphics.Color.Transparent,
                                contentColor = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                modifier = Modifier.height(40.dp).semantics { role = Role.RadioButton; selected = on },
                            ) {
                                Box(Modifier.padding(horizontal = 12.dp), contentAlignment = Alignment.Center) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Speed", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
                        Text("Pitch stays the same", fontSize = 13.sp, color = cs.onSurfaceVariant)
                    }
                    Chip(SoundMath.speedLabel(s.speed), true, Modifier.semantics { contentDescription = "Speed ${SoundMath.speedLabel(s.speed)}, change" }) {
                        update { it.copy(speed = SoundMath.nextSpeed(it.speed)) }
                    }
                }
            }
        }
        Text(
            "Sound settings apply to this phone’s speaker, wired and Bluetooth headphones. Speakers on the network play the file as it is.",
            fontSize = 13.sp, lineHeight = 19.sp, color = cs.onSurfaceVariant, modifier = Modifier.padding(horizontal = 8.dp),
        )
    }
}

@Composable
private fun Chip(text: String, on: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = CircleShape,
        color = if (on) cs.primaryContainer else cs.surfaceContainerHigh,
        contentColor = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant,
        modifier = modifier.height(40.dp),
    ) {
        Box(Modifier.padding(horizontal = 14.dp), contentAlignment = Alignment.Center) { Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
}

@Composable
private fun SliderRow(title: String, value: String, current: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onChange: (Float) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 66.dp).padding(start = 18.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface)
            Text(value, fontSize = 13.sp, color = cs.onSurfaceVariant, style = tnum)
        }
        Slider(
            value = current, onValueChange = onChange, valueRange = range, steps = steps,
            colors = SliderDefaults.colors(thumbColor = cs.primary, activeTrackColor = cs.primary, inactiveTrackColor = cs.surfaceContainerHighest),
            modifier = Modifier.width(160.dp).semantics { contentDescription = title },
        )
    }
}

/** A vertical −12…+12 dB slider: drag or tap; the filled part runs from 0 dB to the value. */
@Composable
private fun VerticalSlider(value: Int, label: String, enabled: Boolean, onChange: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val min = SoundMath.EQ_MIN_DB
    val max = SoundMath.EQ_MAX_DB
    val thumb = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
    // The thumb's centre travels between [thumb] and h - [thumb], as drawn below.
    fun toValue(y: Float, h: Float): Int =
        (max - ((y - thumb) / (h - 2 * thumb).coerceAtLeast(1f)) * (max - min)).roundToInt().coerceIn(min, max)
    val active = cs.primary
    val track = cs.onSurface.copy(alpha = 0.16f)
    Canvas(
        Modifier
            .width(28.dp)
            .height(150.dp)
            .pointerInput(enabled) { if (enabled) detectTapGestures { o -> onChange(toValue(o.y, size.height.toFloat())) } }
            .pointerInput(enabled) {
                if (enabled) detectVerticalDragGestures { change, _ ->
                    change.consume()
                    onChange(toValue(change.position.y, size.height.toFloat()))
                }
            }
            .semantics {
                contentDescription = label
                stateDescription = "${if (value > 0) "+" else ""}$value dB"
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), min.toFloat()..max.toFloat(), max - min - 1)
                if (enabled) setProgress { v -> onChange(v.roundToInt().coerceIn(min, max)); true }
            },
    ) {
        val r = 10.dp.toPx()
        val x = size.width / 2f
        val top = r
        val bottom = size.height - r
        fun yOf(v: Int) = top + (max - v).toFloat() / (max - min) * (bottom - top)
        drawLine(track, Offset(x, top), Offset(x, bottom), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(active, Offset(x, yOf(0)), Offset(x, yOf(value)), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(active, radius = r, center = Offset(x, yOf(value)))
    }
}
