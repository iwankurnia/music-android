package com.iwankurnia.music.feature.collections.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.iwankurnia.music.core.ui.CoverArt
import com.iwankurnia.music.core.ui.PillButton
import com.iwankurnia.music.core.ui.PillStyle
import com.iwankurnia.music.feature.collections.data.MosaicTile
import java.util.Locale

/** A playlist's cover: four albums in a 2×2 grid, one album full size, or a list icon when empty. */
@Composable
fun Mosaic(tiles: List<MosaicTile>, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(16.dp), gap: Dp = 1.dp) {
    val cs = MaterialTheme.colorScheme
    Box(modifier.clip(shape).background(cs.secondaryContainer)) {
        when {
            tiles.isEmpty() -> Icon(
                Icons.AutoMirrored.Rounded.QueueMusic, null, tint = cs.onSecondaryContainer,
                modifier = Modifier.align(Alignment.Center).fillMaxSize(0.45f),
            )
            tiles.size < 4 -> CoverArt(tiles[0].artPath, tiles[0].seed, Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp))
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                for (r in 0..1) Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    for (c in 0..1) {
                        val t = tiles[r * 2 + c]
                        CoverArt(t.artPath, t.seed, Modifier.weight(1f).fillMaxSize(), shape = RoundedCornerShape(0.dp))
                    }
                }
            }
        }
    }
}

/** A field on a tonal card with a small label above the text, as the canvas draws inputs. */
@Composable
fun LabelledField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    number: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    shape: Shape = RoundedCornerShape(20.dp),
    background: Color = MaterialTheme.colorScheme.surfaceContainer,
    focus: FocusRequester? = null,
    onDone: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().clip(shape).background(background).padding(horizontal = 18.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant)
        Box {
            if (value.isEmpty() && placeholder.isNotEmpty()) Text(placeholder, fontSize = 16.sp, color = cs.onSurfaceVariant.copy(alpha = 0.7f))
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = singleLine,
                minLines = minLines,
                textStyle = TextStyle(fontSize = 16.sp, color = cs.onSurface),
                cursorBrush = SolidColor(cs.primary),
                keyboardOptions = KeyboardOptions(
                    capitalization = if (number) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
                    keyboardType = if (number) KeyboardType.Number else KeyboardType.Text,
                    imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
                ),
                keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
                modifier = Modifier.fillMaxWidth().heightIn(min = 22.dp).then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
            )
        }
    }
}

/** A rounded dialog with a title, [content] and pills at the bottom right, as on the canvas. */
@Composable
fun PillDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: String,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean = true,
    dismiss: String = "Cancel",
    danger: Boolean = false,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, contentColor = MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
                content()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    PillButton(dismiss, onDismiss)
                    PillButton(confirm, onConfirm, style = if (danger) PillStyle.DANGER else PillStyle.ACCENT, enabled = confirmEnabled)
                }
            }
        }
    }
}

/** The name dialog for a new playlist or a rename. */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    PillDialog(title, onDismiss, confirm, { if (name.isNotBlank()) onConfirm(name.trim()) }, confirmEnabled = name.isNotBlank()) {
        LabelledField("Name", name, { name = it }, focus = focus, onDone = { if (name.isNotBlank()) onConfirm(name.trim()) })
    }
}

/** A 40 dp token pill that opens a menu (rule field, operator, value), as on the rules board. */
@Composable
fun TokenPill(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, value: Boolean = false, chevron: Boolean = false, contentDescription: String? = null) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (value) cs.primaryContainer else cs.surfaceContainerHighest,
        contentColor = if (value) cs.onPrimaryContainer else cs.onSurface,
        modifier = modifier.heightIn(min = 40.dp),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (chevron) Icon(Icons.Rounded.ExpandMore, contentDescription, Modifier.size(16.dp))
        }
    }
}

/** A token pill with its own dropdown of [options]. */
@Composable
fun <T> TokenMenu(
    text: String,
    options: List<T>,
    label: (T) -> String,
    onPick: (T) -> Unit,
    value: Boolean = false,
    chevron: Boolean = false,
    description: String? = null,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TokenPill(text, { open = true }, value = value, chevron = chevron, contentDescription = description)
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(24.dp), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(label(o), fontSize = 15.sp) }, onClick = { open = false; onPick(o) })
            }
        }
    }
}

/** A menu row with an icon (Playlists' + menu, the playlist's ⋮ menu). */
@Composable
fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit, danger: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    DropdownMenuItem(
        text = { Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = if (danger) cs.error else cs.onSurface) },
        leadingIcon = { Icon(icon, null, tint = if (danger) cs.error else cs.onSurface) },
        onClick = onClick,
        modifier = Modifier.heightIn(min = 52.dp),
    )
}

/** "40 songs", "1 song". */
fun songsLabel(n: Int): String = if (n == 1) "1 song" else String.format(Locale.UK, "%,d songs", n)

/** "2 h 41 min", "38 min" for a playlist's length. */
fun lengthLabel(ms: Long): String {
    val minutes = (ms + 30_000) / 60_000
    val h = minutes / 60
    val m = minutes % 60
    return if (h > 0) "$h h $m min" else "$m min"
}

/** "48 plays", "1 play". */
fun playsLabel(n: Int): String = if (n == 1) "1 play" else String.format(Locale.UK, "%,d plays", n)
