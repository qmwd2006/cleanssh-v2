package com.cleanssh.app.ssh

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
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

/**
 * Edits a reusable credential. Passwords, passphrases and key material are never rendered:
 * the form only shows whether a secret is set and exposes explicit key actions.
 */
class CredentialEditActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CREDENTIAL = "credential_id"
    }

    private var existing: SshCredential? = null
    private lateinit var nameField: EditText
    private lateinit var usernameField: EditText
    private lateinit var passwordRow: TextView
    private lateinit var keyRow: TextView
    private lateinit var passphraseRow: TextView
    private lateinit var status: TextView
    private lateinit var generateButton: TextView
    private lateinit var exportPrivateButton: TextView
    private lateinit var exportPublicButton: TextView
    private lateinit var copyPublicButton: TextView

    private var pendingPassword: String? = null
    private var pendingKey: String? = null
    private var pendingPassphrase: String? = null
    private var pendingPublic: String? = null
    private var pendingExport = ""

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
        buildUi()
    }

    private fun buildUi() {
        nameField = field(R.string.credential_name, existing?.name.orEmpty())
        usernameField = field(R.string.credential_username, existing?.username.orEmpty())
        passwordRow = secretRow(R.string.credential_password) { editPassword() }
        keyRow = secretRow(R.string.credential_key) { importPrivate.launch(arrayOf("text/plain", "*/*")) }
        passphraseRow = secretRow(R.string.credential_passphrase) { editPassphrase() }
        status = TextView(this).apply {
            setText(R.string.credential_help)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(0, dp(8), 0, dp(8))
        }
        generateButton = actionButton(R.string.credential_generate) { generateKey() }
        exportPrivateButton = actionButton(R.string.credential_export_private) { exportKey(public = false) }
        exportPublicButton = actionButton(R.string.credential_export_public) { exportKey(public = true) }
        copyPublicButton = actionButton(R.string.credential_copy_public) { copyPublicKey() }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(generateButton)
            addView(actionButton(R.string.credential_import) { importPrivate.launch(arrayOf("text/plain", "*/*")) })
            addView(exportPrivateButton)
            addView(exportPublicButton)
            addView(copyPublicButton)
            addView(actionButton(R.string.credential_key_clear) { clearKey() })
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
            section(R.string.credential_section_identity)
            addField(nameField)
            addField(usernameField)
            section(R.string.credential_section_secrets)
            addView(passwordRow)
            addView(keyRow)
            addView(passphraseRow)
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
        updateRows()
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun updateRows() {
        val key = currentKey()
        val password = currentPassword()
        val passphrase = currentPassphrase()
        val public = currentPublic()
        passwordRow.text = getString(
            if (password.isNullOrEmpty()) R.string.credential_password_unset else R.string.credential_password_set,
        )
        keyRow.text = getString(
            if (key.isNullOrEmpty()) R.string.credential_key_unset else R.string.credential_key_set,
        )
        passphraseRow.text = getString(
            if (passphrase.isNullOrEmpty()) R.string.credential_passphrase_unset else R.string.credential_passphrase_set,
        )
        val canExportKey = !key.isNullOrEmpty()
        val canExportPublic = !public.isNullOrEmpty()
        exportPrivateButton.isEnabled = canExportKey
        exportPrivateButton.alpha = if (canExportKey) 1f else 0.4f
        exportPublicButton.isEnabled = canExportPublic
        exportPublicButton.alpha = if (canExportPublic) 1f else 0.4f
        copyPublicButton.isEnabled = canExportPublic
        copyPublicButton.alpha = if (canExportPublic) 1f else 0.4f
    }

    private fun currentPassword(): String? =
        pendingPassword ?: existing?.let { SshSecretStore.get(this, it.id, "password") }

    private fun currentKey(): String? =
        pendingKey ?: existing?.let { SshSecretStore.get(this, it.id, "key") }

    private fun currentPassphrase(): String? =
        pendingPassphrase ?: existing?.let { SshSecretStore.get(this, it.id, "passphrase") }

    private fun currentPublic(): String? =
        pendingPublic ?: existing?.publicKey

    private fun editPassword() {
        val input = passwordInput(R.string.credential_password_hint)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.credential_password_dialog)
            .setView(dialogField(input))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                pendingPassword = input.text.toString()
                updateRows()
            }
            .setNeutralButton(R.string.credential_clear) { _, _ ->
                pendingPassword = ""
                updateRows()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun editPassphrase() {
        val input = passwordInput(R.string.credential_passphrase_hint)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.credential_passphrase_dialog)
            .setView(dialogField(input))
            .setPositiveButton(android.R.string.ok) { _, _ ->
                pendingPassphrase = input.text.toString()
                updateRows()
                currentKey()?.let { key ->
                    if (currentPublic().isNullOrEmpty()) derivePublic(key, pendingPassphrase.orEmpty())
                }
            }
            .setNeutralButton(R.string.credential_clear) { _, _ ->
                pendingPassphrase = ""
                updateRows()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun generateKey() {
        status.setText(R.string.credential_generating)
        generateButton.isEnabled = false
        thread(isDaemon = true, name = "cleanssh-keygen") {
            val result = runCatching { SshKeyTools.generate() }
            runOnUiThread {
                generateButton.isEnabled = true
                result.onSuccess { generated ->
                    pendingKey = generated.privateKey
                    pendingPublic = generated.publicKey
                    pendingPassphrase = ""
                    updateRows()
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
        pendingKey = text
        pendingPublic = ""
        updateRows()
        status.setText(R.string.credential_imported)
        derivePublic(text, currentPassphrase().orEmpty())
    }

    private fun derivePublic(key: String, passphrase: String) {
        status.setText(R.string.credential_key_reading)
        thread(isDaemon = true, name = "cleanssh-key-import") {
            val public = SshKeyTools.publicKeyFromPrivate(this, key, passphrase)
            runOnUiThread {
                if (public != null) {
                    pendingPublic = public
                    status.setText(R.string.credential_imported)
                } else {
                    status.setText(R.string.credential_key_unreadable)
                }
                updateRows()
            }
        }
    }

    private fun clearKey() {
        pendingKey = ""
        pendingPublic = ""
        pendingPassphrase = ""
        updateRows()
        status.setText(R.string.credential_key_cleared)
    }

    private fun exportKey(public: Boolean) {
        val text = if (public) currentPublic() else currentKey()
        if (text.isNullOrEmpty()) {
            Toast.makeText(
                this,
                if (public) R.string.credential_export_public_empty else R.string.credential_export_private_empty,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        pendingExport = text + if (text.endsWith("\n")) "" else "\n"
        val base = nameField.text.toString().trim().ifEmpty { "credential" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        val file = if (public) "$base-public.pub" else "$base-private.key"
        if (public) exportFile.launch(file) else exportPrivate.launch(file)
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

    private fun copyPublicKey() {
        val public = currentPublic().orEmpty()
        if (public.isEmpty()) {
            Toast.makeText(this, R.string.credential_export_public_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val manager = getSystemService(ClipboardManager::class.java)
        manager.setPrimaryClip(ClipData.newPlainText(getString(R.string.credential_public_key), public))
        Toast.makeText(this, R.string.credential_public_copied, Toast.LENGTH_SHORT).show()
    }

    private fun confirmDelete() {
        val credential = existing ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.credential_delete)
            .setMessage(R.string.credential_delete_confirm)
            .setPositiveButton(R.string.credential_delete) { _, _ ->
                SshCredentialStore.delete(this, credential.id)
                Toast.makeText(this, R.string.credential_deleted, Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun save(): Boolean {
        val name = nameField.text.toString().trim()
        val username = usernameField.text.toString().trim()
        val key = currentKey().orEmpty()
        val password = currentPassword().orEmpty()
        if (name.isEmpty() || username.isEmpty() || (key.isEmpty() && password.isEmpty())) {
            Toast.makeText(this, R.string.credential_required, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val credential = SshCredential(
            id = id,
            name = name,
            username = username,
            keyAuth = key.isNotEmpty(),
            publicKey = currentPublic().orEmpty(),
        )
        SshCredentialStore.upsert(this, credential)
        SshSecretStore.put(this, id, "key", key.takeIf { it.isNotEmpty() })
        SshSecretStore.put(
            this,
            id,
            "passphrase",
            currentPassphrase().takeIf { key.isNotEmpty() },
        )
        SshSecretStore.put(this, id, "password", password.takeIf { it.isNotEmpty() })
        return true
    }

    private fun secretRow(label: Int, action: () -> Unit): TextView = TextView(this).apply {
        setText(label)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(0, dp(14), 0, dp(14))
        isClickable = true
        isFocusable = true
        background = touchFeedback()
        setOnClickListener { action() }
    }

    private fun passwordInput(hint: Int): EditText = EditText(this).apply {
        this.hint = getString(hint)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        transformationMethod = PasswordTransformationMethod.getInstance()
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setSingleLine()
    }

    private fun dialogField(input: EditText): View = FrameLayout(this).apply {
        setPadding(dp(24), dp(8), dp(24), 0)
        addView(input)
    }

    private fun LinearLayout.addField(field: EditText) {
        addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun LinearLayout.section(id: Int) {
        addView(TextView(this@CredentialEditActivity).apply {
            setText(id)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(4))
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        })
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