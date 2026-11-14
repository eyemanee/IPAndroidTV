package com.example.iptvplayer

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.PlayerView

/**
 * Lecteur plein écran (ExoPlayer).
 * - Chaînes : ▲/▼ (télécommande, contrôles masqués) ou CH+/CH- pour zapper.
 * - Films/épisodes : reprise automatique là où on s'était arrêté, épisode suivant enchaîné.
 */
class PlayerActivity : Activity() {

    data class Item(
        val url: String,
        val title: String,
        val subtitle: String,
        val key: String,
        val live: Boolean
    )

    companion object {
        const val USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"

        @Volatile
        var queue: List<Item> = emptyList()

        @Volatile
        var startIndex: Int = 0
    }

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var overlay: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val hideOverlay = Runnable { overlay.visibility = View.GONE }
    private var items: List<Item> = emptyList()
    private var index = 0
    private var retries = 0
    private var backConsumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        playerView = findViewById(R.id.player_view)
        overlay = findViewById(R.id.overlay)

        items = queue
        if (items.isEmpty()) {
            finish()
            return
        }
        val saved = savedInstanceState?.getInt("index", startIndex) ?: startIndex
        index = saved.coerceIn(0, items.size - 1)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("index", index)
    }

    override fun onStart() {
        super.onStart()
        if (items.isNotEmpty() && player == null) initPlayer()
    }

    override fun onStop() {
        savePosition()
        releasePlayer()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun initPlayer() {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setConstantBitrateSeekingEnabled(true)
        val renderers = DefaultRenderersFactory(this).setEnableDecoderFallback(true)

        val p = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory, extractors))
            .build()
        p.addListener(listener)
        playerView.player = p
        playerView.keepScreenOn = true
        player = p
        loadCurrent()
    }

    private fun releasePlayer() {
        handler.removeCallbacksAndMessages(null)
        player?.let {
            it.removeListener(listener)
            it.release()
        }
        player = null
        playerView.player = null
    }

    private fun loadCurrent() {
        val p = player ?: return
        val item = items[index]
        retries = 0
        val builder = MediaItem.Builder()
            .setUri(item.url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(item.title).build())
        val lower = item.url.lowercase()
        if (lower.contains(".m3u8")) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        } else if (lower.contains(".mpd")) {
            builder.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        val start = if (item.live) 0L else ProgressStore.resumePosition(this, item.key)
        if (start > 0L) {
            p.setMediaItem(builder.build(), start)
        } else {
            p.setMediaItem(builder.build())
        }
        p.prepare()
        p.playWhenReady = true

        val info = StringBuilder(item.title)
        if (item.subtitle.isNotEmpty()) info.append("\n").append(item.subtitle)
        if (item.live && items.size > 1) info.append("\n▲ ▼  changer de chaîne")
        showOverlay(info.toString(), 5000)
    }

    private fun showOverlay(text: String, durationMs: Long) {
        overlay.text = text
        overlay.visibility = View.VISIBLE
        handler.removeCallbacks(hideOverlay)
        if (durationMs > 0) handler.postDelayed(hideOverlay, durationMs)
    }

    private fun savePosition() {
        val p = player ?: return
        val item = items.getOrNull(index) ?: return
        if (item.live || item.key.isEmpty()) return
        val duration = p.duration
        val position = p.currentPosition
        if (duration != C.TIME_UNSET && duration > 0 && position > 0) {
            ProgressStore.save(this, item.key, position, duration)
        }
    }

    private fun switchBy(delta: Int) {
        if (items.size < 2) return
        val live = items[index].live
        val target = if (live) {
            ((index + delta) % items.size + items.size) % items.size
        } else {
            index + delta
        }
        if (target < 0 || target >= items.size) return
        savePosition()
        index = target
        loadCurrent()
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) {
                retries = 0
            }
            if (playbackState == Player.STATE_ENDED) {
                val item = items[index]
                if (item.live) {
                    player?.let {
                        it.seekToDefaultPosition()
                        it.prepare()
                    }
                } else {
                    val d = player?.duration ?: 0L
                    if (d > 0) ProgressStore.save(this@PlayerActivity, item.key, d, d)
                    if (index < items.size - 1) {
                        index++
                        loadCurrent()
                    } else {
                        finish()
                    }
                }
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val p = player ?: return
            if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                p.seekToDefaultPosition()
                p.prepare()
                return
            }
            if (retries < 3) {
                retries++
                showOverlay("Reconnexion… ($retries/3)", 3000)
                handler.postDelayed({ player?.prepare() }, 1500L * retries)
                return
            }
            showOverlay(
                "Lecture impossible (" + error.errorCodeName + ").\nLe flux est peut-être hors ligne ou dans un format non pris en charge.",
                0
            )
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN && playerView.isControllerFullyVisible) {
                playerView.hideController()
                backConsumed = true
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && backConsumed) {
                backConsumed = false
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        if (event.action == KeyEvent.ACTION_DOWN && items.size > 1) {
            val live = items[index].live
            val controllerVisible = playerView.isControllerFullyVisible
            when (event.keyCode) {
                KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                    switchBy(1)
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                    switchBy(-1)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    switchBy(1)
                    return true
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    switchBy(-1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> if (live && !controllerVisible) {
                    switchBy(-1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> if (live && !controllerVisible) {
                    switchBy(1)
                    return true
                }
            }
        }
        return playerView.dispatchKeyEvent(event) || super.dispatchKeyEvent(event)
    }
}
