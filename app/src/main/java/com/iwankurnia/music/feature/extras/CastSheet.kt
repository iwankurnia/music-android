package com.iwankurnia.music.feature.extras

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.iwankurnia.music.core.data.Hooks
import com.iwankurnia.music.core.model.SourceKind
import com.iwankurnia.music.core.player.Playback
import com.iwankurnia.music.core.ui.Group
import com.iwankurnia.music.core.ui.ListRow
import com.iwankurnia.music.core.ui.PillButton

/** The "Play on" sheet: this phone, a Bluetooth output when connected, and speakers and TVs on the Wi-Fi. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(nav: NavController) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val devices by Cast.devices.collectAsState()
    val searching by Cast.searching.collectAsState()
    val connecting by Cast.connecting.collectAsState()
    val message by Cast.message.collectAsState()
    val current by Cast.current.collectAsState()
    val player by Playback.player.state.collectAsState()

    var bluetooth by remember { mutableStateOf(Cast.bluetoothName(context)) }
    DisposableEffect(Unit) {
        val am = context.getSystemService(AudioManager::class.java)
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { bluetooth = Cast.bluetoothName(context) }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { bluetooth = Cast.bluetoothName(context) }
        }
        am?.registerAudioDeviceCallback(cb, null)
        onDispose { am?.unregisterAudioDeviceCallback(cb) }
    }
    LaunchedEffect(Unit) { Cast.search(context) }

    ModalBottomSheet(
        onDismissRequest = { nav.popBackStack() },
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
                Text("Play on", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = cs.onSurface)
                Text("Speakers and TVs on this Wi-Fi (DLNA / UPnP)", fontSize = 14.sp, color = cs.onSurfaceVariant)
            }

            val onPhone = current == null
            Group(Modifier.semantics { contentDescription = "Devices" }) {
                item {
                    DeviceRow(
                        icon = Icons.Rounded.PhoneAndroid, name = "This phone", sub = "Speaker",
                        selected = onPhone && bluetooth == null,
                    ) { Cast.choose(context, null) }
                }
                bluetooth?.let { bt ->
                    item {
                        DeviceRow(icon = Icons.Rounded.Bluetooth, name = bt, sub = "Bluetooth", selected = onPhone) { Cast.choose(context, null) }
                    }
                }
                devices.forEach { r ->
                    item {
                        val isCurrent = current?.renderer?.id == r.id
                        val playingNow = current?.takeIf { isCurrent }?.playingNow?.collectAsState()?.value == true
                        val sub = when {
                            connecting == r.id -> "Connecting…"
                            isCurrent && playingNow -> "${r.kindLabel} · playing now"
                            else -> "${r.kindLabel} · ${r.host}"
                        }
                        DeviceRow(
                            icon = if (r.isTv) Icons.Rounded.Tv else Icons.Rounded.Speaker,
                            name = r.name, sub = sub, selected = isCurrent, busy = connecting == r.id,
                        ) { Cast.choose(context, r) }
                    }
                }
                if (!searching && devices.isEmpty() && message == null) {
                    item {
                        ListRow(
                            title = "No speakers or TVs found",
                            subtitle = "Check they are switched on and on this Wi-Fi",
                            leading = { IconCircle(Icons.Rounded.Speaker, selected = false, busy = false) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                        )
                    }
                }
                if (searching && devices.isEmpty()) {
                    item {
                        ListRow(
                            title = "Looking for speakers and TVs…",
                            subtitle = "Devices answer within a few seconds",
                            leading = { IconCircle(null, selected = false, busy = true) },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                        )
                    }
                }
            }

            if (!searching) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    PillButton(
                        text = "Search again",
                        icon = Icons.Rounded.Refresh,
                        onClick = { Cast.search(context) },
                    )
                }
            }

            message?.let {
                Text(it, modifier = Modifier.padding(horizontal = 8.dp), fontSize = 14.sp, color = cs.error)
            }

            VolumeRow(current)

            val nas = player.song?.takeIf { it.source == SourceKind.NAS }?.let { Hooks.nasName(it.sourceId) }
            Text(
                "Songs on ${nas ?: "your network shares"} stream from the phone to the speaker. " +
                    "Phone-only songs play while Music stays open in the background.",
                modifier = Modifier.padding(horizontal = 8.dp),
                fontSize = 12.sp, lineHeight = 17.sp, color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VolumeRow(current: DlnaOutput?) {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val remoteVolume = current?.volume?.collectAsState()?.value
    var phoneVolume by remember { mutableIntStateOf(Cast.phoneVolume(context)) }
    val hasControl = current == null || current.renderer.rendering != null
    val value = if (current == null) phoneVolume else remoteVolume ?: 0
    val target = current?.name ?: "This phone"
    Row(
        Modifier.padding(horizontal = 8.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(22.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { v ->
                if (current == null) {
                    phoneVolume = v.toInt()
                    Cast.setPhoneVolume(context, v.toInt())
                } else {
                    current.setVolume(v.toInt())
                }
            },
            valueRange = 0f..100f,
            enabled = hasControl && (current == null || remoteVolume != null),
            colors = SliderDefaults.colors(thumbColor = cs.primary, activeTrackColor = cs.primary, inactiveTrackColor = cs.surfaceContainerHighest),
            modifier = Modifier.weight(1f).semantics { contentDescription = "Volume on $target" },
        )
        Text(
            if (hasControl && (current == null || remoteVolume != null)) "$value" else "–",
            modifier = Modifier.width(34.dp), fontSize = 13.sp, color = cs.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun DeviceRow(icon: ImageVector, name: String, sub: String, selected: Boolean, busy: Boolean = false, onClick: () -> Unit) {
    ListRow(
        title = name,
        subtitle = sub,
        selected = selected,
        leading = { IconCircle(icon, selected, busy) },
        onClick = onClick,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 10.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
        modifier = Modifier.semantics {
            role = Role.RadioButton
            this.selected = selected
        },
    )
}

@Composable
private fun IconCircle(icon: ImageVector?, selected: Boolean, busy: Boolean) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(if (selected) cs.primary else cs.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp, color = if (selected) cs.onPrimary else cs.primary)
        } else if (icon != null) {
            Icon(icon, contentDescription = null, tint = if (selected) cs.onPrimary else cs.onSurface, modifier = Modifier.size(22.dp))
        }
    }
}
