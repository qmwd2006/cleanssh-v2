package com.cleanssh.app.ssh.v2

import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.net.toUri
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
    private lateinit var verifyField: TextInputEditText
    private lateinit var algorithmSpinner: Spinner
    private lateinit var digitsSpinner: Spinner
    private lateinit var periodSpinner: Spinner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        existing = launchIntent.getStringExtra(EXTRA_ACCOUNT)?.let { id ->
            TotpStore.load(this).firstOrNull { it.id == id }
        }
        setContentView(R.layout.activity_add_authenticator)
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
        secretField.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        verifyField = findViewById(R.id.verify)
        algorithmSpinner = findViewById(R.id.algorithm_spinner)
        digitsSpinner = findViewById(R.id.digits_spinner)
        periodSpinner = findViewById(R.id.period_spinner)

        algorithmSpinner.adapter = simpleAdapter(listOf("SHA1", "SHA256", "SHA512"))
        digitsSpinner.adapter = simpleAdapter(listOf("6", "8"))
        periodSpinner.adapter = simpleAdapter(listOf("30", "60"))
        issuerField.setText(existing?.issuer.orEmpty())
        accountField.setText(existing?.account.orEmpty())
        algorithmSpinner.setSelection(listOf("SHA1", "SHA256", "SHA512").indexOf(existing?.algorithm).coerceAtLeast(0))
        digitsSpinner.setSelection(if (existing?.digits == 8) 1 else 0)
        periodSpinner.setSelection(if (existing?.period == 60) 1 else 0)
        secretField.hint = getString(
            if (existing == null) R.string.totp_secret else R.string.totp_secret_keep,
        )
        findViewById<MaterialButton>(R.id.import_clipboard).setOnClickListener { importClipboard() }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun simpleAdapter(values: List<String>): ArrayAdapter<String> =
        ArrayAdapter(this, android.R.layout.simple_spinner_item, values).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun importClipboard() {
        val manager = getSystemService(ClipboardManager::class.java)
        val text = manager.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.totp_required, Toast.LENGTH_SHORT).show()
            return
        }
        if (text.startsWith("otpauth://")) {
            val uri = text.toUri()
            val label = uri.path?.removePrefix("/").orEmpty()
            val issuer = uri.getQueryParameter("issuer")
                ?: label.substringBefore(':', "").ifBlank { "" }
            val account = label.substringAfter(':', label)
            issuerField.setText(issuer)
            accountField.setText(account)
            secretField.setText(uri.getQueryParameter("secret").orEmpty())
            algorithmSpinner.setSelection(
                listOf("SHA1", "SHA256", "SHA512").indexOf(uri.getQueryParameter("algorithm")).coerceAtLeast(0),
            )
            digitsSpinner.setSelection(if (uri.getQueryParameter("digits") == "8") 1 else 0)
            periodSpinner.setSelection(if (uri.getQueryParameter("period") == "60") 1 else 0)
        } else {
            secretField.setText(text)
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
        val algorithm = algorithmSpinner.selectedItem.toString()
        val digits = digitsSpinner.selectedItem.toString().toIntOrNull() ?: 6
        val period = periodSpinner.selectedItem.toString().toIntOrNull() ?: 30
        val code = runCatching {
            TotpGenerator.code(effective, System.currentTimeMillis() / 1000, digits, period, algorithm)
        }.getOrNull()
        if (code == null) {
            Toast.makeText(this, R.string.totp_invalid_secret, Toast.LENGTH_SHORT).show()
            return false
        }
        val verify = verifyField.text.toString().trim()
        if (verify.isNotEmpty() && verify != code) {
            Toast.makeText(this, R.string.authenticator_invalid_code, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val model = existing?.copy(
            issuer = issuer,
            account = account,
            digits = digits,
            period = period,
            algorithm = algorithm,
        ) ?: TotpAccount.new(issuer, account, digits, period, algorithm)
        TotpStore.upsert(this, model.copy(id = id))
        TotpStore.setSecret(this, id, effective)
        return true
    }
}
