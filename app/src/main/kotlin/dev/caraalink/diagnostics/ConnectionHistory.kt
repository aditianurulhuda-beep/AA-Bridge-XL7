package dev.caraalink.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Simple persistent log of connection sessions (timestamp, mode, duration). */
object ConnectionHistory {
    private const val PREFS = "connection_history"
    private const val KEY = "entries"
    private const val MAX = 50

    data class Entry(val timestamp: Long, val mode: String, val durationMs: Long)

    private fun readEntries(prefs: SharedPreferences): JSONArray =
        try {
            JSONArray(prefs.getString(KEY, "[]"))
        } catch (e: JSONException) {
            Log.w("ConnectionHistory", "corrupt history, starting fresh: ${e.message}")
            JSONArray()
        }

    fun record(context: Context, mode: String, durationMs: Long) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = readEntries(prefs)
        val o = JSONObject().apply {
            put("ts", System.currentTimeMillis())
            put("mode", mode)
            put("dur", durationMs)
        }
        arr.put(o)
        // trim
        val trimmed = JSONArray()
        val start = (arr.length() - MAX).coerceAtLeast(0)
        for (i in start until arr.length()) trimmed.put(arr.get(i))
        prefs.edit().putString(KEY, trimmed.toString()).apply()
    }

    fun all(context: Context): List<Entry> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val arr = readEntries(prefs)
        val out = mutableListOf<Entry>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(Entry(o.optLong("ts"), o.optString("mode"), o.optLong("dur")))
        }
        return out.sortedByDescending { it.timestamp }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
