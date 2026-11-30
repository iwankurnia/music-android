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
 * Every page sits on a solid surface. A tab switch is instant, so for the new page's first frame
 * the old one is still drawn under it; and opening a page fades it in over the old one, which
 * stays solid underneath (AppNavHost). A see-through page would let the old one show through.
 */
@Composable
fun PageSurface(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) { content() }
}

/** A navigation page on a [PageSurface]. */
inline fun <reified T : Any> NavGraphBuilder.page(noinline content: @Composable (NavBackStackEntry) -> Unit) {
    composable<T> { entry -> PageSurface { content(entry) } }
}
