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
import java.util.UUID

/** Edits a managed port-forward profile tied to a saved connection. */
class ForwardEditActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_FORWARD = "forward_id"
    }

    private var existing: SshForwardProfile? = null
    private var selectedHostId = ""
    private var local = true
    private lateinit var nameField: EditText
    private lateinit var hostField: TextView
    private lateinit var modeField: TextView
    private lateinit var fromField: EditText
    private lateinit var targetField: EditText
    private lateinit var toField: EditText
    private lateinit var openBrowser: CheckBox
    private lateinit var enabled: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        existing = intent.getStringExtra(EXTRA_FORWARD)?.let { id ->
            SshForwardStore.load(this).firstOrNull { it.id == id }
        }
        selectedHostId = existing?.hostId
            ?: SshHostStore.load(this).firstOrNull()?.id.orEmpty()
        local = existing?.local ?: true
        buildUi()
    }

    private fun buildUi() {
        nameField = field(R.string.forward_name, existing?.name.orEmpty())
        hostField = selector { chooseHost() }
        modeField = selector { chooseMode() }
        fromField = field(
            R.string.forward_port_from,
            existing?.listenPort?.toString().orEmpty(),
            InputType.TYPE_CLASS_NUMBER,
        )
        targetField = field(R.string.forward_target, existing?.targetHost.orEmpty())
        toField = field(
            R.string.forward_port_to,
            existing?.targetPort?.toString().orEmpty(),
            InputType.TYPE_CLASS_NUMBER,
        )
        openBrowser = CheckBox(this).apply {
            setText(R.string.forward_open_browser)
            isChecked = existing?.openInBrowser == true
        }
        enabled = CheckBox(this).apply {
            setText(R.string.forward_enabled)
            isChecked = existing?.enabled ?: true
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(24))
            addView(nameField)
            addView(hostField)
            addView(modeField)
            addView(fromField)
            addView(targetField)
            addView(toField)
            addView(openBrowser, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(enabled, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            if (existing != null) {
                addView(topButton(R.string.forward_delete) { confirmDelete() })
            }
        }
        updateSelectors()
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
            addView(topButton(android.R.string.cancel) { finish() })
            addView(TextView(this@ForwardEditActivity).apply {
                setText(if (existing == null) R.string.forward_new else R.string.forward_edit)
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
                ScrollView(this@ForwardEditActivity).apply { addView(column) },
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

    private fun chooseHost() {
        val hosts = SshHostStore.load(this)
        if (hosts.isEmpty()) {
            Toast.makeText(this, R.string.forward_no_hosts, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.forward_connection)
            .setItems(hosts.map { it.name }.toTypedArray()) { _, which ->
                selectedHostId = hosts[which].id
                updateSelectors()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseMode() {
        val labels = arrayOf(getString(R.string.forward_local), getString(R.string.forward_remote))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.forward_mode)
            .setItems(labels) { _, which ->
                local = which == 0
                updateSelectors()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun updateSelectors() {
        val host = SshHostStore.find(this, selectedHostId)
        hostField.text = getString(
            R.string.forward_connection_value,
            host?.name ?: getString(R.string.forward_no_hosts),
        )
        modeField.text = getString(
            R.string.forward_mode_value,
            getString(if (local) R.string.forward_local else R.string.forward_remote),
        )
    }

    private fun save(): Boolean {
        val host = SshHostStore.find(this, selectedHostId)
        if (host == null) {
            Toast.makeText(this, R.string.forward_no_hosts, Toast.LENGTH_SHORT).show()
            return false
        }
        val listen = fromField.text.toString().trim().toIntOrNull()
        val targetPort = toField.text.toString().trim().toIntOrNull()
        val target = targetField.text.toString().trim()
        if (listen == null || listen !in 1..65535 ||
            targetPort == null || targetPort !in 1..65535 || target.isEmpty()
        ) {
            Toast.makeText(this, R.string.forward_required, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val profile = SshForwardProfile(
            id = id,
            name = nameField.text.toString().trim(),
            hostId = host.id,
            local = local,
            listenPort = listen,
            targetHost = target,
            targetPort = targetPort,
            openInBrowser = openBrowser.isChecked,
            enabled = enabled.isChecked,
        )
        if (existing != null && existing?.hostId != profile.hostId) {
            SshSessionService.active?.hub?.setForwardEnabled(profile.id, false)
        }
        SshForwardStore.upsert(this, profile)
        SshSessionService.active?.hub?.setForwardEnabled(profile.id, profile.enabled)
        return true
    }

    private fun confirmDelete() {
        val profile = existing ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.forward_delete)
            .setMessage(R.string.forward_delete_confirm)
            .setPositiveButton(R.string.forward_delete) { _, _ ->
                SshSessionService.active?.hub?.setForwardEnabled(profile.id, false)
                SshForwardStore.delete(this, profile.id)
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun selector(action: () -> Unit): TextView = TextView(this).apply {
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
        setPadding(0, dp(14), 0, dp(14))
        isClickable = true
        isFocusable = true
        background = touchFeedback()
        setOnClickListener { action() }
    }

    private fun field(hint: Int, value: String, inputType: Int = InputType.TYPE_CLASS_TEXT) = EditText(this).apply {
        setHint(hint)
        setText(value)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        this.inputType = inputType
        setSingleLine()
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