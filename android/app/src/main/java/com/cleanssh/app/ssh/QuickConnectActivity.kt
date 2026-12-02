package com.cleanssh.app.ssh

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import java.util.Locale

/** Clone-style temporary SSH connection; credentials are not added to the address book. */
class QuickConnectActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "quick_host"
        const val EXTRA_PORT = "quick_port"
        const val EXTRA_USER = "quick_user"
        const val EXTRA_PASSWORD = "quick_password"
        const val EXTRA_CREDENTIAL = "quick_credential"
    }

    private var selectedCredentialId = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_quick_connect)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        val hostField = findViewById<TextInputEditText>(R.id.host)
        val portField = findViewById<TextInputEditText>(R.id.port)
        val userField = findViewById<TextInputEditText>(R.id.user)
        val passwordField = findViewById<TextInputEditText>(R.id.password)
        val credentialValue = findViewById<TextView>(R.id.credential)
        hostField.setText(intent.getStringExtra(EXTRA_HOST).orEmpty())
        portField.setText(String.format(Locale.ROOT, "%d", intent.getIntExtra(EXTRA_PORT, 22)))
        userField.setText(intent.getStringExtra(EXTRA_USER).orEmpty())
        passwordField.setText(intent.getStringExtra(EXTRA_PASSWORD).orEmpty())
        findViewById<MaterialButton>(R.id.choose_credential).setOnClickListener {
            val credentials = SshCredentialStore.load(this)
            val labels = mutableListOf(getString(R.string.credential_none))
            labels += credentials.map { getString(R.string.credential_option, it.name, it.username) }
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.credential_select)
                .setItems(labels.toTypedArray()) { _, which ->
                    selectedCredentialId = if (which == 0) "" else credentials[which - 1].id
                    val credential = SshCredentialStore.find(this, selectedCredentialId)
                    credentialValue.text = credential?.let {
                        getString(R.string.credential_option, it.name, it.username)
                    } ?: getString(R.string.credential_none)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
        findViewById<MaterialButton>(R.id.connect).setOnClickListener {
            val host = hostField.text.toString().trim()
            val port = portField.text.toString().trim().toIntOrNull()
            val user = userField.text.toString().trim()
            val password = passwordField.text.toString()
            val credential = SshCredentialStore.find(this, selectedCredentialId)
            if (host.isEmpty() || port == null || port !in 1..65535 ||
                (credential == null && (user.isEmpty() || password.isEmpty()))
            ) {
                Toast.makeText(this, R.string.ssh_demo_required, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            startActivity(
                Intent(this, SshTerminalActivity::class.java)
                    .putExtra(SshTerminalActivity.EXTRA_QUICK_HOST, host)
                    .putExtra(SshTerminalActivity.EXTRA_QUICK_PORT, port)
                    .putExtra(SshTerminalActivity.EXTRA_QUICK_USER, user)
                    .putExtra(SshTerminalActivity.EXTRA_QUICK_PASSWORD, password)
                    .putExtra(SshTerminalActivity.EXTRA_QUICK_CREDENTIAL, selectedCredentialId),
            )
            finish()
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }
}