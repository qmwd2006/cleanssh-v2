package com.cleanssh.app.ssh.v2

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Reusable login credentials. Secrets live in [SshSecretStore] under [id]; this object stores
 * only metadata and the optional public key.
 */
internal data class SshCredential(
    val id: String,
    val name: String,
    val username: String,
    val keyAuth: Boolean,
    val publicKey: String = "",
    /** Optional generated "install public key" snippet. */
    val snippetId: String = "",
) {
    companion object {
        fun new(name: String, username: String, keyAuth: Boolean, publicKey: String = "") =
            SshCredential(UUID.randomUUID().toString(), name, username, keyAuth, publicKey)
    }
}

internal object SshCredentialStore {
    private const val PREFS = "cleanssh_v2_credentials"
    private const val KEY = "credentials"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<SshCredential> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val o = array.getJSONObject(index)
                SshCredential(
                    o.getString("id"),
                    o.getString("name"),
                    o.optString("username", ""),
                    o.optBoolean("keyAuth", false),
                    o.optString("publicKey", ""),
                    o.optString("snippetId", ""),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun find(context: Context, id: String?): SshCredential? =
        id?.takeIf { it.isNotBlank() }?.let { load(context).firstOrNull { it.id == id } }

    fun upsert(context: Context, credential: SshCredential) {
        val credentials = load(context).filterNot { it.id == credential.id } + credential
        write(context, credentials)
    }

    fun replaceAll(context: Context, credentials: List<SshCredential>) {
        write(context, credentials)
    }

    fun delete(context: Context, id: String) {
        write(context, load(context).filterNot { it.id == id })
        SshSecretStore.clear(context, id)
        SshHostStore.load(context)
            .filter { it.credentialId == id }
            .forEach { SshHostStore.upsert(context, it.copy(credentialId = "")) }
    }

    /**
     * Converts per-host secrets written by older builds into reusable credentials. Existing
     * hosts keep their legacy values as a fallback until the link is saved.
     */
    fun migrate(context: Context) {
        val known = load(context).mapTo(mutableSetOf()) { it.id }
        SshHostStore.load(context).forEach { host ->
            if (host.credentialId.isNotBlank() && host.credentialId in known) return@forEach
            val key = SshSecretStore.get(context, host.id, "key")
            val password = SshSecretStore.get(context, host.id, "password")
            if (key.isNullOrBlank() && password.isNullOrBlank()) return@forEach
            val credential = SshCredential.new(
                name = if (host.name.isBlank()) host.user else host.name,
                username = host.user,
                keyAuth = !key.isNullOrBlank(),
            )
            upsert(context, credential)
            if (!key.isNullOrBlank()) {
                SshSecretStore.put(context, credential.id, "key", key)
                SshSecretStore.put(
                    context,
                    credential.id,
                    "passphrase",
                    SshSecretStore.get(context, host.id, "passphrase"),
                )
            } else {
                SshSecretStore.put(context, credential.id, "password", password)
            }
            SshHostStore.upsert(context, host.copy(credentialId = credential.id))
            known += credential.id
        }
    }

    private fun write(context: Context, credentials: List<SshCredential>) {
        val array = JSONArray()
        credentials.forEach { credential ->
            array.put(
                JSONObject()
                    .put("id", credential.id)
                    .put("name", credential.name)
                    .put("username", credential.username)
                    .put("keyAuth", credential.keyAuth)
                    .put("publicKey", credential.publicKey)
                    .put("snippetId", credential.snippetId),
            )
        }
        prefs(context).edit { putString(KEY, array.toString()) }
    }
}