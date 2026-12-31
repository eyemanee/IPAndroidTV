package com.example.iptvplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Interface web (au choix dans les réglages). Mêmes données que l'interface native : voir assets/web/sync.js. */
class WebActivity : Activity() {

    private var web: WebView? = null
    private var pendingApk: File? = null
    @Volatile private var pair: PairServer? = null
    private val idRe = Regex("[a-z0-9]{1,40}")
    private fun playlistDir() = File(filesDir, "playlists")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Store.init(this)
        // WebView absente ou en panne : on ne laisse pas l'utilisateur bloqué
        try { openWeb() } catch (e: Exception) { crashed() }
    }

    private fun crashed() {
        Toast.makeText(this, UiMode.text("ui_crash"), Toast.LENGTH_LONG).show()
        openNative()
    }

    private fun openNative() {
        UiMode.web = false
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openWeb() {
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()
        val w = WebView(this)
        web = w
        w.setBackgroundColor(Color.BLACK)
        w.isVerticalScrollBarEnabled = false
        w.isHorizontalScrollBarEnabled = false
        with(w.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            textZoom = 100
            setSupportZoom(false)
        }
        w.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url
                if (u.host == "appassets.androidplatform.net") {
                    if (u.path == "/proxy") return proxy(u.getQueryParameter("u") ?: "")
                    if (u.path == "/localfile") return localFile(u.getQueryParameter("id") ?: "")
                }
                return loader.shouldInterceptRequest(u)
            }

            // Mémoire insuffisante : Android ferme la page. En cas de vrai plantage, retour à l'interface native.
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean {
                val crash = Build.VERSION.SDK_INT >= 26 && d.didCrash()
                web = null
                v.destroy()
                if (crash) crashed() else recreate()
                return true
            }
        }
        w.addJavascriptInterface(Bridge(), "Native")
        w.isFocusable = true
        w.isFocusableInTouchMode = true
        setContentView(w)
        w.requestFocus()
        w.loadUrl("https://appassets.androidplatform.net/assets/web/index.html")
    }

    /* ---------- Proxy HTTP (les serveurs IPTV n'envoient pas d'en-têtes CORS) ---------- */
    private fun open(url: String, follow: Boolean): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = follow
        c.connectTimeout = 15000
        c.readTimeout = 30000
        c.setRequestProperty("User-Agent", Net.UA)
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

    private fun localFile(id: String): WebResourceResponse {
        val h = mapOf("Cache-Control" to "no-store")
        val f = File(playlistDir(), id + ".m3u")
        if (!idRe.matches(id) || !f.isFile)
            return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, ByteArrayInputStream(ByteArray(0)))
        return WebResourceResponse("text/plain", "utf-8", 200, "OK", h, f.inputStream())
    }

    private fun js(code: String) = runOnUiThread { web?.evaluateJavascript(code, null) }
    private fun updError(m: String) = js("App.updError(" + JSONObject.quote(m) + ")")

    /* ---------- Mise à jour : téléchargement + installateur Android ---------- */
    private fun downloadUpdate(url: String) {
        try {
            val c = open(url, true)
            if (c.responseCode != 200) throw Exception("HTTP " + c.responseCode)
            val total = c.contentLength.toLong()
            val f = File(getExternalFilesDir(null) ?: filesDir, "update.apk")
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
            updError(e.message ?: "network error")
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
                updError("Autorise les « sources inconnues » pour IPAndroidTV dans les paramètres Android, puis réessaie.")
            }
            return
        }
        pendingApk = null
        try {
            val uri = if (Build.VERSION.SDK_INT >= 24)
                FileProvider.getUriForFile(this, "$packageName.files", f) else Uri.fromFile(f)
            startActivity(Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { updError(e.message ?: e.toString()) }
    }

    private fun imm() = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

    /* ---------- Pont JavaScript ---------- */
    inner class Bridge {
        /* Données partagées avec l'interface native */
        @JavascriptInterface fun storeAll(): String = Store.dump()
        @JavascriptInterface fun storeSet(k: String, json: String) { Store.putRaw(k, json) }
        @JavascriptInterface fun storeDel(k: String) { Store.del(k) }
        @JavascriptInterface fun uiTexts(): String = UiMode.json()
        @JavascriptInterface fun useNative() { runOnUiThread { openNative() } }
        /* Téléphone : barres du système de la couleur de la page */
        @JavascriptInterface fun bars(r: Int, g: Int, b: Int) {
            runOnUiThread {
                val c = Color.rgb(r, g, b)
                val light = r + g + b > 382
                window.decorView.setBackgroundColor(c)
                // Anciens Android : pas d'icônes foncées, donc on garde des barres noires
                window.statusBarColor = if (light && Build.VERSION.SDK_INT < 23) Color.BLACK else c
                window.navigationBarColor = if (light && Build.VERSION.SDK_INT < 26) Color.BLACK else c
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = light
                    isAppearanceLightNavigationBars = light
                }
            }
        }

        @JavascriptInterface fun play(json: String) {
            runOnUiThread {
                PlayerActivity.pending = json
                startActivity(Intent(this@WebActivity, PlayerActivity::class.java))
            }
        }
        @JavascriptInterface fun progress(key: String): String = ProgressStore.resumePos(this@WebActivity, key).toString()
        @JavascriptInterface fun progressAll(prefix: String): String = ProgressStore.all(this@WebActivity, prefix)
        @JavascriptInterface fun clearProgress(prefix: String) { ProgressStore.clear(this@WebActivity, prefix) }
        @JavascriptInterface fun showKeyboard() {
            runOnUiThread { web?.let { it.requestFocus(); imm().showSoftInput(it, InputMethodManager.SHOW_IMPLICIT) } }
        }
        @JavascriptInterface fun hideKeyboard() {
            runOnUiThread { web?.let { imm().hideSoftInputFromWindow(it.windowToken, 0) } }
        }
        @JavascriptInterface fun exit() { runOnUiThread { finish() } }
        @JavascriptInterface fun buildNumber(): Int = BuildConfig.BUILD_NUMBER
        @JavascriptInterface fun versionName(): String = BuildConfig.VERSION_NAME
        @JavascriptInterface fun device(): String = BuildConfig.FLAVOR
        @JavascriptInterface fun installUpdate(url: String) { Thread { downloadUpdate(url) }.start() }
        @JavascriptInterface fun openUrl(url: String) {
            runOnUiThread {
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) { Toast.makeText(this@WebActivity, url, Toast.LENGTH_LONG).show() }
            }
        }

        /* --- Ajout d'un compte depuis le téléphone (réseau local uniquement) --- */
        private fun fail(err: String) = JSONObject().put("ok", false).put("err", err).toString()
        @JavascriptInterface fun pairStart(page: String): String {
            pairStop()
            val ip = PairServer.localIp() ?: return fail("nonet")
            val s = PairServer(playlistDir(), page) { json ->
                js("window.App&&App.onPair(" + JSONObject.quote(json) + ")")
            }
            if (!s.start()) return fail("fail")
            pair = s
            val url = "http://$ip:${s.port}/${s.token}"
            val qr = try { PairServer.qrSvg(url) } catch (e: Exception) { "" }
            return JSONObject().put("ok", true).put("url", url).put("qr", qr).toString()
        }
        @JavascriptInterface fun pairStop() { pair?.stop(); pair = null }
        @JavascriptInterface fun pairStatus(json: String) { pair?.status = json }
        @JavascriptInterface fun deletePlaylist(id: String) {
            if (idRe.matches(id)) File(playlistDir(), id + ".m3u").delete()
        }
    }

    override fun onResume() {
        super.onResume()
        pendingApk?.let { if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) install(it) }
        web?.evaluateJavascript("window.App&&App.onResume()", null)
    }

    override fun onDestroy() {
        pair?.stop()
        pair = null
        val w = web
        web = null
        w?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); it.destroy() }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = web
        if (w == null) { finish(); return }
        w.evaluateJavascript("(window.App&&App.back())?1:0") { r -> if (r != "1") finish() }
    }
}
