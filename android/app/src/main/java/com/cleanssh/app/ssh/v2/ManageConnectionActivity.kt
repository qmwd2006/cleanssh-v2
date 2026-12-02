package com.cleanssh.app.ssh.v2

import android.os.Bundle
import android.view.ViewGroup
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
import android.widget.TextView

/** Clone-style connection editor backed by the current host store. */
class ManageConnectionActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host_id"
    }

    private var existing: SshHost? = null
    private var selectedCredentialId = ""
    private val selectedSnippetIds = mutableSetOf<String>()

    private lateinit var nameField: TextInputEditText
    private lateinit var addressField: TextInputEditText
    private lateinit var portField: TextInputEditText
    private lateinit var jumpsField: TextInputEditText
    private lateinit var credentialValue: TextView
    private lateinit var snippetsValue: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        existing = intent.getStringExtra(EXTRA_HOST)?.let { SshHostStore.find(this, it) }
        selectedCredentialId = existing?.credentialId.orEmpty()
        selectedSnippetIds += existing?.snippetIds.orEmpty()
        setContentView(R.layout.activity_host_edit_clone)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(if (existing == null) R.string.ssh_demo_add else R.string.ssh_demo_edit)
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
        addressField = findViewById(R.id.address)
        portField = findViewById(R.id.port)
        jumpsField = findViewById(R.id.jumps)
        credentialValue = findViewById(R.id.credential)
        snippetsValue = findViewById(R.id.snippets)
        nameField.setText(existing?.name.orEmpty())
        addressField.setText(existing?.host.orEmpty())
        portField.setText(String.format(Locale.ROOT, "%d", existing?.port ?: 22))
        jumpsField.setText(existing?.jumps.orEmpty())
        findViewById<MaterialButton>(R.id.choose_credential).setOnClickListener { chooseCredential() }
        findViewById<MaterialButton>(R.id.choose_snippets).setOnClickListener { chooseSnippets() }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        renderCredential()
        renderSnippets()
    }

    override fun onResume() {
        super.onResume()
        if (::snippetsValue.isInitialized) renderSnippets()
    }

    private fun renderCredential() {
        val credential = SshCredentialStore.find(this, selectedCredentialId)
        credentialValue.text = when {
            selectedCredentialId.isBlank() -> getString(R.string.credential_none)
            credential != null -> getString(R.string.credential_option, credential.name, credential.username)
            else -> getString(R.string.credential_missing)
        }
    }

    private fun renderSnippets() {
        val selected = SshSnippetStore.selected(this, selectedSnippetIds)
        snippetsValue.text = if (selected.isEmpty()) {
            getString(R.string.snippet_selected_empty)
        } else {
            selected.joinToString("\n") { it.name }
        }
    }

    private fun chooseCredential() {
        val credentials = SshCredentialStore.load(this)
        val labels = mutableListOf(getString(R.string.credential_none))
        labels += credentials.map { getString(R.string.credential_option, it.name, it.username) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.credential_select)
            .setItems(labels.toTypedArray()) { _, which ->
                selectedCredentialId = if (which == 0) "" else credentials[which - 1].id
                renderCredential()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseSnippets() {
        val snippets = SshSnippetStore.load(this)
        if (snippets.isEmpty()) {
            Toast.makeText(this, R.string.snippet_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val checked = snippets.map { it.id in selectedSnippetIds }.toBooleanArray()
        val draft = selectedSnippetIds.toMutableSet()
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.snippet_select)
            .setMultiChoiceItems(snippets.map { it.name }.toTypedArray(), checked) { _, which, isChecked ->
                val id = snippets[which].id
                if (isChecked) draft += id else draft -= id
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                selectedSnippetIds.clear()
                selectedSnippetIds += draft
                renderSnippets()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun save(): Boolean {
        val hosts = SshHostStore.load(this)
        val address = addressField.text.toString().trim()
        val linkedCredential = SshCredentialStore.find(this, selectedCredentialId)
        val user = linkedCredential?.username.orEmpty()
        val port = portField.text.toString().trim().toIntOrNull()
        if (linkedCredential == null) {
            Toast.makeText(this, R.string.credential_required_for_host, Toast.LENGTH_SHORT).show()
            return false
        }
        if (address.isEmpty() || user.isEmpty()) {
            Toast.makeText(this, R.string.ssh_demo_required, Toast.LENGTH_SHORT).show()
            return false
        }
        if (port == null || port !in 1..65535) {
            Toast.makeText(this, R.string.ssh_demo_bad_port, Toast.LENGTH_SHORT).show()
            return false
        }
        val name = nameField.text.toString().trim().ifEmpty { address }
        val jumps = jumpsField.text.toString().split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (jumps.any { !hosts.any { h -> h.name == it && h.id != existing?.id } }) {
            val missing = jumps.first { jump -> hosts.none { it.name == jump && it.id != existing?.id } }
            Toast.makeText(this, getString(R.string.ssh_demo_unknown_jump, missing), Toast.LENGTH_SHORT).show()
            return false
        }
        if (hosts.any { it.id != existing?.id && it.name == name }) {
            Toast.makeText(this, R.string.ssh_demo_duplicate, Toast.LENGTH_SHORT).show()
            return false
        }
        val others = hosts.filter { it.id != existing?.id }
        val map = others.associate { it.name to it.jumpNames() }.toMutableMap()
        map[name] = jumps
        if (jumps.any { jump -> reaches(jump, name, map, mutableSetOf()) }) {
            Toast.makeText(this, R.string.ssh_demo_cycle, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = existing?.id ?: java.util.UUID.randomUUID().toString()
        SshHostStore.upsert(
            this,
            SshHost(
                id = id,
                name = name,
                host = address,
                port = port,
                user = user,
                jumps = jumps.joinToString(","),
                forwards = existing?.forwards.orEmpty(),
                credentialId = selectedCredentialId,
                snippetIds = SshSnippetStore.selected(this, selectedSnippetIds).map { it.id },
            ),
        )
        return true
    }

    private fun reaches(start: String, goal: String, map: Map<String, List<String>>, seen: MutableSet<String>): Boolean {
        if (start == goal) return true
        if (!seen.add(start)) return false
        return map[start].orEmpty().any { reaches(it, goal, map, seen) }
    }
}