package com.example.iptvplayer

import android.content.Context
import org.json.JSONObject

/** Mémorise la position de lecture des films/épisodes (clé fournie par l'interface). */
object ProgressStore {
    private const val PREFS = "playback_progress"
    private const val KEY = "data"
    private const val MAX_ENTRIES = 400

    @Synchronized
    fun all(context: Context): JSONObject {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            JSONObject()
        }
    }

    @Synchronized
    fun save(context: Context, key: String, position: Long, duration: Long) {
        if (key.isEmpty()) return
        val data = all(context)
        val entry = JSONObject()
        entry.put("p", position)
        entry.put("d", duration)
        entry.put("t", System.currentTimeMillis())
        data.put(key, entry)
        trim(data)
        write(context, data)
    }

    @Synchronized
    fun remove(context: Context, key: String) {
        if (key.isEmpty()) return
        val data = all(context)
        data.remove(key)
        write(context, data)
    }

    fun resumePosition(context: Context, key: String): Long {
        if (key.isEmpty()) return 0L
        val entry = all(context).optJSONObject(key) ?: return 0L
        val position = entry.optLong("p")
        val duration = entry.optLong("d")
        return if (position > 10_000L && (duration <= 0L || position < duration - 30_000L)) position else 0L
    }

    private fun trim(data: JSONObject) {
        if (data.length() <= MAX_ENTRIES) return
        val keys = ArrayList<String>()
        val iterator = data.keys()
        while (iterator.hasNext()) keys.add(iterator.next())
        keys.sortBy { k -> data.optJSONObject(k)?.optLong("t") ?: 0L }
        for (i in 0 until keys.size - MAX_ENTRIES) data.remove(keys[i])
    }

    private fun write(context: Context, data: JSONObject) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY, data.toString())
            .apply()
    }
}
