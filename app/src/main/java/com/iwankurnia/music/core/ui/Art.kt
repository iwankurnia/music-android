package com.iwankurnia.music.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/**
 * Album art: the cached file at [artPath] when there is one, otherwise a soft gradient picked
 * from [seed] (album or artist name) in the family palette, so every album has its own colour.
 */
@Composable
fun CoverArt(
    artPath: String?,
    seed: String,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    contentDescription: String? = null,
) {
    val context = LocalContext.current
    val remote = !artPath.isNullOrBlank() && artPath.startsWith("http")
    // Rescans and the tag editor rewrite an album's art at the same path, so the picture is looked
    // up again after every library change and cached under its path plus modified time.
    val tick by com.iwankurnia.music.core.data.Library.ticks.collectAsState()
    val art by produceState<Pair<File, Long>?>(null, artPath, tick) {
        value = withContext(Dispatchers.IO) {
            val f = when {
                artPath.isNullOrBlank() -> null
                // Web images (station logos) go through the sources track's file cache: the art loader only reads files.
                remote -> runCatching { RemoteArt.cached(context.applicationContext, artPath) }.getOrNull()
                else -> File(artPath)
            }
            f?.lastModified()?.takeIf { it > 0 }?.let { f to it }
        }
    }
    Box(modifier.clip(shape).background(fallbackBrush(seed))) {
        art?.let { (f, stamp) ->
            val request = remember(f, stamp) {
                ImageRequest.Builder(context).data(f).memoryCacheKey("${f.path}@$stamp").build()
            }
            AsyncImage(
                model = request,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** Fetches a web image into a local file (set by the sources track to its favicon cache). */
object RemoteArt {
    @Volatile var cached: suspend (android.content.Context, String) -> File? = { _, _ -> null }
}

/** The canvas's eight sample gradients, chosen by a stable hash of [seed]. */
fun fallbackBrush(seed: String): Brush {
    val g = Gradients[abs(seed.lowercase().hashCode()) % Gradients.size]
    return Brush.linearGradient(g.map { Color(it) })
}

private val Gradients = listOf(
    listOf(0xFFF7C58A, 0xFFEE8A5F, 0xFF7A3B5C),
    listOf(0xFF9AD7F2, 0xFF3F7FB0, 0xFF1D2F52),
    listOf(0xFFC8EC9A, 0xFF5FA548, 0xFF24502A),
    listOf(0xFF2A2240, 0xFF6B3B5A, 0xFFFF8A5C),
    listOf(0xFFFFE0EC, 0xFFFFB3CF, 0xFFA2456E),
    listOf(0xFFF1DDB0, 0xFFD9A85F, 0xFF8A5A2B),
    listOf(0xFFD0D6DA, 0xFF7D878D, 0xFF3B4246),
    listOf(0xFFD6C2FF, 0xFF7C5CC4, 0xFF3A2D52),
)
