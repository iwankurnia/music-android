package com.iwankurnia.music.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable

/**
 * A page that shows the dock, on a solid surface. Switching tabs is instant, and for the new
 * page's first frame the old one is still drawn under it; a see-through page (its list not laid
 * out yet) would let the old page show through for that frame, which reads as a blink.
 */
inline fun <reified T : Any> NavGraphBuilder.page(noinline content: @Composable (NavBackStackEntry) -> Unit) {
    composable<T> { entry ->
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content(entry) }
    }
}
