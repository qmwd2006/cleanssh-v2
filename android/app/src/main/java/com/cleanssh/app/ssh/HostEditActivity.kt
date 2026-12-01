package com.cleanssh.app.ssh

import android.content.Intent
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
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Full-screen connection editor in the same flat, code-built style as the manager. */
class HostEditActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host_id"
    }

    private lateinit var nameField: EditText
    private lateinit var hostField: EditText
    private lateinit var portField: EditText
    private lateinit var jumpsField: EditText
    private lateinit var credentialField: TextView
    private lateinit var snippetsContainer: LinearLayout
    private lateinit var forwardsField: EditText
    private var existing: SshHost? = null
    private var selectedCredentialId = ""
    private val selectedSnippetIds = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        existing = intent.getStringExtra(EXTRA_HOST)?.let { SshHostStore.find(this, it) }
        buildUi()
    }

    private fun buildUi() {
        selectedCredentialId = existing?.credentialId.orEmpty()
        selectedSnippetIds.clear()
        selectedSnippetIds += existing?.snippetIds.orEmpty()
        nameField = field(R.string.ssh_demo_name, existing?.name.orEmpty())
        hostField = field(R.string.ssh_demo_host, existing?.host.orEmpty())
        portField = field(R.string.ssh_demo_port, (existing?.port ?: 22).toString(), InputType.TYPE_CLASS_NUMBER)
        jumpsField = field(R.string.ssh_demo_jumps, existing?.jumps.orEmpty())
        credentialField = TextView(this).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(0, dp(12), 0, dp(12))
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            setOnClickListener { chooseCredential() }
        }
        forwardsField = field(R.string.ssh_demo_forwards, existing?.forwards.orEmpty(), multiline = true)

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
            section(R.string.section_basics)
            addField(nameField)
            addField(hostField)
            addField(portField)
            section(R.string.section_authentication)
            addView(credentialField, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            section(R.string.section_jump)
            addField(jumpsField)
            section(R.string.section_snippets)
            snippetsContainer = LinearLayout(this@HostEditActivity).apply {
                orientation = LinearLayout.VERTICAL
            }
            addView(snippetsContainer, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(topButton(R.string.snippet_select) { chooseSnippets() })
            section(R.string.section_forwards)
            addField(forwardsField)
        }
        updateCredentialUi()
        refreshSnippets()
        val scroll = ScrollView(this).apply { addView(column) }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(topButton(android.R.string.cancel) { finish() })
            addView(TextView(this@HostEditActivity).apply {
                setText(if (existing == null) R.string.ssh_demo_add else R.string.ssh_demo_edit)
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
            addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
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

    private fun LinearLayout.addField(field: EditText) {
        addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun LinearLayout.section(id: Int) {
        addView(TextView(this@HostEditActivity).apply {
            setText(id)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(4))
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        })
    }

    private fun topButton(id: Int, action: () -> Unit): TextView = TextView(this).apply {
        setText(id)
        gravity = Gravity.CENTER
        setPadding(dp(12), dp(8), dp(12), dp(8))
        isClickable = true
        isFocusable = true
        background = touchFeedback()
        setOnClickListener { action() }
    }

    private fun field(hint: Int, value: String, inputType: Int = InputType.TYPE_CLASS_TEXT, multiline: Boolean = false) =
        EditText(this).apply {
            setHint(hint)
            setText(value)
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            this.inputType = if (multiline) inputType or InputType.TYPE_TEXT_FLAG_MULTI_LINE else inputType
            setSingleLine(!multiline)
            if (multiline) {
                minLines = 3
                gravity = Gravity.TOP or Gravity.START
            }
        }

    override fun onResume() {
        super.onResume()
        refreshSnippets()
    }

    private fun refreshSnippets() {
        if (!::snippetsContainer.isInitialized) return
        snippetsContainer.removeAllViews()
        val snippets = SshSnippetStore.selected(this, selectedSnippetIds)
        if (snippets.isEmpty()) {
            snippetsContainer.addView(snippetText(getString(R.string.snippet_selected_empty), null))
            return
        }
        snippets.forEach { snippet ->
            snippetsContainer.addView(
                snippetText(snippet.name) {
                    startActivity(
                        Intent(this, SnippetEditActivity::class.java)
                            .putExtra(SnippetEditActivity.EXTRA_SNIPPET, snippet.id),
                    )
                },
            )
        }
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
                refreshSnippets()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun snippetText(label: String, action: (() -> Unit)?): TextView = TextView(this).apply {
        text = label
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f)
        setPadding(0, dp(10), 0, dp(10))
        if (action != null) {
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            setOnClickListener { action() }
        }
    }

    private fun chooseCredential() {
        val credentials = SshCredentialStore.load(this)
        val labels = mutableListOf(getString(R.string.credential_none))
        labels += credentials.map { getString(R.string.credential_option, it.name, it.username) }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.credential_select)
            .setItems(labels.toTypedArray()) { _, which ->
                if (which == 0) {
                    selectedCredentialId = ""
                } else {
                    selectedCredentialId = credentials[which - 1].id
                }
                updateCredentialUi()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateCredentialUi() {
        val credential = SshCredentialStore.find(this, selectedCredentialId)
        credentialField.text = when {
            selectedCredentialId.isBlank() -> getString(R.string.credential_none)
            credential != null -> getString(R.string.credential_option, credential.name, credential.username)
            else -> getString(R.string.credential_missing)
        }
    }

    private fun save(): Boolean {
        val hosts = SshHostStore.load(this)
        val address = hostField.text.toString().trim()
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
        val forwards = forwardsField.text.toString().trim()
        if (forwards.isNotEmpty() && runCatching { SshForward.parse(forwards) }.isFailure) {
            Toast.makeText(this, R.string.ssh_demo_bad_forward, Toast.LENGTH_SHORT).show()
            return false
        }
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
                forwards = forwards,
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