package com.tanbeeh.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * One reminder, as the web UI (assets/index.html) stores it.
 * Field names match the JavaScript task objects exactly:
 * id ("t_<epochMs>"), title, at (epoch ms), preMin, repeatMin, note,
 * done, preFired, lastFiredAt, snoozeUntil, missedCount.
 */
data class TanbeehTask(
    val id: String,
    val title: String,
    val at: Long,
    val preMin: Int = 0,
    val repeatMin: Int = 0,
    val note: String = "",
    val done: Boolean = false,
    val preFired: Boolean = false,
    val lastFiredAt: Long = 0L,
    val snoozeUntil: Long = 0L,
    val missedCount: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("at", at)
        put("preMin", preMin)
        put("repeatMin", repeatMin)
        put("note", note)
        put("done", done)
        put("preFired", preFired)
        put("lastFiredAt", lastFiredAt)
        put("snoozeUntil", snoozeUntil)
        put("missedCount", missedCount)
    }

    companion object {
        fun fromJson(o: JSONObject): TanbeehTask? {
            val id = o.optString("id", "")
            if (id.isBlank()) return null
            return TanbeehTask(
                id = id,
                title = o.optString("title", ""),
                at = o.optLong("at", 0L),
                preMin = o.optInt("preMin", 0),
                repeatMin = o.optInt("repeatMin", 0),
                note = o.optString("note", ""),
                done = o.optBoolean("done", false),
                preFired = o.optBoolean("preFired", false),
                lastFiredAt = o.optLong("lastFiredAt", 0L),
                snoozeUntil = o.optLong("snoozeUntil", 0L),
                missedCount = o.optInt("missedCount", 0)
            )
        }
    }
}

/**
 * Single source of truth shared by the WebView and the native alarm code.
 * Tasks live as one JSON array in SharedPreferences ("tanbeeh_tasks"),
 * in exactly the same shape the JavaScript side uses, so
 * MainActivity.getTasks() can hand it straight back to the web UI
 * (nativeRefresh() in index.html) and the JS sync() can hand it to us.
 */
object TaskStore {

    private const val PREFS = "tanbeeh_store"
    private const val KEY_TASKS = "tanbeeh_tasks"
    private const val KEY_SCHEDULED = "tanbeeh_scheduled_keys"
    private const val KEY_TONE_URI = "tanbeeh_tone_uri"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun loadTasksJson(context: Context): String =
        prefs(context).getString(KEY_TASKS, "") ?: ""

    fun loadTasks(context: Context): List<TanbeehTask> {
        val raw = loadTasksJson(context)
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<TanbeehTask>()
            for (i in 0 until arr.length()) {
                val t = TanbeehTask.fromJson(arr.optJSONObject(i) ?: continue)
                if (t != null) out.add(t)
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveTasksJson(context: Context, json: String) {
        prefs(context).edit().putString(KEY_TASKS, json).apply()
    }

    fun saveTasks(context: Context, tasks: List<TanbeehTask>) {
        val arr = JSONArray()
        for (t in tasks) arr.put(t.toJson())
        saveTasksJson(context, arr.toString())
    }

    /** Apply [change] to the task with [taskId] and save. Returns true if found. */
    fun updateTask(context: Context, taskId: String, change: (TanbeehTask) -> TanbeehTask): Boolean {
        val tasks = loadTasks(context)
        var found = false
        val updated = tasks.map { t ->
            if (t.id == taskId) {
                found = true
                change(t)
            } else t
        }
        if (found) saveTasks(context, updated)
        return found
    }

    /** Keys of the alarms currently scheduled ("<taskId>|<kind>"), so stale
     *  alarms for deleted / finished tasks can be cancelled on reschedule. */
    fun loadScheduledKeys(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_SCHEDULED, emptySet()) ?: emptySet()

    fun saveScheduledKeys(context: Context, keys: Set<String>) {
        prefs(context).edit().putStringSet(KEY_SCHEDULED, keys).apply()
    }

    fun loadToneUri(context: Context): String? =
        prefs(context).getString(KEY_TONE_URI, null)

    fun saveToneUri(context: Context, uri: String?) {
        prefs(context).edit().putString(KEY_TONE_URI, uri).apply()
    }
}
