package com.example.iptvplayer.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import com.example.iptvplayer.Media
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Rangées déjà chargées : elles réapparaissent tout de suite quand on remonte dans la page. */
val LocalRowCache = staticCompositionLocalOf { HashMap<String, List<Media>>() }

/**
 * Télécommande : gauche et droite passent toujours à l'affiche voisine de la même rangée.
 * Sans cela, en bout de rangée, la sélection partait vers une autre rangée ou vers le menu.
 */
@OptIn(ExperimentalFoundationApi::class)
class RowNav(private val state: LazyListState, private val scope: CoroutineScope, private val margin: Float, private val rtl: Boolean) {
    var count = 0
    private val spots = HashMap<Int, FocusRequester>()
    private var pos = 0

    // Fait défiler un peu plus loin que l'affiche sélectionnée, pour que la suivante reste visible
    private val around = object : BringIntoViewResponder {
        override fun calculateRectForParent(localRect: Rect): Rect =
            Rect(localRect.left - margin, localRect.top, localRect.right + margin, localRect.bottom)

        override suspend fun bringChildIntoView(localRect: () -> Rect?) {}
    }

    private fun spot(i: Int) = spots.getOrPut(i) { FocusRequester() }

    fun item(i: Int): Modifier = Modifier
        .focusRequester(spot(i))
        .onFocusChanged { if (it.hasFocus) pos = i }
        .bringIntoViewResponder(around)

    val keys: Modifier = Modifier.onPreviewKeyEvent { onKey(it) }

    private fun onKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        val dir = when (e.key) {
            Key.DirectionRight -> 1
            Key.DirectionLeft -> -1
            else -> return false
        }
        val to = pos + if (rtl) -dir else dir
        if (to < 0 || to >= count) return true // bout de rangée : on reste en place
        val ready = state.layoutInfo.visibleItemsInfo.any { it.index == to }
        if (ready && runCatching { spot(to).requestFocus() }.isSuccess) return true
        // Touche maintenue : si la rangée défile encore, le prochain appui automatique prendra le relais
        if (!state.isScrollInProgress) scope.launch {
            state.scrollToItem(to)
            withFrameNanos { }
            runCatching { spot(to).requestFocus() }
        }
        return true
    }
}

@Composable
fun rememberRowNav(state: LazyListState, cardWidth: Dp, count: Int): RowNav {
    val scope = rememberCoroutineScope()
    val margin = with(LocalDensity.current) { cardWidth.toPx() * 1.15f }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(state, margin, rtl) { RowNav(state, scope, margin, rtl) }.also { it.count = count }
}
