package com.cleanssh.app.ssh.v2

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Passphrase-encrypted backup of the current JSON stores, including credentials and TOTP secrets. */
internal object BackupManager {
    private const val FORMAT = "cleanssh-v2-backup"
    private const val VERSION = 1
    private const val ITERATIONS = 120_000
    private const val TAG = "AES/GCM/NoPadding"

    fun export(context: Context, password: String): String {
        val payload = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("hosts", hosts(context))
            .put("credentials", credentials(context))
            .put("snippets", snippets(context))
            .put("forwards", forwards(context))
            .put("totp", totp(context))
            .put("usage", SshUsageStore.snapshot(context))
            .put(
                "settings",
                JSONObject()
                    .put("theme", SshSettings.themeMode(context).key)
                    .put("font", SshSettings.fontSizeDp(context))
                    .put("margin", SshSettings.terminalMarginDp(context))
                    .put("bell_mode", SshSettings.bellMode(context).value)
                    .put("keyboard", SshSettings.showKeyboardOnResume(context))
                    .put("keep_screen_on", SshSettings.keepScreenOn(context))
                    .put("terminal_type", SshSettings.terminalType(context))
                    .put("terminal_theme", SshSettings.terminalThemeIndex(context))
                    .put("keyboard_layout", SshSettings.keyboardLayout(context).key)
                    .put("horizontal_swipe_mode", SshSettings.horizontalSwipeMode(context).value)
                    .put("fab_expand", SshSettings.fabExpand(context))
                    .put("tap_keyboard", SshSettings.tapTerminalShowsKeyboard(context))
                    .put("lock_height", SshSettings.lockTerminalHeight(context)),
            )
        return encrypt(payload.toString(), password)
    }

    fun restore(context: Context, payload: String, password: String) {
        val json = JSONObject(decrypt(payload, password))
        require(json.optString("format") == FORMAT) { "not a CleanSSH backup" }
        val hosts = mutableListOf<SshHost>()
        json.optJSONArray("hosts")?.let { array ->
            for (index in 0 until array.length()) {
                val o = array.getJSONObject(index)
                hosts += SshHost(
                    o.getString("id"),
                    o.optString("name", o.getString("host")),
                    o.getString("host"),
                    o.optInt("port", 22),
                    o.optString("user", ""),
                    o.optString("jumps", ""),
                    o.optString("forwards", ""),
                    o.optString("credentialId", ""),
                    o.optJSONArray("snippetIds")?.let { ids ->
                        (0 until ids.length()).map { ids.getString(it) }
                    }.orEmpty(),
                    o.optInt("themeIndex", -1),
                    o.optInt("fontSizeDp", -1),
                    o.optInt("backspaceMode", 0),
                    o.optBoolean("snippetOnReconnect", false),
                )
            }
        }
        val credentials = mutableListOf<SshCredential>()
        json.optJSONArray("credentials")?.let { array ->
            for (index in 0 until array.length()) {
                val o = array.getJSONObject(index)
                val credential = SshCredential(
                    o.getString("id"),
                    o.optString("name", ""),
                    o.optString("username", ""),
                    o.optBoolean("keyAuth", false),
                    o.optString("publicKey", ""),
                    o.optString("snippetId", ""),
                )
                credentials += credential
                SshSecretStore.put(context, credential.id, "password", o.optString("password", ""))
                SshSecretStore.put(context, credential.id, "key", o.optString("key", ""))
                SshSecretStore.put(context, credential.id, "passphrase", o.optString("passphrase", ""))
            }
        }
        val snippets = mutableListOf<SshSnippet>()
        json.optJSONArray("snippets")?.let { array ->
            for (index in 0 until array.length()) {
                val o = array.getJSONObject(index)
                snippets += SshSnippet(o.getString("id"), o.optString("name", ""), o.optString("command", ""))
            }
        }
        val forwards = mutableListOf<SshForwardProfile>()
        json.optJSONArray("forwards")?.let { array ->
            for (index in 0 until array.length()) {
                val o = array.getJSONObject(index)
                forwards += SshForwardProfile(
                    o.getString("id"),
                    o.optString("name", ""),
                    o.getString("hostId"),
                    o.optBoolean("local", true),
                    o.getInt("listenPort"),
                    o.optString("targetHost", ""),
                    o.getInt("targetPort"),
                    o.optBoolean("openInBrowser", false),
                    o.optBoolean("enabled", true),
                    o.optBoolean("socks", false),
                    o.optBoolean("useAsProxy", false),
                )
            }
        }
        val totp = mutableListOf<TotpAccount>()
        json.optJSONArray("totp")?.let { array ->
            for (index in 0 until array.length()) {
                val o = array.getJSONObject(index)
                val account = TotpAccount(
                    o.getString("id"),
                    o.optString("issuer", ""),
                    o.optString("account", ""),
                    o.optInt("digits", 6),
                    o.optInt("period", 30),
                    o.optString("algorithm", "SHA1"),
                )
                totp += account
                SshSecretStore.put(context, account.id, "totp_secret", o.optString("secret", ""))
            }
        }
        SshHostStore.replaceAll(context, hosts)
        SshCredentialStore.replaceAll(context, credentials)
        SshSnippetStore.replaceAll(context, snippets)
        SshForwardStore.replaceAll(context, forwards)
        TotpStore.replaceAll(context, totp)
        json.optJSONObject("usage")?.let { SshUsageStore.restore(context, it) }
        json.optJSONObject("settings")?.let { settings ->
            SshSettings.ThemeMode.entries.firstOrNull { it.key == settings.optString("theme") }
                ?.let { SshSettings.setThemeMode(context, it) }
            SshSettings.setFontSizeDp(context, settings.optInt("font", SshSettings.FONT_SIZE_DEFAULT_DP))
            SshSettings.setTerminalMarginDp(context, settings.optInt("margin", 0))
            val bellMode = if (settings.has("bell_mode")) {
                settings.optInt("bell_mode", 0)
            } else if (settings.optBoolean("bell", false)) {
                SshSettings.BellMode.VIBRATE.value
            } else {
                SshSettings.BellMode.DISABLED.value
            }
            SshSettings.setBellMode(
                context,
                SshSettings.BellMode.entries.firstOrNull { it.value == bellMode }
                    ?: SshSettings.BellMode.DISABLED,
            )
            SshSettings.setShowKeyboardOnResume(context, settings.optBoolean("keyboard", false))
            SshSettings.setTerminalType(
                context,
                settings.optString("terminal_type", "xterm-256color"),
            )
            SshSettings.setTerminalThemeIndex(context, settings.optInt("terminal_theme", -1))
            SshSettings.KeyboardLayout.entries
                .firstOrNull { it.key == settings.optString("keyboard_layout") }
                ?.let { SshSettings.setKeyboardLayout(context, it) }
            SshSettings.setKeepScreenOn(context, settings.optBoolean("keep_screen_on", false))
            val swipeMode = settings.optInt(
                "horizontal_swipe_mode",
                SshSettings.HorizontalSwipeMode.DISABLED.value,
            )
            SshSettings.setHorizontalSwipeMode(
                context,
                SshSettings.HorizontalSwipeMode.entries.firstOrNull { it.value == swipeMode }
                    ?: SshSettings.HorizontalSwipeMode.DISABLED,
            )
            SshSettings.setFabExpand(context, settings.optBoolean("fab_expand", false))
            SshSettings.setTapTerminalShowsKeyboard(context, settings.optBoolean("tap_keyboard", true))
            SshSettings.setLockTerminalHeight(context, settings.optBoolean("lock_height", false))
            SshSettings.applyTheme(context)
        }
    }

    private fun hosts(context: Context): JSONArray {
        val array = JSONArray()
        SshHostStore.load(context).forEach { host ->
            val snippets = JSONArray()
            host.snippetIds.forEach { snippets.put(it) }
            array.put(
                JSONObject()
                    .put("id", host.id)
                    .put("name", host.name)
                    .put("host", host.host)
                    .put("port", host.port)
                    .put("user", host.user)
                    .put("jumps", host.jumps)
                    .put("forwards", host.forwards)
                    .put("credentialId", host.credentialId)
                    .put("snippetIds", snippets)
                    .put("themeIndex", host.themeIndex)
                    .put("fontSizeDp", host.fontSizeDp)
                    .put("backspaceMode", host.backspaceMode)
                    .put("snippetOnReconnect", host.snippetOnReconnect),
            )
        }
        return array
    }

    private fun credentials(context: Context): JSONArray {
        val array = JSONArray()
        SshCredentialStore.load(context).forEach { credential ->
            array.put(
                JSONObject()
                    .put("id", credential.id)
                    .put("name", credential.name)
                    .put("username", credential.username)
                    .put("keyAuth", credential.keyAuth)
                    .put("publicKey", credential.publicKey)
                    .put("snippetId", credential.snippetId)
                    .put("password", SshSecretStore.get(context, credential.id, "password").orEmpty())
                    .put("key", SshSecretStore.get(context, credential.id, "key").orEmpty())
                    .put("passphrase", SshSecretStore.get(context, credential.id, "passphrase").orEmpty()),
            )
        }
        return array
    }

    private fun snippets(context: Context): JSONArray {
        val array = JSONArray()
        SshSnippetStore.load(context).forEach { snippet ->
            array.put(JSONObject().put("id", snippet.id).put("name", snippet.name).put("command", snippet.command))
        }
        return array
    }

    private fun forwards(context: Context): JSONArray {
        val array = JSONArray()
        SshForwardStore.load(context).forEach { forward ->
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
        return array
    }

    private fun totp(context: Context): JSONArray {
        val array = JSONArray()
        TotpStore.load(context).forEach { account ->
            array.put(
                JSONObject()
                    .put("id", account.id)
                    .put("issuer", account.issuer)
                    .put("account", account.account)
                    .put("digits", account.digits)
                    .put("period", account.period)
                    .put("algorithm", account.algorithm)
                    .put("secret", TotpStore.secret(context, account.id).orEmpty()),
            )
        }
        return array
    }

    private fun encrypt(plain: String, password: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = key(password, salt)
        val cipher = Cipher.getInstance(TAG)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return listOf(
            "v1",
            Base64.encodeToString(salt, Base64.NO_WRAP),
            Base64.encodeToString(iv, Base64.NO_WRAP),
            Base64.encodeToString(encrypted, Base64.NO_WRAP),
        ).joinToString(":")
    }

    private fun decrypt(value: String, password: String): String {
        val parts = value.split(':')
        require(parts.size == 4 && parts[0] == "v1") { "invalid backup" }
        val salt = Base64.decode(parts[1], Base64.NO_WRAP)
        val iv = Base64.decode(parts[2], Base64.NO_WRAP)
        val encrypted = Base64.decode(parts[3], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TAG)
        cipher.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(encrypted), Charsets.UTF_8)
    }

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        return try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}