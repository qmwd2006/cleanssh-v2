package com.cleanssh.app.ssh.v2

import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import java.util.Locale
import java.util.UUID

/** Clone-style managed port-forward editor. */
class ManagePortForwardActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_FORWARD = "forward_id"
    }

    private var existing: SshForwardProfile? = null
    private var selectedHostId = ""
    private var mode = 0
    private lateinit var nameField: TextInputEditText
    private lateinit var connectionValue: TextView
    private lateinit var modeValue: TextView
    private lateinit var fromField: TextInputEditText
    private lateinit var targetField: TextInputEditText
    private lateinit var toField: TextInputEditText
    private lateinit var openBrowser: MaterialCheckBox
    private lateinit var enabled: MaterialCheckBox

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
        selectedHostId = existing?.hostId ?: SshHostStore.load(this).firstOrNull()?.id.orEmpty()
        mode = when {
            existing?.socks == true -> 2
            existing?.local == false -> 1
            else -> 0
        }
        setContentView(R.layout.activity_forward_edit_clone)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(if (existing == null) R.string.forward_new else R.string.forward_edit)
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
        connectionValue = findViewById(R.id.connection)
        modeValue = findViewById(R.id.mode)
        fromField = findViewById(R.id.port_from)
        targetField = findViewById(R.id.target)
        toField = findViewById(R.id.port_to)
        openBrowser = findViewById(R.id.open_browser)
        enabled = findViewById(R.id.enabled)
        nameField.setText(existing?.name.orEmpty())
        fromField.setText(existing?.listenPort?.let { String.format(Locale.ROOT, "%d", it) }.orEmpty())
        targetField.setText(existing?.targetHost.orEmpty())
        toField.setText(existing?.targetPort?.let { String.format(Locale.ROOT, "%d", it) }.orEmpty())
        openBrowser.isChecked = existing?.openInBrowser == true
        enabled.isChecked = existing?.enabled ?: true
        findViewById<MaterialButton>(R.id.choose_connection).setOnClickListener { chooseHost() }
        findViewById<MaterialButton>(R.id.choose_mode).setOnClickListener { chooseMode() }
        val delete = findViewById<MaterialButton>(R.id.delete)
        delete.visibility = if (existing == null) android.view.View.GONE else android.view.View.VISIBLE
        delete.setOnClickListener { confirmDelete() }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        renderSelectors()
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
                renderSelectors()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseMode() {
        val labels = arrayOf(
            getString(R.string.forward_local),
            getString(R.string.forward_remote),
            getString(R.string.forward_socks),
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.forward_mode)
            .setItems(labels) { _, which ->
                mode = which
                renderSelectors()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun renderSelectors() {
        val host = SshHostStore.find(this, selectedHostId)
        connectionValue.text = host?.name ?: getString(R.string.forward_no_hosts)
        modeValue.text = getString(
            when (mode) {
                1 -> R.string.forward_remote
                2 -> R.string.forward_socks
                else -> R.string.forward_local
            },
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
            (mode != 2 && (targetPort == null || targetPort !in 1..65535 || target.isEmpty()))
        ) {
            Toast.makeText(this, R.string.forward_required, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = existing?.id ?: UUID.randomUUID().toString()
        val profile = SshForwardProfile(
            id = id,
            name = nameField.text.toString().trim(),
            hostId = host.id,
            local = mode == 0,
            listenPort = listen,
            targetHost = target.ifBlank { "127.0.0.1" },
            targetPort = targetPort ?: 0,
            openInBrowser = openBrowser.isChecked && mode == 0,
            enabled = enabled.isChecked,
            socks = mode == 2,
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
}