package com.example.iptvplayer

import android.app.Activity
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var urlInput: EditText
    private lateinit var statusText: TextView
    private lateinit var channelList: RecyclerView

    private val adapter = ChannelAdapter { channel -> playChannel(channel) }
    private val io = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("iptv", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        playerView = findViewById(R.id.playerView)
        urlInput = findViewById(R.id.urlInput)
        statusText = findViewById(R.id.statusText)
        channelList = findViewById(R.id.channelList)

        channelList.layoutManager = LinearLayoutManager(this)
        channelList.adapter = adapter

        player = ExoPlayer.Builder(this).build()
        playerView.player = player

        findViewById<Button>(R.id.loadButton).setOnClickListener {
            loadPlaylist(urlInput.text.toString().trim())
        }

        val savedUrl = prefs.getString("url", "").orEmpty()
        urlInput.setText(savedUrl)
        if (savedUrl.isNotBlank()) {
            loadPlaylist(savedUrl)
        }
    }

    private fun loadPlaylist(url: String) {
        if (url.isBlank()) {
            statusText.text = "Entre une URL M3U."
            return
        }
        prefs.edit().putString("url", url).apply()
        statusText.text = "Chargement..."

        io.execute {
            val result = runCatching { M3uParser.parse(fetchText(url)) }
            runOnUiThread {
                result.onSuccess { list ->
                    adapter.submit(list)
                    statusText.text = "${list.size} chaîne(s) chargée(s)"
                }.onFailure { error ->
                    statusText.text = "Erreur : ${error.message}"
                }
            }
        }
    }

    private fun fetchText(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "IPTVPlayer/1.0")
            if (connection.responseCode !in 200..299) {
                throw IOException("HTTP ${connection.responseCode}")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun playChannel(channel: Channel) {
        player.setMediaItem(MediaItem.fromUri(channel.url))
        player.prepare()
        player.playWhenReady = true
        statusText.text = "Lecture : ${channel.name}"
    }

    override fun onDestroy() {
        player.release()
        io.shutdown()
        super.onDestroy()
    }
}
