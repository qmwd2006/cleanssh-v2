package com.cleanssh.app.ssh.v2

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** One managed port-forward profile, linked to a saved host. */
internal data class SshForwardProfile(
    val id: String,
    val name: String,
    val hostId: String,
    val local: Boolean,
    val listenPort: Int,
    val targetHost: String,
    val targetPort: Int,
    val openInBrowser: Boolean,
    val enabled: Boolean = true,
    val socks: Boolean = false,
    val useAsProxy: Boolean = false,
) {
    fun rule(): SshForward = SshForward(local, listenPort, targetHost, targetPort)

    fun summary(): String = if (socks) {
        "SOCKS $listenPort"
    } else {
        "${if (local) "L" else "R"} $listenPort -> $targetHost:$targetPort"
    }

    companion object {
        fun new(
            name: String,
            hostId: String,
            local: Boolean,
            listenPort: Int,
            targetHost: String,
            targetPort: Int,
            openInBrowser: Boolean,
            enabled: Boolean = true,
        ) = SshForwardProfile(
            UUID.randomUUID().toString(),
            name,
            hostId,
            local,
            listenPort,
            targetHost,
            targetPort,
            openInBrowser,
            enabled,
        )
    }
}

internal object SshForwardStore {
    private const val PREFS = "cleanssh_v2_forwards"
    private const val KEY = "forwards"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<SshForwardProfile> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val o = array.getJSONObject(index)
                SshForwardProfile(
                    o.getString("id"),
                    o.optString("name", ""),
                    o.getString("hostId"),
                    o.optBoolean("local", true),
                    o.getInt("listenPort"),
                    o.getString("targetHost"),
                    o.getInt("targetPort"),
                    o.optBoolean("openInBrowser", false),
                    o.optBoolean("enabled", true),
                    o.optBoolean("socks", false),
                    o.optBoolean("useAsProxy", false),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun forHost(context: Context, hostId: String): List<SshForwardProfile> =
        load(context).filter { it.hostId == hostId }

    fun upsert(context: Context, forward: SshForwardProfile) {
        val forwards = load(context).filterNot { it.id == forward.id } + forward
        write(context, forwards)
    }

    fun replaceAll(context: Context, forwards: List<SshForwardProfile>) {
        write(context, forwards)
    }

    fun delete(context: Context, id: String) {
        write(context, load(context).filterNot { it.id == id })
    }

    fun deleteForHost(context: Context, hostId: String) {
        write(context, load(context).filterNot { it.hostId == hostId })
    }

    /** Converts the old per-host `L/R port host port` lines into managed profiles once. */
    fun migrateLegacy(context: Context) {
        val existing = load(context).toMutableList()
        var changed = false
        SshHostStore.load(context).forEach { host ->
            if (host.forwards.isBlank()) return@forEach
            val rules = runCatching { host.rules() }.getOrDefault(emptyList())
            rules.forEachIndexed { index, rule ->
                val duplicate = existing.any {
                    it.hostId == host.id && it.local == rule.local &&
                        it.listenPort == rule.listenPort && it.targetHost == rule.host &&
                        it.targetPort == rule.port
                }
                if (!duplicate) {
                    existing += SshForwardProfile.new(
                        name = if (rules.size == 1) host.name else "${host.name} #${index + 1}",
                        hostId = host.id,
                        local = rule.local,
                        listenPort = rule.listenPort,
                        targetHost = rule.host,
                        targetPort = rule.port,
                        openInBrowser = false,
                    )
                    changed = true
                }
            }
            SshHostStore.upsert(context, host.copy(forwards = ""))
        }
        if (changed) write(context, existing)
    }

    private fun write(context: Context, forwards: List<SshForwardProfile>) {
        val array = JSONArray()
        forwards.forEach { forward ->
            array.put(
                JSONObject()
                    .put("id", forward.id)
                    .put("name", forward.name)
                    .put("hostId", forward.hostId)
                    .put("local", forward.local)
                    .put("listenPort", forward.listenPort)
                    .put("targetHost", forward.targetHost)
                    .put("targetPort", forward.targetPort)
                    .put("openInBrowser", forward.openInBrowser)
                    .put("enabled", forward.enabled)
                    .put("socks", forward.socks)
                    .put("useAsProxy", forward.useAsProxy),
            )
        }
        prefs(context).edit { putString(KEY, array.toString()) }
    }
}