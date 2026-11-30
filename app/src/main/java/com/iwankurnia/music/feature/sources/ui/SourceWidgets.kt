package com.iwankurnia.music.feature.sources.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.iwankurnia.music.core.model.Station
import com.iwankurnia.music.core.ui.Cookie9
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.core.ui.formatWhen
import com.iwankurnia.music.feature.sources.radio.Favicons

/** "just now", "10 min ago", "3 h ago", then the app's friendly dates. */
fun agoLabel(millis: Long, now: Long = System.currentTimeMillis()): String {
    if (millis <= 0) return ""
    val min = (now - millis) / 60_000
    return when {
        min < 1 -> "just now"
        min < 60 -> "$min min ago"
        min < 24 * 60 -> "${min / 60} h ago"
        else -> formatWhen(millis, now).replaceFirstChar { it.lowercase() }.let { if (it.first().isDigit()) "on $it" else it }
    }
}

/** A 44 dp rounded icon tile in front of a row (folders, shares). */
@Composable
fun IconTile(icon: ImageVector, accent: Boolean = false, size: Dp = 44.dp) {
    val cs = MaterialTheme.colorScheme
    Box(
        Modifier.size(size).clip(RoundedCornerShape(14.dp)).background(if (accent) cs.primaryContainer else cs.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = if (accent) cs.onPrimaryContainer else cs.onSurfaceVariant, modifier = Modifier.size(22.dp)) }
}

/** The app's switch look, for rows whose click toggles it. */
@Composable
fun RowSwitch(checked: Boolean, onChange: ((Boolean) -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    Switch(
        checked = checked, onCheckedChange = onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = cs.onPrimary, checkedTrackColor = cs.primary,
            uncheckedThumbColor = cs.outline, uncheckedTrackColor = cs.surfaceContainerHigh, uncheckedBorderColor = cs.outline,
        ),
    )
}

/** A round 44 dp action at the end of a row. */
@Composable
fun RowAction(
    icon: ImageVector,
    description: String,
    onClick: (() -> Unit)?,
    container: Color = Color.Transparent,
    content: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    progress: Float? = null,
) {
    Surface(
        onClick = { onClick?.invoke() },
        enabled = onClick != null,
        shape = CircleShape,
        color = container,
        contentColor = content,
        modifier = Modifier.size(44.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (progress != null) {
                CircularProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.size(30.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    strokeWidth = 3.dp,
                )
                Icon(icon, description, modifier = Modifier.size(14.dp))
            } else {
                Icon(icon, description, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/**
 * A centred illustrated message: a cookie with an icon, a title, a body, one pill, a small note
 * (Files missing, no shares yet, nothing downloaded).
 */
@Composable
fun Hero(
    icon: ImageVector,
    title: String,
    body: String,
    action: String? = null,
    onAction: () -> Unit = {},
    note: String? = null,
    cookieColor: Color? = null,
    iconColor: Color? = null,
    secondAction: String? = null,
    onSecondAction: () -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(150.dp).clip(Cookie9).background(cookieColor ?: cs.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = iconColor ?: cs.onPrimaryContainer, modifier = Modifier.size(64.dp))
        }
        Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = cs.onSurface, textAlign = TextAlign.Center)
        Text(body, fontSize = 15.sp, lineHeight = 22.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        if (action != null) PillButton(action, onAction, style = PillStyle.ACCENT, modifier = Modifier.padding(top = 6.dp))
        if (secondAction != null) PillButton(secondAction, onSecondAction, style = PillStyle.TONAL)
        if (note != null) Text(note, fontSize = 13.sp, lineHeight = 18.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** A station's logo (cached favicon) in a cookie, or its gradient. */
@Composable
fun StationArt(station: Station, size: Dp) {
    val context = LocalContext.current
    val path by produceState<String?>(null, station.favicon) {
        value = if (station.favicon.isBlank()) null else Favicons.get(context, station.favicon)?.absolutePath
    }
    CoverArt(path, station.name, Modifier.size(size), shape = Cookie9, contentDescription = null)
}

/**
 * Android 17's "Nearby devices" for the home network: whether Music has it, a way to ask, and the
 * app's settings page for when it was refused for good.
 */
class LocalNetworkAccess(val granted: Boolean, val request: () -> Unit, val openSettings: () -> Unit)

private const val API_LOCAL_NETWORK = 37
private const val PERMISSION_LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"

fun hasLocalNetworkAccess(context: Context): Boolean =
    Build.VERSION.SDK_INT < API_LOCAL_NETWORK ||
        ContextCompat.checkSelfPermission(context, PERMISSION_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

@Composable
fun rememberLocalNetworkAccess(onResult: (Boolean) -> Unit = {}): LocalNetworkAccess {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasLocalNetworkAccess(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { granted = hasLocalNetworkAccess(context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        onResult(ok)
    }
    return LocalNetworkAccess(
        granted = granted,
        request = { if (!granted) launcher.launch(PERMISSION_LOCAL_NETWORK) else onResult(true) },
        openSettings = {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
    )
}
