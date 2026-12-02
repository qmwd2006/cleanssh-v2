package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Spinner
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import java.util.Locale
import java.util.UUID

/** Clone-style managed port-forward editor. */
class ManagePortForwardActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_FORWARD = "forward_id"
        const val EXTRA_DUPLICATE = "duplicate"
    }

    private var existing: SshForwardProfile? = null
    private var isDuplicate = false
    private var hosts: List<SshHost> = emptyList()
    private lateinit var nameField: TextInputEditText
    private lateinit var connectionSpinner: Spinner
    private lateinit var modeSpinner: Spinner
    private lateinit var fromField: TextInputEditText
    private lateinit var targetField: TextInputEditText
    private lateinit var toField: TextInputEditText
    private lateinit var openBrowser: MaterialCheckBox
    private lateinit var useAsProxy: MaterialCheckBox
    private lateinit var rowRemoteHost: View
    private lateinit var rowRemotePort: View
    private lateinit var rowOpenBrowser: View
    private lateinit var rowSocks: View
    private lateinit var rowProxy: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        isDuplicate = launchIntent.getBooleanExtra(EXTRA_DUPLICATE, false)
        existing = launchIntent.getStringExtra(EXTRA_FORWARD)?.let { id ->
            SshForwardStore.load(this).firstOrNull { it.id == id }
        }
        hosts = SshHostStore.load(this)
        setContentView(R.layout.activity_manage_port_forward)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(
            if (existing == null || isDuplicate) R.string.forward_new else R.string.forward_edit,
        )
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.forward_edit)
        toolbar.menu.findItem(R.id.action_delete).isVisible = existing != null && !isDuplicate
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_save -> {
                    if (save()) finish()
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
        connectionSpinner = findViewById(R.id.connection_spinner)
        modeSpinner = findViewById(R.id.mode_spinner)
        fromField = findViewById(R.id.port_from)
        targetField = findViewById(R.id.target)
        toField = findViewById(R.id.port_to)
        openBrowser = findViewById(R.id.open_browser)
        useAsProxy = findViewById(R.id.use_as_proxy)
        rowRemoteHost = findViewById(R.id.row_remote_host)
        rowRemotePort = findViewById(R.id.row_remote_port)
        rowOpenBrowser = findViewById(R.id.row_open_in_browser)
        rowSocks = findViewById(R.id.row_socks_explanation)
        rowProxy = findViewById(R.id.row_use_as_proxy)

        connectionSpinner.adapter = simpleAdapter(hosts.map { it.name })
        val hostIndex = hosts.indexOfFirst { it.id == existing?.hostId }
        connectionSpinner.setSelection(hostIndex.coerceAtLeast(0))
        modeSpinner.adapter = simpleAdapter(
            listOf(
                getString(R.string.forward_local),
                getString(R.string.forward_remote),
                getString(R.string.forward_socks),
            ),
        )
        modeSpinner.setSelection(
            when {
                existing?.socks == true -> 2
                existing?.local == false -> 1
                else -> 0
            },
        )
        modeSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateVisibility(position)
            }

            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
        }
        nameField.setText(
            if (isDuplicate && existing != null) {
                getString(R.string.copy_of, existing!!.name)
            } else {
                existing?.name.orEmpty()
            },
        )
        fromField.setText(existing?.listenPort?.let { String.format(Locale.ROOT, "%d", it) }.orEmpty())
        targetField.setText(existing?.targetHost.orEmpty())
        toField.setText(existing?.targetPort?.let { String.format(Locale.ROOT, "%d", it) }.orEmpty())
        openBrowser.isChecked = existing?.openInBrowser == true
        useAsProxy.isChecked = existing?.useAsProxy == true

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        updateVisibility(modeSpinner.selectedItemPosition)
    }

    private fun simpleAdapter(values: List<String>): ArrayAdapter<String> =
        ArrayAdapter(this, android.R.layout.simple_spinner_item, values).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }

    private fun updateVisibility(mode: Int) {
        val socks = mode == 2
        val local = mode == 0
        rowRemoteHost.visibility = if (socks) View.GONE else View.VISIBLE
        rowRemotePort.visibility = if (socks) View.GONE else View.VISIBLE
        rowOpenBrowser.visibility = if (local) View.VISIBLE else View.GONE
        rowSocks.visibility = if (socks) View.VISIBLE else View.GONE
        rowProxy.visibility = if (socks) View.VISIBLE else View.GONE
    }

    private fun save(): Boolean {
        val host = hosts.getOrNull(connectionSpinner.selectedItemPosition)
        if (host == null) {
            Toast.makeText(this, R.string.forward_no_hosts, Toast.LENGTH_SHORT).show()
            return false
        }
        val mode = modeSpinner.selectedItemPosition
        val listen = fromField.text.toString().trim().toIntOrNull()
        val targetPort = toField.text.toString().trim().toIntOrNull()
        val target = targetField.text.toString().trim()
        if (listen == null || listen !in 1..65535 ||
            (mode != 2 && (targetPort == null || targetPort !in 1..65535 || target.isEmpty()))
        ) {
            Toast.makeText(this, R.string.forward_required, Toast.LENGTH_SHORT).show()
            return false
        }
        if (mode != 2 && !AddressValidator.isValid(target)) {
            Toast.makeText(this, R.string.invalid_address, Toast.LENGTH_SHORT).show()
            return false
        }
        val id = if (isDuplicate) UUID.randomUUID().toString() else existing?.id ?: UUID.randomUUID().toString()
        val profile = SshForwardProfile(
            id = id,
            name = nameField.text.toString().trim(),
            hostId = host.id,
            local = mode == 0,
            listenPort = listen,
            targetHost = target.ifBlank { "127.0.0.1" },
            targetPort = targetPort ?: 0,
            openInBrowser = openBrowser.isChecked && mode == 0,
            enabled = if (isDuplicate) true else existing?.enabled ?: true,
            socks = mode == 2,
            useAsProxy = useAsProxy.isChecked && mode == 2,
        )
        if (!isDuplicate && existing != null && existing?.hostId != profile.hostId) {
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
