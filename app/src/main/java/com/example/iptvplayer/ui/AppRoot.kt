package com.example.iptvplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.iptvplayer.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AppRoot(app: AppState) {
    val light by animateFloatAsState(if (app.light) 1f else 0f, tween(450), label = "theme")
    val pal = remember(light) { Pal(light) }
    CompositionLocalProvider(
        LocalApp provides app, LocalPal provides pal, LocalContentColor provides pal.fg,
        LocalLayoutDirection provides if (I18n.rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {
        BackHandler { app.back() }
        val bar by animateColorAsState(app.tint?.let { tone(it, if (app.light) 1f else 0f) } ?: pal.bg, tween(700), label = "bar")
        // Si l'on se déplace déjà dans le menu, la fin du chargement ne doit pas reprendre la sélection
        val held = remember { booleanArrayOf(false) }
        Box(Modifier.fillMaxSize().background(pal.bg).onFocusChanged { held[0] = it.hasFocus }.onPreviewKeyEvent { e ->
            if (TV && held[0] && e.type == KeyEventType.KeyDown && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight)) app.top?.wantFocus = false
            false
        }) {
     // La teinte part du tout haut de l'écran, derrière la barre d'état
     Box(Modifier.fillMaxWidth().height(if (TV) 420.dp else 520.dp).background(Brush.verticalGradient(listOf(bar, pal.bg))))
     if (!TV) SystemIcons(bar, pal.bg)
     val top = app.top
     if (top == null) Box(Modifier.fillMaxSize(), Alignment.Center) { Brand(if (TV) 44 else 34) }
            else {
         Pages(app, top, bar)
  val tab = top.screen as? Screen.Tab
  if (TV) { if (tab != null) TvBar(app, tab.name) }
  else {
      if (tab != null) { PhoneBar(app, bar); BottomBar(app, tab.name, Modifier.align(Alignment.BottomCenter)) }
  }
            }
     app.toast?.let {
                Box(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = if (TV) 40.dp else 88.dp)
      .clip(CircleShape).background(pal.fg).padding(horizontal = 22.dp, vertical = 12.dp)) { Txt(it, 15, bold = true, color = pal.bg) }
            }
     AskDialog(app)
        }
    }
}

@Composable
private fun Pages(app: AppState, top: Entry, bar: Color) {
    val holder = rememberSaveableStateHolder()
    AnimatedContent(
        top, Modifier.fillMaxSize(), contentKey = { it.id }, label = "page",
        transitionSpec = {
     if (app.lowFx) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(260)) + scaleIn(tween(260), .98f)) togetherWith fadeOut(tween(160))
        }
    ) { e ->
        CompositionLocalProvider(LocalEntry provides e) {
            holder.SaveableStateProvider(e.id) {
         when (val s = e.screen) {
                    Screen.Welcome -> WelcomePage()
      is Screen.LangPick -> LangPage(s.settings)
                    is Screen.ThemePick -> ThemePage(s.settings)
      Screen.UiPick -> UiPage()
      Screen.How -> HowPage()
                    Screen.Pair -> PairPage()
      Screen.Login -> LoginPage()
                    is Screen.Profiles -> ProfilesPage(s.manage)
      is Screen.ProfileEdit -> ProfileEditPage(s.id)
      Screen.AccountList -> AccountsPage()
      is Screen.Tab -> when (s.name) {
   "search" -> SearchPage()
                        "mylist" -> MyListPage()
   "settings" -> SettingsPage()
   else -> RowsPage(s.name, bar)
      }
      is Screen.Grid -> GridPage(s)
                    is Screen.Detail -> DetailPage(s.m, bar)
  }
     }
        }
    }
    LaunchedEffect(top.id) {
        // Pages sans affiche : la barre d'état reprend la couleur du fond
        val s = top.screen
        val tinted = s is Screen.Detail || (s is Screen.Tab && s.name in listOf("home", "movies", "series") ) || (TV && s is Screen.Tab && s.name == "live")
        if (!tinted) app.tint = null
    }
}

private val TABS = listOf("home" to "nav_home", "series" to "nav_series", "movies" to "nav_movies", "live" to "nav_live", "mylist" to "nav_mylist")
private fun tabIcon(n: String): ImageVector = when (n) {
    "home" -> Ic.home; "series" -> Ic.series; "movies" -> Ic.movies; "live" -> Ic.live; "mylist" -> Ic.list; "search" -> Ic.search; else -> Ic.settings
}

/** Téléphone : l'en-tête et la barre d'état ne forment qu'un seul bloc, qui se resserre et se remplit au défilement. */
@Composable
private fun PhoneBar(app: AppState, bar: Color) {
    val p = LocalPal.current
    val fill by animateFloatAsState(if (app.scrolled) .96f else 0f, tween(280), label = "fill")
    val h by animateDpAsState(if (app.scrolled) 48.dp else 60.dp, tween(280), label = "height")
    val zoom by animateFloatAsState(if (app.scrolled) .86f else 1f, tween(280), label = "zoom")
    Row(
        Modifier.fillMaxWidth().background(lerp(p.bg, bar, .75f).copy(alpha = fill)).statusBarsPadding().height(h).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.weight(1f)) { Box(Modifier.scale(zoom)) { Brand(23) } }
        IconBtn(Ic.search, t("nav_search")) { app.root(Screen.Tab("search")) }
        IconBtn(Ic.settings, t("nav_settings")) { app.root(Screen.Tab("settings")) }
        app.prof?.let { ProfileButton(it) { app.go(Screen.Profiles()) } }
    }
}

@Composable
private fun ProfileButton(p: Profile, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(if (foc) LocalPal.current.fg else Color.Transparent)
        .press(src, onClick = onClick), Alignment.Center) { Avatar(p, 34.dp) }
}

@Composable
private fun BottomBar(app: AppState, cur: String, modifier: Modifier) {
    val p = LocalPal.current
    Row(modifier.fillMaxWidth().background(p.panel.copy(alpha = .97f)).navigationBarsPadding().height(64.dp)) {
        TABS.forEach { (n, label) ->
     val on = n == cur
     val src = remember { MutableInteractionSource() }
     Column(Modifier.weight(1f).fillMaxHeight().press(src) { if (!on) app.root(Screen.Tab(n)) }, Arrangement.Center, Alignment.CenterHorizontally) {
                Icon(tabIcon(n), null, Modifier.size(24.dp), if (on) p.fg else p.sub)
  Txt(if (n == "live") t("live_now") else t(label), 12, Modifier.padding(horizontal = 2.dp), bold = on, color = if (on) p.fg else p.sub, lines = 1)
     }
        }
    }
}

@Composable
private fun TvBar(app: AppState, cur: String) {
    val p = LocalPal.current
    var clock by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { while (true) { clock = SimpleDateFormat("HH:mm", Locale.US).format(Date()); delay(5000) } }
    Row(Modifier.fillMaxWidth().height(76.dp).padding(horizontal = padH), verticalAlignment = Alignment.CenterVertically) {
        Brand(22)
        Row(Modifier.weight(1f), Arrangement.Center, Alignment.CenterVertically) {
     (listOf("search" to "nav_search") + TABS + ("settings" to "nav_settings")).forEach { (n, label) ->
         val src = remember { MutableInteractionSource() }
         val foc by src.collectIsFocusedAsState()
                val iconOnly = n == "search" || n == "settings"
  Box(
      Modifier.padding(horizontal = 2.dp).clip(CircleShape).background(if (foc) p.fg else if (n == cur) p.fg.copy(alpha = .16f) else Color.Transparent)
                        .press(src) { app.root(Screen.Tab(n)) }.padding(horizontal = if (iconOnly) 10.dp else 15.dp, vertical = 8.dp), Alignment.Center
  ) {
      val c = if (foc) p.bg else if (n == cur) p.fg else p.sub
                    if (iconOnly) Icon(tabIcon(n), t(label), Modifier.size(20.dp), c) else Txt(t(label), 15, bold = true, color = c, lines = 1)
  }
     }
        }
        Txt(clock, 16, Modifier.padding(end = 10.dp), bold = true, color = p.sub)
        app.prof?.let { ProfileButton(it) { app.go(Screen.Profiles()) } }
    }
}
