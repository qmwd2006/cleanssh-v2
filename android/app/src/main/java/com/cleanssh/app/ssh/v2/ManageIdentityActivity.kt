package com.cleanssh.app.ssh.v2

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import java.util.UUID
import kotlin.concurrent.thread

/** Clone-style credential editor. Secrets remain status-only; key material is never rendered. */
class ManageIdentityActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_CREDENTIAL = "credential_id"
        const val EXTRA_DUPLICATE = "duplicate"
    }

    private var existing: SshCredential? = null
    private var isDuplicate = false
    private lateinit var nameField: TextInputEditText
    private lateinit var usernameField: TextInputEditText
    private lateinit var passwordStatus: TextView
    private lateinit var keyStatus: TextView
    private lateinit var status: TextView

    private var snippetId = ""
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
    ) { uri -> uri?.let { writeExport(it) } }
    private val exportFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> uri?.let { writeExport(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        isDuplicate = launchIntent.getBooleanExtra(EXTRA_DUPLICATE, false)
        existing = launchIntent.getStringExtra(EXTRA_CREDENTIAL)?.let { id ->
            SshCredentialStore.load(this).firstOrNull { it.id == id }
        }
        snippetId = existing?.snippetId.orEmpty()
        setContentView(R.layout.activity_manage_identity)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(
            if (existing == null || isDuplicate) R.string.new_identity else R.string.update_identity,
        )
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.identity_edit)
        toolbar.menu.findItem(R.id.action_delete).isVisible = existing != null && !isDuplicate
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_save -> {
                    if (save()) finish()
                    true
                }
                R.id.action_set_passphrase -> {
                    editPassphrase()
                    true
                }
                R.id.action_export_private -> {
                    exportKey(public = false)
                    true
                }
                R.id.action_export_public -> {
                    exportKey(public = true)
                    true
                }
                R.id.action_copy_public -> {
                    copyPublicKey()
                    true
                }
                R.id.action_clear_key -> {
                    clearKey()
                    true
                }
                R.id.action_delete -> {
                    confirmDelete()
                    true
                }
                else -> false
            }
        }

        nameField = findViewById(R.id.name)
        usernameField = findViewById(R.id.username)
        passwordStatus = findViewById(R.id.password_status)
        keyStatus = findViewById(R.id.key_status)
        status = findViewById(R.id.status)
        nameField.setText(
            if (isDuplicate && existing != null) {
                getString(R.string.copy_of, existing!!.name)
            } else {
                existing?.name.orEmpty()
            },
        )
        usernameField.setText(existing?.username.orEmpty())

        findViewById<MaterialButton>(R.id.password_button).setOnClickListener { editPassword() }
        findViewById<MaterialButton>(R.id.key_button).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.credential_key)
                .setItems(
                    arrayOf(
                        getString(R.string.credential_generate),
                        getString(R.string.credential_import),
                        getString(R.string.credential_paste),
                    ),
                ) { _, which ->
                    when (which) {
                        0 -> generateKey()
                        1 -> importPrivate.launch(arrayOf("text/plain", "*/*"))
                        else -> pastePrivateKey()
                    }
                }
                .show()
        }
        findViewById<MaterialButton>(R.id.generate_snippet).setOnClickListener { generateSnippet() }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        updateRows()
    }

    private fun updateRows() {
        val key = currentKey()
        val password = currentPassword()
        passwordStatus.text = getString(
            if (password.isNullOrEmpty()) R.string.not_set_value else R.string.set_optional,
        )
        keyStatus.text = getString(
            if (key.isNullOrEmpty()) R.string.not_set_value else R.string.set_optional,
        )
    }

    private fun currentPassword(): String? =
        pendingPassword ?: existing?.let { SshSecretStore.get(this, it.id, "password") }

    private fun currentKey(): String? =
        pendingKey ?: existing?.let { SshSecretStore.get(this, it.id, "key") }

    private fun currentPassphrase(): String? =
        pendingPassphrase ?: existing?.let { SshSecretStore.get(this, it.id, "passphrase") }

    private fun currentPublic(): String? = pendingPublic ?: existing?.publicKey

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
        val keyButton = findViewById<MaterialButton>(R.id.key_button)
        status.setText(R.string.credential_generating)
        keyButton.isEnabled = false
        thread(isDaemon = true, name = "cleanssh-keygen") {
            val result = runCatching { SshKeyTools.generate() }
            runOnUiThread {
                keyButton.isEnabled = true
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

    private fun pastePrivateKey() {
        val manager = getSystemService(ClipboardManager::class.java)
        val text = manager.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty().trim()
        if (text.isEmpty()) {
            Toast.makeText(this, R.string.credential_import_failed, Toast.LENGTH_SHORT).show()
            return
        }
        pendingKey = text
        pendingPublic = ""
        updateRows()
        status.setText(R.string.credential_imported)
        derivePublic(text, currentPassphrase().orEmpty())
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

    private fun generateSnippet() {
        val public = currentPublic().orEmpty().trim()
        if (public.isEmpty()) {
            Toast.makeText(this, R.string.identity_has_no_key, Toast.LENGTH_SHORT).show()
            return
        }
        val name = "Add Key: " + nameField.text.toString().trim().ifEmpty { "identity" }
        val command = "mkdir -p ~/.ssh && chmod 700 ~/.ssh && " +
            "printf '%s\\n' '$public' >> ~/.ssh/authorized_keys && chmod 600 ~/.ssh/authorized_keys"
        val existingSnippet = SshSnippetStore.load(this).firstOrNull { it.id == snippetId }
        val snippet = SshSnippet(
            id = existingSnippet?.id ?: UUID.randomUUID().toString(),
            name = name,
            command = command,
        )
        SshSnippetStore.upsert(this, snippet)
        snippetId = snippet.id
        status.setText(if (existingSnippet == null) R.string.snippet_created else R.string.snippet_updated)
    }

    private fun confirmDelete() {
        val credential = existing ?: return
        val linked = SshHostStore.load(this).count { it.credentialId == credential.id }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.credential_delete)
            .setMessage(
                if (linked > 0) {
                    resources.getQuantityString(
                        R.plurals.credential_delete_confirm_linked,
                        linked,
                        linked,
                    )
                } else {
                    getString(R.string.credential_delete_confirm)
                },
            )
            .setPositiveButton(R.string.credential_delete) { _, _ ->
                SshCredentialStore.delete(this, credential.id)
                credential.snippetId.takeIf { it.isNotBlank() }?.let { SshSnippetStore.delete(this, it) }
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
        val id = if (isDuplicate) UUID.randomUUID().toString() else existing?.id ?: UUID.randomUUID().toString()
        SshCredentialStore.upsert(
            this,
            SshCredential(
                id = id,
                name = name,
                username = username,
                keyAuth = key.isNotEmpty(),
                publicKey = currentPublic().orEmpty(),
                snippetId = snippetId,
            ),
        )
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
}