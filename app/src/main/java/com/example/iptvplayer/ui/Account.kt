package com.example.iptvplayer.ui

import android.graphics.Bitmap
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.iptvplayer.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Page centrée (accueil, choix, profils) ; défile si l'écran est trop petit. */
@Composable
private fun Center(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize().systemBarsPadding().imePadding(), Alignment.Center) {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(horizontal = padH, vertical = 24.dp).widthIn(max = 920.dp),
        Arrangement.Center, Alignment.CenterHorizontally, content
    )
}

/* ---------- Premier lancement ---------- */
@Composable
fun WelcomePage() {
    val app = LocalApp.current
    var i by remember { mutableIntStateOf(I18n.langs.indexOfFirst { it.c == I18n.lang }.coerceAtLeast(0)) }
    LaunchedEffect(Unit) { while (true) { delay(2600); i = (i + 1) % I18n.langs.size } }
    Box(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp)) {
        Box(Modifier.align(Alignment.TopCenter).padding(top = 16.dp)) { Brand(22) }
        AnimatedContent(i, Modifier.align(Alignment.Center).fillMaxWidth(), contentAlignment = Alignment.Center, label = "hello", transitionSpec = {
            (fadeIn(tween(900)) + slideInVertically(tween(900)) { it / 5 }) togetherWith fadeOut(tween(450))
        }) { n ->
            Text(I18n.langs[n].hi, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, style = TextStyle(
  brush = HelloBrush, fontWeight = FontWeight.ExtraBold, fontSize = if (TV) 84.sp else 46.sp, lineHeight = if (TV) 110.sp else 62.sp))
        }
        Btn(I18n.get(I18n.langs[i].c, "start"), Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp).widthIn(min = 220.dp).focusKey("start", 0), primary = true) {
            app.go(Screen.LangPick(false))
        }
    }
}

@Composable
fun LangPage(settings: Boolean) {
    val app = LocalApp.current
    Center {
        Txt(t("ob_lang"), if (TV) 36 else 28, Modifier.padding(bottom = 26.dp), bold = true, center = true)
        val per = if (TV) 3 else 2
        I18n.langs.chunked(per).forEach { row ->
     Row(Modifier.padding(bottom = 12.dp), Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)) {
         row.forEach { l ->
      val on = l.c == I18n.lang
                    Btn(l.n, Modifier.width(if (TV) 230.dp else 160.dp).focusKey("lang:" + l.c, if (on) 0 else -1), selected = on) {
   I18n.set(l.c)
   if (settings) app.back() else app.go(Screen.ThemePick(false))
                    }
  }
     }
        }
    }
}

@Composable
private fun Tile(title: String, sub: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit, art: @Composable BoxScope.() -> Unit) {
    val p = LocalPal.current
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(p.panel).ring(foc || selected, if (foc) p.fg else Accent, 18).press(src, onClick = onClick).padding(16.dp)) {
        Box(Modifier.fillMaxWidth().height(if (TV) 130.dp else 96.dp), Alignment.Center, content = art)
        Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
     Txt(title, 18, Modifier.weight(1f), bold = true)
     if (selected) Icon(Icons.Filled.Check, null, Modifier.size(22.dp), Accent)
        }
        if (sub.isNotEmpty()) Txt(sub, 14, color = p.sub)
    }
}

@Composable
fun ThemePage(settings: Boolean) {
    val app = LocalApp.current
    Center {
        Txt(t("ob_theme"), if (TV) 36 else 28, bold = true, center = true)
        Txt(t("ob_theme_sub"), 16, Modifier.padding(top = 8.dp, bottom = 26.dp), color = LocalPal.current.sub, center = true)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
     listOf(false, true).forEach { light ->
                val p = remember { Pal(if (light) 1f else 0f) }
                Tile(t(if (light) "light" else "dark"), "", app.light == light,
      (if (TV) Modifier.width(280.dp) else Modifier.weight(1f)).focusKey("th:$light", if (app.light == light) 0 else -1), { app.setPrefs(light = light) }) {
      Column(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(p.bg).padding(14.dp), Arrangement.spacedBy(9.dp, Alignment.Bottom)) {
          listOf(.45f to Accent, .85f to p.card, .65f to p.card).forEach { (w, c) -> Box(Modifier.fillMaxWidth(w).height(11.dp).clip(CircleShape).background(c)) }
      }
  }
     }
        }
        Spacer(Modifier.height(30.dp))
        Btn(t("next_btn"), Modifier.widthIn(min = 220.dp).focusKey("next"), primary = true) { if (settings) app.back() else app.go(Screen.UiPick) }
    }
}

@Composable
fun UiPage() {
    val app = LocalApp.current
    Center {
        Txt(t("ui_title"), if (TV) 36 else 28, Modifier.padding(bottom = 26.dp), bold = true, center = true)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            val w = if (TV) Modifier.width(300.dp) else Modifier.weight(1f)
            Tile(t("ui_native"), t("ui_native_sub"), false, w.focusKey("native", 0), { app.finishOnboarding() }) {
                Icon(Ic.home, null, Modifier.size(64.dp), LocalPal.current.fg)
            }
            Tile(t("ui_web"), t("ui_web_sub"), false, w.focusKey("web"), { app.useWeb() }) {
                Icon(Ic.series, null, Modifier.size(64.dp), LocalPal.current.fg)
            }
        }
    }
}

@Composable
fun HowPage() {
    val app = LocalApp.current
    Center {
        Txt(t("ob_how"), 34, bold = true, center = true)
        Txt(t("ob_how_sub"), 17, Modifier.padding(top = 8.dp, bottom = 28.dp), color = LocalPal.current.sub, center = true)
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
     val art: @Composable (ImageVector) -> Unit = { Icon(it, null, Modifier.size(72.dp), LocalPal.current.fg) }
     Tile(t("ob_phone"), t("ob_phone_sub"), false, Modifier.width(300.dp).focusKey("phone", 0), { app.go(Screen.Pair) }) { art(Icons.Filled.Phone) }
     Tile(t("ob_remote"), "", false, Modifier.width(300.dp).focusKey("remote"), { app.go(Screen.Login) }) { art(Icons.Filled.Settings) }
        }
    }
}

/* ---------- Appairage par téléphone ---------- */
private fun qr(text: String): Bitmap {
    val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 1))
    val px = IntArray(m.width * m.height) { if (m.get(it % m.width, it / m.width)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
    return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
}

@Composable
fun PairPage() {
    val app = LocalApp.current
    val p = LocalPal.current
    DisposableEffect(Unit) { app.pairStart(); onDispose { app.pairStop() } }
    val info = app.pair
    val color = when (app.pairState) { "ok" -> Color(0xFF1FA463); "err" -> Color(0xFFFF6B6B); else -> p.fg }
    Center {
        Txt(t("ob_how"), 32, bold = true, center = true)
        Row(Modifier.padding(vertical = 20.dp).clip(RoundedCornerShape(12.dp)).background(p.fg.copy(alpha = .06f)).padding(6.dp), Arrangement.spacedBy(6.dp)) {
     Btn(t("use_phone"), Modifier.focusKey("phone", 0), selected = true) {}
     Btn(t("use_remote"), Modifier.focusKey("remote")) { app.go(Screen.Login) }
        }
        if (info != null && info.url.isNotEmpty()) {
     Row(horizontalArrangement = Arrangement.spacedBy(48.dp)) {
  Step(1, t("pair_s1") + " " + t("pair_s2")) {
                    val img = remember(info.url) { qr(info.url).asImageBitmap() }
      Image(img, null, Modifier.size(190.dp).clip(RoundedCornerShape(12.dp)), filterQuality = FilterQuality.None)
      Txt(info.url, 16, Modifier.padding(top = 10.dp), bold = true, center = true)
  }
  Step(2, t("pair_code")) {
      Box(Modifier.height(190.dp), Alignment.Center) {
   Column(horizontalAlignment = Alignment.CenterHorizontally) {
       Text(info.code, color = p.fg, fontSize = 52.sp, fontWeight = FontWeight.Black, fontFamily = FontFamily.Monospace)
       Txt(app.pairMsg, 17, Modifier.padding(top = 14.dp), bold = true, color = color, center = true)
   }
                    }
                }
     }
     Txt(t("pair_local"), 14, Modifier.padding(top = 18.dp), color = p.sub, center = true)
        } else if (app.pairMsg.isNotEmpty()) {
     Txt(app.pairMsg, 18, Modifier.padding(vertical = 20.dp), bold = true, color = color, center = true)
     Btn(t("retry"), Modifier.focusKey("retry")) { app.pairStart() }
        }
    }
}

@Composable
private fun Step(n: Int, text: String, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.width(370.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    val p = LocalPal.current
    Row(Modifier.heightIn(min = 76.dp).padding(bottom = 14.dp)) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(p.fg), Alignment.Center) { Txt("$n", 16, bold = true, color = p.bg) }
        Txt(text, 16, Modifier.padding(start = 12.dp))
    }
    content()
}

/* ---------- Connexion ---------- */
@Composable
fun LoginPage() {
    val app = LocalApp.current
    var m3u by rememberSaveable { mutableStateOf(false) }
    var server by rememberSaveable { mutableStateOf("") }
    var user by rememberSaveable { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun submit() {
        if (busy) return
        busy = true; err = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { if (m3u) Accounts.m3u(url, name) else Accounts.xtream(server, user, pass, name) } }
     busy = false
     r.onSuccess { app.addAccount(it) }.onFailure { err = t("error", "m" to (it.message ?: it.toString())) }
        }
    }
    Center {
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
     Brand(24)
     Txt(t("add_acc"), 30, bold = true)
     Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
  Btn("Xtream Codes", Modifier.focusKey("xt", 0), selected = !m3u) { m3u = false }
  Btn(t("m3u_link"), Modifier.focusKey("m3u"), selected = m3u) { m3u = true }
     }
     if (m3u) Field(t("f_url"), url, uri = true) { url = it }
     else {
                Field(t("f_server"), server, uri = true) { server = it }
  Field(t("f_user"), user) { user = it }
  Field(t("f_pass"), pass, password = true) { pass = it }
     }
            Field(t("f_name"), name, last = true, onDone = { submit() }) { name = it }
     if (err.isNotEmpty()) Txt(err, 15, bold = true, color = Color(0xFFFF6B6B))
     Btn(t(if (busy) "connecting" else "connect"), Modifier.fillMaxWidth().focusKey("go"), primary = true, enabled = !busy) { submit() }
     Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
         if (TV) Btn(t("use_phone"), Modifier.focusKey("phone")) { app.go(Screen.Pair) }
  if (app.accounts.isNotEmpty()) Btn(t("cancel"), Modifier.focusKey("cancel")) { app.back() }
     }
        }
    }
}

/* ---------- Profils ---------- */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilesPage(manage: Boolean) {
    val app = LocalApp.current
    val p = LocalPal.current
    Center {
        Txt(t(if (manage) "manage_prof" else "who"), if (TV) 38 else 30, Modifier.padding(bottom = 32.dp), bold = true, center = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            app.profiles.forEachIndexed { i, x ->
  ProfileTile(x.name, if (x.kids) t("kid") else "", "prof:" + x.id, i, { if (manage) app.go(Screen.ProfileEdit(x.id)) else app.pickProfile(x) }) {
      Avatar(x, if (TV) 128.dp else 104.dp)
      if (manage) Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .45f)), Alignment.Center) { Icon(Icons.Filled.Edit, null, Modifier.size(34.dp), Color.White) }
  }
     }
     if (app.profiles.size < MAX_PROFILES) ProfileTile(t("add"), "", "prof:add", 9, { app.go(Screen.ProfileEdit(null)) }) {
                Box(Modifier.size(if (TV) 128.dp else 104.dp).background(p.fg.copy(alpha = .1f)), Alignment.Center) { Icon(Icons.Filled.Add, null, Modifier.size(46.dp), p.sub) }
     }
        }
        Row(Modifier.padding(top = 36.dp), Arrangement.spacedBy(12.dp)) {
     Btn(t(if (manage) "done" else "manage_prof"), Modifier.focusKey("manage")) { if (manage) app.back() else app.go(Screen.Profiles(true)) }
     Btn(t("accounts"), Modifier.focusKey("accounts")) { app.go(Screen.AccountList) }
        }
        Txt((app.acc?.name ?: "") + "  •  " + t("n_prof", "n" to app.profiles.size, "m" to MAX_PROFILES), 13, Modifier.padding(top = 18.dp), color = p.sub, center = true)
    }
}

@Composable
private fun ProfileTile(name: String, sub: String, key: String, order: Int, onClick: () -> Unit, art: @Composable BoxScope.() -> Unit) {
    val p = LocalPal.current
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    Column(Modifier.width(if (TV) 136.dp else 112.dp).focusKey(key, order).press(src, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.ring(foc, p.fg, 24).padding(4.dp).clip(RoundedCornerShape(21.dp)), content = art)
        Txt(name, 16, Modifier.padding(top = 8.dp), bold = foc, color = if (foc) p.fg else p.sub, lines = 1, center = true)
        if (sub.isNotEmpty()) Txt(sub, 13, color = p.sub)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileEditPage(id: String?) {
    val app = LocalApp.current
    val old = remember { app.profiles.firstOrNull { it.id == id } }
    var name by rememberSaveable { mutableStateOf(old?.name ?: "") }
    var color by rememberSaveable { mutableIntStateOf(old?.color ?: (app.profiles.size % ProfileColors.size)) }
    var kids by rememberSaveable { mutableStateOf(old?.kids ?: false) }
    Center {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth(), Arrangement.spacedBy(18.dp)) {
     Txt(t(if (old == null) "new_prof" else "edit_prof"), 30, bold = true)
     Field(t("name"), name, last = true) { name = it.take(20) }
     Txt(t("color"), 14, color = LocalPal.current.sub)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ProfileColors.forEachIndexed { i, c ->
      val src = remember { MutableInteractionSource() }
      val foc by src.collectIsFocusedAsState()
      Box(Modifier.ring(foc, LocalPal.current.fg, 14).padding(5.dp).size(46.dp).clip(RoundedCornerShape(10.dp)).background(c)
          .focusKey("c$i", if (i == color) 0 else -1).press(src) { color = i }, Alignment.Center) { if (i == color) Icon(Icons.Filled.Check, null, Modifier.size(26.dp), Color.White) }
                }
     }
     Btn(t("kids_prof", "v" to t(if (kids) "yes" else "no")), Modifier.focusKey("kids"), selected = kids) { kids = !kids }
     FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
  Btn(t("save"), Modifier.focusKey("save"), primary = true) { app.saveProfile(old?.id, name, color, kids) }
  Btn(t("cancel"), Modifier.focusKey("cancel")) { app.back() }
  if (old != null && app.profiles.size > 1) Btn(t("del"), Modifier.focusKey("del"), danger = true) {
      app.ask = Ask(t("del_q", "n" to old.name), t("del_prof_txt"), listOf(t("del") to { app.deleteProfile(old) }, t("cancel") to {}))
  }
     }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountsPage() {
    val app = LocalApp.current
    Center {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth(), Arrangement.spacedBy(14.dp)) {
     Txt(t("accounts"), 30, bold = true)
     app.accounts.forEachIndexed { i, a ->
  val kind = if (a.xtream) "Xtream Codes" else t(if (a.file.isNotEmpty()) "m3u_file" else "m3u_link")
  FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn(a.name + " · " + kind, Modifier.focusKey("a:" + a.id, i), selected = a.id == app.acc?.id) { app.switchAccount(a) }
      Btn(t("del"), Modifier.focusKey("d:" + a.id), danger = true) {
   app.ask = Ask(t("del_acc_q"), a.name + "\n" + t("del_acc_txt"), listOf(t("del") to { app.deleteAccount(a) }, t("cancel") to {}))
      }
  }
     }
     Btn(t("add_acc"), Modifier.focusKey("add"), Icons.Filled.Add) { app.go(if (TV) Screen.How else Screen.Login) }
        }
    }
}

/* ---------- Réglages ---------- */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Section(title: String, note: String = "", content: @Composable FlowRowScope.() -> Unit) {
    val p = LocalPal.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.panel.copy(alpha = .8f)).padding(18.dp), Arrangement.spacedBy(12.dp)) {
        Txt(title, 18, bold = true)
        if (note.isNotEmpty()) Txt(note, 14, color = p.sub)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsPage() {
    val app = LocalApp.current
    val a = app.acc ?: return
    val prof = app.prof ?: return
    val scroll = rememberScrollState()
    TrackScroll { scroll.value > 60 }
    Column(
        Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = padH)
     .padding(top = if (TV) 88.dp else statusBarHeight() + 68.dp, bottom = if (TV) 40.dp else navBarHeight() + 84.dp),
        Arrangement.spacedBy(14.dp)
    ) {
        Txt(t("nav_settings"), 28, bold = true)
        Section(t("profile_x", "n" to prof.name)) {
     Btn(t("switch_prof"), Modifier.focusKey("switch", 0)) { app.go(Screen.Profiles()) }
     Btn(t("edit_this"), Modifier.focusKey("edit")) { app.go(Screen.ProfileEdit(prof.id)) }
        }
        val until = if (a.exp > 0) t("valid_until", "d" to DateFormat.getDateInstance(DateFormat.LONG, Locale.forLanguageTag(I18n.info.loc)).format(Date(a.exp * 1000))) else ""
        Section(t("account_x", "n" to a.name), until) {
     Btn(t("manage_acc"), Modifier.focusKey("acc")) { app.go(Screen.AccountList) }
     Btn(t("reload"), Modifier.focusKey("reload")) { app.reloadLists() }
        }
        Section(t("display"), t("anim_hint")) {
            Btn(t("language") + " : " + I18n.info.n, Modifier.focusKey("lang")) { app.go(Screen.LangPick(true)) }
     Btn(t("theme") + " : " + t(if (app.light) "light" else "dark"), Modifier.focusKey("theme")) { app.go(Screen.ThemePick(true)) }
     Btn(t("anims", "v" to t(if (app.lowFx) "reduced" else "enabled")), Modifier.focusKey("fx")) { app.setPrefs(lowFx = !app.lowFx) }
        }
        Section(t("ui_title"), t("ui_native") + " : " + t("ui_native_sub") + "\n" + t("ui_web") + " : " + t("ui_web_sub")) {
            Btn("✓ " + t("ui_native"), Modifier.focusKey("uiNative"), selected = true) {}
            Btn(t("ui_web"), Modifier.focusKey("uiWeb")) { app.useWeb() }
        }
        Section(t("sec_play"), t("fmt_hint") + (if (TV) "" else "\n" + t("swipe_hint"))) {
     Btn(t("live_fmt", "v" to if (app.fmt == "ts") "MPEG-TS" else "HLS (m3u8)"), Modifier.focusKey("fmt")) { app.setPrefs(fmt = if (app.fmt == "ts") "m3u8" else "ts") }
     Btn(t("adult", "v" to t(if (app.adult) "visible" else "hidden")), Modifier.focusKey("adult")) { app.setPrefs(adult = !app.adult) }
        }
        Section(t("prof_data")) {
     Btn(t("clear_hist"), Modifier.focusKey("hist")) { app.ask = Ask(t("clear_hist_q"), t("clear_hist_txt"), listOf(t("clear") to { app.clearHist() }, t("cancel") to {})) }
     Btn(t("empty_list"), Modifier.focusKey("favs")) { app.ask = Ask(t("empty_list_q"), "", listOf(t("empty") to { app.clearFavs() }, t("cancel") to {})) }
        }
        Section(t("updates"), t("installed", "v" to BuildConfig.VERSION_NAME, "e" to t(if (TV) "ed_tv" else "ed_mob"))) {
     Btn(t("check_upd"), Modifier.focusKey("upd")) { app.checkUpdate(true) }
        }
        Section(t("about"), "IPAndroidTV · " + t("about_alpha") + "\n" + t("made_by") + " Eyemane\n" + t("about_disc")) {
     Btn("aymane.one", Modifier.focusKey("site")) { app.openUrl("https://aymane.one") }
     Btn("GitHub", Modifier.focusKey("git")) { app.openUrl("https://github.com/$REPO") }
        }
    }
}
