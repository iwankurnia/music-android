package com.iwankurnia.music.feature.player

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.iwankurnia.music.core.ui.LocalIsDark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Glass fill for buttons over the tinted Now Playing backdrop (canvas: --glass). */
@Composable
fun glass(): Color = if (LocalIsDark.current) Color.White.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.55f)

/** A stronger glass, for things that sit on glass. */
@Composable
fun glassStrong(): Color = if (LocalIsDark.current) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.75f)

/** The art's characterful colour (ARGB), read from a small copy of the cached art file. */
@Composable
fun rememberArtColour(artPath: String?): Int? {
    var colour by remember(artPath) { mutableStateOf(ArtTint.cache[artPath]) }
    LaunchedEffect(artPath) {
        if (artPath.isNullOrBlank() || artPath.startsWith("http") || ArtTint.cache.containsKey(artPath)) return@LaunchedEffect
        val c = withContext(Dispatchers.IO) { ArtTint.read(artPath) }
        ArtTint.cache[artPath] = c
        colour = c
    }
    return colour
}

private object ArtTint {
    val cache = object : LinkedHashMap<String?, Int?>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String?, Int?>?) = size > 48
    }

    fun read(path: String): Int? = runCatching {
        val f = File(path)
        if (!f.canRead()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 48 && bounds.outHeight / (sample * 2) >= 48) sample *= 2
        val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val small = Bitmap.createScaledBitmap(bmp, 40, 40, true)
        val px = IntArray(40 * 40)
        small.getPixels(px, 0, 40, 0, 0, 40, 40)
        if (small !== bmp) small.recycle()
        bmp.recycle()
        ArtColours.pick(px)
    }.getOrNull()
}

/**
 * The Now Playing page: a glow from the top tinted by the album art (canvas: radial gradient at
 * the top centre down to the page colour), falling back to the theme's own colours.
 */
@Composable
fun PlayerBackdrop(artPath: String?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val dark = LocalIsDark.current
    val cs = MaterialTheme.colorScheme
    val seed = rememberArtColour(artPath)
    val (topArgb, midArgb) = remember(seed, dark) { seed?.let { ArtColours.glow(it, dark) } ?: (null to null) }
    val top by animateColorAsState(topArgb?.let { Color(it) } ?: cs.primaryContainer.copy(alpha = if (dark) 0.75f else 0.9f), tween(600), label = "top")
    val mid by animateColorAsState(midArgb?.let { Color(it) } ?: cs.secondaryContainer.copy(alpha = if (dark) 0.45f else 0.6f), tween(600), label = "mid")
    val bottom = cs.surface
    Box(
        modifier
            .fillMaxSize()
            .background(bottom)
            .drawBehind {
                drawRect(
                    Brush.radialGradient(
                        0f to top, 0.45f to mid, 1f to bottom,
                        center = Offset(size.width / 2f, 0f),
                        radius = size.height * 0.95f,
                    ),
                )
            },
        content = content,
    )
}

/** A round glass button (44 dp by default) over the backdrop. */
@Composable
fun GlassCircle(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 44.dp, iconSize: Dp = 22.dp, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, enabled = enabled, shape = CircleShape, color = glass(),
        contentColor = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f), modifier = modifier.size(size),
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, contentDescription = description, modifier = Modifier.size(iconSize)) }
    }
}

/** A pill toggle on the backdrop (Up next's Shuffle, Repeat, Keep playing). */
@Composable
fun GlassToggle(text: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, height: Dp = 40.dp) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick, shape = CircleShape,
        color = if (on) cs.primaryContainer else glass(),
        contentColor = if (on) cs.onPrimaryContainer else cs.onSurfaceVariant,
        modifier = modifier.height(height),
    ) {
        Row(Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (icon != null) Icon(icon, null, Modifier.size(18.dp))
            Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/**
 * A real bottom sheet for a navigation `dialog<Route>` destination, drawn like Files' sheets:
 * a floating card 8 dp from the edges with 34 dp corners and a handle. The dialog window's own
 * dim is turned off so only the sheet's scrim darkens the page underneath.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSheet(
    onDismiss: () -> Unit,
    label: String,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect {
        window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.setDimAmount(0f)
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    // close() and the sheet's own dismiss can both fire for one closing; onDismiss pops the back
    // stack, so it runs once or it would pop the page underneath too.
    val dismissed = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    val latestDismiss by rememberUpdatedState(onDismiss)
    val dismissOnce: () -> Unit = { if (dismissed.compareAndSet(false, true)) latestDismiss() }
    val close: () -> Unit = { scope.launch { sheet.hide() }.invokeOnCompletion { dismissOnce() } }
    ModalBottomSheet(
        onDismissRequest = dismissOnce,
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
                .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 18.dp)
                .semantics { paneTitle = label },
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(cs.outline.copy(alpha = 0.6f)))
            content(close)
        }
    }
}
