package com.example.iptvplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.inputmethod.InputMethodManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Écran principal : l'interface (HTML/CSS/JS dans assets/web) est affichée dans une WebView.
 * - Les fichiers sont servis via https://appassets.androidplatform.net/assets/...
 * - Les appels réseau de l'interface passent par /proxy?u=... (évite les blocages CORS des serveurs IPTV).
 * - La lecture vidéo se fait en natif (PlayerActivity / ExoPlayer).
 */
class MainActivity : Activity() {

    companion object {
        private const val HOST = "appassets.androidplatform.net"
        private const val START_URL = "https://$HOST/assets/web/index.html"
    }

    private lateinit var webView: WebView
    private lateinit var assetLoader: WebViewAssetLoader
    private var backPressed = false

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        assetLoader = WebViewAssetLoader.Builder()
            .setDomain(HOST)
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this)
        webView.setBackgroundColor(Color.rgb(12, 12, 14))
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true

        val s = webView.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.mediaPlaybackRequiresUserGesture = false
        s.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.textZoom = 100

        webView.addJavascriptInterface(Bridge(), "Native")
        webView.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val uri = request.url
                if (uri.host == HOST && uri.path == "/proxy") {
                    val target = uri.getQueryParameter("u")
                    return if (target.isNullOrBlank()) errorResponse(400, "URL manquante") else proxy(target)
                }
                return assetLoader.shouldInterceptRequest(uri)
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true
        }

        setContentView(webView)
        webView.loadUrl(START_URL)
        webView.requestFocus()
    }

    private fun open(url: URL): HttpURLConnection {
        val conn = url.openConnection() as HttpURLConnection
        conn.instanceFollowRedirects = false
        conn.connectTimeout = 15_000
        conn.readTimeout = 60_000
        conn.setRequestProperty("User-Agent", PlayerActivity.USER_AGENT)
        conn.setRequestProperty("Accept", "*/*")
        return conn
    }

    private fun proxy(target: String): WebResourceResponse {
        return try {
            var conn = open(URL(target))
            var redirects = 0
            while (conn.responseCode in 300..399 && redirects < 5) {
                val location = conn.getHeaderField("Location") ?: break
                val next = URL(conn.url, location)
                conn.disconnect()
                conn = open(next)
                redirects++
            }
            val code = conn.responseCode
            if (code < 200 || code in 300..399 || code > 599) {
                return errorResponse(502, "Réponse inattendue du serveur ($code)")
            }
            val stream = (if (code >= 400) conn.errorStream else conn.inputStream)
                ?: ByteArrayInputStream(ByteArray(0))
            val mime = conn.contentType?.substringBefore(';')?.trim()?.takeIf { it.isNotEmpty() } ?: "text/plain"
            WebResourceResponse(
                mime, "utf-8", code, if (code < 400) "OK" else "Error",
                mapOf("Access-Control-Allow-Origin" to "*", "Cache-Control" to "no-store"),
                stream
            )
        } catch (e: Exception) {
            errorResponse(502, e.message ?: e.javaClass.simpleName)
        }
    }

    private fun errorResponse(code: Int, message: String): WebResourceResponse =
        WebResourceResponse(
            "text/plain", "utf-8", code, "Error",
            mapOf("Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(message.toByteArray(Charsets.UTF_8))
        )

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) backPressed = true
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && backPressed) {
                backPressed = false
                webView.evaluateJavascript(
                    "(function(){try{return (window.App&&App.back())?'1':'0'}catch(e){return '0'}})()"
                ) { result ->
                    if (result != "\"1\"") finish()
                }
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        webView.onResume()
        webView.evaluateJavascript("window.App&&App.onResume&&App.onResume()", null)
    }

    override fun onPause() {
        webView.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    /** Fonctions appelables depuis le JavaScript via window.Native */
    inner class Bridge {
        @JavascriptInterface
        fun play(payload: String) {
            try {
                val obj = JSONObject(payload)
                val arr = obj.getJSONArray("items")
                val list = ArrayList<PlayerActivity.Item>(arr.length())
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        PlayerActivity.Item(
                            url = o.optString("url"),
                            title = o.optString("title"),
                            subtitle = o.optString("subtitle"),
                            key = o.optString("key"),
                            live = o.optBoolean("live")
                        )
                    )
                }
                if (list.isEmpty()) return
                PlayerActivity.queue = list
                PlayerActivity.startIndex = obj.optInt("index", 0)
                runOnUiThread {
                    startActivity(Intent(this@MainActivity, PlayerActivity::class.java))
                }
            } catch (e: Exception) {
                // payload invalide : on ignore
            }
        }

        @JavascriptInterface
        fun progress(): String = ProgressStore.all(this@MainActivity).toString()

        @JavascriptInterface
        fun clearProgress(key: String) {
            ProgressStore.remove(this@MainActivity, key)
        }

        @JavascriptInterface
        fun showKeyboard() {
            runOnUiThread {
                webView.requestFocus()
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(webView, InputMethodManager.SHOW_IMPLICIT)
            }
        }

        @JavascriptInterface
        fun hideKeyboard() {
            runOnUiThread {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(webView.windowToken, 0)
            }
        }

        @JavascriptInterface
        fun exit() {
            runOnUiThread { finish() }
        }
    }
}
