package com.cleanssh.app.ssh.v2

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A saved command in the shared snippet library. Hosts select which snippets to run. */
internal data class SshSnippet(
    val id: String,
    val name: String,
    val command: String,
) {
    companion object {
        fun new(name: String, command: String) =
            SshSnippet(UUID.randomUUID().toString(), name, command)
    }
}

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
                )
            }
        }.getOrDefault(emptyList())
    }

    /** Resolves a host's selected snippet IDs in library order. */
    fun selected(context: Context, ids: Collection<String>): List<SshSnippet> {
        val wanted = ids.toSet()
        if (wanted.isEmpty()) return emptyList()
        return load(context).filter { it.id in wanted }
    }

    fun upsert(context: Context, snippet: SshSnippet) {
        val list = load(context).toMutableList()
        val index = list.indexOfFirst { it.id == snippet.id }
        if (index >= 0) list[index] = snippet else list += snippet
        write(context, list)
    }

    fun replaceAll(context: Context, snippets: List<SshSnippet>) {
        write(context, snippets)
    }

    fun delete(context: Context, id: String) {
        write(context, load(context).filterNot { it.id == id })
    }

    /**
     * Older builds stored one host and an auto-run flag on each snippet. Move those auto-run
     * snippets into the owning host's selection and rewrite the library without the old fields.
     */
    fun migrateHostSelections(context: Context) {
        val raw = prefs(context).getString(KEY, null) ?: return
        val legacy = runCatching { JSONArray(raw) }.getOrNull() ?: return
        val selections = mutableMapOf<String, MutableSet<String>>()
        var hadLegacyFields = false
        for (index in 0 until legacy.length()) {
            val o = legacy.optJSONObject(index) ?: continue
            if (!o.has("hostId") && !o.has("auto")) continue
            hadLegacyFields = true
            val hostId = o.optString("hostId", "")
            if (hostId.isNotBlank() && o.optBoolean("auto", false)) {
                selections.getOrPut(hostId) { mutableSetOf() } += o.getString("id")
            }
        }
        if (!hadLegacyFields) return
        SshHostStore.load(context).forEach { host ->
            val extra = selections[host.id].orEmpty()
            if (extra.isNotEmpty()) {
                val merged = (host.snippetIds + extra).distinct()
                if (merged != host.snippetIds) {
                    SshHostStore.upsert(context, host.copy(snippetIds = merged))
                }
            }
        }
        write(context, load(context))
    }

    private fun write(context: Context, snippets: List<SshSnippet>) {
        val array = JSONArray()
        snippets.forEach { snippet ->
            array.put(
                JSONObject()
                    .put("id", snippet.id)
                    .put("name", snippet.name)
                    .put("command", snippet.command),
            )
        }
        prefs(context).edit { putString(KEY, array.toString()) }
    }
}