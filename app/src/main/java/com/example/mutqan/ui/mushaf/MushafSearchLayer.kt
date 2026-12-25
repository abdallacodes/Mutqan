package com.example.mutqan.ui.mushaf

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import com.example.mutqan.R
import com.example.mutqan.ui.search.VerseSearchScreen

/**
 * The app's verse search over the Mushaf being read: the same search as the Quran tab's, but what is found is opened in
 * this Mushaf ([onOpen]: the page, and the verse to light up there), which stays as it is underneath. The search is kept
 * while the Mushaf is open, words, choices and place in the list, so opening it again goes on to the next verse found.
 * [lowScreen]: a phone held sideways, as it is for two pages.
 */
@Composable
internal fun MushafSearchLayer(
    visible: Boolean,
    lowScreen: Boolean,
    onOpen: (page: Int, ayahId: Int?) -> Unit,
    onOpenRoot: (Int) -> Unit,
    onClose: () -> Unit
) {
    val kept = rememberSaveableStateHolder()
    val title = stringResource(R.string.nav_search)
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 16 }),
        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 16 })
    ) {
        // A pane of its own: touches do not reach the page under it, and a screen reader stays in it.
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize().semantics { paneTitle = title }
        ) {
            // The Mushaf runs under the system bars and the camera; the search does not.
            Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))) {
                kept.SaveableStateProvider("search") {
                    VerseSearchScreen(
                        onOpenMushaf = onOpen,
                        onOpenRoot = onOpenRoot,
                        onBack = onClose,
                        overMushaf = true,
                        lowScreen = lowScreen
                    )
                }
            }
        }
    }
    BackHandler(enabled = visible, onBack = onClose)
}
