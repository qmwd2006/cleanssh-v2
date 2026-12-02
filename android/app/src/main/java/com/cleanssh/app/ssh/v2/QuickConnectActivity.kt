package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText

/** Clone-style temporary SSH connection; credentials are not added to the address book. */
class QuickConnectActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "quick_host"
        const val EXTRA_PORT = "quick_port"
        const val EXTRA_USER = "quick_user"
        const val EXTRA_PASSWORD = "quick_password"
        const val EXTRA_CREDENTIAL = "quick_credential"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        setContentView(R.layout.activity_quick_connect)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        val hostField = findViewById<TextInputEditText>(R.id.host)
        hostField.setText(launchIntent.getStringExtra(EXTRA_HOST).orEmpty())
        findViewById<com.google.android.material.button.MaterialButton>(R.id.connect).setOnClickListener {
            connect(hostField.text.toString())
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun connect(input: String) {
        val parsed = parse(input.trim())
        if (parsed == null) {
            Toast.makeText(this, R.string.you_must_enter_an_address, Toast.LENGTH_SHORT).show()
            return
        }
        val (host, user, port) = parsed
        if (port !in 1..65535) {
            Toast.makeText(this, R.string.invalid_port, Toast.LENGTH_SHORT).show()
            return
        }
        if (host.isBlank() || !AddressValidator.isValid(host)) {
            Toast.makeText(this, R.string.invalid_address, Toast.LENGTH_SHORT).show()
            return
        }
        val credential = SshCredentialStore.load(this).firstOrNull { it.username == user }
        if (credential != null) {
            open(host, port, user, "", credential.id)
            return
        }
        promptCredentials(host, port, user)
    }

    private fun promptCredentials(host: String, port: Int, user: String) {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        val userField = EditText(this).apply {
            hint = getString(R.string.ssh_user)
            setText(user)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val passwordField = EditText(this).apply {
            hint = getString(R.string.ssh_password)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        column.addView(userField)
        column.addView(passwordField)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.quick_connect)
            .setView(column)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val login = userField.text.toString().trim()
                val password = passwordField.text.toString()
                if (login.isEmpty() || password.isEmpty()) {
                    Toast.makeText(this, R.string.ssh_required, Toast.LENGTH_SHORT).show()
                } else {
                    open(host, port, login, password, "")
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun open(host: String, port: Int, user: String, password: String, credentialId: String) {
        startActivity(
            Intent(this, SessionActivity::class.java)
                .putExtra(SessionActivity.EXTRA_QUICK_HOST, host)
                .putExtra(SessionActivity.EXTRA_QUICK_PORT, port)
                .putExtra(SessionActivity.EXTRA_QUICK_USER, user)
                .putExtra(SessionActivity.EXTRA_QUICK_PASSWORD, password)
                .putExtra(SessionActivity.EXTRA_QUICK_CREDENTIAL, credentialId),
        )
        finish()
    }

    /** Parses `[user@]host[:port]`, including bracketed IPv6 hosts. */
    private fun parse(raw: String): Triple<String, String, Int>? {
        if (raw.isBlank()) return null
        var rest = raw
        var user = ""
        val at = rest.lastIndexOf('@')
        if (at >= 0) {
            user = rest.substring(0, at)
            rest = rest.substring(at + 1)
        }
        var port = 22
        if (rest.startsWith("[")) {
            val end = rest.indexOf(']')
            if (end < 0) return null
            val host = rest.substring(1, end)
            val tail = rest.substring(end + 1)
            if (tail.startsWith(":")) port = tail.substring(1).toIntOrNull() ?: return null
            return Triple(host, user, port)
        }
        val colon = rest.lastIndexOf(':')
        if (colon >= 0 && rest.indexOf(':') == colon) {
            port = rest.substring(colon + 1).toIntOrNull() ?: return null
            rest = rest.substring(0, colon)
        }
        return Triple(rest, user, port)
    }
}
