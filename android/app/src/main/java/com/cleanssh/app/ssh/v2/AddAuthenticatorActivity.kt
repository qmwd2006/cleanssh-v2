package com.cleanssh.app.ssh.v2

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import java.util.UUID

/** Editor for a TOTP account; secrets are stored encrypted and never prefilled. */
class AddAuthenticatorActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_ACCOUNT = "totp_account"
    }

    private var existing: TotpAccount? = null
    private lateinit var issuerField: TextInputEditText
    private lateinit var accountField: TextInputEditText
    private lateinit var secretField: TextInputEditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        existing = intent.getStringExtra(EXTRA_ACCOUNT)?.let { id ->
            TotpStore.load(this).firstOrNull { it.id == id }
        }
        setContentView(R.layout.activity_totp_edit)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(if (existing == null) R.string.totp_new else R.string.totp_edit)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.host_edit)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_save) {
                if (save()) finish()
                true
            } else {
                false
            }
        }
        issuerField = findViewById(R.id.issuer)
        accountField = findViewById(R.id.account)
        secretField = findViewById(R.id.secret)
        issuerField.setText(existing?.issuer.orEmpty())
        accountField.setText(existing?.account.orEmpty())
        secretField.hint = getString(
            if (existing == null) R.string.totp_secret else R.string.totp_secret_keep,
        )
        val delete = findViewById<MaterialButton>(R.id.delete)
        delete.visibility = if (existing == null) android.view.View.GONE else android.view.View.VISIBLE
        delete.setOnClickListener {
            existing?.let { TotpStore.delete(this, it.id) }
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

    private fun save(): Boolean {
        val issuer = issuerField.text.toString().trim()
        val account = accountField.text.toString().trim()
        val secret = secretField.text.toString().trim()
        if (account.isEmpty()) {
            Toast.makeText(this, R.string.totp_required, Toast.LENGTH_SHORT).show()
            return false
        }
        val existingSecret = existing?.let { TotpStore.secret(this, it.id) }
        val effective = secret.ifBlank { existingSecret.orEmpty() }
        if (effective.isBlank()) {
            Toast.makeText(this, R.string.totp_required, Toast.LENGTH_SHORT).show()
            return false
        }
        if (runCatching { TotpGenerator.code(effective, 0, 6, 30, "SHA1") }.isFailure) {
            Toast.makeText(this, R.string.totp_invalid_secret, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val model = existing?.copy(issuer = issuer, account = account)
            ?: TotpAccount.new(issuer, account)
        TotpStore.upsert(this, model.copy(id = id))
        TotpStore.setSecret(this, id, effective)
        return true
    }
}