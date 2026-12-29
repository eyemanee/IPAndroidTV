package com.example.iptvplayer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import com.example.iptvplayer.*
import kotlinx.coroutines.delay

val Accent = Color(0xFFE50914)
val ProfileColors = listOf(0xFFE50914, 0xFF2F7DE1, 0xFFF2A516, 0xFF1FA463, 0xFF8B4FD8).map { Color(it) }

/** Couleurs de l'interface ; `light` va de 0 (sombre) à 1 (clair) pour animer le changement de thème. */
class Pal(val light: Float) {
    val bg = lerp(Color(0xFF0B0B0D), Color(0xFFF3F1EE), light)
    val fg = lerp(Color.White, Color(0xFF141414), light)
    val card = lerp(Color(0xFF1D1D21), Color(0xFFE2DFDB), light)
    val panel = lerp(Color(0xFF17171B), Color.White, light)
    val sub = lerp(Color(0xFFB4B4BA), Color(0xFF5C5A57), light)
}

val LocalPal = compositionLocalOf { Pal(0f) }
val LocalApp = staticCompositionLocalOf<AppState> { error("AppState absent") }
val LocalEntry = staticCompositionLocalOf<Entry> { error("Entry absent") }

val padH: Dp = if (TV) 48.dp else 16.dp

private fun icon(d: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    .addPath(PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black)).build()

object Ic {
    val home = Icons.Filled.Home
    val search = Icons.Filled.Search
    val settings = Icons.Filled.Settings
    val list = Icons.Filled.Favorite
    val play = Icons.Filled.PlayArrow
    val movies = icon("M18,4l2,4h-3l-2,-4h-2l2,4h-3l-2,-4H8l2,4H7L5,4H4C2.9,4 2,4.9 2,6v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V4H18z")
    val series = icon("M4,6H2v14c0,1.1 0.9,2 2,2h14v-2H4V6zM20,2H8C6.9,2 6,2.9 6,4v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V4C22,2.9 21.1,2 20,2zM12,14.5v-9l6,4.5L12,14.5z")
    val live = icon("M21,6h-7.6l3.3,-3.3L16,2l-4,4L8,2L7.3,2.7L10.6,6H3C1.9,6 1,6.9 1,8v12c0,1.1 0.9,2 2,2h18c1.1,0 2,-0.9 2,-2V8C23,6.9 22.1,6 21,6zM21,20H3V8h18V20zM9,10v8l7,-4L9,10z")
}

@Composable
fun Txt(
    s: String, size: Int = 16, modifier: Modifier = Modifier, bold: Boolean = false, color: Color = LocalPal.current.fg,
    lines: Int = Int.MAX_VALUE, center: Boolean = false
) = Text(
    s, modifier, color, fontSize = size.sp, lineHeight = (size * 1.35f).sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    maxLines = lines, overflow = TextOverflow.Ellipsis, textAlign = if (center) TextAlign.Center else TextAlign.Start
)

@Composable
fun Brand(size: Int) = Text("IPAndroidTV", color = Accent, fontSize = size.sp, fontWeight = FontWeight.Black, maxLines = 1)

/** Clic au doigt et à la télécommande ; appui long dans les deux cas. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.press(src: MutableInteractionSource, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier = composed {
    val state = remember { longArrayOf(0L, 0L) } // début de l'appui, appui long déjà fait
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLong)
    this
        .onPreviewKeyEvent { e ->
            if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onPreviewKeyEvent false
     val n = e.nativeKeyEvent
     if (e.type == KeyEventType.KeyDown) {
                if (n.repeatCount == 0) { state[0] = n.eventTime; state[1] = 0L }
  else if (state[0] > 0L && state[1] == 0L && n.eventTime - state[0] > 550L) long?.let { state[1] = 1L; it() }
     } else if (e.type == KeyEventType.KeyUp) {
  val ok = state[0] > 0L && state[1] == 0L
  state[0] = 0L
  if (ok) click()
     }
            true
        }
 .combinedClickable(interactionSource = src, indication = null, onLongClick = onLong, onClick = onClick)
}

/**
 * Télécommande : retient l'élément sélectionné de la page et lui redonne la sélection au retour.
 * order = 0 : sélectionné à l'ouverture ; 1, 2… : prend la place si les précédents n'existent pas.
 */
@Composable
fun Modifier.focusKey(key: String, order: Int = -1): Modifier {
    if (!TV) return this
    val e = LocalEntry.current
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!e.wantFocus) return@LaunchedEffect
        val saved = e.focusKey
        if (saved != key) {
     if (order < 0) return@LaunchedEffect
     delay(if (saved == null) order * 700L else 2500L + order * 200L)
        }
        delay(80)
        if (e.wantFocus && runCatching { fr.requestFocus() }.isSuccess) e.wantFocus = false
    }
    return this.focusRequester(fr).onFocusChanged { if (it.isFocused) e.focusKey = key }
}

@Composable
fun Btn(
    label: String, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false, selected: Boolean = false,
    danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit
) {
    val p = LocalPal.current
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    val down by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .96f else if (foc) 1.05f else 1f, label = "btn")
    val bg = when {
 foc && danger -> Accent
 foc -> p.fg
 primary -> Accent
 selected -> p.fg.copy(alpha = .22f)
 else -> p.fg.copy(alpha = .1f)
    }
    val fg = when { foc && danger -> Color.White; foc -> p.bg; primary -> Color.White; danger -> lerp(Accent, p.fg, .25f); else -> p.fg }
    Row(
        modifier.scale(scale).clip(RoundedCornerShape(10.dp)).background(bg)
     .press(src) { if (enabled) onClick() }.heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 10.dp),
        Arrangement.Center, Alignment.CenterVertically
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp), fg); Spacer(Modifier.width(8.dp)) }
        Txt(label, 16, bold = true, color = fg.copy(alpha = if (enabled) 1f else .5f), lines = 2, center = true)
    }
}

@Composable
fun IconBtn(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = LocalPal.current
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    Box(modifier.size(48.dp).clip(CircleShape).background(if (foc) p.fg else Color.Transparent).press(src, onClick = onClick), Alignment.Center) {
        Icon(icon, label, Modifier.size(24.dp), if (foc) p.bg else p.fg)
    }
}

@Composable
fun Avatar(p: Profile, size: Dp, modifier: Modifier = Modifier) = Box(
    modifier.size(size).clip(RoundedCornerShape(size / 6)).background(ProfileColors[p.color.mod(ProfileColors.size)]), Alignment.Center
) { Txt(p.name.trim().take(1).uppercase().ifEmpty { "?" }, (size.value * .45f).toInt(), bold = true, color = Color.White) }

@Composable
fun Field(
    label: String, value: String, modifier: Modifier = Modifier, password: Boolean = false, uri: Boolean = false, last: Boolean = false,
    onDone: () -> Unit = {}, onValue: (String) -> Unit
) {
    val p = LocalPal.current
    val fm = LocalFocusManagerCompat()
    var foc by remember { mutableStateOf(false) }
    Column(modifier) {
        if (label.isNotEmpty()) Txt(label, 14, Modifier.padding(bottom = 6.dp), color = p.sub)
        BasicTextField(
     value, onValue,
     Modifier.fillMaxWidth().onFocusChanged { foc = it.isFocused }.clip(RoundedCornerShape(10.dp)).background(p.panel)
  .border(2.dp, if (foc) p.fg else p.fg.copy(alpha = .18f), RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 14.dp),
     singleLine = true, textStyle = TextStyle(color = p.fg, fontSize = 17.sp), cursorBrush = SolidColor(Accent),
     visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
     keyboardOptions = KeyboardOptions(
  capitalization = KeyboardCapitalization.None, autoCorrect = false,
                keyboardType = if (password) KeyboardType.Password else if (uri) KeyboardType.Uri else KeyboardType.Text,
  imeAction = if (last) ImeAction.Done else ImeAction.Next
     ),
     keyboardActions = KeyboardActions(onNext = { fm.moveFocus(FocusDirection.Down) }, onDone = { fm.clearFocus(); onDone() })
        )
    }
}

@Composable
private fun LocalFocusManagerCompat(): FocusManager = androidx.compose.ui.platform.LocalFocusManager.current

/** Affiche de film / série ou logo de chaîne. */
@Composable
fun MediaCard(m: Media, list: List<Media>, key: String, modifier: Modifier = Modifier, order: Int = -1, onFocus: (Media) -> Unit = {}) {
    val app = LocalApp.current
    val p = LocalPal.current
    val src = remember { MutableInteractionSource() }
    val foc by src.collectIsFocusedAsState()
    val down by src.collectIsPressedAsState()
    val scale by animateFloatAsState(if (app.lowFx) 1f else if (down) .96f else if (foc) 1.07f else 1f, label = "card")
    var loaded by remember(m.poster) { mutableStateOf(false) }
    LaunchedEffect(foc) { if (foc) onFocus(m) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier.aspectRatio(if (m.live) 1.6f else 2f / 3f).scale(scale).clip(shape).background(p.card)
     .border(3.dp, if (foc) p.fg else Color.Transparent, shape)
     .focusKey(key, order).press(src, onLong = { app.toggleFav(m) }) { app.open(m, list) },
        Alignment.Center
    ) {
        if (!loaded) Txt(m.title, 13, Modifier.padding(10.dp), bold = true, color = p.sub, lines = 4, center = true)
        if (m.poster.isNotEmpty()) AsyncImage(
            m.poster, m.title, Modifier.fillMaxSize().padding(if (m.live) 14.dp else 0.dp),
     onState = { loaded = it is AsyncImagePainter.State.Success },
     contentScale = if (m.live) ContentScale.Fit else ContentScale.Crop
        )
        if (m.prog > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color.Black.copy(alpha = .6f))) {
     Box(Modifier.fillMaxWidth(m.prog / 100f).fillMaxHeight().background(Accent))
        }
        if (foc) Box(Modifier.matchParentSize().border(3.dp, p.fg, shape))
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) = Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator(color = Accent) }

@Composable
fun Message(s: String, modifier: Modifier = Modifier, retry: (() -> Unit)? = null) = Column(
    modifier.fillMaxSize().padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally
) {
    Txt(s, 18, color = LocalPal.current.sub, center = true)
    if (retry != null) { Spacer(Modifier.height(20.dp)); Btn(t("retry"), Modifier.focusKey("retry", 0), onClick = retry) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AskDialog(app: AppState) {
    val a = app.ask ?: return
    val p = LocalPal.current
    val fr = remember(a) { FocusRequester() }
    Dialog({ app.ask = null }) {
        Column(Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(16.dp)).background(p.panel).padding(24.dp)) {
     Txt(a.title, 21, bold = true)
     if (a.text.isNotEmpty()) Txt(a.text, 16, Modifier.padding(top = 10.dp), color = p.sub)
     if (a.progress) {
  Txt(if (app.updProgress >= 100) t("opening") else t("dl", "p" to app.updProgress), 16, Modifier.padding(vertical = 12.dp), color = p.sub)
  Box(Modifier.fillMaxWidth().height(6.dp).clip(CircleShape).background(p.fg.copy(alpha = .15f))) {
      Box(Modifier.fillMaxWidth(app.updProgress / 100f).fillMaxHeight().background(Accent))
  }
     }
     Spacer(Modifier.height(22.dp))
     FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
         a.buttons.forEachIndexed { i, b ->
      Btn(b.first, if (i == 0) Modifier.focusRequester(fr) else Modifier) { app.ask = null; b.second() }
  }
     }
        }
        if (TV) LaunchedEffect(a) { delay(120); runCatching { fr.requestFocus() } }
    }
}

/** Dégradé utilisé par « Bienvenue ». */
val HelloBrush = Brush.linearGradient(listOf(Color(0xFFFF8A5B), Accent, Color(0xFFFF4D6D), Color(0xFFFFC371)))
