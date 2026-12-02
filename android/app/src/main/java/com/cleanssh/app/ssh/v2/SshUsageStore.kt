package com.cleanssh.app.ssh.v2

import android.content.Context
import androidx.core.content.edit

/** Connection counters behind the launch screen's frequent list. */
internal object SshUsageStore {
    private const val PREFS = "cleanssh_v2_usage"
    private const val COUNT_PREFIX = "count/"
    private const val LAST_PREFIX = "last/"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun count(context: Context, hostId: String): Int =
        prefs(context).getInt(COUNT_PREFIX + hostId, 0)

    fun record(context: Context, hostId: String) {
        val store = prefs(context)
        store.edit {
            putInt(COUNT_PREFIX + hostId, count(context, hostId) + 1)
            putLong(LAST_PREFIX + hostId, System.currentTimeMillis())
        }
    }

    fun clear(context: Context, hostId: String) {
        prefs(context).edit {
            remove(COUNT_PREFIX + hostId)
            remove(LAST_PREFIX + hostId)
        }
    }

    fun recent(context: Context, hosts: List<SshHost>): List<Pair<SshHost, Int>> {
        val store = prefs(context)
        return hosts.mapNotNull { host ->
            val count = store.getInt(COUNT_PREFIX + host.id, 0)
            if (count > 0) host to count else null
        }.sortedWith(
            compareByDescending<Pair<SshHost, Int>> { it.second }
                .thenByDescending { store.getLong(LAST_PREFIX + it.first.id, 0L) }
                .thenBy { it.first.name },
        )
    }

    fun snapshot(context: Context): org.json.JSONObject {
        val out = org.json.JSONObject()
        val ids = mutableSetOf<String>()
        prefs(context).all.keys.forEach { key ->
            when {
                key.startsWith(COUNT_PREFIX) -> ids += key.removePrefix(COUNT_PREFIX)
                key.startsWith(LAST_PREFIX) -> ids += key.removePrefix(LAST_PREFIX)
            }
        }
        ids.forEach { id ->
            out.put(
                id,
                org.json.JSONObject()
                    .put("count", count(context, id))
                    .put("last", prefs(context).getLong(LAST_PREFIX + id, 0L)),
            )
        }
        return out
    }

    fun restore(context: Context, json: org.json.JSONObject) {
        val edit = prefs(context).edit().clear()
        json.keys().forEach { id ->
            val entry = json.optJSONObject(id) ?: return@forEach
            edit.putInt(COUNT_PREFIX + id, entry.optInt("count", 0))
            edit.putLong(LAST_PREFIX + id, entry.optLong("last", 0L))
        }
        edit.apply()
    }
}
