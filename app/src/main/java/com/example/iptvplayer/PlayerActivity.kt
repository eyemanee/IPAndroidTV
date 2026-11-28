package com.example.iptvplayer

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.Rational
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Lecteur vidéo IPAndroidTV, entièrement personnalisé (aucun contrôle Media3 par défaut).
 * - TV : télécommande (OK, flèches, touches média, CH+/CH-).
 * - Téléphone : gestes (double appui ±10 s, glisser pour avancer, luminosité, volume),
 *   verrouillage de l'écran, image dans l'image.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : Activity() {

    companion object {
        /** File d'attente JSON transmise par MainActivity (évite la limite de taille des Intent). */
        @JvmStatic var pending: String = "{}"
        private val ACCENT = Color.rgb(255, 77, 63)
        private const val M = ViewGroup.LayoutParams.MATCH_PARENT
        private const val W = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val PLAY = 0
        private const val PAUSE = 1
        private const val BACK = 2
        private const val CLOSE = 3
        private const val REW = 4
        private const val FWD = 5
        private const val NEXT = 6
        private const val PREV = 7
        private const val LIST = 8
        private const val SUBS = 9
        private const val SPEED = 10
        private const val RATIO = 11
        private const val LOCK = 12
        private const val CHECK = 13
    }

    private data class Item(val url: String, val title: String, val sub: String, val key: String)
    private class Opt(val label: String, val sel: Boolean = false, val header: Boolean = false, val act: (() -> Unit)? = null)

    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var touch: View
    private lateinit var osd: FrameLayout
    private lateinit var titleV: TextView
    private lateinit var subV: TextView
    private lateinit var clockV: TextView
    private lateinit var scrub: Scrub
    private lateinit var posV: TextView
    private lateinit var durV: TextView
    private lateinit var endV: TextView
    private lateinit var loader: LinearLayout
    private lateinit var loaderTitle: TextView
    private lateinit var flashV: TextView
    private lateinit var info: TextView
    private lateinit var nextCard: LinearLayout
    private lateinit var nextTitle: TextView
    private lateinit var nextBtn: TextView
    private lateinit var sheetWrap: FrameLayout
    private lateinit var sheet: LinearLayout
    private lateinit var sheetTitle: TextView
    private lateinit var sheetScroll: ScrollView
    private lateinit var sheetList: LinearLayout
    private lateinit var chList: ListView
    private lateinit var errBox: LinearLayout
    private lateinit var errMsg: TextView
    private lateinit var errRetry: TextView
    private lateinit var unlockBtn: TextView
    private lateinit var gd: GestureDetector
    private lateinit var am: AudioManager
    private lateinit var prefs: SharedPreferences
    private var playBtn: ImageView? = null
    private var bigPlay: ImageView? = null
    private var nextPill: TextView? = null

    private val items = ArrayList<Item>()
    private var index = 0
    private var live = false
    private var retries = 0
    private var hinted = false
    private var readyOnce = false
    private var osdShown = false
    private var sheetOpen = false
    private var locked = false
    private var nextShown = false
    private var nextDismissed = false
    private var resumePlay = true
    private var stopped = false
    private var speed = 1f
    private var fitMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
    private var sheetW = 0
    private var gMode = 0
    private var gBase = 0f
    private var gSeekBase = 0L
    private var gSeekTarget = 0L
    private val mobile = BuildConfig.FLAVOR == "mobile"
    private val clockFmt = SimpleDateFormat("HH:mm", Locale.FRANCE)
    private val h = Handler(Looper.getMainLooper())

    private val hideInfo = Runnable { info.animate().alpha(0f).setDuration(200).withEndAction { info.visibility = View.GONE }.start() }
    private val hideFlash = Runnable { flashV.animate().alpha(0f).setDuration(200).withEndAction { flashV.visibility = View.GONE }.start() }
    private val hideUnlock = Runnable { unlockBtn.visibility = View.GONE }
    private val autoHide = Runnable { if (::player.isInitialized && player.isPlaying && !sheetOpen && !scrub.dragging) hideOsd() }
    private val saver = object : Runnable { override fun run() { save(); h.postDelayed(this, 10000) } }
    private val ticker = object : Runnable { override fun run() { tick(); h.postDelayed(this, 500) } }

    /* ------------------------------------------------------------------ */
    /* Démarrage                                                           */
    /* ------------------------------------------------------------------ */

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (mobile) requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val lp = window.attributes
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            window.attributes = lp
        }
        am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        prefs = getSharedPreferences("player", Context.MODE_PRIVATE)
        fitMode = prefs.getInt("resize", AspectRatioFrameLayout.RESIZE_MODE_FIT)

        val o = try { JSONObject(pending) } catch (e: Exception) { JSONObject() }
        val arr = o.optJSONArray("items")
        if (arr != null) for (i in 0 until arr.length()) {
            val j = arr.optJSONObject(i) ?: continue
            items.add(Item(j.optString("url"), j.optString("title"), j.optString("sub"), j.optString("key")))
        }
        if (items.isEmpty()) { finish(); return }
        index = o.optInt("index", 0).coerceIn(0, items.size - 1)
        live = o.optBoolean("live", false)
        val resume = o.optBoolean("resume", true)

        buildUi()

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("VLC/3.0.20 LibVLC/3.0.20")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
        player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()
        view.player = player

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> showLoader(true)
                    Player.STATE_READY -> { retries = 0; readyOnce = true; showLoader(false) }
                    Player.STATE_ENDED -> {
                        showLoader(false)
                        if (live) { player.seekToDefaultPosition(); player.prepare(); return }
                        val d = player.duration
                        if (d > 0) ProgressStore.save(this@PlayerActivity, items[index].key, d, d)
                        if (index < items.size - 1) load(index + 1, false) else finish()
                    }
                    else -> {}
                }
                updatePlayIcons()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updatePlayIcons()
                if (!playWhenReady && !inPip() && !sheetOpen && !locked && errBox.visibility != View.VISIBLE) showOsd(null)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                updatePlayIcons()
                if (isPlaying) poke()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition(); player.prepare(); return
                }
                if (retries < 3) {
                    retries++
                    showInfo("Reconnexion… ($retries/3)", 2500)
                    h.postDelayed({ player.prepare(); player.play() }, 1500L * retries)
                } else {
                    showErr("Le flux est peut-être hors ligne, ou son format n'est pas pris en charge par cet appareil.\n(" + error.errorCodeName + ")")
                }
            }
        })

        gd = GestureDetector(this, Gestures())
        touch.setOnTouchListener { _, e -> handleTouch(e) }

        load(index, resume)
        if (!live) showOsd(null)
        h.postDelayed(saver, 10000)
        h.post(ticker)
    }

    /* ------------------------------------------------------------------ */
    /* Construction de l'interface                                         */
    /* ------------------------------------------------------------------ */

    private fun buildUi() {
        val padH = dp(if (mobile) 36 else 48)
        val padV = dp(if (mobile) 14 else 28)
        sheetW = dp(if (mobile) 300 else 380)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)

        view = PlayerView(this).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            setKeepContentOnPlayerReset(true)
            isFocusable = false
        }
        view.resizeMode = fitMode
        root.addView(view, FrameLayout.LayoutParams(M, M))

        touch = View(this)
        root.addView(touch, FrameLayout.LayoutParams(M, M))

        // Chargement : rond rouge + titre
        loader = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val pb = ProgressBar(this).apply { isIndeterminate = true; indeterminateTintList = ColorStateList.valueOf(ACCENT) }
        loader.addView(pb, LinearLayout.LayoutParams(dp(56), dp(56)))
        loaderTitle = label(16f, Color.argb(220, 255, 255, 255), true).apply { gravity = Gravity.CENTER; maxWidth = dp(520) }
        loader.addView(loaderTitle, LinearLayout.LayoutParams(W, W).apply { topMargin = dp(16) })
        root.addView(loader, FrameLayout.LayoutParams(W, W, Gravity.CENTER))

        // Commandes (OSD)
        osd = FrameLayout(this).apply { alpha = 0f; visibility = View.INVISIBLE; setBackgroundColor(Color.argb(45, 0, 0, 0)) }
        val topG = View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(Color.argb(210, 0, 0, 0), Color.TRANSPARENT)) }
        osd.addView(topG, FrameLayout.LayoutParams(M, dp(150), Gravity.TOP))
        val botG = View(this).apply { background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(Color.argb(230, 0, 0, 0), Color.TRANSPARENT)) }
        osd.addView(botG, FrameLayout.LayoutParams(M, dp(230), Gravity.BOTTOM))

        // Barre du haut : retour, titre, badge direct, heure, verrou
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(padH - dp(10), padV, padH, 0)
        }
        top.addView(roundBtn(BACK, 11, Color.TRANSPARENT) { finish() }, sq(48))
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleV = label(if (mobile) 18f else 22f, Color.WHITE, true).apply { setSingleLine(true); ellipsize = TextUtils.TruncateAt.END }
        subV = label(if (mobile) 13f else 15f, Color.argb(190, 255, 255, 255)).apply { setSingleLine(true); ellipsize = TextUtils.TruncateAt.END }
        tcol.addView(titleV); tcol.addView(subV)
        top.addView(tcol, LinearLayout.LayoutParams(0, W, 1f).apply { leftMargin = dp(8); rightMargin = dp(12) })
        if (live) {
            val badge = label(11f, Color.WHITE, true).apply {
                text = "EN DIRECT"; letterSpacing = 0.1f
                background = shape(ACCENT, dp(5).toFloat()); setPadding(dp(8), dp(3), dp(8), dp(3)); setShadowLayer(0f, 0f, 0f, 0)
            }
            top.addView(badge, LinearLayout.LayoutParams(W, W).apply { rightMargin = dp(16) })
        }
        clockV = label(if (mobile) 15f else 18f, Color.WHITE, true)
        top.addView(clockV)
        if (mobile) top.addView(roundBtn(LOCK, 11, Color.TRANSPARENT) { lock(true) }, sq(46, 10))
        osd.addView(top, FrameLayout.LayoutParams(M, W, Gravity.TOP))

        // Centre (téléphone) : -10 s / lecture / +10 s, ou chaîne précédente / suivante
        if (mobile) {
            val center = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            center.addView(roundBtn(if (live) PREV else REW, 14, Color.argb(80, 0, 0, 0)) { if (live) zap(-1) else seekBy(-10000) }, sq(62))
            val bp = roundBtn(PAUSE, 20, Color.argb(100, 0, 0, 0)) { togglePlay() }
            bigPlay = bp
            center.addView(bp, sq(84, 44, 44))
            center.addView(roundBtn(if (live) NEXT else FWD, 14, Color.argb(80, 0, 0, 0)) { if (live) zap(1) else seekBy(10000) }, sq(62))
            osd.addView(center, FrameLayout.LayoutParams(W, W, Gravity.CENTER))
        }

        // Bas : barre de progression + boutons
        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(padH - dp(10), 0, padH - dp(10), padV)
        }
        val seekRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        posV = label(14f, Color.WHITE, true)
        scrub = Scrub(this)
        durV = label(14f, Color.argb(210, 255, 255, 255), true)
        seekRow.addView(posV, LinearLayout.LayoutParams(W, W).apply { leftMargin = dp(10) })
        seekRow.addView(scrub, LinearLayout.LayoutParams(0, dp(40), 1f).apply { leftMargin = dp(6); rightMargin = dp(6) })
        seekRow.addView(durV, LinearLayout.LayoutParams(W, W).apply { rightMargin = dp(10) })
        if (live) seekRow.visibility = View.GONE
        bottom.addView(seekRow, LinearLayout.LayoutParams(M, W))

        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        if (!mobile) {
            val pbn = roundBtn(PAUSE, 12, Color.TRANSPARENT) { togglePlay() }
            playBtn = pbn
            btnRow.addView(pbn, sq(52))
            if (live) {
                btnRow.addView(roundBtn(PREV, 13, Color.TRANSPARENT) { zap(-1) }, sq(52, 6))
                btnRow.addView(roundBtn(NEXT, 13, Color.TRANSPARENT) { zap(1) }, sq(52, 6))
            } else {
                btnRow.addView(roundBtn(REW, 11, Color.TRANSPARENT) { seekBy(-10000) }, sq(52, 6))
                btnRow.addView(roundBtn(FWD, 11, Color.TRANSPARENT) { seekBy(10000) }, sq(52, 6))
            }
        }
        endV = label(14f, Color.argb(200, 255, 255, 255))
        btnRow.addView(endV, LinearLayout.LayoutParams(W, W).apply { leftMargin = dp(if (mobile) 10 else 18) })
        btnRow.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        if (live) btnRow.addView(pill(LIST, "Chaînes") { openChannels() }, pillLp())
        btnRow.addView(pill(SUBS, if (mobile) "Langue" else "Audio et sous-titres") { openTracks() }, pillLp())
        if (!live) btnRow.addView(pill(SPEED, "Vitesse") { openSpeed() }, pillLp())
        btnRow.addView(pill(RATIO, "Format") { openFormat() }, pillLp())
        if (!live && items.size > 1) {
            val np = pill(NEXT, "Épisode suivant") { playNext() }
            nextPill = np
            btnRow.addView(np, pillLp())
        }
        bottom.addView(btnRow, LinearLayout.LayoutParams(M, W).apply { topMargin = dp(2) })
        osd.addView(bottom, FrameLayout.LayoutParams(M, W, Gravity.BOTTOM))
        root.addView(osd, FrameLayout.LayoutParams(M, M))

        // Bandeau d'information (chaîne, reprise de lecture…)
        info = label(if (mobile) 16f else 19f, Color.WHITE, true).apply {
            background = shape(Color.argb(215, 18, 18, 20), dp(14).toFloat())
            setPadding(dp(20), dp(12), dp(22), dp(12)); setShadowLayer(0f, 0f, 0f, 0)
            visibility = View.GONE
        }
        root.addView(info, FrameLayout.LayoutParams(W, W, Gravity.BOTTOM or Gravity.START).apply { leftMargin = padH; bottomMargin = padV + dp(8) })

        // Indication centrale (+10 s, volume, luminosité, position)
        flashV = label(if (mobile) 20f else 24f, Color.WHITE, true).apply {
            background = shape(Color.argb(180, 0, 0, 0), dp(30).toFloat())
            setPadding(dp(26), dp(12), dp(26), dp(12)); gravity = Gravity.CENTER; setShadowLayer(0f, 0f, 0f, 0)
            visibility = View.GONE
        }
        root.addView(flashV, FrameLayout.LayoutParams(W, W, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(if (mobile) 78 else 110) })

        // Carte « Épisode suivant »
        nextCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true; visibility = View.GONE
            background = shape(Color.argb(238, 22, 22, 24), dp(18).toFloat())
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val nl = label(12f, ACCENT, true).apply { text = "ÉPISODE SUIVANT"; letterSpacing = 0.1f; setShadowLayer(0f, 0f, 0f, 0) }
        nextTitle = label(17f, Color.WHITE, true).apply { maxWidth = dp(320); setSingleLine(true); ellipsize = TextUtils.TruncateAt.END }
        val nrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        nextBtn = textBtn("Lecture", true, PLAY) { playNext() }
        nrow.addView(nextBtn)
        nrow.addView(textBtn("Masquer", false) { nextDismissed = true; hideNext() }, LinearLayout.LayoutParams(W, W).apply { leftMargin = dp(10) })
        nextCard.addView(nl)
        nextCard.addView(nextTitle, LinearLayout.LayoutParams(W, W).apply { topMargin = dp(4) })
        nextCard.addView(nrow, LinearLayout.LayoutParams(W, W).apply { topMargin = dp(14) })
        root.addView(nextCard, FrameLayout.LayoutParams(W, W, Gravity.BOTTOM or Gravity.END).apply { rightMargin = padH; bottomMargin = dp(if (mobile) 118 else 150) })

        // Bouton de déverrouillage (téléphone)
        unlockBtn = textBtn("Déverrouiller", true, LOCK) { lock(false) }.apply { visibility = View.GONE }
        root.addView(unlockBtn, FrameLayout.LayoutParams(W, W, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(36) })

        // Fenêtre d'erreur
        errBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; isClickable = true; visibility = View.GONE
            background = shape(Color.argb(242, 22, 22, 24), dp(22).toFloat())
            setPadding(dp(32), dp(28), dp(32), dp(24))
        }
        val et = label(22f, Color.WHITE, true).apply { text = "Lecture impossible" }
        errMsg = label(15f, Color.argb(200, 255, 255, 255)).apply { gravity = Gravity.CENTER; maxWidth = dp(480) }
        val er = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        errRetry = textBtn("Réessayer", true) { retry() }
        er.addView(errRetry)
        if (live && items.size > 1) er.addView(textBtn("Chaîne suivante", false) { zap(1) }, LinearLayout.LayoutParams(W, W).apply { leftMargin = dp(10) })
        er.addView(textBtn("Retour", false) { finish() }, LinearLayout.LayoutParams(W, W).apply { leftMargin = dp(10) })
        errBox.addView(et)
        errBox.addView(errMsg, LinearLayout.LayoutParams(W, W).apply { topMargin = dp(10) })
        errBox.addView(er, LinearLayout.LayoutParams(W, W).apply { topMargin = dp(22) })
        root.addView(errBox, FrameLayout.LayoutParams(W, W, Gravity.CENTER))

        // Panneau latéral (chaînes, langues, vitesse, format)
        sheetWrap = FrameLayout(this).apply { visibility = View.GONE }
        val scrim = View(this).apply { setBackgroundColor(Color.argb(110, 0, 0, 0)); setOnClickListener { closeSheet(true) } }
        sheetWrap.addView(scrim, FrameLayout.LayoutParams(M, M))
        sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; isClickable = true
            val r = dp(22).toFloat()
            background = GradientDrawable().apply { setColor(Color.argb(246, 20, 20, 22)); cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r) }
            setPadding(dp(16), dp(24), dp(16), dp(16))
        }
        sheetTitle = label(20f, Color.WHITE, true).apply { setPadding(dp(14), 0, dp(14), dp(12)) }
        sheetScroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false }
        sheetList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sheetScroll.addView(sheetList, FrameLayout.LayoutParams(M, W))
        chList = ListView(this).apply {
            divider = null; dividerHeight = 0; cacheColorHint = Color.TRANSPARENT
            selector = shape(Color.argb(70, 255, 255, 255), dp(12).toFloat())
            visibility = View.GONE
            adapter = ChannelAdapter()
            setOnItemClickListener { _, _, p, _ -> closeSheet(false); if (p != index) load(p, false) }
        }
        sheet.addView(sheetTitle)
        sheet.addView(sheetScroll, LinearLayout.LayoutParams(M, 0, 1f))
        sheet.addView(chList, LinearLayout.LayoutParams(M, 0, 1f))
        sheetWrap.addView(sheet, FrameLayout.LayoutParams(sheetW, M, Gravity.END))
        root.addView(sheetWrap, FrameLayout.LayoutParams(M, M))

        setContentView(root)
    }

    private inner class ChannelAdapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int): Any = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val t = (convertView as? TextView) ?: TextView(this@PlayerActivity).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setPadding(dp(14), dp(13), dp(14), dp(13))
                setSingleLine(true); ellipsize = TextUtils.TruncateAt.END
            }
            t.text = "${position + 1}    ${items[position].title}"
            t.setTextColor(if (position == index) ACCENT else Color.WHITE)
            t.typeface = if (position == index) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            return t
        }
    }

    /* ------------------------------------------------------------------ */
    /* Petits outils d'interface                                           */
    /* ------------------------------------------------------------------ */

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun shape(color: Int, radius: Float): GradientDrawable = GradientDrawable().apply {
        if (radius < 0f) shape = GradientDrawable.OVAL else cornerRadius = radius
        setColor(color)
    }

    private fun states(normal: Int, radius: Float): StateListDrawable = StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), shape(Color.WHITE, radius))
        addState(intArrayOf(android.R.attr.state_pressed), shape(Color.argb(90, 255, 255, 255), radius))
        addState(intArrayOf(), shape(normal, radius))
    }

    private fun label(sp: Float, color: Int = Color.WHITE, bold: Boolean = false): TextView = TextView(this).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        setShadowLayer(dp(4).toFloat(), 0f, dp(1).toFloat(), Color.argb(150, 0, 0, 0))
    }

    private fun sq(size: Int, ml: Int = 0, mr: Int = 0) = LinearLayout.LayoutParams(dp(size), dp(size)).apply { leftMargin = dp(ml); rightMargin = dp(mr) }

    private fun pillLp() = LinearLayout.LayoutParams(W, W).apply { leftMargin = dp(6) }

    private fun roundBtn(kind: Int, pad: Int, bg: Int, onClick: () -> Unit): ImageView = ImageView(this).apply {
        setImageDrawable(Ico(kind))
        scaleType = ImageView.ScaleType.FIT_CENTER
        setPadding(dp(pad), dp(pad), dp(pad), dp(pad))
        background = states(bg, -1f)
        isFocusable = true; isClickable = true
        setOnClickListener { onClick(); if (osdShown) poke() }
        onFocusChangeListener = View.OnFocusChangeListener { v, f ->
            v.animate().scaleX(if (f) 1.12f else 1f).scaleY(if (f) 1.12f else 1f).setDuration(120).start()
        }
    }

    private fun pill(kind: Int, text: String, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (mobile) 13f else 15f)
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Color.BLACK, Color.WHITE)))
        val ic = Ico(kind)
        ic.setBounds(0, 0, dp(20), dp(20))
        setCompoundDrawables(ic, null, null, null)
        compoundDrawablePadding = dp(8)
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(14), dp(9), dp(16), dp(9))
        background = states(Color.TRANSPARENT, dp(22).toFloat())
        isFocusable = true; isClickable = true
        setOnClickListener { onClick() }
    }

    private fun textBtn(text: String, primary: Boolean, icon: Int = -1, onClick: () -> Unit): TextView = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (mobile) 14f else 16f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        val r = dp(24).toFloat()
        val nBg = if (primary) Color.WHITE else Color.argb(55, 255, 255, 255)
        val nTx = if (primary) Color.BLACK else Color.WHITE
        background = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), shape(ACCENT, r))
            addState(intArrayOf(android.R.attr.state_pressed), shape(Color.argb(150, 255, 255, 255), r))
            addState(intArrayOf(), shape(nBg, r))
        }
        setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Color.WHITE, nTx)))
        if (icon >= 0) {
            val d = Ico(icon, nTx, Color.WHITE)
            d.setBounds(0, 0, dp(18), dp(18))
            setCompoundDrawables(d, null, null, null)
            compoundDrawablePadding = dp(8)
        }
        setPadding(dp(22), dp(10), dp(22), dp(10))
        isFocusable = true; isClickable = true
        setOnClickListener { onClick() }
    }

    private fun fmt(ms: Long): String {
        val s = max(0L, ms / 1000)
        val hh = s / 3600
        val mm = (s % 3600) / 60
        val ss = s % 60
        return if (hh > 0) String.format(Locale.ROOT, "%d:%02d:%02d", hh, mm, ss) else String.format(Locale.ROOT, "%d:%02d", mm, ss)
    }

    /* ------------------------------------------------------------------ */
    /* Lecture                                                             */
    /* ------------------------------------------------------------------ */

    private fun load(i: Int, tryResume: Boolean) {
        save()
        index = i
        retries = 0
        readyOnce = false
        val cur = items[i]
        val b = MediaItem.Builder().setUri(cur.url)
        val u = cur.url.lowercase()
        if (u.contains(".m3u8")) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        else if (u.contains(".mpd")) b.setMimeType(MimeTypes.APPLICATION_MPD)
        player.setMediaItem(b.build())
        var resumed = 0L
        if (tryResume && !live) {
            val start = ProgressStore.resumePos(this, cur.key)
            if (start > 0) { player.seekTo(start); resumed = start }
        }
        player.prepare()
        player.playWhenReady = true

        titleV.text = cur.title
        subV.text = if (live) "Chaîne ${i + 1} sur ${items.size}" else cur.sub
        subV.visibility = if (subV.text.isEmpty()) View.GONE else View.VISIBLE
        loaderTitle.text = cur.title
        nextDismissed = false
        hideNext()
        hideErr()
        nextPill?.visibility = if (hasNext()) View.VISIBLE else View.GONE
        (chList.adapter as? BaseAdapter)?.notifyDataSetChanged()
        showLoader(true)

        if (live) {
            var t = "${i + 1}   ${cur.title}"
            if (!hinted && items.size > 1) {
                hinted = true
                t += if (mobile) "\nGlisse ↑ ↓ pour changer de chaîne" else "\nOK : liste des chaînes  ·  ▲ ▼ : changer de chaîne"
            }
            showInfo(t)
        } else if (resumed > 0) showInfo("Reprise à " + fmt(resumed), 3000)
    }

    private fun hasNext() = !live && index < items.size - 1

    private fun playNext() { if (hasNext()) load(index + 1, true) }

    private fun zap(dir: Int) {
        if (items.size < 2) return
        load((index + dir + items.size) % items.size, false)
    }

    private fun togglePlay() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        if (player.playbackState == Player.STATE_IDLE) player.prepare()
        player.playWhenReady = !player.playWhenReady
    }

    private fun seekBy(ms: Long) {
        if (live) return
        val d = player.duration
        var t = player.currentPosition + ms
        t = if (d > 0) t.coerceIn(0L, d) else max(0L, t)
        player.seekTo(t)
        flash((if (ms > 0) "+ " else "− ") + (abs(ms) / 1000) + " s")
        if (osdShown) poke()
    }

    private fun retry() {
        hideErr()
        retries = 0
        player.prepare()
        player.play()
    }

    private fun save() {
        if (live || items.isEmpty() || !::player.isInitialized) return
        val d = player.duration
        val p = player.currentPosition
        if (d > 0 && p > 0) ProgressStore.save(this, items[index].key, p, d)
    }

    private fun updatePlayIcons() {
        if (!::player.isInitialized) return
        val k = if (player.playWhenReady && player.playbackState != Player.STATE_ENDED) PAUSE else PLAY
        playBtn?.setImageDrawable(Ico(k))
        bigPlay?.setImageDrawable(Ico(k))
    }

    private fun tick() {
        clockV.text = clockFmt.format(Date())
        if (!::player.isInitialized || live) return
        val d = player.duration
        val p = player.currentPosition
        if (d > 0) {
            scrub.dur = d
            scrub.pos = p
            scrub.buf = player.bufferedPosition
            if (osdShown) {
                scrub.invalidate()
                if (!scrub.dragging) posV.text = fmt(p)
                durV.text = fmt(d)
                endV.text = "Fin à " + clockFmt.format(Date(System.currentTimeMillis() + ((d - p) / speed).toLong()))
            }
            val left = d - p
            if (hasNext() && !nextDismissed && !sheetOpen && d > 120000 && left in 1L..30000L) showNext(((left + 999) / 1000).toInt())
            else if (nextShown && left > 30000L) hideNext()
        } else if (osdShown) {
            posV.text = fmt(p); durV.text = "--:--"; endV.text = ""
        }
    }

    /* ------------------------------------------------------------------ */
    /* Affichage                                                           */
    /* ------------------------------------------------------------------ */

    private fun showOsd(target: View?) {
        if (locked || sheetOpen || inPip()) return
        if (!osdShown) {
            osdShown = true
            osd.animate().cancel()
            osd.visibility = View.VISIBLE
            osd.animate().alpha(1f).setDuration(180).start()
            info.visibility = View.GONE
            tick()
        }
        if (!mobile) {
            if (target != null) target.requestFocus()
            else if (osd.findFocus() == null) (playBtn ?: scrub).requestFocus()
        }
        poke()
    }

    private fun hideOsd() {
        h.removeCallbacks(autoHide)
        if (!osdShown) return
        osdShown = false
        osd.animate().cancel()
        osd.animate().alpha(0f).setDuration(220).withEndAction { if (!osdShown) osd.visibility = View.INVISIBLE }.start()
    }

    private fun poke() {
        h.removeCallbacks(autoHide)
        if (osdShown) h.postDelayed(autoHide, if (mobile) 3500L else 5000L)
    }

    private fun showLoader(on: Boolean) {
        loader.visibility = if (on && errBox.visibility != View.VISIBLE) View.VISIBLE else View.GONE
        loaderTitle.visibility = if (readyOnce) View.GONE else View.VISIBLE
    }

    private fun showInfo(t: String, ms: Long = 4000) {
        if (osdShown && !live) return
        info.animate().cancel()
        info.text = t
        info.alpha = 1f
        info.visibility = View.VISIBLE
        h.removeCallbacks(hideInfo)
        if (ms > 0) h.postDelayed(hideInfo, ms)
    }

    private fun flash(t: String, ms: Long = 900) {
        flashV.animate().cancel()
        flashV.text = t
        flashV.alpha = 1f
        flashV.visibility = View.VISIBLE
        h.removeCallbacks(hideFlash)
        if (ms > 0) h.postDelayed(hideFlash, ms)
    }

    private fun showNext(sec: Int) {
        if (!nextShown) {
            nextShown = true
            val n = items[index + 1]
            nextTitle.text = if (n.sub.isNotEmpty()) n.sub else n.title
            nextCard.visibility = View.VISIBLE
            nextCard.alpha = 0f
            nextCard.translationY = dp(24).toFloat()
            nextCard.animate().alpha(1f).translationY(0f).setDuration(250).start()
            if (!mobile && !osdShown) nextBtn.requestFocus()
        }
        nextBtn.text = "Lecture dans $sec s"
    }

    private fun hideNext() {
        nextShown = false
        nextCard.visibility = View.GONE
    }

    private fun showErr(msg: String) {
        hideOsd()
        hideNext()
        errMsg.text = msg
        errBox.visibility = View.VISIBLE
        loader.visibility = View.GONE
        if (!mobile) errRetry.requestFocus()
    }

    private fun hideErr() { errBox.visibility = View.GONE }

    private fun lock(on: Boolean) {
        locked = on
        if (on) {
            hideOsd()
            flash("Écran verrouillé", 1200)
            showUnlock()
        } else {
            unlockBtn.visibility = View.GONE
            showOsd(null)
        }
    }

    private fun showUnlock() {
        unlockBtn.visibility = View.VISIBLE
        h.removeCallbacks(hideUnlock)
        h.postDelayed(hideUnlock, 3000)
    }

    /* ------------------------------------------------------------------ */
    /* Panneau latéral                                                     */
    /* ------------------------------------------------------------------ */

    private fun showSheet() {
        hideOsd()
        hideNext()
        sheetOpen = true
        sheetWrap.visibility = View.VISIBLE
        sheet.animate().cancel()
        sheet.translationX = sheetW.toFloat()
        sheet.animate().translationX(0f).setDuration(200).start()
    }

    private fun closeSheet(reshow: Boolean) {
        if (!sheetOpen) return
        sheetOpen = false
        sheet.animate().cancel()
        sheet.animate().translationX(sheetW.toFloat()).setDuration(160).withEndAction { if (!sheetOpen) sheetWrap.visibility = View.GONE }.start()
        if (reshow) showOsd(null)
    }

    private fun openOptions(title: String, opts: List<Opt>) {
        sheetList.removeAllViews()
        var firstV: View? = null
        var selV: View? = null
        for (o in opts) {
            if (o.header) {
                val t = label(12f, Color.argb(150, 255, 255, 255), true).apply {
                    text = o.label.uppercase(Locale.FRENCH); letterSpacing = 0.1f; setShadowLayer(0f, 0f, 0f, 0)
                }
                sheetList.addView(t, LinearLayout.LayoutParams(M, W).apply {
                    topMargin = dp(if (sheetList.childCount == 0) 0 else 18); bottomMargin = dp(6); leftMargin = dp(14)
                })
                continue
            }
            val t = TextView(this).apply {
                text = o.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(ColorStateList(arrayOf(intArrayOf(android.R.attr.state_focused), intArrayOf()), intArrayOf(Color.BLACK, Color.WHITE)))
                typeface = if (o.sel) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                val ic: Drawable = if (o.sel) Ico(CHECK) else ColorDrawable(Color.TRANSPARENT)
                ic.setBounds(0, 0, dp(20), dp(20))
                setCompoundDrawables(ic, null, null, null)
                compoundDrawablePadding = dp(12)
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(14), dp(12), dp(14), dp(12))
                background = states(Color.TRANSPARENT, dp(12).toFloat())
                isFocusable = true; isClickable = true
                setOnClickListener { o.act?.invoke(); closeSheet(true) }
            }
            sheetList.addView(t, LinearLayout.LayoutParams(M, W).apply { bottomMargin = dp(2) })
            if (firstV == null) firstV = t
            if (o.sel && selV == null) selV = t
        }
        sheetTitle.text = title
        sheetScroll.visibility = View.VISIBLE
        chList.visibility = View.GONE
        showSheet()
        if (!mobile) (selV ?: firstV)?.requestFocus()
    }

    private fun openChannels() {
        sheetTitle.text = "Chaînes · ${items.size}"
        sheetScroll.visibility = View.GONE
        chList.visibility = View.VISIBLE
        (chList.adapter as? BaseAdapter)?.notifyDataSetChanged()
        showSheet()
        if (!mobile) { chList.requestFocus(); chList.setSelection(index) }
        else chList.setSelection(max(0, index - 3))
    }

    private fun trackName(f: Format, def: String): String {
        val parts = ArrayList<String>()
        val lb = f.label
        if (!lb.isNullOrBlank()) parts.add(lb)
        val lang = f.language
        if (!lang.isNullOrEmpty() && lang != "und") {
            val d = Locale(lang).getDisplayLanguage(Locale.FRENCH)
            if (d.isNotBlank() && parts.none { it.equals(d, true) }) parts.add(d.replaceFirstChar { it.uppercase() })
        }
        if (f.channelCount == 6) parts.add("5.1") else if (f.channelCount == 8) parts.add("7.1")
        return if (parts.isEmpty()) def else parts.joinToString(" · ")
    }

    private fun openTracks() {
        val opts = ArrayList<Opt>()
        val groups = player.currentTracks.groups
        opts.add(Opt("Audio", header = true))
        var n = 0
        for (g in groups) {
            if (g.type != C.TRACK_TYPE_AUDIO) continue
            val tg = g.mediaTrackGroup
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                n++
                opts.add(Opt(trackName(g.getTrackFormat(i), "Piste $n"), g.isTrackSelected(i)) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
                        .setOverrideForType(TrackSelectionOverride(tg, i))
                        .build()
                })
            }
        }
        if (n == 0) opts.add(Opt("Piste par défaut", true))

        opts.add(Opt("Sous-titres", header = true))
        val off = player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        val subs = ArrayList<Opt>()
        var anySel = false
        var m = 0
        for (g in groups) {
            if (g.type != C.TRACK_TYPE_TEXT) continue
            val tg = g.mediaTrackGroup
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                m++
                val sel = !off && g.isTrackSelected(i)
                if (sel) anySel = true
                subs.add(Opt(trackName(g.getTrackFormat(i), "Sous-titres $m"), sel) {
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .setOverrideForType(TrackSelectionOverride(tg, i))
                        .build()
                })
            }
        }
        opts.add(Opt("Désactivés", !anySel) {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .build()
        })
        opts.addAll(subs)
        openOptions(if (mobile) "Langue" else "Audio et sous-titres", opts)
    }

    private fun openSpeed() {
        val opts = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).map { v ->
            val txt = if (v == 1f) "Normale (1×)" else (if (v % 1f == 0f) v.toInt().toString() else v.toString()).replace('.', ',') + "×"
            Opt(txt, v == speed) { speed = v; player.setPlaybackSpeed(v); flash("Vitesse " + txt) }
        }
        openOptions("Vitesse de lecture", opts)
    }

    private fun openFormat() {
        val modes = listOf(
            Pair(AspectRatioFrameLayout.RESIZE_MODE_FIT, "Adapter à l'écran"),
            Pair(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, "Remplir l'écran (zoom)"),
            Pair(AspectRatioFrameLayout.RESIZE_MODE_FILL, "Étirer")
        )
        openOptions("Format de l'image", modes.map { p ->
            Opt(p.second, p.first == fitMode) {
                fitMode = p.first
                view.resizeMode = p.first
                prefs.edit().putInt("resize", p.first).apply()
                flash(p.second)
            }
        })
    }

    /* ------------------------------------------------------------------ */
    /* Gestes (téléphone)                                                  */
    /* ------------------------------------------------------------------ */

    private fun brightness(): Float {
        val b = window.attributes.screenBrightness
        if (b >= 0f) return b
        return try { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f } catch (e: Exception) { 0.5f }
    }

    private fun setBrightness(v: Float) {
        val lp = window.attributes
        lp.screenBrightness = v
        window.attributes = lp
    }

    private fun volume(): Float {
        val mx = max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        return am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / mx
    }

    private fun setVolume(v: Float) {
        val mx = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        try { am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * mx).roundToInt(), 0) } catch (e: Exception) { }
    }

    private fun handleTouch(e: MotionEvent): Boolean {
        if (locked) {
            if (e.actionMasked == MotionEvent.ACTION_UP) showUnlock()
            return true
        }
        gd.onTouchEvent(e)
        val a = e.actionMasked
        if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
            if (gMode == 1 && a == MotionEvent.ACTION_UP) { player.seekTo(gSeekTarget); poke() }
            if (gMode != 0) h.postDelayed(hideFlash, 500)
            gMode = 0
        }
        return true
    }

    private inner class Gestures : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean { gMode = 0; return true }

        override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
            if (osdShown) hideOsd() else showOsd(null)
            return true
        }

        override fun onDoubleTap(e: MotionEvent): Boolean {
            val w = touch.width
            if (live || w <= 0) { togglePlay(); return true }
            when {
                e.x < w * 0.4f -> seekBy(-10000)
                e.x > w * 0.6f -> seekBy(10000)
                else -> togglePlay()
            }
            return true
        }

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            if (e1 == null || live) return false
            val tx = e2.x - e1.x
            val ty = e2.y - e1.y
            if (gMode == 0) {
                val slop = dp(18)
                if (abs(tx) < slop && abs(ty) < slop) return false
                if (abs(tx) > abs(ty)) {
                    if (player.duration <= 0) return false
                    gMode = 1; gSeekBase = player.currentPosition; gSeekTarget = gSeekBase
                } else if (e1.x < touch.width / 2f) {
                    gMode = 2; gBase = brightness()
                } else {
                    gMode = 3; gBase = volume()
                }
            }
            when (gMode) {
                1 -> {
                    val d = player.duration
                    gSeekTarget = (gSeekBase + tx / max(1, touch.width) * 180000f).toLong().coerceIn(0L, max(0L, d))
                    val diff = gSeekTarget - gSeekBase
                    flash((if (diff >= 0) "+" else "−") + fmt(abs(diff)) + "     " + fmt(gSeekTarget) + " / " + fmt(d), 0)
                }
                2 -> {
                    val v = (gBase - ty / (touch.height * 0.7f)).coerceIn(0.02f, 1f)
                    setBrightness(v)
                    flash("Luminosité  " + (v * 100).roundToInt() + " %", 0)
                }
                3 -> {
                    val v = (gBase - ty / (touch.height * 0.7f)).coerceIn(0f, 1f)
                    setVolume(v)
                    flash("Volume  " + (v * 100).roundToInt() + " %", 0)
                }
            }
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            // Direct : glisser vers le haut = chaîne suivante, vers le bas = chaîne précédente
            if (e1 == null || !live) return false
            val dx = e2.x - e1.x
            val dy = e2.y - e1.y
            if (abs(dy) > abs(dx) * 1.5f && abs(dy) > dp(60) && abs(velocityY) > 250) {
                zap(if (dy < 0) 1 else -1)
                return true
            }
            return false
        }
    }

    /* ------------------------------------------------------------------ */
    /* Barre de progression personnalisée                                  */
    /* ------------------------------------------------------------------ */

    private fun startScrub() { h.removeCallbacks(autoHide) }

    private fun scrubbing(t: Long) {
        posV.text = fmt(t)
        flash(fmt(t) + "  /  " + fmt(scrub.dur), 0)
    }

    private fun endScrub(t: Long) {
        player.seekTo(t)
        h.postDelayed(hideFlash, 400)
        poke()
    }

    private inner class Scrub(c: Context) : View(c) {
        var dur = 0L
        var pos = 0L
        var buf = 0L
        var dragging = false
        var dragPos = 0L
        private val pt = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rf = RectF()
        private val commit = Runnable { if (dragging) { dragging = false; endScrub(dragPos); invalidate() } }

        init { isFocusable = true; isClickable = true }

        private fun xOf(t: Long): Float {
            val pad = dp(12).toFloat()
            val w = width - 2 * pad
            return pad + if (dur > 0) w * (t.coerceIn(0L, dur).toFloat() / dur) else 0f
        }

        private fun at(x: Float): Long {
            val pad = dp(12).toFloat()
            val w = width - 2 * pad
            if (w <= 0f || dur <= 0) return 0L
            return (((x - pad) / w).coerceIn(0f, 1f) * dur).toLong()
        }

        override fun onDraw(cv: Canvas) {
            super.onDraw(cv)
            val pad = dp(12).toFloat()
            val cy = height / 2f
            val big = isFocused || dragging
            val th = dp(if (big) 6 else 4).toFloat()
            val cur = if (dragging) dragPos else pos
            pt.color = Color.argb(70, 255, 255, 255)
            rf.set(pad, cy - th / 2, width - pad, cy + th / 2); cv.drawRoundRect(rf, th / 2, th / 2, pt)
            pt.color = Color.argb(110, 255, 255, 255)
            rf.set(pad, cy - th / 2, xOf(buf), cy + th / 2); cv.drawRoundRect(rf, th / 2, th / 2, pt)
            pt.color = ACCENT
            rf.set(pad, cy - th / 2, xOf(cur), cy + th / 2); cv.drawRoundRect(rf, th / 2, th / 2, pt)
            val x = xOf(cur)
            if (big) { pt.color = Color.WHITE; cv.drawCircle(x, cy, dp(11).toFloat(), pt) }
            pt.color = ACCENT
            cv.drawCircle(x, cy, dp(if (big) 8 else 6).toFloat(), pt)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (dur <= 0) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { parent?.requestDisallowInterceptTouchEvent(true); dragging = true; dragPos = at(e.x); startScrub(); scrubbing(dragPos) }
                MotionEvent.ACTION_MOVE -> { dragPos = at(e.x); scrubbing(dragPos) }
                MotionEvent.ACTION_UP -> { dragging = false; endScrub(at(e.x)); performClick() }
                MotionEvent.ACTION_CANCEL -> { dragging = false; h.post(hideFlash) }
            }
            invalidate()
            return true
        }

        override fun performClick(): Boolean { super.performClick(); return true }

        override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                step(if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, event.repeatCount)
                return true
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
                if (dragging) { removeCallbacks(commit); commit.run() } else togglePlay()
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
            if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) return true
            return super.onKeyUp(keyCode, event)
        }

        /** Avance / recule à la télécommande : plus on reste appuyé, plus on va vite. */
        fun step(dir: Int, rep: Int) {
            if (dur <= 0) return
            if (!dragging) { dragging = true; dragPos = pos; startScrub() }
            val st = when { rep > 40 -> 60000L; rep > 15 -> 30000L; else -> 10000L }
            dragPos = (dragPos + dir * st).coerceIn(0L, dur)
            scrubbing(dragPos)
            invalidate()
            removeCallbacks(commit)
            postDelayed(commit, 900)
        }

        override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
            super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
            invalidate()
        }
    }

    /* ------------------------------------------------------------------ */
    /* Icônes dessinées (pas d'emoji, nettes à toutes les tailles)         */
    /* ------------------------------------------------------------------ */

    private class Ico(private val kind: Int, private val normal: Int = Color.WHITE, private val focus: Int = Color.BLACK) : Drawable() {
        private var col = normal
        private var alph = 255
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
            textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
        }
        private val path = Path()
        private val r = RectF()
        private val r2 = RectF()

        override fun isStateful() = true

        override fun onStateChange(state: IntArray): Boolean {
            val c = if (state.contains(android.R.attr.state_focused)) focus else normal
            if (c == col) return false
            col = c
            invalidateSelf()
            return true
        }

        private fun fill() { p.style = Paint.Style.FILL_AND_STROKE; p.strokeWidth = 1.4f }
        private fun line(w: Float) { p.style = Paint.Style.STROKE; p.strokeWidth = w }

        private fun drawNext(c: Canvas) {
            fill()
            path.reset(); path.moveTo(5f, 5.5f); path.lineTo(14.5f, 12f); path.lineTo(5f, 18.5f); path.close()
            c.drawPath(path, p)
            p.style = Paint.Style.FILL
            r.set(16.2f, 5f, 19f, 19f); c.drawRoundRect(r, 1f, 1f, p)
        }

        override fun draw(c: Canvas) {
            val b = bounds
            val sz = minOf(b.width(), b.height()).toFloat()
            if (sz <= 0f) return
            val s = sz / 24f
            c.save()
            c.translate(b.exactCenterX() - 12f * s, b.exactCenterY() - 12f * s)
            c.scale(s, s)
            p.color = col
            p.alpha = Color.alpha(col) * alph / 255
            path.reset()
            when (kind) {
                PLAY -> { fill(); path.moveTo(7.5f, 4.8f); path.lineTo(19.5f, 12f); path.lineTo(7.5f, 19.2f); path.close(); c.drawPath(path, p) }
                PAUSE -> {
                    p.style = Paint.Style.FILL
                    r.set(6f, 4.5f, 10.2f, 19.5f); c.drawRoundRect(r, 1.4f, 1.4f, p)
                    r.set(13.8f, 4.5f, 18f, 19.5f); c.drawRoundRect(r, 1.4f, 1.4f, p)
                }
                BACK -> { line(2.6f); path.moveTo(15f, 4.5f); path.lineTo(7.5f, 12f); path.lineTo(15f, 19.5f); c.drawPath(path, p) }
                CLOSE -> { line(2.4f); c.drawLine(6f, 6f, 18f, 18f, p); c.drawLine(18f, 6f, 6f, 18f, p) }
                REW, FWD -> {
                    c.save()
                    if (kind == FWD) c.scale(-1f, 1f, 12f, 12f)
                    line(2f); r.set(3.5f, 3.5f, 20.5f, 20.5f); c.drawArc(r, -80f, 290f, false, p)
                    fill(); path.moveTo(8f, 3.5f); path.lineTo(12.6f, 0.8f); path.lineTo(12.6f, 6.2f); path.close(); c.drawPath(path, p)
                    c.restore()
                    p.style = Paint.Style.FILL; p.textSize = 7.5f
                    c.drawText("10", 12f, 14.7f, p)
                }
                NEXT -> drawNext(c)
                PREV -> { c.save(); c.scale(-1f, 1f, 12f, 12f); drawNext(c); c.restore() }
                LIST -> {
                    line(2.2f)
                    c.drawLine(9f, 6.5f, 20f, 6.5f, p); c.drawLine(9f, 12f, 20f, 12f, p); c.drawLine(9f, 17.5f, 20f, 17.5f, p)
                    p.style = Paint.Style.FILL
                    c.drawCircle(4.5f, 6.5f, 1.5f, p); c.drawCircle(4.5f, 12f, 1.5f, p); c.drawCircle(4.5f, 17.5f, 1.5f, p)
                }
                SUBS -> {
                    line(2f); r.set(2.5f, 4.5f, 21.5f, 19.5f); c.drawRoundRect(r, 3f, 3f, p)
                    line(2.2f)
                    c.drawLine(6.5f, 11.5f, 9.5f, 11.5f, p); c.drawLine(12.5f, 11.5f, 17.5f, 11.5f, p); c.drawLine(6.5f, 15.5f, 14f, 15.5f, p)
                }
                SPEED -> {
                    line(2.2f); r.set(3f, 5f, 21f, 23f); c.drawArc(r, 180f, 180f, false, p)
                    c.drawLine(12f, 14f, 16.5f, 9f, p)
                    p.style = Paint.Style.FILL; c.drawCircle(12f, 14f, 1.8f, p)
                }
                RATIO -> {
                    line(2.2f)
                    path.moveTo(3.5f, 9f); path.lineTo(3.5f, 5f); path.lineTo(8f, 5f)
                    path.moveTo(16f, 5f); path.lineTo(20.5f, 5f); path.lineTo(20.5f, 9f)
                    path.moveTo(20.5f, 15f); path.lineTo(20.5f, 19f); path.lineTo(16f, 19f)
                    path.moveTo(8f, 19f); path.lineTo(3.5f, 19f); path.lineTo(3.5f, 15f)
                    c.drawPath(path, p)
                }
                LOCK -> {
                    line(2.2f); r.set(5f, 10.5f, 19f, 21f); c.drawRoundRect(r, 2.5f, 2.5f, p)
                    r2.set(8f, 3.5f, 16f, 11.5f)
                    path.moveTo(8f, 10.5f); path.lineTo(8f, 7.5f); path.arcTo(r2, 180f, 180f); path.lineTo(16f, 10.5f)
                    c.drawPath(path, p)
                }
                CHECK -> { line(2.6f); path.moveTo(5f, 12.5f); path.lineTo(10f, 17.5f); path.lineTo(19.5f, 7f); c.drawPath(path, p) }
            }
            c.restore()
        }

        override fun setAlpha(alpha: Int) { alph = alpha; invalidateSelf() }
        override fun setColorFilter(colorFilter: ColorFilter?) { p.colorFilter = colorFilter; invalidateSelf() }
        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /* ------------------------------------------------------------------ */
    /* Télécommande                                                        */
    /* ------------------------------------------------------------------ */

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!::player.isInitialized) return super.dispatchKeyEvent(event)
        val k = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (k) {
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { togglePlay(); return true }
                KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); return true }
                KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); return true }
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(30000); return true }
                KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10000); return true }
                KeyEvent.KEYCODE_MEDIA_NEXT -> { if (live) zap(1) else playNext(); return true }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { if (live) zap(-1) else player.seekTo(0); return true }
                KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); return true }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); return true }
            }
            if (!sheetOpen && !locked && errBox.visibility != View.VISIBLE) {
                if (!osdShown) {
                    when (k) {
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            if (nextShown) playNext()
                            else if (live) openChannels()
                            else { togglePlay(); showOsd(playBtn) }
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            if (live) showOsd(playBtn)
                            else { showOsd(scrub); scrub.step(if (k == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, event.repeatCount) }
                            return true
                        }
                        KeyEvent.KEYCODE_DPAD_UP -> { if (live) zap(-1) else showOsd(playBtn); return true }
                        KeyEvent.KEYCODE_DPAD_DOWN -> { if (live) zap(1) else showOsd(playBtn); return true }
                        KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> { showOsd(playBtn); return true }
                    }
                } else poke()
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            sheetOpen -> closeSheet(true)
            locked -> showUnlock()
            !mobile && osdShown -> hideOsd()
            else -> {
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    /* ------------------------------------------------------------------ */
    /* Cycle de vie, plein écran, image dans l'image                       */
    /* ------------------------------------------------------------------ */

    private fun inPip(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) immersive()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Téléphone : bouton Accueil pendant la lecture = petite fenêtre flottante
        if (!mobile || !::player.isInitialized || !player.isPlaying) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                var ratio = Rational(16, 9)
                val vs = player.videoSize
                if (vs.width > 0 && vs.height > 0) {
                    val q = vs.width.toFloat() / vs.height
                    if (q in 0.5f..2.3f) ratio = Rational(vs.width, vs.height)
                }
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(ratio).build())
            } catch (e: Exception) { }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean) {
        @Suppress("DEPRECATION")
        super.onPictureInPictureModeChanged(isInPictureInPictureMode)
        if (isInPictureInPictureMode) {
            hideOsd(); hideNext(); closeSheet(false)
            info.visibility = View.GONE
            flashV.visibility = View.GONE
        } else if (stopped) finish()
    }

    override fun onStart() {
        super.onStart()
        stopped = false
    }

    override fun onPause() {
        super.onPause()
        save()
        if (::player.isInitialized && !inPip()) {
            resumePlay = player.playWhenReady
            player.pause()
        }
    }

    override fun onResume() {
        super.onResume()
        immersive()
        if (::player.isInitialized && resumePlay) player.play()
    }

    override fun onStop() {
        super.onStop()
        stopped = true
        if (::player.isInitialized) player.pause()
        if (inPip()) finish()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        if (::player.isInitialized) { save(); player.release() }
        super.onDestroy()
    }
}
