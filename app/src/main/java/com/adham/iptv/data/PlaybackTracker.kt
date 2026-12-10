package com.adham.iptv.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class WatchHistoryItem(
    val key: String,
    val title: String,
    val image: String = "",
    val path: String? = null,
    val url: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val timestamp: Long = System.currentTimeMillis()
)

object PlaybackTracker {
    private const val PREFS_NAME = "iptv_playback_tracker"
    private const val KEY_HISTORY = "watch_history_json"

    fun savePosition(
        context: Context,
        key: String,
        positionMs: Long,
        durationMs: Long,
        title: String = "",
        image: String = "",
        path: String? = null,
        url: String? = null
    ) {
        if (key.isBlank() || positionMs <= 0) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val isFinished = durationMs > 0 && (positionMs >= durationMs - 15_000 || (positionMs.toFloat() / durationMs) >= 0.95f)

        if (isFinished || positionMs < 3_000) {
            sp.edit().remove(key).apply()
            removeHistory(context, key)
        } else {
            sp.edit().putLong(key, positionMs).apply()
            if (title.isNotEmpty()) {
                updateHistory(
                    context,
                    WatchHistoryItem(
                        key = key,
                        title = title,
                        image = image,
                        path = path,
                        url = url,
                        positionMs = positionMs,
                        durationMs = durationMs,
                        timestamp = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    fun getPosition(context: Context, key: String): Long {
        if (key.isBlank()) return 0L
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return sp.getLong(key, 0L)
    }

    fun clearPosition(context: Context, key: String) {
        if (key.isBlank()) return
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        sp.edit().remove(key).apply()
        removeHistory(context, key)
    }

    fun getHistory(context: Context): List<WatchHistoryItem> {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = sp.getString(KEY_HISTORY, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            val list = mutableListOf<WatchHistoryItem>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    WatchHistoryItem(
                        key = o.getString("key"),
                        title = o.getString("title"),
                        image = o.optString("image", ""),
                        path = if (o.has("path") && !o.isNull("path")) o.getString("path") else null,
                        url = if (o.has("url") && !o.isNull("url")) o.getString("url") else null,
                        positionMs = o.getLong("positionMs"),
                        durationMs = o.getLong("durationMs"),
                        timestamp = o.getLong("timestamp")
                    )
                )
            }
            list.sortedByDescending { it.timestamp }
        }.getOrDefault(emptyList())
    }

    private fun updateHistory(context: Context, item: WatchHistoryItem) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = getHistory(context).toMutableList()
        current.removeAll { it.key == item.key }
        current.add(0, item)
        val trimmed = current.take(20)
        val arr = JSONArray()
        for (h in trimmed) {
            val o = JSONObject()
            o.put("key", h.key)
            o.put("title", h.title)
            o.put("image", h.image)
            o.put("path", h.path)
            o.put("url", h.url)
            o.put("positionMs", h.positionMs)
            o.put("durationMs", h.durationMs)
            o.put("timestamp", h.timestamp)
            arr.put(o)
        }
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun removeHistory(context: Context, key: String) {
        val sp = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = getHistory(context).filter { it.key != key }
        val arr = JSONArray()
        for (h in current) {
            val o = JSONObject()
            o.put("key", h.key)
            o.put("title", h.title)
            o.put("image", h.image)
            o.put("path", h.path)
            o.put("url", h.url)
            o.put("positionMs", h.positionMs)
            o.put("durationMs", h.durationMs)
            o.put("timestamp", h.timestamp)
            arr.put(o)
        }
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun formatTime(ms: Long): String {
        val totalSec = ms / 1000
        val hours = totalSec / 3600
        val minutes = (totalSec % 3600) / 60
        val seconds = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
