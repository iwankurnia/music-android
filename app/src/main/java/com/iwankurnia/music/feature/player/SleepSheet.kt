package com.iwankurnia.music.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.SettingsStore
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.SwitchRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class SleepChoice(val label: String, val mode: SleepMode, val minutes: Int = 0)

private val choices = listOf(
    SleepChoice("15 min", SleepMode.MINUTES, 15),
    SleepChoice("30 min", SleepMode.MINUTES, 30),
    SleepChoice("45 min", SleepMode.MINUTES, 45),
    SleepChoice("1 hour", SleepMode.MINUTES, 60),
    SleepChoice("End of song", SleepMode.END_OF_SONG),
    SleepChoice("End of album", SleepMode.END_OF_ALBUM),
)

/** Sleep timer sheet over Now Playing. */
@Composable
fun SleepSheet(nav: NavController) {
    val context = LocalContext.current
    val sleep by PlayerHub.sleep.collectAsState()
    val settings by SettingsStore.flow(context).collectAsState(initial = null)
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleep) { while (true) { now = System.currentTimeMillis(); delay(1000) } }

    PlayerSheet(onDismiss = { nav.popBackStack() }, label = "Sleep timer") { _ ->
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Bedtime, null, tint = cs.onPrimaryContainer, modifier = Modifier.size(30.dp))
            }
            Text("Sleep timer", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = cs.onSurface)
            Text(sleepStatus(sleep, now), fontSize = 15.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center, style = TextStyle(fontFeatureSettings = "tnum"))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { c ->
                        val on = sleep.mode == c.mode && (c.mode != SleepMode.MINUTES || sleep.minutes == c.minutes)
                        Surface(
                            onClick = {
                                when (c.mode) {
                                    SleepMode.MINUTES -> Playback.player.setSleepTimer(c.minutes)
                                    SleepMode.END_OF_SONG -> Playback.player.setSleepTimer(null, endOfTrack = true)
                                    SleepMode.END_OF_ALBUM -> (Playback.player as? PlayerController)?.setSleepEndOfAlbum() ?: PlayerHub.setSleep(SleepMode.END_OF_ALBUM)
                                    SleepMode.OFF -> Unit
                                }
                            },
                            shape = CircleShape,
                            color = if (on) cs.primaryContainer else cs.surfaceContainerHigh,
                            contentColor = if (on) cs.onPrimaryContainer else cs.onSurface,
                            modifier = Modifier.weight(1f).height(56.dp).semantics { role = Role.RadioButton; selected = on },
                        ) {
                            Box(contentAlignment = Alignment.Center) { Text(c.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(cs.surfaceContainerHigh)) {
            SwitchRow(
                "Fade out", settings?.sleepFadeOut ?: true,
                { on -> scope.launch { SettingsStore.update(context) { it.copy(sleepFadeOut = on) } } },
                subtitle = "Lower the volume over the last minute",
            )
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PillButton("Turn off timer", { Playback.player.setSleepTimer(null) }, enabled = sleep.on, big = true)
        }
    }
}

/** "Off", "Stops in 24 min · at 23:42", "Stops at the end of the song". */
fun sleepStatus(s: SleepState, now: Long): String = when (s.mode) {
    SleepMode.OFF -> "Off"
    SleepMode.END_OF_SONG -> "Stops at the end of the song"
    SleepMode.END_OF_ALBUM -> "Stops at the end of the album"
    SleepMode.MINUTES -> {
        val end = s.endsAt ?: now
        val left = (end - now).coerceAtLeast(0)
        val at = SimpleDateFormat("HH:mm", Locale.UK).format(Date(end))
        val mins = (left + 59_999) / 60_000
        val inText = when {
            left < 60_000 -> "${left / 1000} s"
            mins >= 60 -> "${mins / 60} h ${mins % 60} min"
            else -> "$mins min"
        }
        "Stops in $inText · at $at"
    }
}
