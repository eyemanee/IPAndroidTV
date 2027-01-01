package com.example.iptvplayer

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.FileProvider
import coil.Coil
import coil.ImageLoader
import com.example.iptvplayer.ui.AppRoot
import org.json.JSONObject
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var app: AppState
    private var pendingApk: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Téléphone : l'appli s'affiche aussi derrière la barre d'état (voir ui/Morph.kt)
        if (!TV) enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        Store.init(this)
        if (UiMode.web) { openWeb(); return }
        I18n.init(this)
        Coil.setImageLoader(ImageLoader.Builder(this).crossfade(200).allowRgb565(TV).respectCacheHeaders(false).build())
        app = AppState(this)
        setContent { AppRoot(app) }
        importOldData { app.boot() }
    }

    /**
     * L'ancienne version (interface web) gardait comptes, profils et listes dans le stockage de la WebView.
     * Au premier lancement de la version native, on les recopie une seule fois.
     */
    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun importOldData(done: () -> Unit) {
        if (Store.bool("migrated") || Store.has("onboarded") || !File(applicationInfo.dataDir, "app_webview").exists()) { done(); return }
        val h = Handler(Looper.getMainLooper())
        var finished = false
        var web: WebView? = null
        fun finishOnce() {
     if (finished) return
            finished = true
            web?.destroy()
     if (!isDestroyed) done()
        }
        try {
            web = WebView(this).apply {
                settings.javaScriptEnabled = true
  settings.domStorageEnabled = true
  addJavascriptInterface(object {
      @JavascriptInterface fun save(json: String) {
          h.post {
              if (!finished) {
    try {
        val o = JSONObject(json)
        o.keys().forEach { k -> if (k.startsWith("v3.")) Store.putRaw(k.removePrefix("v3."), o.getString(k)) }
        Store.put("migrated", true)
    } catch (e: Exception) { }
    finishOnce()
                            }
   }
      }
  }, "Old")
  loadDataWithBaseURL("https://appassets.androidplatform.net/",
      "<script>Old.save(JSON.stringify(localStorage))</script>", "text/html", "utf-8", null)
     }
     h.postDelayed({ finishOnce() }, 6000)
        } catch (e: Exception) { finishOnce() }
    }

    /* ---------- Installateur Android (mises à jour) ---------- */
    fun install(f: File) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            pendingApk = f
     try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
  Toast.makeText(this, "Autorise IPAndroidTV à installer des applis, puis reviens.", Toast.LENGTH_LONG).show()
     } catch (e: Exception) {
                pendingApk = null
  app.updError("Autorise les « sources inconnues » pour IPAndroidTV dans les paramètres Android, puis réessaie.")
     }
     return
        }
        pendingApk = null
        try {
     val uri = if (Build.VERSION.SDK_INT >= 24) FileProvider.getUriForFile(this, "$packageName.files", f) else Uri.fromFile(f)
     startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
  .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { app.updError(e.message ?: e.toString()) }
    }

    fun openWeb() {
        startActivity(Intent(this, WebActivity::class.java))
        finish()
    }

    fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { Toast.makeText(this, url, Toast.LENGTH_LONG).show() }
    }

    override fun onResume() {
        super.onResume()
        pendingApk?.let { if (Build.VERSION.SDK_INT < 26 || packageManager.canRequestPackageInstalls()) install(it) }
        if (::app.isInitialized) app.onResume()
    }

    override fun onDestroy() {
        if (::app.isInitialized) app.destroy()
        super.onDestroy()
    }
}
