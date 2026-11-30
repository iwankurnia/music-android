package com.iwankurnia.music.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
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
    Box(modifier.clip(shape).background(fallbackBrush(seed))) {
        if (!artPath.isNullOrBlank()) {
            AsyncImage(
                model = if (artPath.startsWith("http")) artPath else File(artPath),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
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
