package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText
import java.util.Locale

/** Clone-style connection editor backed by the current host store. */
class ManageConnectionActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host_id"
        const val EXTRA_DUPLICATE = "duplicate"
        private val FONT_SIZES = listOf(-1, 8, 10, 12, 14, 16, 18, 20, 24)
    }

    private var existing: SshHost? = null
    private var isDuplicate = false
    private var selectedCredentialId = ""
    private var selectedSnippetId = ""

    private lateinit var nameField: TextInputEditText
    private lateinit var addressField: TextInputEditText
    private lateinit var portField: TextInputEditText
    private lateinit var identitySpinner: Spinner
    private lateinit var viaSpinner: Spinner
    private lateinit var snippetSpinner: Spinner
    private lateinit var backspaceSpinner: Spinner
    private lateinit var themeSpinner: Spinner
    private lateinit var fontSpinner: Spinner
    private lateinit var snippetReconnect: MaterialSwitch

    private var credentials: List<SshCredential> = emptyList()
    private var viaHosts: List<SshHost> = emptyList()
    private var snippets: List<SshSnippet> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        isDuplicate = launchIntent.getBooleanExtra(EXTRA_DUPLICATE, false)
        existing = launchIntent.getStringExtra(EXTRA_HOST)?.let { SshHostStore.find(this, it) }
        selectedCredentialId = existing?.credentialId.orEmpty()
        selectedSnippetId = existing?.snippetIds?.firstOrNull().orEmpty()
        setContentView(R.layout.activity_manage_connection)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(
            if (existing == null || isDuplicate) R.string.ssh_add else R.string.ssh_edit,
        )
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
        identitySpinner = findViewById(R.id.identity_spinner)
        viaSpinner = findViewById(R.id.via_spinner)
        snippetSpinner = findViewById(R.id.snippet_spinner)
        backspaceSpinner = findViewById(R.id.backspace_spinner)
        themeSpinner = findViewById(R.id.theme_spinner)
        fontSpinner = findViewById(R.id.font_spinner)
        snippetReconnect = findViewById(R.id.snippet_reconnect)

        nameField.setText(
            if (isDuplicate && existing != null) {
                getString(R.string.copy_of, existing!!.name)
            } else {
                existing?.name.orEmpty()
            },
        )
        addressField.setText(existing?.host.orEmpty())
        portField.setText(String.format(Locale.ROOT, "%d", existing?.port ?: 22))
        snippetReconnect.isChecked = existing?.snippetOnReconnect == true

        bindStaticSpinners()
        bindIdentitySpinner()
        bindViaSpinner()
        bindSnippetSpinner()

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun bindStaticSpinners() {
        findViewById<Spinner>(R.id.type_spinner).adapter = simpleAdapter(listOf(getString(R.string.type_ssh)))

        backspaceSpinner.adapter = simpleAdapter(
            listOf(getString(R.string.backspace_default), getString(R.string.backspace_legacy)),
        )
        backspaceSpinner.setSelection((existing?.backspaceMode ?: 0).coerceIn(0, 1))

        themeSpinner.adapter = simpleAdapter(
            listOf(
                getString(R.string.theme_follow),
                getString(R.string.theme_light),
                getString(R.string.theme_dark),
            ),
        )
        themeSpinner.setSelection((existing?.themeIndex ?: -1).coerceIn(-1, 1) + 1)

        fontSpinner.adapter = simpleAdapter(
            FONT_SIZES.map { if (it < 0) getString(R.string.font_follow) else "$it dp" },
        )
        fontSpinner.setSelection(FONT_SIZES.indexOf(existing?.fontSizeDp ?: -1).coerceAtLeast(0))
    }

    private fun bindIdentitySpinner() {
        credentials = SshCredentialStore.load(this)
        val labels = mutableListOf(getString(R.string.form_none))
        labels += credentials.map { getString(R.string.credential_option, it.name, it.username) }
        identitySpinner.adapter = simpleAdapter(labels)
        val index = credentials.indexOfFirst { it.id == selectedCredentialId }
        identitySpinner.setSelection(if (index >= 0) index + 1 else 0)
    }

    private fun bindViaSpinner() {
        viaHosts = SshHostStore.load(this).filter { it.id != existing?.id }
        val labels = mutableListOf(getString(R.string.form_none))
        labels += viaHosts.map { it.name }
        viaSpinner.adapter = simpleAdapter(labels)
        val via = existing?.jumpNames()?.firstOrNull()
        val index = viaHosts.indexOfFirst { it.name == via }
        viaSpinner.setSelection(if (index >= 0) index + 1 else 0)
    }

    private fun bindSnippetSpinner() {
        snippets = SshSnippetStore.load(this)
        val labels = mutableListOf(getString(R.string.form_none))
        labels += snippets.map { it.name }
        snippetSpinner.adapter = simpleAdapter(labels)
        val index = snippets.indexOfFirst { it.id == selectedSnippetId }
        snippetSpinner.setSelection(if (index >= 0) index + 1 else 0)
    }

    private fun simpleAdapter(values: List<String>): ArrayAdapter<String> =
        ArrayAdapter(this, android.R.layout.simple_spinner_item, values).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun selectedCredential(): SshCredential? {
        val index = identitySpinner.selectedItemPosition
        return if (index <= 0) null else credentials.getOrNull(index - 1)
    }

    private fun selectedVia(): SshHost? {
        val index = viaSpinner.selectedItemPosition
        return if (index <= 0) null else viaHosts.getOrNull(index - 1)
    }

    private fun selectedSnippet(): SshSnippet? {
        val index = snippetSpinner.selectedItemPosition
        return if (index <= 0) null else snippets.getOrNull(index - 1)
    }

    private fun save(): Boolean {
        val hosts = SshHostStore.load(this)
        val address = addressField.text.toString().trim()
        val linkedCredential = selectedCredential()
        val user = linkedCredential?.username.orEmpty()
        val port = portField.text.toString().trim().toIntOrNull()
        if (linkedCredential == null) {
            Toast.makeText(this, R.string.credential_required_for_host, Toast.LENGTH_SHORT).show()
            return false
        }
        if (address.isEmpty() || address.any { it.isWhitespace() }) {
            Toast.makeText(this, R.string.invalid_address, Toast.LENGTH_SHORT).show()
            return false
        }
        if (user.isEmpty()) {
            Toast.makeText(this, R.string.ssh_required, Toast.LENGTH_SHORT).show()
            return false
        }
        if (port == null || port !in 1..65535) {
            Toast.makeText(this, R.string.ssh_bad_port, Toast.LENGTH_SHORT).show()
            return false
        }
        val name = nameField.text.toString().trim().ifEmpty { address }
        val editId = if (isDuplicate) null else existing?.id
        val via = selectedVia()
        val jumps = via?.let { listOf(it.name) }.orEmpty()
        if (jumps.any { !hosts.any { h -> h.name == it && h.id != editId } }) {
            val missing = jumps.first { jump -> hosts.none { it.name == jump && it.id != editId } }
            Toast.makeText(this, getString(R.string.ssh_unknown_jump, missing), Toast.LENGTH_SHORT).show()
            return false
        }
        if (hosts.any { it.id != editId && it.name == name }) {
            Toast.makeText(this, R.string.ssh_duplicate, Toast.LENGTH_SHORT).show()
            return false
        }
        val others = hosts.filter { it.id != editId }
        val map = others.associate { it.name to it.jumpNames() }.toMutableMap()
        map[name] = jumps
        if (jumps.any { jump -> reaches(jump, name, map, mutableSetOf()) }) {
            Toast.makeText(this, R.string.ssh_cycle, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = editId ?: java.util.UUID.randomUUID().toString()
        val snippet = selectedSnippet()
        val theme = themeSpinner.selectedItemPosition - 1
        val font = FONT_SIZES[fontSpinner.selectedItemPosition.coerceAtLeast(0)]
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
                credentialId = linkedCredential.id,
                snippetIds = listOfNotNull(snippet?.id),
                themeIndex = theme,
                fontSizeDp = font,
                backspaceMode = backspaceSpinner.selectedItemPosition.coerceIn(0, 1),
                snippetOnReconnect = snippetReconnect.isChecked,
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
