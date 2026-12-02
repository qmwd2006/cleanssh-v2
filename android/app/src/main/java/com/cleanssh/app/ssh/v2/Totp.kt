package com.cleanssh.app.ssh.v2

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

internal data class TotpAccount(
    val id: String,
    val issuer: String,
    val account: String,
    val digits: Int = 6,
    val period: Int = 30,
    val algorithm: String = "SHA1",
) {
    companion object {
        fun new(issuer: String, account: String, digits: Int = 6, period: Int = 30, algorithm: String = "SHA1") =
            TotpAccount(UUID.randomUUID().toString(), issuer, account, digits, period, algorithm)
    }
}

internal object TotpStore {
    private const val PREFS = "cleanssh_v2_totp"
    private const val KEY = "accounts"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun load(context: Context): List<TotpAccount> {
        val raw = prefs(context).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).map { index ->
                val o = array.getJSONObject(index)
                TotpAccount(
                    o.getString("id"),
                    o.optString("issuer", ""),
                    o.optString("account", ""),
                    o.optInt("digits", 6),
                    o.optInt("period", 30),
                    o.optString("algorithm", "SHA1"),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun upsert(context: Context, account: TotpAccount) {
        val list = load(context).filterNot { it.id == account.id } + account
        write(context, list)
    }

    fun replaceAll(context: Context, accounts: List<TotpAccount>) {
        write(context, accounts)
    }

    fun delete(context: Context, id: String) {
        write(context, load(context).filterNot { it.id == id })
        SshSecretStore.clear(context, id)
    }

    fun secret(context: Context, id: String): String? =
        SshSecretStore.get(context, id, "totp_secret")

    fun setSecret(context: Context, id: String, secret: String) {
        SshSecretStore.put(context, id, "totp_secret", secret)
    }

    private fun write(context: Context, accounts: List<TotpAccount>) {
        val array = JSONArray()
        accounts.forEach { account ->
            array.put(
                JSONObject()
                    .put("id", account.id)
                    .put("issuer", account.issuer)
                    .put("account", account.account)
                    .put("digits", account.digits)
                    .put("period", account.period)
                    .put("algorithm", account.algorithm),
            )
        }
        prefs(context).edit { putString(KEY, array.toString()) }
    }
}

internal object TotpGenerator {
    fun code(secret: String, epochSeconds: Long, digits: Int, period: Int, algorithm: String): String {
        val key = base32(secret)
        val counter = epochSeconds / period
        val message = ByteArray(8) { index ->
            ((counter ushr ((7 - index) * 8)) and 0xFF).toByte()
        }
        val mac = Mac.getInstance("Hmac$algorithm")
        mac.init(SecretKeySpec(key, "Hmac$algorithm"))
        val hash = mac.doFinal(message)
        val offset = hash.last().toInt() and 0x0F
        val value = ((hash[offset].toInt() and 0x7F) shl 24) or
            ((hash[offset + 1].toInt() and 0xFF) shl 16) or
            ((hash[offset + 2].toInt() and 0xFF) shl 8) or
            (hash[offset + 3].toInt() and 0xFF)
        val modulo = (1..digits).fold(1) { value, _ -> value * 10 }
        return (value % modulo).toString().padStart(digits, '0')
    }

    fun remaining(epochSeconds: Long, period: Int): Int =
        (period - (epochSeconds % period)).toInt()

    private fun base32(value: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val clean = value.uppercase().replace(" ", "").trimEnd('=')
        var buffer = 0
        var bits = 0
        val output = ArrayList<Byte>(clean.length * 5 / 8)
        for (char in clean) {
            val index = alphabet.indexOf(char)
            require(index >= 0) { "invalid base32 secret" }
            buffer = (buffer shl 5) or index
            bits += 5
            if (bits >= 8) {
                bits -= 8
                output += ((buffer shr bits) and 0xFF).toByte()
            }
        }
        return output.toByteArray()
    }
}