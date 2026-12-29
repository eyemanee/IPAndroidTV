package com.example.iptvplayer.ui

import android.app.Activity
import android.content.Context
import android.graphics.drawable.BitmapDrawable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.core.view.WindowCompat
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import com.example.iptvplayer.Entry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * Barre d'état « fondue » dans l'appli.
 *  - L'appli est dessinée derrière la barre d'état (transparente).
 *  - La couleur dominante de l'affiche à l'écran teinte le haut de l'interface, donc la barre d'état, en fondu.
 *  - L'heure, la batterie et le réseau passent en clair ou en foncé selon cette couleur.
 * Sur TV il n'y a pas de barre d'état : la même teinte habille la barre du haut de l'appli.
 */

/** Couleur dominante d'une image, ou null si elle ne se charge pas. */
suspend fun dominantColor(c: Context, url: String): Color? {
    if (url.isEmpty()) return null
    val r = c.imageLoader.execute(ImageRequest.Builder(c).data(url).size(160).allowHardware(false).build())
    val bmp = (r.drawable as? BitmapDrawable)?.bitmap ?: return null
    return withContext(Dispatchers.Default) {
        val pal = Palette.from(bmp).generate()
        (pal.vibrantSwatch ?: pal.darkVibrantSwatch ?: pal.dominantSwatch)?.let { Color(it.rgb) }
    }
}

/** Version assombrie (thème sombre) ou éclaircie (thème clair), pour que le texte reste lisible dessus. */
fun tone(c: Color, light: Float): Color = lerp(lerp(c, Color.Black, .5f), lerp(c, Color.White, .65f), light)

/** Teinte la barre d'état avec la couleur de l'image `url` tant que cette page est affichée. */
@Composable
fun TintFrom(url: String) {
    val app = LocalApp.current
    val e: Entry = LocalEntry.current
    val c = LocalContext.current
    LaunchedEffect(url) {
        val color = dominantColor(c, url)
        if (app.top === e) app.tint = color
    }
}

/** Icônes système claires ou foncées selon la couleur placée derrière elles. */
@Composable
fun SystemIcons(top: Color, bottom: Color) {
    val view = LocalView.current
    val darkTop = top.luminance() > .35f
    val darkBottom = bottom.luminance() > .35f
    LaunchedEffect(darkTop, darkBottom) {
        val w = (view.context as? Activity)?.window ?: return@LaunchedEffect
        val ctl = WindowCompat.getInsetsController(w, view)
        ctl.isAppearanceLightStatusBars = darkTop
        ctl.isAppearanceLightNavigationBars = darkBottom
    }
}

/** Bande de la hauteur de la barre d'état. */
@Composable
fun StatusStrip(color: Color, modifier: Modifier = Modifier) =
    Spacer(modifier.fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(color))

/** Fait disparaître l'image en fondu vers le bas (et vers le bord de départ sur TV), quel que soit le fond. */
fun Modifier.fadeOut(side: Boolean = false, from: Float = .45f): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(from to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
        if (side) drawRect(Brush.horizontalGradient(0f to Color.Transparent, .6f to Color.Black), blendMode = BlendMode.DstIn)
    }

@Composable
fun statusBarHeight(): Dp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

@Composable
fun navBarHeight(): Dp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
