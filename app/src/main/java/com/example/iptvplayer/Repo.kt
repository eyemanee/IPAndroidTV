package com.example.iptvplayer

import android.util.Base64
import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class Account(
    val id: String, val type: String, val name: String, val server: String = "", val user: String = "",
    val pass: String = "", val url: String = "", val file: String = "", val exp: Long = 0
) {
    val xtream get() = type == "xtream"
    fun json(): JSONObject = JSONObject().put("id", id).put("type", type).put("name", name).put("server", server)
 .put("user", user).put("pass", pass).put("url", url).put("file", file).put("exp", exp)
    companion object {
        fun of(o: JSONObject) = Account(o.s("id"), o.s("type"), o.s("name"), o.s("server"), o.s("user"), o.s("pass"),
     o.s("url"), o.s("file"), o.optLong("exp", 0))
    }
}

class Profile(val id: String, val name: String, val color: Int, val kids: Boolean) {
    fun json(): JSONObject = JSONObject().put("id", id).put("name", name).put("color", color).put("kids", kids)
    companion object { fun of(o: JSONObject) = Profile(o.s("id"), o.s("name"), o.optInt("color"), o.optBoolean("kids")) }
}

class Cat(val id: String, val name: String)
class Epg(val title: String, val start: Long, val end: Long)
class Episode(val id: String, val season: Int, val num: Int, val title: String, val ext: String, val img: String, val plot: String, val dur: String)
class Details(val media: Media, val cast: String = "", val dur: String = "", val eps: List<Episode> = emptyList())

/** Film, série ou chaîne. */
data class Media(
    val id: String, val type: String, val sid: String = "", val title: String = "", val poster: String = "", val cat: String = "",
    val ext: String = "", val url: String = "", val rating: String = "", val year: String = "", val genre: String = "",
    val plot: String = "", val backdrop: String = "", val added: Long = 0, val ep: String = "", val prog: Int = 0
) {
    val live get() = type == "live"
    fun meta(dur: String = ""): String = listOf(genre, year, if ((rating.toDoubleOrNull() ?: 0.0) > 0) "★ $rating" else "", dur)
 .filter { it.isNotBlank() }.joinToString("  •  ")
    fun json(): JSONObject = JSONObject().put("id", id).put("type", type).put("sid", sid).put("title", title).put("poster", poster)
 .put("cat", cat).put("ext", ext).put("url", url).put("rating", rating).put("year", year).put("genre", genre)
 .put("plot", plot.take(400)).put("backdrop", backdrop).put("ep", ep)
    companion object {
        fun of(o: JSONObject) = Media(o.s("id"), o.s("type"), o.s("sid"), o.s("title"), o.s("poster"), o.s("cat"), o.s("ext"), o.s("url"),
     o.s("rating"), o.s("year"), o.s("genre"), o.s("plot"), o.s("backdrop"), 0, o.s("ep"))
    }
}

object Net {
    const val UA = "VLC/3.0.20 LibVLC/3.0.20"
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** Ouvre l'adresse en suivant les redirections, y compris de http vers https. */
    fun open(target: String): HttpURLConnection {
        var url = target
        var hops = 0
        while (true) {
            val c = URL(url).openConnection() as HttpURLConnection
     c.instanceFollowRedirects = false
     c.connectTimeout = 15000
     c.readTimeout = 30000
     c.setRequestProperty("User-Agent", UA)
     val code = c.responseCode
     val loc = c.getHeaderField("Location")
     if (code !in 300..399 || loc == null || hops++ >= 6) return c
     url = URL(URL(url), loc).toString()
     c.disconnect()
        }
    }

    fun <T> read(url: String, f: (InputStream) -> T): T {
        val c = open(url)
        try {
            if (c.responseCode !in 200..299) throw IOException(t("err_http", "c" to c.responseCode))
     return c.inputStream.use(f)
        } finally { c.disconnect() }
    }
    fun text(url: String): String = read(url) { it.bufferedReader().readText() }
    fun json(url: String): JSONObject {
        val s = text(url)
        return try { JSONObject(s) } catch (e: Exception) { throw IOException(t("err_json")) }
    }
}

private class M3u(val live: List<Media>, val vod: List<Media>)

/** Catalogue du compte actif. Les listes sont lues en flux : même une très grosse liste reste légère en mémoire. */
class Repo(private val acc: Account, private val playlists: File) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cache = ConcurrentHashMap<String, Deferred<Any>>()

    @Suppress("UNCHECKED_CAST")
    private suspend fun <T : Any> cached(key: String, block: suspend () -> T): T {
        val d = synchronized(cache) { cache[key] ?: scope.async { block() }.also { cache[key] = it } }
        try {
            return d.await() as T
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            cache.remove(key, d)
            throw e
        }
    }
    fun clear() = cache.clear()

    private fun api(action: String, vararg p: Pair<String, String>): String =
        acc.server.trimEnd('/') + "/player_api.php?username=" + Net.enc(acc.user) + "&password=" + Net.enc(acc.pass) +
     "&action=" + action + p.joinToString("") { "&" + it.first + "=" + Net.enc(it.second) }

    suspend fun cats(type: String, hideAdult: Boolean): List<Cat> {
        val l: List<Cat> = cached("cat:$type") {
     if (acc.xtream) {
                val act = when (type) { "live" -> "get_live_categories"; "vod" -> "get_vod_categories"; else -> "get_series_categories" }
  objects(api(act)) { m -> m["category_id"]?.let { Cat(it, m["category_name"] ?: "") } }
     } else m3uOf(type).map { it.cat }.distinct().map { Cat(it, it) }
        }
        return if (hideAdult) l.filterNot { ADULT.containsMatchIn(it.name) } else l
    }

    suspend fun streams(type: String, cat: String? = null): List<Media> {
        if (!acc.xtream) return m3uOf(type).filter { cat == null || it.cat == cat }
        return cached("st:$type:${cat ?: "all"}") {
     val act = when (type) { "live" -> "get_live_streams"; "vod" -> "get_vod_streams"; else -> "get_series" }
            objects(if (cat == null) api(act) else api(act, "category_id" to cat)) { media(type, it) }
        }
    }

    private fun media(type: String, m: Map<String, String>): Media? {
        val sid = m[if (type == "series") "series_id" else "stream_id"] ?: return null
        val five = m["rating_5based"]?.toDoubleOrNull() ?: 0.0
        return Media(
            id = "$type:$sid", type = type, sid = sid, title = m["name"] ?: "", cat = m["category_id"] ?: "",
     poster = m[if (type == "series") "cover" else "stream_icon"] ?: "",
     ext = m["container_extension"] ?: "", plot = m["plot"] ?: "", genre = m["genre"] ?: "",
     year = (m["releaseDate"] ?: m["release_date"] ?: "").take(4), backdrop = m["backdrop_path"] ?: "",
     rating = if (type == "live") "" else if (five > 0) String.format(Locale.US, "%.1f", five * 2) else m["rating"] ?: "",
     added = (m["added"] ?: m["last_modified"])?.toLongOrNull() ?: 0
        )
    }

    suspend fun details(it: Media): Details {
        if (!acc.xtream || it.live) return Details(it)
        return cached("info:${it.id}") {
            if (it.type == "vod") {
                val r = Net.json(api("get_vod_info", "vod_id" to it.sid))
  val i = r.optJSONObject("info") ?: JSONObject()
  val ext = r.optJSONObject("movie_data")?.s("container_extension") ?: ""
  Details(it.copy(
      plot = i.s("plot").ifEmpty { i.s("description") }.ifEmpty { it.plot }, genre = i.s("genre").ifEmpty { it.genre },
      year = i.s("releasedate").ifEmpty { i.s("release_date") }.take(4).ifEmpty { it.year },
      rating = i.s("rating").ifEmpty { it.rating }, backdrop = i.firstOf("backdrop_path").ifEmpty { it.backdrop },
      poster = it.poster.ifEmpty { i.s("movie_image") }, ext = ext.ifEmpty { it.ext }
  ), i.s("cast"), i.s("duration"))
     } else {
  val r = Net.json(api("get_series_info", "series_id" to it.sid))
  val i = r.optJSONObject("info") ?: JSONObject()
  Details(it.copy(
                    plot = i.s("plot").ifEmpty { it.plot }, genre = i.s("genre").ifEmpty { it.genre },
      year = i.s("releaseDate").ifEmpty { i.s("release_date") }.take(4).ifEmpty { it.year },
      rating = i.s("rating").ifEmpty { it.rating }, backdrop = i.firstOf("backdrop_path").ifEmpty { it.backdrop }
  ), i.s("cast"), eps = episodes(r.opt("episodes")))
     }
        }
    }

    private fun episodes(e: Any?): List<Episode> {
        val out = ArrayList<Episode>()
        fun walk(v: Any?) {
     when (v) {
                is JSONArray -> for (i in 0 until v.length()) walk(v.opt(i))
  is JSONObject -> if (v.has("id")) {
      val inf = v.optJSONObject("info") ?: JSONObject()
      out.add(Episode(v.s("id"), v.optInt("season"), v.optInt("episode_num"), v.s("title"), v.s("container_extension").ifEmpty { "mp4" },
   inf.s("movie_image").ifEmpty { inf.s("cover_big") }, inf.s("plot"), inf.s("duration")))
  } else v.keys().forEach { walk(v.opt(it)) }
     }
        }
        walk(e)
        return out.sortedWith(compareBy({ it.season }, { it.num }))
    }

    suspend fun epg(it: Media): List<Epg> {
        if (!acc.xtream || !it.live) return emptyList()
        return cached("epg:${it.sid}:${System.currentTimeMillis() / 600000}") {
            val l = Net.json(api("get_short_epg", "stream_id" to it.sid, "limit" to "3")).optJSONArray("epg_listings") ?: JSONArray()
     l.objects().map { e -> Epg(b64(e.s("title")), e.optLong("start_timestamp") * 1000, e.optLong("stop_timestamp") * 1000) }
        }
    }
    private fun b64(s: String) = try { String(Base64.decode(s, Base64.DEFAULT), Charsets.UTF_8) } catch (e: Exception) { s }

    suspend fun search(q: String, hideAdult: Boolean): List<Pair<String, List<Media>>> {
        val s = norm(q).trim()
        return listOf("vod", "series", "live").mapNotNull { type ->
     try {
  val ok = cats(type, hideAdult).map { it.id }.toHashSet()
  streams(type).asSequence().filter { it.cat in ok && norm(it.title).contains(s) }.take(40).toList()
      .takeIf { it.isNotEmpty() }?.let { type to it }
     } catch (e: CancellationException) { throw e } catch (e: Exception) { null }
        }
    }

    fun vodUrl(it: Media) = it.url.ifEmpty { path("movie", it.sid, it.ext.ifEmpty { "mp4" }) }
    fun epUrl(e: Episode) = path("series", e.id, e.ext)
    fun liveUrl(it: Media, fmt: String) = it.url.ifEmpty { path("live", it.sid, fmt) }
    private fun path(kind: String, id: String, ext: String) = "${acc.server.trimEnd('/')}/$kind/${acc.user}/${acc.pass}/$id.$ext"

    /* ---------- M3U ---------- */
    private suspend fun m3uOf(type: String): List<Media> {
        val m: M3u = cached("m3u") {
     if (acc.file.isNotEmpty()) {
  val f = File(playlists, acc.file + ".m3u")
  if (!f.isFile) throw IOException(t("file_missing"))
  f.inputStream().use { parse(it) }
     } else Net.read(acc.url) { parse(it) }
        }
        return when (type) { "live" -> m.live; "vod" -> m.vod; else -> emptyList() }
    }

    private fun parse(inp: InputStream): M3u {
        val live = ArrayList<Media>()
        val vod = ArrayList<Media>()
        var cur: Media? = null
        val others = t("others")
        val noName = t("no_name")
        fun attr(l: String, k: String): String {
            val i = l.indexOf("$k=\"", ignoreCase = true)
     if (i < 0) return ""
     val a = i + k.length + 2
     val b = l.indexOf('"', a)
     return if (b < 0) "" else l.substring(a, b)
        }
        inp.bufferedReader().forEachLine { raw ->
     val l = raw.trim()
     if (l.startsWith("#EXTINF")) {
                val c = l.indexOf(',', l.lastIndexOf('"') + 1)
  val name = (if (c >= 0) l.substring(c + 1).trim() else "").ifEmpty { attr(l, "tvg-name") }.ifEmpty { noName }
  cur = Media("", "", title = name, poster = attr(l, "tvg-logo"), cat = attr(l, "group-title").ifEmpty { others })
     } else if (l.isNotEmpty() && l[0] != '#') {
  cur?.let {
      val type = if (VOD.containsMatchIn(l)) "vod" else "live"
      (if (type == "vod") vod else live).add(it.copy(id = "$type:m${jsHash(l)}", type = type, url = l))
  }
  cur = null
     }
        }
        return M3u(live, vod)
    }
    /* Même identifiant que l'ancienne version, pour retrouver favoris et historique */
    private fun jsHash(s: String): String = (s.hashCode().toLong() and 0xffffffffL).toString(36)

    /* ---------- Lecture JSON en flux ---------- */
    private fun <T : Any> objects(url: String, f: (Map<String, String>) -> T?): List<T> = Net.read(url) { inp ->
        val out = ArrayList<T>()
        val m = HashMap<String, String>()
        try {
            JsonReader(InputStreamReader(inp.buffered(65536), Charsets.UTF_8)).use { r ->
  r.isLenient = true
  fun one() {
      if (r.peek() != JsonToken.BEGIN_OBJECT) { r.skipValue(); return }
                    m.clear()
      r.beginObject()
                    while (r.hasNext()) { val k = r.nextName(); scalar(r)?.let { m[k] = it } }
      r.endObject()
      f(m)?.let { out.add(it) }
  }
  when (r.peek()) {
      JsonToken.BEGIN_ARRAY -> { r.beginArray(); while (r.hasNext()) one() }
      JsonToken.BEGIN_OBJECT -> { r.beginObject(); while (r.hasNext()) { r.nextName(); one() } }
                    else -> throw IOException(t("err_json"))
  }
     }
        } catch (e: IllegalStateException) {
     throw IOException(t("err_json"))
        } catch (e: android.util.MalformedJsonException) {
            throw IOException(t("err_json"))
        }
        out
    }

    private fun scalar(r: JsonReader): String? = when (r.peek()) {
        JsonToken.STRING, JsonToken.NUMBER -> r.nextString()
        JsonToken.BOOLEAN -> r.nextBoolean().toString()
        JsonToken.BEGIN_ARRAY -> {
            var v: String? = null
     r.beginArray()
            while (r.hasNext()) { val x = scalar(r); if (v == null) v = x }
     r.endArray()
     v
        }
        else -> { r.skipValue(); null }
    }

    companion object {
        private val ADULT = Regex("adult|xxx|\\+ ?18|18 ?\\+|porn|érotique|erotic", RegexOption.IGNORE_CASE)
        private val VOD = Regex("/(movie|series)/|\\.(mp4|mkv|avi)(\\?|$)", RegexOption.IGNORE_CASE)
        private val MARKS = Regex("\\p{Mn}+")
        fun norm(s: String): String {
     val l = s.lowercase()
     return if (l.all { it.code < 128 }) l else Normalizer.normalize(l, Normalizer.Form.NFD).replace(MARKS, "")
        }
    }
}

/** Vérification d'un nouveau compte (formulaire ou téléphone). */
object Accounts {
    private fun newId() = "a" + System.currentTimeMillis()

    fun xtream(serverIn: String, user: String, pass: String, name: String): Account {
        var server = serverIn.trim()
        if (server.isEmpty() || user.isBlank()) throw IOException(t("fill_xt"))
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(server)) server = "http://$server"
        server = server.replace(Regex("/(player_api\\.php|get\\.php|panel_api\\.php).*$", RegexOption.IGNORE_CASE), "").trimEnd('/')
        val r = Net.json(server + "/player_api.php?username=" + Net.enc(user.trim()) + "&password=" + Net.enc(pass))
        val u = r.optJSONObject("user_info")
        if (u == null || u.s("auth") != "1") throw IOException(t("refused"))
        return Account(newId(), "xtream", name.ifBlank { user.trim() + " @ " + server.substringAfter("://") }, server, user.trim(), pass,
     exp = u.s("exp_date").toLongOrNull() ?: 0)
    }

    fun m3u(urlIn: String, name: String): Account {
        val url = urlIn.trim()
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(url)) throw IOException(t("bad_url"))
        val u = android.net.Uri.parse(url)
        val user = if (u.path == "/get.php") u.getQueryParameter("username") else null // lien Xtream détecté
        if (!user.isNullOrEmpty()) return xtream(url.substringBefore("/get.php"), user, u.getQueryParameter("password") ?: "", name)
        val ok = Net.read(url) { inp -> inp.bufferedReader().lineSequence().take(200).any { it.contains("#EXTINF") } }
        if (!ok) throw IOException(t("not_m3u"))
        return Account(newId(), "m3u", name.ifBlank { "M3U" }, url = url)
    }

    /** Données reçues du téléphone : { type: xtream | m3u | file, ... } */
    fun from(d: JSONObject): Account = when (d.s("type")) {
        "xtream" -> xtream(d.s("server"), d.s("user"), d.s("pass"), d.s("name"))
        "file" -> Account(newId(), "m3u", d.s("name").ifBlank { t("m3u_file") }, file = d.s("id"))
        else -> m3u(d.s("url"), d.s("name"))
    }
}
