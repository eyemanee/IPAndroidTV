package com.example.iptvplayer

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

val TV: Boolean = BuildConfig.FLAVOR == "tv"
const val REPO = "eyemanee/IPAndroidTV"
const val MAX_PROFILES = 5

sealed class Screen {
    data object Welcome : Screen()
    data class LangPick(val settings: Boolean) : Screen()
    data class ThemePick(val settings: Boolean) : Screen()
    data object UiPick : Screen()
    data object How : Screen()
    data object Pair : Screen()
    data object Login : Screen()
    data class Profiles(val manage: Boolean = false) : Screen()
    data class ProfileEdit(val id: String?) : Screen()
    data object AccountList : Screen()
    data class Tab(val name: String) : Screen()
    data class Grid(val type: String, val cat: String, val title: String) : Screen()
    data class Detail(val m: Media) : Screen()
}

/** Une page ouverte ; retient l'élément sélectionné pour le retrouver au retour. */
class Entry(val id: Int, val screen: Screen) {
    var focusKey: String? = null
    var wantFocus = true
}

class Ask(val title: String, val text: String, val buttons: List<Pair<String, () -> Unit>>, val progress: Boolean = false)

class PairInfo(val url: String = "", val token: String = "", val err: String = "") {
    val code: String get() = token.uppercase().let { if (it.length == 6) it.take(3) + "-" + it.drop(3) else it }
}

class AppState(private val act: MainActivity) {
    val scope = MainScope()
    val playlists = File(act.filesDir, "playlists")

    /* ---------- État affiché ---------- */
    val stack = mutableStateListOf<Entry>()
    private var nextId = 0
    var accounts by mutableStateOf(listOf<Account>()); private set
    var acc by mutableStateOf<Account?>(null); private set
    var profiles by mutableStateOf(listOf<Profile>()); private set
    var prof by mutableStateOf<Profile?>(null); private set
    var favs by mutableStateOf(listOf<Media>()); private set
    var hist by mutableStateOf(listOf<Media>()); private set
    var rev by mutableIntStateOf(0); private set      // progression de lecture relue au retour du lecteur
    var reload by mutableIntStateOf(0); private set   // listes à recharger
    var ask by mutableStateOf<Ask?>(null)
    var toast by mutableStateOf<String?>(null); private set
    var updProgress by mutableIntStateOf(0); private set
    var repo: Repo? = null; private set

    /** Teinte de la barre d'état : couleur dominante de l'image affichée, ou null pour le fond normal. */
    var tint by mutableStateOf<Color?>(null)
    var scrolled by mutableStateOf(false)

    /* ---------- Préférences ---------- */
    var light by mutableStateOf(false); private set
    var lowFx by mutableStateOf(false); private set
    var adult by mutableStateOf(false); private set
    var fmt by mutableStateOf("ts"); private set
    val hideAdult get() = !adult || prof?.kids == true

    private fun loadPrefs() {
        val p = Store.obj("prefs")
        light = p.s("theme") == "light"
        lowFx = p.optBoolean("lowfx")
        adult = p.optBoolean("adult")
        fmt = if (p.s("fmt") == "m3u8") "m3u8" else "ts"
    }
    fun setPrefs(light: Boolean = this.light, lowFx: Boolean = this.lowFx, adult: Boolean = this.adult, fmt: String = this.fmt) {
        this.light = light; this.lowFx = lowFx; this.adult = adult; this.fmt = fmt
        Store.put("prefs", JSONObject().put("theme", if (light) "light" else "dark").put("lowfx", lowFx).put("adult", adult).put("fmt", fmt))
    }

    /* ---------- Démarrage ---------- */
    fun boot() {
        I18n.load()
        loadPrefs()
        accounts = Store.arr("accounts").objects().map { Account.of(it) }
        val saved = Store.str("accId")
        val a = accounts.firstOrNull { it.id == saved } ?: accounts.firstOrNull()
        when {
     !Store.bool("onboarded") -> root(Screen.Welcome)
     a == null -> root(addScreen())
     else -> switchAccount(a)
        }
        if (Store.bool("onboarded")) scope.launch { delay(3000); checkUpdate(false) }
    }
    private fun addScreen() = if (TV) Screen.How else Screen.Login

    fun finishOnboarding() {
        Store.put("onboarded", true)
        val a = accounts.firstOrNull()
        if (a != null) switchAccount(a) else root(addScreen())
    }

    /* ---------- Navigation ---------- */
    val top: Entry? get() = stack.lastOrNull()
    fun go(s: Screen) { scrolled = false; stack.add(Entry(nextId++, s)) }
    fun root(s: Screen) {
        scrolled = false
        tint = null
        stack.add(Entry(nextId++, s))
        while (stack.size > 1) stack.removeAt(0)
    }
    fun back() {
        val s = top?.screen
        if (stack.size > 1) {
     scrolled = false
            stack.removeAt(stack.size - 1)
     top?.wantFocus = true
        } else if (s is Screen.Profiles && s.manage) root(Screen.Profiles())
        else if (s is Screen.Tab && s.name != "home") root(Screen.Tab("home"))
        else ask = Ask(t("quit_q"), "", listOf(t("quit") to { act.finish() }, t("cancel") to {}))
    }
    private var toastJob: Job? = null
    fun toast(s: String) {
        toastJob?.cancel()
        toast = s
        toastJob = scope.launch { delay(2200); toast = null }
    }

    /* ---------- Comptes et profils ---------- */
    private fun saveAccounts() = Store.put("accounts", JSONArray(accounts.map { it.json() }))
    private fun saveProfiles() = Store.put("profiles:" + acc?.id, JSONArray(profiles.map { it.json() }))
    private fun pk(k: String) = "p:${acc?.id}:${prof?.id}:$k"
    private val progPrefix get() = "${acc?.id}:${prof?.id}:"

    fun switchAccount(a: Account) {
        acc = a
        prof = null
        repo = Repo(a, playlists)
        Store.put("accId", a.id)
        profiles = Store.arr("profiles:" + a.id).objects().map { Profile.of(it) }
        if (profiles.isEmpty()) {
     profiles = listOf(Profile("p" + System.currentTimeMillis(), t("profile") + " 1", 0, false))
     saveProfiles()
        }
        root(Screen.Profiles())
        top?.focusKey = "prof:" + Store.str("lastProf:" + a.id)
    }
    fun addAccount(a: Account) {
        accounts = accounts + a
        saveAccounts()
        switchAccount(a)
    }
    fun deleteAccount(a: Account) {
        accounts = accounts.filter { it.id != a.id }
        saveAccounts()
        Store.del("profiles:" + a.id)
        Store.delPrefix("p:" + a.id + ":")
        ProgressStore.clear(act, a.id + ":")
        if (a.file.isNotEmpty()) File(playlists, a.file + ".m3u").delete()
        if (acc?.id == a.id) {
     acc = null; prof = null; repo = null
     val n = accounts.firstOrNull()
     if (n != null) switchAccount(n) else root(addScreen())
        }
    }
    fun pickProfile(p: Profile) {
        prof = p
        Store.put("lastProf:" + acc?.id, p.id)
        favs = Store.arr(pk("fav")).objects().map { Media.of(it) }
        hist = Store.arr(pk("hist")).objects().map { Media.of(it) }
        root(Screen.Tab("home"))
    }
    fun saveProfile(id: String?, name: String, color: Int, kids: Boolean) {
        val p = Profile(id ?: ("p" + System.currentTimeMillis()), name.trim().ifEmpty { t("profile") }, color, kids)
        profiles = if (id == null) profiles + p else profiles.map { if (it.id == id) p else it }
        if (prof?.id == p.id) prof = p
        saveProfiles()
        back()
    }
    fun deleteProfile(p: Profile) {
        profiles = profiles.filter { it.id != p.id }
        saveProfiles()
        Store.delPrefix("p:${acc?.id}:${p.id}:")
        ProgressStore.clear(act, "${acc?.id}:${p.id}:")
        if (prof?.id == p.id) { prof = null; root(Screen.Profiles()) } else back()
    }
    fun reloadLists() { repo?.clear(); reload++; toast(t("reloaded")) }

    /* ---------- Ma liste, historique, progression ---------- */
    fun isFav(id: String) = favs.any { it.id == id }
    fun toggleFav(m: Media) {
        val on = isFav(m.id)
        favs = if (on) favs.filter { it.id != m.id } else listOf(m) + favs
        Store.put(pk("fav"), JSONArray(favs.map { it.json() }))
        toast(t(if (on) "fav_off" else "fav_on"))
    }
    private fun addHist(m: Media) {
        hist = (listOf(m) + hist.filter { it.id != m.id }).take(80)
        Store.put(pk("hist"), JSONArray(hist.map { it.json() }))
    }
    fun clearHist() { hist = emptyList(); Store.del(pk("hist")); ProgressStore.clear(act, progPrefix); rev++; toast(t("hist_cleared")) }
    fun clearFavs() { favs = emptyList(); Store.del(pk("fav")); toast(t("list_emptied")) }

    /** Progression (position, durée) d'un film ou d'un épisode, ou null. */
    fun progress(id: String): Pair<Long, Long>? = progressAll()[id]
    fun progressAll(): Map<String, Pair<Long, Long>> {
        val o = JSONObject(ProgressStore.all(act, progPrefix))
        val m = HashMap<String, Pair<Long, Long>>()
        o.keys().forEach { k -> o.optJSONObject(k)?.let { if (it.optLong("d") > 0) m[k.removePrefix(progPrefix)] = it.optLong("p") to it.optLong("d") } }
        return m
    }
    fun continueItems(): List<Media> {
        val all = progressAll()
        return hist.filter { !it.live }.mapNotNull { h ->
     val p = all[if (h.type == "vod") h.id else "ep:" + h.ep] ?: return@mapNotNull null
     val pct = (p.first * 100 / p.second).toInt()
     if (h.type == "vod" && pct > 95) null else h.copy(prog = pct.coerceIn(3, 100))
        }.take(20)
    }

    /* ---------- Lecture (PlayerActivity, déjà natif) ---------- */
    private fun item(url: String, title: String, sub: String, key: String) =
        JSONObject().put("url", url).put("title", title).put("sub", sub).put("key", key)
    private fun play(live: Boolean, resume: Boolean, index: Int, items: List<JSONObject>) {
        PlayerActivity.pending = JSONObject().put("live", live).put("resume", resume).put("index", index).put("items", JSONArray(items)).toString()
        act.startActivity(Intent(act, PlayerActivity::class.java))
    }
    fun open(m: Media, list: List<Media>) { if (m.live) playLive(m, list) else go(Screen.Detail(m)) }
    private fun playLive(m: Media, list: List<Media>) {
        val r = repo ?: return
        val l = list.filter { it.live }.let { x -> if (x.any { it.id == m.id }) x else listOf(m) }
        addHist(m)
        play(true, true, l.indexOfFirst { it.id == m.id }, l.map { item(r.liveUrl(it, fmt), it.title, "", "") })
    }
    fun playVod(m: Media, resume: Boolean) {
        val r = repo ?: return
        addHist(m)
        play(false, resume, 0, listOf(item(r.vodUrl(m), m.title, "", progPrefix + m.id)))
    }
    fun playEp(m: Media, eps: List<Episode>, i: Int) {
        val r = repo ?: return
        addHist(m.copy(ep = eps[i].id))
        play(false, true, i, eps.map { e ->
            item(r.epUrl(e), m.title, "S${e.season} E${e.num}" + (if (e.title.isNotEmpty()) " · " + e.title else ""), progPrefix + "ep:" + e.id)
        })
    }
    fun onResume() { rev++ }

    /* ---------- Ajout depuis le téléphone (serveur local, même Wi-Fi) ---------- */
    private var server: PairServer? = null
    var pair by mutableStateOf<PairInfo?>(null); private set
    var pairMsg by mutableStateOf(""); private set
    var pairState by mutableStateOf("wait"); private set

    fun pairStart() {
        pairStop()
        val ip = PairServer.localIp()
        if (ip == null) { pair = PairInfo(err = "nonet"); pairMsg = t("pair_nonet"); pairState = "err"; return }
        val s = PairServer(playlists, phonePage()) { json -> scope.launch { onPair(JSONObject(json)) } }
        if (!s.start()) { pair = PairInfo(err = "fail"); pairMsg = t("pair_fail"); pairState = "err"; return }
        server = s
        pair = PairInfo("http://$ip:${s.port}/${s.token}", s.token)
        pairMsg = t("pair_wait"); pairState = "wait"
    }
    fun pairStop() { server?.stop(); server = null; pair = null }

    private suspend fun onPair(d: JSONObject) {
        val s = server
        val file = if (d.s("type") == "file") File(playlists, d.s("id") + ".m3u") else null
        if (s == null) { file?.delete(); return }
        pairMsg = t("pair_check"); pairState = "wait"
        try {
            val a = withContext(Dispatchers.IO) { Accounts.from(d) }
     s.status = "{\"state\":\"ok\"}"
     pairMsg = "✓ " + a.name; pairState = "ok"
     // laisse au téléphone le temps d'afficher la confirmation avant de couper le serveur
     delay(2500)
     addAccount(a)
        } catch (e: CancellationException) {
     throw e
        } catch (e: Exception) {
     file?.delete()
     val m = t("error", "m" to (e.message ?: e.toString()))
     s.status = JSONObject().put("state", "error").put("msg", m).toString()
     pairMsg = m; pairState = "err"
        }
    }

    private fun phonePage(): String {
        val texts = JSONObject()
        listOf("ph_ok", "ph_net", "ph_big", "ph_pick", "ph_sending", "pair_check", "not_m3u_file").forEach { texts.put(it, t(it)) }
        val page = act.assets.open("phone.html").bufferedReader().use { it.readText() }
        return Regex("\\{\\{(\\w+)\\}\\}").replace(page) { m ->
     when (val k = m.groupValues[1]) {
                "T" -> texts.toString().replace("<", "\\u003c")
                "lang" -> I18n.lang
  "dir" -> if (I18n.rtl) "rtl" else "ltr"
  "x" -> ""
                else -> android.text.TextUtils.htmlEncode(t(k))
     }
        }
    }

    /* ---------- Mises à jour (GitHub Releases) ---------- */
    fun checkUpdate(manual: Boolean) {
        scope.launch {
            try {
                val j = withContext(Dispatchers.IO) { Net.json("https://api.github.com/repos/$REPO/releases/latest") }
  val latest = j.s("tag_name").filter { it.isDigit() }.toIntOrNull() ?: 0
  val mine = BuildConfig.BUILD_NUMBER
  val want = if (TV) "IPAndroidTV.apk" else "IPAndroidTV-mobile.apk"
  val url = "https://github.com/$REPO/releases/latest/download/$want"
  if (latest > mine) {
      if (!manual && (Store.int("skipBuild") == latest || ask != null)) return@launch
      ask = Ask(t("new_ver"), t("upd_txt", "l" to latest, "m" to mine), listOf(
   t("update") to { install(url) }, t("later") to {}, t("skip") to { Store.put("skipBuild", latest) }))
  } else if (manual) ask = Ask(t("no_upd"), t("latest", "m" to mine), listOf(t("ok") to {}))
     } catch (e: CancellationException) {
                throw e
     } catch (e: Exception) {
         if (manual) ask = Ask(t("check_fail"), e.message ?: e.toString(), listOf(t("ok") to {}))
     }
        }
    }
    private fun install(url: String) {
        updProgress = 0
        val dlg = Ask(t("upd"), "", listOf(t("hide") to {}), progress = true)
        ask = dlg
        scope.launch {
            try {
                val f = File(act.getExternalFilesDir(null) ?: act.filesDir, "update.apk")
                withContext(Dispatchers.IO) { download(url, f) }
                if (ask === dlg) ask = null
  act.install(f)
     } catch (e: CancellationException) {
                throw e
     } catch (e: Exception) { updError(e.message ?: e.toString()) }
        }
    }
    private fun download(url: String, f: File) {
        val c = Net.open(url)
        try {
            if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
     val total = c.contentLength.toLong()
     c.inputStream.use { inp ->
  f.outputStream().use { out ->
      val buf = ByteArray(65536)
      var done = 0L
      while (true) {
   val n = inp.read(buf)
          if (n < 0) break
          out.write(buf, 0, n)
          done += n
   if (total > 0) updProgress = (done * 100 / total).toInt()
      }
  }
     }
        } finally { c.disconnect() }
    }
    fun updError(m: String) {
        ask = Ask(t("upd_fail"), m + "\n\n" + t("upd_dl") + "\ngithub.com/$REPO/releases/latest", listOf(t("ok") to {}))
    }
    fun openUrl(url: String) = act.openUrl(url)
    fun useWeb() {
        Store.put("onboarded", true)
        UiMode.web = true
        act.openWeb()
    }

    fun destroy() { pairStop(); scope.cancel() }
}
