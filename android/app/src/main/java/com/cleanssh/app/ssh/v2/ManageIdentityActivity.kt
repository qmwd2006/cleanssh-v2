package com.cleanssh.app.ssh.v2

import android.content.ClipData
import android.content.ClipboardManager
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
    }

    private var existing: SshCredential? = null
    private lateinit var nameField: TextInputEditText
    private lateinit var usernameField: TextInputEditText
    private lateinit var passwordStatus: TextView
    private lateinit var keyStatus: TextView
    private lateinit var passphraseStatus: TextView
    private lateinit var status: TextView
    private lateinit var generateButton: MaterialButton
    private lateinit var exportPrivateButton: MaterialButton
    private lateinit var exportPublicButton: MaterialButton
    private lateinit var copyPublicButton: MaterialButton
    private lateinit var deleteButton: MaterialButton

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
        existing = intent.getStringExtra(EXTRA_CREDENTIAL)?.let { id ->
            SshCredentialStore.load(this).firstOrNull { it.id == id }
        }
        setContentView(R.layout.activity_credential_edit_clone)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(if (existing == null) R.string.credential_new else R.string.credential_edit)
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

        nameField = findViewById(R.id.name)
        usernameField = findViewById(R.id.username)
        passwordStatus = findViewById(R.id.password_status)
        keyStatus = findViewById(R.id.key_status)
        passphraseStatus = findViewById(R.id.passphrase_status)
        status = findViewById(R.id.status)
        generateButton = findViewById(R.id.generate)
        exportPrivateButton = findViewById(R.id.export_private)
        exportPublicButton = findViewById(R.id.export_public)
        copyPublicButton = findViewById(R.id.copy_public)
        deleteButton = findViewById(R.id.delete)
        nameField.setText(existing?.name.orEmpty())
        usernameField.setText(existing?.username.orEmpty())
        deleteButton.visibility = if (existing == null) View.GONE else View.VISIBLE

        findViewById<MaterialButton>(R.id.password_button).setOnClickListener { editPassword() }
        findViewById<MaterialButton>(R.id.key_button).setOnClickListener {
            importPrivate.launch(arrayOf("text/plain", "*/*"))
        }
        findViewById<MaterialButton>(R.id.passphrase_button).setOnClickListener { editPassphrase() }
        generateButton.setOnClickListener { generateKey() }
        exportPrivateButton.setOnClickListener { exportKey(public = false) }
        exportPublicButton.setOnClickListener { exportKey(public = true) }
        copyPublicButton.setOnClickListener { copyPublicKey() }
        findViewById<MaterialButton>(R.id.clear_key).setOnClickListener { clearKey() }
        deleteButton.setOnClickListener { confirmDelete() }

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
        val passphrase = currentPassphrase()
        val public = currentPublic()
        passwordStatus.text = getString(
            if (password.isNullOrEmpty()) R.string.credential_password_unset else R.string.credential_password_set,
        )
        keyStatus.text = getString(
            if (key.isNullOrEmpty()) R.string.credential_key_unset else R.string.credential_key_set,
        )
        passphraseStatus.text = getString(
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
        SshCredentialStore.upsert(
            this,
            SshCredential(
                id = id,
                name = name,
                username = username,
                keyAuth = key.isNotEmpty(),
                publicKey = currentPublic().orEmpty(),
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