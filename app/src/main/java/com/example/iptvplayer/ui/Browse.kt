package com.example.iptvplayer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.iptvplayer.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.random.Random

private class RowDef(
    val key: String, val title: String, val items: List<Media>? = null, val more: Screen.Grid? = null, val load: (suspend () -> List<Media>)? = null
)

/** Signale au bandeau du haut si la page a défilé. */
@Composable
fun TrackScroll(moved: () -> Boolean) {
    val app = LocalApp.current
    val e = LocalEntry.current
    LaunchedEffect(Unit) { snapshotFlow(moved).collect { if (app.top === e) app.scrolled = it } }
}

fun typeName(type: String) = t(when (type) { "vod" -> "nav_movies"; "series" -> "nav_series"; else -> "channels" })

/** Accueil, Films, Séries, TV en direct : une rangée par catégorie, chargée quand elle arrive à l'écran. */
@Composable
fun RowsPage(tab: String, bar: Color) {
    val app = LocalApp.current
    val repo = app.repo ?: return
    var cats by remember { mutableStateOf<Map<String, List<Cat>>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(app.reload, tries) {
        err = null
        val m = HashMap<String, List<Cat>>()
        var fail: Exception? = null
        val types = when (tab) { "home" -> listOf("vod", "series", "live"); "movies" -> listOf("vod"); else -> listOf(tab) }
        for (ty in types) {
     try { m[ty] = repo.cats(ty, app.hideAdult).distinctBy { it.id } }
     catch (e: CancellationException) { throw e }
     catch (e: Exception) { fail = e }
        }
        if (m.isEmpty() && fail != null) err = (fail.message ?: fail.toString()) + "\n\n" + t("check_conn") else cats = m
    }
    val c = cats
    if (err != null) { Message(err!!) { tries++ }; return }
    if (c == null) { Loading(); return }

    val rows = remember(c, app.rev, app.favs, app.hist, I18n.lang) { rowsFor(tab, c, app, repo) }
    if (rows.isEmpty()) { Message(t(if (tab == "home") "empty_acc" else "no_cat")); return }
    val cache = remember(app.reload, repo) { HashMap<String, List<Media>>() }
    CompositionLocalProvider(LocalRowCache provides cache) {
        if (TV) TvRows(rows) else PhoneRows(rows, rows.firstOrNull { it.load != null }?.takeIf { tab != "live" && it.key.startsWith("top:") }, bar)
    }
}

private fun rowsFor(tab: String, c: Map<String, List<Cat>>, app: AppState, repo: Repo): List<RowDef> {
    val out = ArrayList<RowDef>()
    fun cat(type: String, x: Cat, title: String = x.name, top: Boolean = false) = RowDef(
        (if (top) "top:" else "cat:") + type + ":" + x.id, title, more = Screen.Grid(type, x.id, x.name)
    ) { repo.streams(type, x.id).let { l -> if (top) l.sortedByDescending { it.added } else l } }
    val recent = app.hist.filter { it.live }.take(20)
    if (tab == "home") {
        val v = c["vod"] ?: emptyList()
        val s = c["series"] ?: emptyList()
        val feat = v.firstOrNull()?.let { "vod" to it } ?: s.firstOrNull()?.let { "series" to it }
        if (feat != null) out.add(cat(feat.first, feat.second, t("featured") + " · " + feat.second.name, true))
        app.continueItems().let { if (it.isNotEmpty()) out.add(RowDef("cont", t("continue_w"), it)) }
        if (app.favs.isNotEmpty()) out.add(RowDef("fav", t("nav_mylist"), app.favs))
        if (recent.isNotEmpty()) out.add(RowDef("recent", t("recent_ch"), recent))
        for (i in 0 until 5) {
     v.getOrNull(i)?.takeIf { it !== feat?.second }?.let { out.add(cat("vod", it, t("nav_movies") + " · " + it.name)) }
     s.getOrNull(i)?.takeIf { it !== feat?.second }?.let { out.add(cat("series", it, t("nav_series") + " · " + it.name)) }
        }
        if (v.isEmpty() && s.isEmpty()) c["live"]?.take(10)?.forEach { out.add(cat("live", it)) }
    } else {
        val type = if (tab == "movies") "vod" else tab
        if (type == "live") {
     app.favs.filter { it.live }.let { if (it.isNotEmpty()) out.add(RowDef("fav", t("fav_ch"), it)) }
     if (recent.isNotEmpty()) out.add(RowDef("recent", t("recent"), recent))
        }
        c[type]?.forEachIndexed { i, x -> out.add(cat(type, x, top = i == 0 && type != "live")) }
    }
    return out
}

/* ---------- Téléphone ---------- */
@Composable
private fun PhoneRows(rows: List<RowDef>, hero: RowDef?, bar: Color) {
    val state = rememberLazyListState()
    TrackScroll { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 60 }
    LazyColumn(Modifier.fillMaxSize(), state, PaddingValues(top = if (hero != null) 0.dp else statusBarHeight() + 68.dp, bottom = navBarHeight() + 84.dp)) {
        if (hero != null) item("hero") { Hero(hero, bar) }
        itemsIndexed(rows, key = { _, r -> r.key }) { i, r -> RowView(r, i) {} }
    }
}

/** Grande affiche « à la une » ; c'est elle qui donne sa couleur à la barre d'état. */
@Composable
private fun Hero(def: RowDef, bar: Color) {
    val app = LocalApp.current
    val p = LocalPal.current
    val seed = rememberSaveable { Random.nextInt(1000) }
    var m by remember(def.key) { mutableStateOf<Media?>(null) }
    var gone by remember(def.key) { mutableStateOf(false) }
    LaunchedEffect(def.key, app.reload) {
        try {
     val pool = def.load!!().filter { it.poster.isNotEmpty() }.take(15)
     if (pool.isEmpty()) gone = true else m = pool[seed % pool.size]
        } catch (e: CancellationException) { throw e } catch (e: Exception) { gone = true }
    }
    if (gone) { Spacer(Modifier.height(statusBarHeight() + 68.dp)); return }
    Box(Modifier.fillMaxWidth().height(540.dp)) {
        val it = m ?: return@Box
        TintFrom(it.poster)
        AsyncImage(it.poster, null, Modifier.fillMaxSize().fadeOut().clickable(remember { MutableInteractionSource() }, null) { app.go(Screen.Detail(it)) },
            alignment = Alignment.TopCenter, contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(bar.copy(alpha = .9f), bar.copy(alpha = 0f)))))
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
     Txt(it.title, 28, bold = true, lines = 2, center = true)
     if (it.meta().isNotEmpty()) Txt(it.meta(), 14, Modifier.padding(top = 4.dp), color = p.sub, lines = 1, center = true)
     Row(Modifier.padding(top = 14.dp), Arrangement.spacedBy(10.dp)) {
  Btn(t("play"), Modifier.weight(1f), Ic.play, primary = true) { if (it.type == "vod") app.playVod(it, true) else app.go(Screen.Detail(it)) }
  FavBtn(it, Modifier.weight(1f))
     }
        }
    }
}

@Composable
fun FavBtn(m: Media, modifier: Modifier = Modifier) {
    val app = LocalApp.current
    Btn(t("nav_mylist"), modifier, if (app.isFav(m.id)) Icons.Filled.Check else Icons.Filled.Add) { app.toggleFav(m) }
}

/* ---------- TV ---------- */
@Composable
private fun TvRows(rows: List<RowDef>) {
    val app = LocalApp.current
    val state = rememberLazyListState()
    var cur by remember { mutableStateOf<Media?>(null) }
    var shown by remember { mutableStateOf<Media?>(null) }
    var epg by remember { mutableStateOf(listOf<Epg>()) }
    var row by remember { mutableIntStateOf(-1) }
    LaunchedEffect(row) { if (row >= 0) state.animateScrollToItem(row) }
    LaunchedEffect(cur) {
        val m = cur ?: return@LaunchedEffect
        delay(350) // on attend que la sélection s'arrête avant de charger
        epg = emptyList()
        shown = m
        try {
            if (m.live) epg = app.repo?.epg(m) ?: emptyList() else if (m.type == "vod") shown = app.repo?.details(m)?.media ?: m
        } catch (e: CancellationException) { throw e } catch (e: Exception) { }
    }
    Box(Modifier.fillMaxSize()) {
        shown?.let { m ->
     if (m.backdrop.isNotEmpty()) AsyncImage(m.backdrop, null, Modifier.align(Alignment.TopEnd).fillMaxWidth(.62f).height(340.dp).fadeOut(side = true), contentScale = ContentScale.Crop, alpha = .8f)
     TintFrom(m.poster)
        }
        Column(Modifier.fillMaxSize().padding(top = 80.dp)) {
     Box(Modifier.height(150.dp).padding(horizontal = padH)) { cur?.let { m -> InfoPanel(shown?.takeIf { it.id == m.id } ?: m, if (shown?.id == m.id) epg else emptyList()) } }
     LazyColumn(Modifier.fillMaxWidth().weight(1f), state, PaddingValues(bottom = 40.dp)) {
         itemsIndexed(rows, key = { _, r -> r.key }) { i, r -> RowView(r, i) { cur = it; row = i } }
            }
        }
    }
}

private fun hm(ms: Long) = SimpleDateFormat("HH:mm", Locale.US).format(Date(ms))

@Composable
private fun InfoPanel(m: Media, epg: List<Epg>) {
    val p = LocalPal.current
    Column(Modifier.fillMaxWidth(.62f)) {
        Txt(m.title, 28, bold = true, lines = 1)
        if (m.live) {
            val l = epg.filter { it.end > System.currentTimeMillis() }
     val now = l.getOrNull(0)
            Txt(if (now != null) hm(now.start) + " – " + hm(now.end) + "  •  " + now.title else t("live_now"), 17, Modifier.padding(top = 6.dp), lines = 2)
     l.getOrNull(1)?.let { Txt(t("next") + " " + hm(it.start) + "  •  " + it.title, 15, Modifier.padding(top = 4.dp), color = p.sub, lines = 1) }
     Txt(t("hint_live"), 13, Modifier.padding(top = 8.dp), color = p.sub)
        } else {
            if (m.meta().isNotEmpty()) Txt(m.meta(), 15, Modifier.padding(top = 4.dp), color = p.sub, lines = 1)
     Txt(m.plot, 15, Modifier.padding(top = 6.dp), lines = 3)
        }
    }
}

/* ---------- Commun ---------- */
@Composable
private fun RowView(def: RowDef, index: Int, onFocus: (Media) -> Unit) {
    val app = LocalApp.current
    val p = LocalPal.current
    val cache = LocalRowCache.current
    var items by remember(def.key) { mutableStateOf(def.items ?: cache[def.key]) }
    var failed by remember { mutableStateOf(false) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(def.key, def.items, app.reload, tries) {
        if (def.items != null) { items = def.items; return@LaunchedEffect }
        cache[def.key]?.let { items = it; return@LaunchedEffect }
        failed = false
        try { items = def.load!!().also { cache[def.key] = it } } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = true }
    }
    val l = items
    if (l != null && l.isEmpty()) return
    val live = def.key.contains(":live") || l?.firstOrNull()?.live == true
    val w = if (TV) (if (live) 168.dp else 118.dp) else (if (live) 150.dp else 112.dp)
    val h = if (live) w / 1.6f else w * 1.5f
    Column(Modifier.padding(bottom = 10.dp)) {
        Txt(def.title, if (TV) 18 else 17, Modifier.padding(horizontal = padH).padding(top = 8.dp), bold = true, lines = 1)
        when {
     failed -> Box(Modifier.padding(horizontal = padH, vertical = 14.dp).height(h), Alignment.CenterStart) { Btn(t("retry"), Modifier.focusKey(def.key + "|retry")) { tries++ } }
     l == null -> Row(Modifier.padding(horizontal = padH, vertical = 10.dp).wrapContentWidth(Alignment.Start, unbounded = true), Arrangement.spacedBy(12.dp)) {
  repeat(9) { Box(Modifier.size(w, h).clip(RoundedCornerShape(10.dp)).background(p.card.copy(alpha = .6f))) }
     }
     else -> {
  val max = 60
                val more = l.size > max && def.more != null
                val rowState = rememberLazyListState()
                val nav = if (TV) rememberRowNav(rowState, w, minOf(l.size, max) + if (more) 1 else 0) else null
                LazyRow(Modifier.fillMaxWidth().then(nav?.keys ?: Modifier), rowState, PaddingValues(horizontal = padH, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      itemsIndexed(l.take(max)) { i, m ->
   MediaCard(m, l, def.key + "|" + m.id, (nav?.item(i) ?: Modifier).width(w), if (i == 0) index else -1, onFocus)
      }
      if (more) item { MoreCard(l.size, def.key + "|more", (nav?.item(max) ?: Modifier).size(w, h)) { def.more?.let { app.go(it) } } }
  }
     }
        }
    }
}

@Composable
private fun MoreCard(n: Int, key: String, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPal.current
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (foc) 1.07f else 1f, label = "more")
    Column(
        modifier.scale(scale).clip(RoundedCornerShape(10.dp)).background(if (foc) p.fg else p.fg.copy(alpha = .08f)).focusKey(key).press(src, onClick = onClick),
        Arrangement.Center, Alignment.CenterHorizontally
    ) {
        Txt(t("see_all"), 15, bold = true, color = if (foc) p.bg else p.fg, center = true)
        Txt(t("n_titles", "n" to n), 13, color = if (foc) p.bg else p.sub, center = true)
    }
}

private fun columns(live: Boolean): GridCells =
    if (TV) GridCells.Fixed(if (live) 5 else 7) else GridCells.Adaptive(if (live) 150.dp else 104.dp)

@Composable
private fun MediaGrid(title: String, groups: List<Pair<String, List<Media>>>, back: Boolean) {
    val app = LocalApp.current
    val state = rememberLazyGridState()
    TrackScroll { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 60 }
    val top = if (TV) (if (back) 32.dp else 88.dp) else statusBarHeight() + (if (back) 6.dp else 68.dp)
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
     columns(groups.all { g -> g.second.firstOrNull()?.live == true }), Modifier.fillMaxSize(), state,
     PaddingValues(start = padH, end = padH, top = top, bottom = if (TV) 40.dp else navBarHeight() + 84.dp),
     verticalArrangement = Arrangement.spacedBy(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (back && !TV) IconBtn(Icons.AutoMirrored.Filled.ArrowBack, t("cancel")) { app.back() }
                    Txt(title, 28, bold = true, lines = 1)
                }
            }
            groups.forEachIndexed { g, (name, l) ->
  if (name.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { Txt(name, 19, Modifier.padding(top = 8.dp), bold = true) }
  itemsIndexed(l) { i, m -> MediaCard(m, l, "g$g|" + m.id, order = if (g == 0 && i == 0) 0 else -1) }
     }
        }
        if (back && !TV) StatusStrip(LocalPal.current.bg.copy(alpha = if (app.scrolled) .94f else 0f))
    }
}

@Composable
fun GridPage(s: Screen.Grid) {
    val app = LocalApp.current
    var l by remember { mutableStateOf<List<Media>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(tries) {
        err = null
        try { l = app.repo?.streams(s.type, s.cat) } catch (e: CancellationException) { throw e } catch (e: Exception) { err = e.message ?: e.toString() }
    }
    val x = l
    if (err != null) Message(err!!) { tries++ } else if (x == null) Loading() else MediaGrid(s.title, listOf("" to x), true)
}

@Composable
fun MyListPage() {
    val app = LocalApp.current
    if (app.favs.isEmpty()) { Message(t("list_empty") + "\n" + t(if (TV) "list_how_tv" else "list_how_mob")); return }
    MediaGrid(t("nav_mylist"), listOf("vod", "series", "live").map { ty -> typeName(ty) to app.favs.filter { it.type == ty } }.filter { it.second.isNotEmpty() }, false)
}

@Composable
fun SearchPage() {
    val app = LocalApp.current
    val repo = app.repo ?: return
    var q by rememberSaveable { mutableStateOf("") }
    var res by remember { mutableStateOf<List<Pair<String, List<Media>>>?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q.trim().length < 2) { res = null; busy = false; return@LaunchedEffect }
        busy = true
        delay(450)
        res = withContext(Dispatchers.Default) { repo.search(q, app.hideAdult) }
        busy = false
    }
    val state = rememberLazyListState()
    TrackScroll { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 60 }
    LazyColumn(Modifier.fillMaxSize().imePadding(), state, PaddingValues(top = if (TV) 88.dp else statusBarHeight() + 68.dp, bottom = if (TV) 40.dp else navBarHeight() + 84.dp)) {
        item { Field(t("nav_search"), q, Modifier.padding(horizontal = padH).widthIn(max = 640.dp).focusKey("q", 0), last = true, onValue = { q = it }) }
        if (busy) item { Txt(t("searching"), 16, Modifier.padding(padH), color = LocalPal.current.sub) }
        else if (res != null && res!!.isEmpty()) item { Txt(t("no_result"), 16, Modifier.padding(padH), color = LocalPal.current.sub) }
        items(res ?: emptyList(), key = { it.first }) { (type, l) -> RowView(RowDef("find:$type", typeName(type), l), -1) {} }
    }
}

/** Bordure de sélection des éléments qui ne sont ni bouton ni affiche. */
fun Modifier.ring(on: Boolean, c: Color, r: Int = 12) = border(3.dp, if (on) c else Color.Transparent, RoundedCornerShape(r.dp))
