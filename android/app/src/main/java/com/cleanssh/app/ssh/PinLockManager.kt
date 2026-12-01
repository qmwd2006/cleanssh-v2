package com.cleanssh.app.ssh

import android.content.Context
import android.content.Intent
import android.util.Base64
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Persisted PIN lock, timeout and secure-screen settings. */
internal object PinLockManager {
    private const val PREFS = "cleanssh_v2_security"
    private const val PIN = "pin_hash"
    private const val TIMEOUT = "pin_timeout"
    private const val LAST_BACKGROUND = "last_background"
    private const val SECURE = "secure_screen"
    private const val ITERATIONS = 120_000

    @Volatile
    private var unlocked = false
    @Volatile
    private var lockShowing = false

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isEnabled(context: Context): Boolean = prefs(context).getString(PIN, "").orEmpty().isNotEmpty()

    fun setPin(context: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = hash(pin, salt, ITERATIONS)
        prefs(context).edit {
            putString(
                PIN,
                "$ITERATIONS:${Base64.encodeToString(salt, Base64.NO_WRAP)}:${Base64.encodeToString(hash, Base64.NO_WRAP)}",
            )
        }
        unlocked = true
    }

    fun clear(context: Context) {
        prefs(context).edit { remove(PIN) }
        unlocked = true
    }

    fun verify(context: Context, pin: String): Boolean {
        val stored = prefs(context).getString(PIN, null) ?: return false
        val parts = stored.split(':')
        if (parts.size != 3) return false
        val iterations = parts[0].toIntOrNull() ?: return false
        val salt = runCatching { Base64.decode(parts[1], Base64.NO_WRAP) }.getOrNull() ?: return false
        val expected = runCatching { Base64.decode(parts[2], Base64.NO_WRAP) }.getOrNull() ?: return false
        val actual = hash(pin, salt, iterations)
        if (!actual.contentEquals(expected)) return false
        unlocked = true
        return true
    }

    fun timeoutSeconds(context: Context): Int =
        prefs(context).getInt(TIMEOUT, 60).coerceAtLeast(0)

    fun setTimeoutSeconds(context: Context, seconds: Int) {
        prefs(context).edit { putInt(TIMEOUT, seconds.coerceAtLeast(0)) }
    }

    fun secureScreen(context: Context): Boolean =
        prefs(context).getBoolean(SECURE, false)

    fun setSecureScreen(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(SECURE, on) }
    }

    fun markBackground(context: Context) {
        prefs(context).edit { putLong(LAST_BACKGROUND, System.currentTimeMillis()) }
        if (timeoutSeconds(context) == 0) unlocked = false
    }

    fun requiresUnlock(context: Context): Boolean {
        if (!isEnabled(context) || unlocked) return false
        val last = prefs(context).getLong(LAST_BACKGROUND, 0L)
        if (last == 0L) return true
        return System.currentTimeMillis() - last >= timeoutSeconds(context) * 1000L
    }

    fun gate(activity: AppCompatActivity) {
        if (!requiresUnlock(activity) || lockShowing) return
        lockShowing = true
        activity.startActivity(Intent(activity, LockActivity::class.java))
    }

    fun lockShown() {
        lockShowing = true
    }

    fun lockDismissed() {
        lockShowing = false
    }

    private fun hash(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}