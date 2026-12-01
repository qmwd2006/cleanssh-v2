package com.cleanssh.app.ssh

import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.UUID
import kotlin.concurrent.thread

/** Edits a reusable credential, including generated/imported/exported SSH keys. */
class CredentialEditActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CREDENTIAL = "credential_id"
    }

    private var existing: SshCredential? = null
    private var credentialId = ""
    private lateinit var nameField: EditText
    private lateinit var usernameField: EditText
    private lateinit var passwordField: EditText
    private lateinit var keyField: EditText
    private lateinit var passphraseField: EditText
    private lateinit var publicKeyField: EditText
    private lateinit var status: TextView
    private lateinit var generateButton: TextView
    private var pendingExport: String = ""

    private val importPrivate = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(::importPrivateKey)
    }
    private val exportPrivate = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        uri?.let { writeExport(it) }
    }
    private val exportFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        uri?.let { writeExport(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        existing = intent.getStringExtra(EXTRA_CREDENTIAL)?.let { id ->
            SshCredentialStore.load(this).firstOrNull { it.id == id }
        }
        credentialId = existing?.id.orEmpty()
        buildUi()
    }

    private fun buildUi() {
        nameField = field(R.string.credential_name, existing?.name.orEmpty())
        usernameField = field(R.string.credential_username, existing?.username.orEmpty())
        passwordField = field(
            R.string.credential_password,
            existing?.let { SshSecretStore.get(this, it.id, "password") }.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )
        keyField = field(
            R.string.credential_key,
            existing?.let { SshSecretStore.get(this, it.id, "key") }.orEmpty(),
            multiline = true,
        )
        passphraseField = field(
            R.string.credential_passphrase,
            existing?.let { SshSecretStore.get(this, it.id, "passphrase") }.orEmpty(),
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )
        publicKeyField = field(
            R.string.credential_public_key,
            existing?.publicKey.orEmpty(),
            multiline = true,
        )
        status = TextView(this).apply {
            setText(R.string.credential_help)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, dp(8), 0, dp(8))
        }
        generateButton = actionButton(R.string.credential_generate) { generateKey() }
        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(generateButton)
            addView(actionButton(R.string.credential_import) { importPrivate.launch(arrayOf("text/plain", "*/*")) })
            addView(actionButton(R.string.credential_export_private) {
                exportText(publicKey = false, mimePrivate = true)
            })
            addView(actionButton(R.string.credential_export_public) {
                exportText(publicKey = true, mimePrivate = false)
            })
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
            addField(nameField)
            addField(usernameField)
            addField(passwordField)
            addField(keyField)
            addField(passphraseField)
            addField(publicKeyField)
            addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(status)
            if (existing != null) {
                addView(actionButton(R.string.credential_delete) { confirmDelete() })
            }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(topButton(android.R.string.cancel) { finish() })
            addView(TextView(this@CredentialEditActivity).apply {
                setText(if (existing == null) R.string.credential_new else R.string.credential_edit)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18f)
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(topButton(R.string.ssh_demo_save) { if (save()) finish() })
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
            addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
            addView(
                ScrollView(this@CredentialEditActivity).apply { addView(column) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
            )
        }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun generateKey() {
        status.setText(R.string.credential_generating)
        generateButton.isEnabled = false
        thread(isDaemon = true, name = "cleanssh-keygen") {
            val result = runCatching { SshKeyTools.generate() }
            runOnUiThread {
                generateButton.isEnabled = true
                result.onSuccess { generated ->
                    keyField.setText(generated.privateKey)
                    publicKeyField.setText(generated.publicKey)
                    status.setText(R.string.credential_generated)
                }.onFailure {
                    status.setText(R.string.credential_generate_failed)
                }
            }
        }
    }

    private fun importPrivateKey(uri: Uri) {
        val text = runCatching {
            contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text.isNullOrBlank()) {
            Toast.makeText(this, R.string.credential_import_failed, Toast.LENGTH_SHORT).show()
            return
        }
        keyField.setText(text)
        status.setText(R.string.credential_imported)
        val passphrase = passphraseField.text.toString()
        thread(isDaemon = true, name = "cleanssh-key-import") {
            val public = SshKeyTools.publicKeyFromPrivate(this, text, passphrase)
            runOnUiThread {
                if (public != null) publicKeyField.setText(public)
            }
        }
    }

    private fun exportText(publicKey: Boolean, mimePrivate: Boolean) {
        val text = if (publicKey) publicKeyField.text.toString().trim() else keyField.text.toString().trim()
        if (text.isEmpty()) {
            Toast.makeText(
                this,
                if (publicKey) R.string.credential_export_public_empty else R.string.credential_export_private_empty,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        pendingExport = text + if (text.endsWith("\n")) "" else "\n"
        val base = nameField.text.toString().trim().ifEmpty { "credential" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = if (publicKey) "$base-public.pub" else "$base-private.key"
        if (mimePrivate) exportPrivate.launch(file) else exportFile.launch(file)
    }

    private fun writeExport(uri: Uri) {
        val text = pendingExport
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
                ?: error("cannot open output")
        }.isSuccess
        Toast.makeText(
            this,
            if (ok) R.string.credential_exported else R.string.credential_export_failed,
            Toast.LENGTH_SHORT,
        ).show()
        pendingExport = ""
    }

    private fun confirmDelete() {
        val credential = existing ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.credential_delete)
            .setMessage(R.string.credential_delete_confirm)
            .setPositiveButton(R.string.credential_delete) { _, _ ->
                SshCredentialStore.delete(this, credential.id)
                Toast.makeText(this, R.string.credential_delete, Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun save(): Boolean {
        val name = nameField.text.toString().trim()
        val username = usernameField.text.toString().trim()
        val password = passwordField.text.toString()
        val key = keyField.text.toString().trim()
        if (name.isEmpty() || username.isEmpty() || (password.isEmpty() && key.isEmpty())) {
            Toast.makeText(this, R.string.credential_required, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val credential = SshCredential(
            id = id,
            name = name,
            username = username,
            keyAuth = key.isNotEmpty(),
            publicKey = publicKeyField.text.toString().trim(),
        )
        SshCredentialStore.upsert(this, credential)
        if (key.isNotEmpty()) {
            SshSecretStore.put(this, id, "key", key)
            SshSecretStore.put(this, id, "passphrase", passphraseField.text.toString())
            SshSecretStore.put(this, id, "password", null)
        } else {
            SshSecretStore.put(this, id, "password", password)
            SshSecretStore.put(this, id, "key", null)
            SshSecretStore.put(this, id, "passphrase", null)
        }
        return true
    }

    private fun LinearLayout.addField(field: EditText) {
        addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun actionButton(id: Int, action: () -> Unit): TextView = TextView(this).apply {
        setText(id)
        gravity = Gravity.CENTER
        setTextColor(terminalControlColor(true))
        setPadding(dp(12), dp(8), dp(12), dp(8))
        isClickable = true
        isFocusable = true
        background = touchFeedback()
        setOnClickListener { action() }
    }

    private fun topButton(id: Int, action: () -> Unit): TextView = actionButton(id, action)

    private fun field(
        hint: Int,
        value: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT,
        multiline: Boolean = false,
    ) = EditText(this).apply {
        setHint(hint)
        setText(value)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        this.inputType = if (multiline) inputType or InputType.TYPE_TEXT_FLAG_MULTI_LINE else inputType
        setSingleLine(!multiline)
        if (multiline) {
            minLines = 4
            gravity = Gravity.TOP or Gravity.START
        }
    }
}