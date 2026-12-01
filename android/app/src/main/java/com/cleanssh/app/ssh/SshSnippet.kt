package com.cleanssh.app.ssh

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A saved command that can run on demand and, optionally, after every SSH connect/reconnect. */
internal data class SshSnippet(
    val id: String,
    val name: String,
    val command: String,
    val hostId: String,
    val autoRun: Boolean,
) {
    companion object {
        fun new(name: String, command: String, hostId: String, autoRun: Boolean) =
            SshSnippet(UUID.randomUUID().toString(), name, command, hostId, autoRun)
    }
}

/** Command snippets scoped to one host. */
internal object SshSnippetStore {
    private const val PREFS = "cleanssh_v2_snippets"
    private const val KEY = "snippets"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<SshSnippet> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val o = array.getJSONObject(index)
                SshSnippet(
                    o.getString("id"),
                    o.getString("name"),
                    o.getString("command"),
                    o.optString("hostId", ""),
                    o.optBoolean("auto", false),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun forHost(context: Context, hostId: String?): List<SshSnippet> =
        hostId?.takeIf { it.isNotBlank() }
            ?.let { id -> load(context).filter { it.hostId == id } }
            .orEmpty()

    fun upsert(context: Context, snippet: SshSnippet) {
        val list = load(context).toMutableList()
        val index = list.indexOfFirst { it.id == snippet.id }
        if (index >= 0) list[index] = snippet else list += snippet
        write(context, list)
    }

    fun delete(context: Context, id: String) {
        write(context, load(context).filterNot { it.id == id })
    }

    /** Keeps snippets after a host deletion but removes their association. */
    fun clearHost(context: Context, hostId: String) {
        write(context, load(context).map { if (it.hostId == hostId) it.copy(hostId = "") else it })
    }

    private fun write(context: Context, snippets: List<SshSnippet>) {
        val array = JSONArray()
        snippets.forEach { snippet ->
            array.put(
                JSONObject()
                    .put("id", snippet.id)
                    .put("name", snippet.name)
                    .put("command", snippet.command)
                    .put("hostId", snippet.hostId)
                    .put("auto", snippet.autoRun),
            )
        }
        prefs(context).edit { putString(KEY, array.toString()) }
    }
}