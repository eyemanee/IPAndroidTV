package com.example.iptvplayer

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.json.JSONObject

@androidx.annotation.OptIn(UnstableApi::class)
class PlayerActivity : Activity() {

    companion object {
        /** File d'attente JSON transmise par MainActivity (évite la limite de taille des Intent). */
        @JvmStatic var pending: String = "{}"
    }

    private data class Item(val url: String, val title: String, val sub: String, val key: String)

    private lateinit var player: ExoPlayer
    private lateinit var view: PlayerView
    private lateinit var info: TextView
    private val items = ArrayList<Item>()
    private var index = 0
    private var live = false
    private var retries = 0
    private val h = Handler(Looper.getMainLooper())
    private val hideInfo = Runnable { info.visibility = View.GONE }
    private val saver = object : Runnable {
        override fun run() { save(); h.postDelayed(this, 10000) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        view = PlayerView(this)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))
        info = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 20f
            setPadding(36, 20, 36, 20)
            setBackgroundResource(R.drawable.overlay_bg)
            visibility = View.GONE
        }
        root.addView(info, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START).apply {
            setMargins(48, 40, 48, 0)
        })
        setContentView(root)

        val o = try { JSONObject(pending) } catch (e: Exception) { JSONObject() }
        val arr = o.optJSONArray("items")
        if (arr != null) for (i in 0 until arr.length()) {
            val it = arr.getJSONObject(i)
            items.add(Item(it.optString("url"), it.optString("title"), it.optString("sub"), it.optString("key")))
        }
        if (items.isEmpty()) { finish(); return }
        index = o.optInt("index", 0).coerceIn(0, items.size - 1)
        live = o.optBoolean("live", false)
        val resume = o.optBoolean("resume", true)

        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("VLC/3.0.20 LibVLC/3.0.20")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(20000)
        player = ExoPlayer.Builder(this, DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(DefaultMediaSourceFactory(http))
            .build()

        view.player = player
        view.useController = !live
        view.setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
        view.isFocusable = true
        view.requestFocus()

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) retries = 0
                if (state == Player.STATE_ENDED) {
                    if (live) { player.seekToDefaultPosition(); player.prepare(); return }
                    val d = player.duration
                    if (d > 0) ProgressStore.save(this@PlayerActivity, items[index].key, d, d)
                    if (index < items.size - 1) load(index + 1, false) else finish()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    player.seekToDefaultPosition(); player.prepare(); return
                }
                if (retries < 3) {
                    retries++
                    show("Reconnexion… ($retries/3)")
                    h.postDelayed({ player.prepare(); player.play() }, 1500L * retries)
                } else {
                    show("Lecture impossible (${error.errorCodeName}).\nLe flux est peut-être hors ligne ou le format n'est pas pris en charge par cette TV.", 0)
                }
            }
        })

        load(index, resume)
        h.postDelayed(saver, 10000)
    }

    private fun load(i: Int, tryResume: Boolean) {
        save()
        index = i
        retries = 0
        val it = items[i]
        val b = MediaItem.Builder().setUri(it.url)
        val u = it.url.lowercase()
        if (u.contains(".m3u8")) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        else if (u.contains(".mpd")) b.setMimeType(MimeTypes.APPLICATION_MPD)
        player.setMediaItem(b.build())
        if (tryResume && !live) {
            val start = ProgressStore.resumePos(this, it.key)
            if (start > 0) player.seekTo(start)
        }
        player.prepare()
        player.playWhenReady = true
        if (live) show("${i + 1}/${items.size}   ${it.title}")
        else show(it.title + if (it.sub.isNotEmpty()) "\n${it.sub}" else "")
    }

    private fun show(t: String, ms: Long = 4000) {
        info.text = t
        info.visibility = View.VISIBLE
        h.removeCallbacks(hideInfo)
        if (ms > 0) h.postDelayed(hideInfo, ms)
    }

    private fun save() {
        if (live || items.isEmpty() || !::player.isInitialized) return
        val d = player.duration
        val p = player.currentPosition
        if (d > 0 && p > 0) ProgressStore.save(this, items[index].key, p, d)
    }

    private fun zap(dir: Int) {
        if (items.size < 2) return
        load((index + dir + items.size) % items.size, false)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && ::player.isInitialized) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP -> { zap(-1); return true }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> { zap(1); return true }
                KeyEvent.KEYCODE_DPAD_UP -> if (live) { zap(-1); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (live) { zap(1); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (live) {
                    show("${index + 1}/${items.size}   ${items[index].title}"); return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> if (!live && index < items.size - 1) { load(index + 1, false); return true }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onPause() {
        super.onPause()
        save()
        if (::player.isInitialized) player.pause()
    }

    override fun onResume() {
        super.onResume()
        if (::player.isInitialized) player.play()
    }

    override fun onDestroy() {
        h.removeCallbacksAndMessages(null)
        if (::player.isInitialized) { save(); player.release() }
        super.onDestroy()
    }
}
