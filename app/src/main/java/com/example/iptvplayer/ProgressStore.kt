package com.example.iptvplayer

import android.content.Context
import org.json.JSONObject

object ProgressStore {
    private fun sp(c: Context) = c.getSharedPreferences("progress", Context.MODE_PRIVATE)

    fun save(c: Context, key: String, pos: Long, dur: Long) {
        if (key.isEmpty()) return
        val o = JSONObject().put("p", pos).put("d", dur).put("t", System.currentTimeMillis())
        sp(c).edit().putString(key, o.toString()).apply()
    }

    /** Position de reprise (0 si rien ou si déjà presque terminé). */
    fun resumePos(c: Context, key: String): Long {
        if (key.isEmpty()) return 0
        val s = sp(c).getString(key, null) ?: return 0
        return try {
            val o = JSONObject(s)
            val p = o.optLong("p")
            val d = o.optLong("d")
            if (p > 15000 && (d <= 0 || p < d * 95 / 100)) p else 0
        } catch (e: Exception) { 0 }
    }

    fun all(c: Context, prefix: String): String {
        val out = JSONObject()
        for ((k, v) in sp(c).all) {
            if (k.startsWith(prefix) && v is String) {
                try { out.put(k, JSONObject(v)) } catch (e: Exception) { }
            }
        }
        return out.toString()
    }

    fun clear(c: Context, prefix: String) {
        val e = sp(c).edit()
        sp(c).all.keys.filter { it.startsWith(prefix) }.forEach { e.remove(it) }
        e.apply()
    }
}
