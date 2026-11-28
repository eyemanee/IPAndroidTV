package com.example.iptvplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class MainActivity : Activity() {

    private lateinit var web: WebView
    private var pendingApk: File? = null
    private val ua = "VLC/3.0.20 LibVLC/3.0.20"

    /** Serveur local d'appairage (actif uniquement pendant l'écran « Ajouter depuis le téléphone »). */
    @Volatile private var pair: PairServer? = null
    private val idRe = Regex("[a-z0-9]{1,40}")
    private fun playlistDir() = File(filesDir, "playlists")

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web = WebView(this)
        web.setBackgroundColor(0xFF000000.toInt())
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            textZoom = 100
            setSupportZoom(false)
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url
                if (u.host == "appassets.androidplatform.net") {
                    if (u.path == "/proxy") return proxy(u.getQueryParameter("u") ?: "")
                    if (u.path == "/localfile") return localFile(u.getQueryParameter("id") ?: "")
                }
                return loader.shouldInterceptRequest(u)
            }
        }
        web.addJavascriptInterface(Bridge(), "Native")
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        setContentView(web)
        web.requestFocus()
        web.loadUrl("https://appassets.androidplatform.net/assets/web/index.html")
    }

    /* ---------- Proxy HTTP (les serveurs IPTV n'envoient pas d'en-têtes CORS) ---------- */
    private fun open(url: String, follow: Boolean): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = follow
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", ua)
        return c
    }

    private fun proxy(target: String): WebResourceResponse {
        val cors = mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store")
        return try {
            var url = target
            var conn = open(url, false)
            var hops = 0
            while (conn.responseCode in 300..399 && hops < 6) {
                val loc = conn.getHeaderField("Location") ?: break
                url = URL(URL(url), loc).toString()
                conn.disconnect()
                conn = open(url, false)
                hops++
            }
            var code = conn.responseCode
            val stream = if (code >= 400) (conn.errorStream ?: ByteArrayInputStream(ByteArray(0))) else conn.inputStream
            if (code < 100 || code in 300..399) code = 502
            val type = (conn.contentType ?: "application/octet-stream").substringBefore(";").trim()
            WebResourceResponse(type, "utf-8", code, if (code >= 400) "Error" else "OK", cors, stream)
        } catch (e: Exception) {
            WebResourceResponse("text/plain", "utf-8", 502, "Bad Gateway", cors,
                ByteArrayInputStream((e.message ?: "error").toByteArray()))
        }
    }

    /* ---------- Playlists importées depuis le téléphone (stockées dans l'appli) ---------- */
    private fun localFile(id: String): WebResourceResponse {
        val h = mapOf("Cache-Control" to "no-store")
        val f = File(playlistDir(), "$id.m3u")
        if (!idRe.matches(id) || !f.isFile)
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, ByteArrayInputStream(ByteArray(0)))
        return WebResourceResponse("text/plain", "utf-8", 200, "OK", h, f.inputStream())
    }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }

    /* ---------- Mise à jour : téléchargement + installateur Android ---------- */
    private fun downloadUpdate(url: String) {
        try {
            val c = open(url, true) // GitHub redirige en https -> https, suivi automatique
            if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
            val total = c.contentLength.toLong()
            val dir = getExternalFilesDir(null) ?: filesDir
            val f = File(dir, "update.apk")
            c.inputStream.use { inp ->
                f.outputStream().use { out ->
                    val buf = ByteArray(65536)
                    var done = 0L
                    var last = -1
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt()
                            if (pct != last) { last = pct; js("App.updProgress($pct)") }
                        }
                    }
                }
            }
            js("App.updProgress(100)")
            runOnUiThread { install(f) }
        } catch (e: Exception) {
            js("App.updError(${JSONObject.quote(e.message ?: "network error")})")
        }
    }

    private fun install(f: File) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            pendingApk = f
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
                Toast.makeText(this, "Autorise IPAndroidTV à installer des applis, puis reviens.", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                pendingApk = null
                js("App.updError(${JSONObject.quote("Autorise les « sources inconnues » pour IPAndroidTV dans les paramètres Android, puis réessaie.")})")
            }
            return
        }
        pendingApk = null
        try {
            val uri = if (Build.VERSION.SDK_INT >= 24)
                FileProvider.getUriForFile(this, "$packageName.files", f) else Uri.fromFile(f)
            val i = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
            js("App.updError(${JSONObject.quote("Impossible d'ouvrir l'installateur : ${e.message}")})")
        }
    }

    /* ---------- Pont JavaScript ---------- */
    inner class Bridge {
        @JavascriptInterface fun play(json: String) {
            runOnUiThread {
                PlayerActivity.pending = json
                startActivity(Intent(this@MainActivity, PlayerActivity::class.java))
            }
        }
        @JavascriptInterface fun progress(key: String): String = ProgressStore.resumePos(this@MainActivity, key).toString()
        @JavascriptInterface fun progressAll(prefix: String): String = ProgressStore.all(this@MainActivity, prefix)
        @JavascriptInterface fun clearProgress(prefix: String) { ProgressStore.clear(this@MainActivity, prefix) }
        @JavascriptInterface fun showKeyboard() {
            runOnUiThread {
                web.requestFocus()
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(web, InputMethodManager.SHOW_IMPLICIT)
            }
        }
        @JavascriptInterface fun hideKeyboard() {
            runOnUiThread {
                (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .hideSoftInputFromWindow(web.windowToken, 0)
            }
        }
        @JavascriptInterface fun exit() { runOnUiThread { finish() } }
        @JavascriptInterface fun buildNumber(): Int = BuildConfig.BUILD_NUMBER
        @JavascriptInterface fun versionName(): String = BuildConfig.VERSION_NAME
        @JavascriptInterface fun device(): String = BuildConfig.FLAVOR // "tv" ou "mobile"
        @JavascriptInterface fun installUpdate(url: String) { Thread { downloadUpdate(url) }.start() }
        @JavascriptInterface fun openUrl(url: String) {
            runOnUiThread {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Toast.makeText(this@MainActivity, url, Toast.LENGTH_LONG).show()
                }
            }
        }

        /* --- Ajout d'un compte depuis le téléphone (réseau local uniquement) --- */
        @JavascriptInterface fun pairStart(page: String): String {
            pair?.stop()
            pair = null
            val ip = PairServer.localIp() ?: return "{\"ok\":false,\"err\":\"nonet\"}"
            val s = PairServer(playlistDir(), page) { json ->
                js("window.App&&App.onPair(${JSONObject.quote(json)})")
            }
            if (!s.start()) return "{\"ok\":false,\"err\":\"fail\"}"
            pair = s
            val url = "http://$ip:${s.port}/${s.token}"
            return try {
                JSONObject().put("ok", true).put("url", url).put("qr", PairServer.qrSvg(url)).toString()
            } catch (e: Exception) {
                JSONObject().put("ok", true).put("url", url).put("qr", "").toString()
            }
        }
        @JavascriptInterface fun pairStop() {
            pair?.stop()
            pair = null
        }
        @JavascriptInterface fun pairStatus(json: String) { pair?.status = json }
        @JavascriptInterface fun deletePlaylist(id: String) {
            if (idRe.matches(id)) File(playlistDir(), "$id.m3u").delete()
        }
    }

    override fun onResume() {
        super.onResume()
        pendingApk?.let {
            if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) install(it)
        }
        if (::web.isInitialized) web.evaluateJavascript("window.App&&App.onResume()", null)
    }

    override fun onDestroy() {
        pair?.stop()
        pair = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("(window.App&&App.back())?'1':'0'") { r ->
            if (r != "\"1\"") finish()
        }
    }
}
