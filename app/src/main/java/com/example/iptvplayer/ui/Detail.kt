package com.example.iptvplayer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.iptvplayer.*
import kotlinx.coroutines.CancellationException

private fun duration(ms: Long): String {
    val m = ms / 60000
    return if (m >= 60) "${m / 60} h ${(m % 60).toString().padStart(2, '0')}" else "$m min"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailPage(m: Media, bar: Color) {
    val app = LocalApp.current
    val p = LocalPal.current
    var d by remember { mutableStateOf<Details?>(null) }
    var season by rememberSaveable { mutableIntStateOf(-1) }
    LaunchedEffect(m.id) {
        d = try { app.repo?.details(m) ?: Details(m) } catch (e: CancellationException) { throw e } catch (e: Exception) { Details(m) }
    }
    val x = d?.media ?: m
    val eps = d?.eps ?: emptyList()
    val prog = remember(app.rev, d) { app.progressAll() }
    // Série : épisode à reprendre (le suivant si le dernier est terminé)
    val at = remember(app.hist, prog, d) {
        val last = app.hist.firstOrNull { it.id == m.id }?.ep ?: ""
        val i = eps.indexOfFirst { it.id == last }
        val pr = prog["ep:$last"]
        if (i in 0 until eps.size - 1 && pr != null && pr.first > pr.second * 95 / 100) i + 1 else i
    }
    val cur = eps.getOrNull(maxOf(at, 0))
    val seasons = remember(d) { eps.map { it.season }.distinct() }
    val shown = if (season in seasons) season else cur?.season ?: -1
    val list = rememberLazyListState()
    TrackScroll { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 160 }
    TintFrom(m.poster.ifEmpty { x.backdrop })

    val art = if (TV) x.backdrop.ifEmpty { x.poster } else x.poster.ifEmpty { x.backdrop }
    val buttons: @Composable () -> Unit = {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
     val wide = if (TV) Modifier else Modifier.fillMaxWidth()
     if (d != null && m.type == "vod") {
  val pr = prog[m.id]?.takeIf { it.first > 15000 && it.first < it.second * 95 / 100 }
  Btn(if (pr != null) t("resume_t", "t" to duration(pr.first)) else t("play"), wide.focusKey("play", 0), Ic.play, primary = true) { app.playVod(x, true) }
  if (pr != null) Btn(t("from_start"), wide.focusKey("restart"), Icons.Filled.Refresh) { app.playVod(x, false) }
     } else if (cur != null) {
         Btn(t(if (at >= 0) "resume_ep" else "play_ep", "s" to cur.season, "e" to cur.num), wide.focusKey("play", 0), Ic.play, primary = true) { app.playEp(x, eps, eps.indexOf(cur)) }
     }
     if (d != null) FavBtn(x, wide.focusKey("fav", 1))
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (TV && art.isNotEmpty()) AsyncImage(art, null, Modifier.align(Alignment.TopEnd).fillMaxWidth(.68f).fillMaxHeight(.85f).fadeOut(side = true), contentScale = ContentScale.Crop, alpha = .85f)
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(bottom = if (TV) 36.dp else navBarHeight() + 24.dp)) {
     item("head") {
  if (!TV) Box(Modifier.fillMaxWidth().height(440.dp)) {
                    AsyncImage(art, null, Modifier.fillMaxSize().fadeOut(from = .55f), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
                    Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(bar.copy(alpha = .9f), bar.copy(alpha = 0f)))))
  }
  Column(Modifier.padding(horizontal = padH).padding(top = if (TV) 54.dp else 0.dp).then(if (TV) Modifier.fillMaxWidth(.6f) else Modifier.fillMaxWidth())) {
      Txt(x.title, if (TV) 38 else 28, bold = true, lines = 2)
      val meta = x.meta(d?.dur ?: "")
                    if (meta.isNotEmpty()) Txt(meta, 15, Modifier.padding(top = 6.dp), color = p.sub, lines = 2)
      if (!TV) { Spacer(Modifier.height(16.dp)); buttons() }
      if (x.plot.isNotEmpty()) Txt(x.plot, 16, Modifier.padding(top = 14.dp), lines = if (TV) 4 else 12)
      d?.cast?.takeIf { it.isNotBlank() }?.let { Txt(t("cast", "x" to it), 14, Modifier.padding(top = 8.dp), color = p.sub, lines = 2) }
      if (TV) { Spacer(Modifier.height(18.dp)); buttons() }
      if (d == null) Txt(t("loading"), 15, Modifier.padding(top = 18.dp), color = p.sub)
      else if (m.type == "series" && eps.isEmpty()) Txt(t("no_eps"), 16, Modifier.padding(top = 20.dp), color = p.sub)
  }
            }
     if (seasons.size > 1) item("seasons") {
  LazyRow(contentPadding = PaddingValues(horizontal = padH, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      items(seasons) { s -> Btn(t("season", "n" to s), Modifier.focusKey("season:$s"), selected = s == shown) { season = s } }
  }
     }
     if (eps.isNotEmpty()) {
                val l = eps.filter { it.season == shown }
  item("eps") { Txt(t("episodes"), 19, Modifier.padding(horizontal = padH).padding(top = if (seasons.size > 1) 0.dp else 18.dp, bottom = 6.dp), bold = true) }
  if (TV) item("row") {
                    LazyRow(contentPadding = PaddingValues(horizontal = padH, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
   items(l) { e -> EpisodeView(e, x, prog["ep:" + e.id]) { app.playEp(x, eps, eps.indexOf(e)) } }
      }
  } else items(l) { e -> EpisodeView(e, x, prog["ep:" + e.id]) { app.playEp(x, eps, eps.indexOf(e)) } }
     }
        }
        if (!TV) {
     // La barre d'état se remplit de la couleur de l'affiche quand on descend
     val a by animateFloatAsState(if (app.scrolled) .96f else 0f, label = "strip")
     StatusStrip(bar.copy(alpha = a))
            Box(Modifier.statusBarsPadding().padding(6.dp)) { IconBtn(Icons.AutoMirrored.Filled.ArrowBack, t("cancel")) { app.back() } }
        }
    }
}

@Composable
private fun EpisodeView(e: Episode, m: Media, prog: Pair<Long, Long>?, onClick: () -> Unit) {
    val p = LocalPal.current
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    val title = "${e.num}. " + e.title.ifEmpty { t("episode", "n" to e.num) }
    val image: @Composable (Modifier) -> Unit = { mod ->
        Box(mod.aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)).background(p.card).ring(foc, p.fg, 10)) {
     AsyncImage(e.img.ifEmpty { m.backdrop.ifEmpty { m.poster } }, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
     if (prog != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = .6f))) {
         Box(Modifier.fillMaxWidth((prog.first.toFloat() / prog.second).coerceIn(.03f, 1f)).fillMaxHeight().background(Accent))
     }
            Box(Modifier.matchParentSize().ring(foc, p.fg, 10))
        }
    }
    if (TV) Column(Modifier.width(220.dp).focusKey("ep:" + e.id).press(src, onClick = onClick)) {
        image(Modifier.fillMaxWidth())
        Txt(title, 14, Modifier.padding(top = 6.dp), bold = true, color = if (foc) p.fg else p.sub, lines = 2)
    } else Row(Modifier.fillMaxWidth().press(src, onClick = onClick).padding(horizontal = padH, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        image(Modifier.width(136.dp))
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Txt(title, 15, bold = true, lines = 2)
     if (e.dur.isNotEmpty()) Txt(e.dur, 13, color = p.sub, lines = 1)
     if (e.plot.isNotEmpty()) Txt(e.plot, 13, color = p.sub, lines = 2)
        }
    }
}
