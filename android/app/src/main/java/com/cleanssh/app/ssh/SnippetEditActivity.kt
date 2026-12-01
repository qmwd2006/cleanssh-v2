package com.cleanssh.app.ssh

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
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

/** Full-screen editor for a command snippet. */
class SnippetEditActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SNIPPET = "snippet_id"
        const val EXTRA_HOST = "host_id"
    }

    private var existing: SshSnippet? = null
    private lateinit var hostField: TextView
    private lateinit var nameField: EditText
    private lateinit var commandField: EditText
    private lateinit var autoRun: CheckBox
    private var selectedHostId = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        existing = intent.getStringExtra(EXTRA_SNIPPET)?.let { id ->
            SshSnippetStore.load(this).firstOrNull { it.id == id }
        }
        buildUi()
    }

    private fun buildUi() {
        selectedHostId = intent.getStringExtra(EXTRA_HOST) ?: existing?.hostId.orEmpty()
        hostField = TextView(this).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(0, dp(12), 0, dp(12))
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            setOnClickListener { chooseHost() }
        }
        nameField = field(R.string.snippet_name, existing?.name.orEmpty())
        commandField = field(
            R.string.snippet_command,
            existing?.command.orEmpty(),
            multiline = true,
        )
        autoRun = CheckBox(this).apply {
            setText(R.string.snippet_auto_run)
            isChecked = existing?.autoRun == true
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
            addView(hostField)
            addView(nameField)
            addView(commandField)
            addView(autoRun, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (existing != null) {
                addView(topButton(R.string.snippet_delete) {
                    existing?.let { SshSnippetStore.delete(this@SnippetEditActivity, it.id) }
                    finish()
                })
            }
        }
        updateHostField()
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(topButton(android.R.string.cancel) { finish() })
            addView(TextView(this@SnippetEditActivity).apply {
                setText(if (existing == null) R.string.snippet_new else R.string.snippet_edit)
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
            addView(ScrollView(this@SnippetEditActivity).apply { addView(column) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun chooseHost() {
        val hosts = SshHostStore.load(this)
        if (hosts.isEmpty()) {
            Toast.makeText(this, R.string.snippet_no_hosts, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.snippet_host)
            .setItems(hosts.map { it.name }.toTypedArray()) { _, which ->
                selectedHostId = hosts[which].id
                updateHostField()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateHostField() {
        val host = SshHostStore.find(this, selectedHostId)
        hostField.text = if (host != null) {
            getString(R.string.snippet_host_value, host.name)
        } else {
            getString(R.string.snippet_host_unassigned)
        }
    }

    private fun save(): Boolean {
        val name = nameField.text.toString().trim()
        val command = commandField.text.toString().trim()
        val host = SshHostStore.find(this, selectedHostId)
        if (host == null) {
            Toast.makeText(this, R.string.snippet_host_required, Toast.LENGTH_SHORT).show()
            return false
        }
        if (name.isEmpty() || command.isEmpty()) {
            Toast.makeText(this, R.string.snippet_required, Toast.LENGTH_SHORT).show()
            return false
        }
        val snippet = existing?.copy(
            name = name,
            command = command,
            hostId = host.id,
            autoRun = autoRun.isChecked,
        ) ?: SshSnippet.new(name, command, host.id, autoRun.isChecked)
        SshSnippetStore.upsert(this, snippet)
        return true
    }

    private fun field(hint: Int, value: String, multiline: Boolean = false) = EditText(this).apply {
        setHint(hint)
        setText(value)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        inputType = if (multiline) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE else InputType.TYPE_CLASS_TEXT
        setSingleLine(!multiline)
        if (multiline) {
            minLines = 5
            gravity = Gravity.TOP or Gravity.START
        }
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
}