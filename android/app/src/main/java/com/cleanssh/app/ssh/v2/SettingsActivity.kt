package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import kotlin.concurrent.thread

/** Clone-style terminal and app settings. */
class SettingsActivity : AppCompatActivity() {
    private sealed class Entry {
        data class Header(val title: String) : Entry()
        data class Row(
            val title: String,
            val summary: String = "",
            val switch: Boolean = false,
            val checked: Boolean = false,
            val onToggle: ((Boolean) -> Unit)? = null,
            val onClick: (() -> Unit)? = null,
        ) : Entry()
    }

    private lateinit var adapter: SettingsAdapter
    private var pendingPassword = ""
    private var pendingRestore: Uri? = null

    private val backupFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri -> uri?.let(::writeBackup) }
    private val restoreFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            pendingRestore = uri
            promptBackupPassword(backup = false)
        }
    }
    private val chooseDownloadDir = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
            val name = DocumentFile.fromTreeUri(this, uri)?.name ?: uri.lastPathSegment.orEmpty()
            SshSettings.setDownloadTree(this, uri.toString(), name)
            rebuild()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_settings)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        val list = findViewById<RecyclerView>(R.id.settings_list)
        list.layoutManager = LinearLayoutManager(this)
        adapter = SettingsAdapter()
        list.adapter = adapter
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        rebuild()
    }

    private fun rebuild() {
        val items = mutableListOf<Entry>()
        items += Entry.Header(getString(R.string.general))
        items += Entry.Row(
            getString(R.string.settings_ui_theme),
            themeLabel(SshSettings.themeMode(this)),
            onClick = ::chooseTheme,
        )
        items += Entry.Row(
            getString(R.string.nav_snippets),
            getString(R.string.manage_snippets_summary),
            onClick = { startActivity(Intent(this, ManageSnippetsActivity::class.java)) },
        )

        items += Entry.Header(getString(R.string.backup_section))
        items += Entry.Row(getString(R.string.backup_create), onClick = { promptBackupPassword(backup = true) })
        items += Entry.Row(getString(R.string.backup_restore), onClick = { restoreFile.launch(arrayOf("*/*")) })

        items += Entry.Header(getString(R.string.app_security))
        items += Entry.Row(
            getString(R.string.clear_known_hosts),
            onClick = ::confirmClearKnownHosts,
        )
        items += Entry.Row(
            getString(R.string.authenticator_title),
            getString(R.string.authenticator_summary),
            onClick = { startActivity(Intent(this, AuthenticatorActivity::class.java)) },
        )
        items += Entry.Row(
            getString(R.string.pin_lock),
            switch = true,
            checked = PinLockManager.isEnabled(this),
            onToggle = { enabled ->
                if (enabled && !PinLockManager.isEnabled(this)) {
                    promptSetPin()
                } else if (!enabled && PinLockManager.isEnabled(this)) {
                    PinLockManager.clear(this)
                    rebuild()
                }
            },
        )
        items += Entry.Row(
            getString(R.string.pin_timeout),
            timeoutLabel(PinLockManager.timeoutSeconds(this)),
            onClick = ::choosePinTimeout,
        )
        items += Entry.Row(
            getString(R.string.secure_screen),
            switch = true,
            checked = PinLockManager.secureScreen(this),
            onToggle = { checked ->
                PinLockManager.setSecureScreen(this, checked)
                if (checked) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            },
        )

        items += Entry.Header(getString(R.string.background_section))
        items += Entry.Row(
            getString(R.string.background_keep),
            batterySummary(),
            onClick = ::showBackgroundKeep,
        )

        items += Entry.Header(getString(R.string.file_transfer))
        items += Entry.Row(
            getString(R.string.download_directory),
            SshSettings.downloadTreeName(this).ifBlank { getString(R.string.download_folder_default) },
            onClick = ::showDownloadDirSettings,
        )

        items += Entry.Header(getString(R.string.terminal))
        items += Entry.Row(
            getString(R.string.settings_terminal_theme),
            terminalThemeLabel(),
            onClick = ::chooseTerminalTheme,
        )
        items += Entry.Row(
            getString(R.string.settings_font_size),
            getString(R.string.settings_font_size_value, SshSettings.fontSizeDp(this)),
            onClick = ::chooseFont,
        )
        items += Entry.Row(
            getString(R.string.terminal_margin),
            getString(R.string.terminal_margin_value, SshSettings.terminalMarginDp(this)),
            onClick = ::chooseMargin,
        )
        items += Entry.Row(
            getString(R.string.horizontal_swipe),
            swipeModeLabel(),
            onClick = ::chooseSwipeMode,
        )
        items += Entry.Row(
            getString(R.string.emulator_type),
            SshSettings.terminalType(this),
            onClick = ::chooseTerminalType,
        )
        items += Entry.Row(
            getString(R.string.bell_enabled),
            bellModeLabel(),
            onClick = ::chooseBellMode,
        )
        items += Entry.Row(
            getString(R.string.keyboard_bar),
            keyboardLabel(SshSettings.keyboardLayout(this)),
            onClick = ::chooseKeyboard,
        )
        items += Entry.Row(
            getString(R.string.show_keyboard_on_resume),
            switch = true,
            checked = SshSettings.showKeyboardOnResume(this),
            onToggle = { SshSettings.setShowKeyboardOnResume(this, it) },
        )
        items += Entry.Row(
            getString(R.string.tap_terminal_keyboard),
            switch = true,
            checked = SshSettings.tapTerminalShowsKeyboard(this),
            onToggle = { SshSettings.setTapTerminalShowsKeyboard(this, it) },
        )
        items += Entry.Row(
            getString(R.string.lock_terminal_height),
            switch = true,
            checked = SshSettings.lockTerminalHeight(this),
            onToggle = { SshSettings.setLockTerminalHeight(this, it) },
        )
        items += Entry.Row(
            getString(R.string.keep_screen_on),
            switch = true,
            checked = SshSettings.keepScreenOn(this),
            onToggle = { SshSettings.setKeepScreenOn(this, it) },
        )
        items += Entry.Row(
            getString(R.string.fab_expand),
            switch = true,
            checked = SshSettings.fabExpand(this),
            onToggle = { SshSettings.setFabExpand(this, it) },
        )

        items += Entry.Header(getString(R.string.about_us))
        items += Entry.Row(
            getString(R.string.components_and_licenses),
            getString(R.string.licenses_summary),
            onClick = { startActivity(Intent(this, SoftwareLicensesActivity::class.java)) },
        )
        items += Entry.Row(
            getString(R.string.application_version),
            getString(R.string.app_version_format, getString(R.string.app_name), versionName()),
        )
        adapter.submit(items)
    }

    private fun versionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName
    }.getOrNull().orEmpty()

    private fun batteryIgnored(): Boolean =
        getSystemService(android.os.PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(packageName) == true

    private fun batterySummary(): String = getString(
        if (batteryIgnored()) {
            R.string.battery_optimization_exempt
        } else {
            R.string.battery_optimization_not_exempt
        },
    )

    private fun showBackgroundKeep() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.background_keep)
            .setMessage(getString(R.string.background_keep_message, batterySummary()))
            .setPositiveButton(R.string.request_battery_exemption) { _, _ ->
                requestBatteryExemption()
            }
            .setNeutralButton(R.string.open_battery_settings) { _, _ ->
                openBatterySettings()
            }
            .setNegativeButton(R.string.open_notification_settings) { _, _ ->
                openNotificationSettings()
            }
            .show()
    }

    @android.annotation.SuppressLint("BatteryLife")
    private fun requestBatteryExemption() {
        val intent = Intent(
            android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            "package:$packageName".toUri(),
        )
        runCatching { startActivity(intent) }.onFailure { openBatterySettings() }
    }

    private fun openBatterySettings() {
        runCatching {
            startActivity(Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure {
            runCatching {
                startActivity(Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS))
            }
        }
    }

    private fun openNotificationSettings() {
        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
        runCatching { startActivity(intent) }.onFailure {
            runCatching { startActivity(Intent(android.provider.Settings.ACTION_SETTINGS)) }
        }
    }

    private fun showDownloadDirSettings() {
        val tree = SshSettings.downloadTreeUri(this)
        if (tree.isBlank()) {
            chooseDownloadDir.launch(null)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_folder)
            .setMessage(
                SshSettings.downloadTreeName(this).ifBlank {
                    getString(R.string.download_folder_default)
                },
            )
            .setPositiveButton(R.string.change_download_folder) { _, _ ->
                chooseDownloadDir.launch(null)
            }
            .setNeutralButton(R.string.reset_to_default) { _, _ ->
                SshSettings.setDownloadTree(this, "", "")
                Toast.makeText(this, R.string.download_dir_reset, Toast.LENGTH_SHORT).show()
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmClearKnownHosts() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.clear_known_hosts)
            .setMessage(R.string.clear_known_hosts_confirm)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                SshHostStore.clearHostKeys(this)
                Toast.makeText(this, R.string.known_hosts_cleared, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseTheme() {
        val modes = SshSettings.ThemeMode.entries
        val labels = modes.map { themeLabel(it) }.toTypedArray()
        val checked = modes.indexOf(SshSettings.themeMode(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_theme)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                SshSettings.setThemeMode(this, modes[which])
                SshSettings.applyTheme(this)
                dialog.dismiss()
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseFont() {
        val picker = NumberPicker(this).apply {
            minValue = SshSettings.FONT_SIZE_MIN_DP
            maxValue = SshSettings.FONT_SIZE_MAX_DP
            value = SshSettings.fontSizeDp(this@SettingsActivity)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_font_size)
            .setView(picker)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                SshSettings.setFontSizeDp(this, picker.value)
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseMargin() {
        val picker = NumberPicker(this).apply {
            minValue = 0
            maxValue = 128
            value = SshSettings.terminalMarginDp(this@SettingsActivity)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.terminal_margin)
            .setView(picker)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                SshSettings.setTerminalMarginDp(this, picker.value)
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseTerminalType() {
        val values = listOf("xterm-256color", "screen-256color", "xterm", "vt100")
        val labels = values.toTypedArray()
        val checked = values.indexOf(SshSettings.terminalType(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.emulator_type)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                SshSettings.setTerminalType(this, values[which])
                dialog.dismiss()
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun chooseKeyboard() {
        val modes = SshSettings.KeyboardLayout.entries
        val labels = modes.map { keyboardLabel(it) }.toTypedArray()
        val checked = modes.indexOf(SshSettings.keyboardLayout(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.keyboard_bar)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                SshSettings.setKeyboardLayout(this, modes[which])
                dialog.dismiss()
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun choosePinTimeout() {
        val values = intArrayOf(5, 60, 300, 1800)
        val labels = values.map { timeoutLabel(it) }.toTypedArray()
        val checked = values.indexOf(PinLockManager.timeoutSeconds(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pin_timeout)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                PinLockManager.setTimeoutSeconds(this, values[which])
                dialog.dismiss()
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun promptSetPin() {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        val first = pinField(R.string.pin_hint)
        val second = pinField(R.string.pin_confirm_hint)
        column.addView(first)
        column.addView(second)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pin_set_title)
            .setView(column)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val pin = first.text.toString()
                when {
                    pin.length < 4 -> Toast.makeText(this, R.string.pin_short, Toast.LENGTH_SHORT).show()
                    pin != second.text.toString() ->
                        Toast.makeText(this, R.string.pin_mismatch, Toast.LENGTH_SHORT).show()
                    else -> {
                        PinLockManager.setPin(this, pin)
                        rebuild()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .setOnDismissListener { rebuild() }
            .show()
    }

    private fun pinField(hint: Int): EditText = EditText(this).apply {
        this.hint = getString(hint)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        transformationMethod = PasswordTransformationMethod.getInstance()
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        filters = arrayOf(android.text.InputFilter.LengthFilter(6))
        setSingleLine()
    }

    private fun timeoutLabel(seconds: Int): String = when (seconds) {
        5 -> getString(R.string.pin_timeout_5)
        60 -> getString(R.string.pin_timeout_60)
        300 -> getString(R.string.pin_timeout_300)
        1800 -> getString(R.string.pin_timeout_1800)
        else -> getString(R.string.pin_timeout_60)
    }

    private fun themeLabel(mode: SshSettings.ThemeMode): String = when (mode) {
        SshSettings.ThemeMode.SYSTEM -> getString(R.string.settings_theme_system)
        SshSettings.ThemeMode.DARK -> getString(R.string.settings_theme_dark)
        SshSettings.ThemeMode.LIGHT -> getString(R.string.settings_theme_light)
    }

    private fun terminalThemeLabel(): String = when (SshSettings.terminalThemeIndex(this)) {
        0 -> getString(R.string.settings_theme_light)
        1 -> getString(R.string.settings_theme_dark)
        else -> getString(R.string.settings_theme_system)
    }

    private fun chooseTerminalTheme() {
        val labels = arrayOf(
            getString(R.string.settings_theme_system),
            getString(R.string.settings_theme_light),
            getString(R.string.settings_theme_dark),
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.settings_terminal_theme)
            .setItems(labels) { _, which ->
                SshSettings.setTerminalThemeIndex(this, which - 1)
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun swipeModeLabel(): String = when (SshSettings.horizontalSwipeMode(this)) {
        SshSettings.HorizontalSwipeMode.IRSSI -> getString(R.string.swipe_irssi)
        SshSettings.HorizontalSwipeMode.WEECHAT -> getString(R.string.swipe_weechat)
        SshSettings.HorizontalSwipeMode.TMUX -> getString(R.string.swipe_tmux)
        SshSettings.HorizontalSwipeMode.SCREEN -> getString(R.string.swipe_screen)
        SshSettings.HorizontalSwipeMode.DISABLED -> getString(R.string.bell_disabled)
    }

    private fun chooseSwipeMode() {
        val modes = SshSettings.HorizontalSwipeMode.entries
        val labels = arrayOf(
            getString(R.string.swipe_irssi),
            getString(R.string.swipe_weechat),
            getString(R.string.swipe_tmux),
            getString(R.string.swipe_screen),
            getString(R.string.bell_disabled),
        )
        val checked = modes.indexOf(SshSettings.horizontalSwipeMode(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.horizontal_swipe)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                SshSettings.setHorizontalSwipeMode(this, modes[which])
                dialog.dismiss()
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun bellModeLabel(): String = when (SshSettings.bellMode(this)) {
        SshSettings.BellMode.DISABLED -> getString(R.string.bell_disabled)
        SshSettings.BellMode.VIBRATE -> getString(R.string.bell_vibrate)
        SshSettings.BellMode.NOTIFICATION -> getString(R.string.bell_notification)
    }

    private fun chooseBellMode() {
        val modes = SshSettings.BellMode.entries
        val labels = arrayOf(
            getString(R.string.bell_disabled),
            getString(R.string.bell_vibrate),
            getString(R.string.bell_notification),
        )
        val checked = modes.indexOf(SshSettings.bellMode(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.bell_enabled)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                SshSettings.setBellMode(this, modes[which])
                dialog.dismiss()
                rebuild()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun keyboardLabel(layout: SshSettings.KeyboardLayout): String = when (layout) {
        SshSettings.KeyboardLayout.AUTO -> getString(R.string.keyboard_auto)
        SshSettings.KeyboardLayout.TWO_ROWS -> getString(R.string.keyboard_two_rows)
        SshSettings.KeyboardLayout.SINGLE_ROW -> getString(R.string.keyboard_single_row)
    }

    private fun promptBackupPassword(backup: Boolean) {
        val input = EditText(this).apply {
            hint = getString(R.string.backup_password)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = PasswordTransformationMethod.getInstance()
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setSingleLine()
        }
        val column = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(if (backup) R.string.backup_create else R.string.backup_restore)
            .setView(column)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val password = input.text.toString()
                if (password.length < 8) {
                    Toast.makeText(this, R.string.backup_password_short, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                pendingPassword = password
                if (backup) {
                    backupFile.launch("cleanssh-backup.bak")
                } else {
                    MaterialAlertDialogBuilder(this)
                        .setMessage(R.string.restore_confirm)
                        .setPositiveButton(android.R.string.ok) { _, _ -> restoreBackup() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun writeBackup(uri: Uri) {
        val password = pendingPassword
        thread(isDaemon = true, name = "cleanssh-backup-write") {
            val result = runCatching {
                val text = BackupManager.export(this, password)
                contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
                    ?: error("cannot open destination")
            }
            runOnUiThread {
                pendingPassword = ""
                val message = if (result.isSuccess) {
                    getString(R.string.backup_saved)
                } else {
                    getString(R.string.backup_failed, result.exceptionOrNull()?.message.orEmpty())
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun restoreBackup() {
        val uri = pendingRestore ?: return
        val password = pendingPassword
        thread(isDaemon = true, name = "cleanssh-backup-restore") {
            val result = runCatching {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("cannot open backup")
                BackupManager.restore(this, text, password)
            }
            runOnUiThread {
                pendingPassword = ""
                pendingRestore = null
                val message = if (result.isSuccess) {
                    getString(R.string.backup_restored)
                } else {
                    getString(R.string.backup_failed, result.exceptionOrNull()?.message.orEmpty())
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                rebuild()
            }
        }
    }

    private inner class SettingsAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        private var items: List<Entry> = emptyList()

        fun submit(values: List<Entry>) {
            val old = items.size
            items = values
            if (old > 0) notifyItemRangeRemoved(0, old)
            if (values.isNotEmpty()) notifyItemRangeInserted(0, values.size)
        }

        override fun getItemViewType(position: Int): Int = if (items[position] is Entry.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
            if (viewType == 0) {
                HeaderHolder(LayoutInflater.from(parent.context).inflate(R.layout.settings_header, parent, false))
            } else {
                RowHolder(LayoutInflater.from(parent.context).inflate(R.layout.settings_row, parent, false))
            }

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val item = items[position]) {
                is Entry.Header -> (holder as HeaderHolder).title.text = item.title
                is Entry.Row -> (holder as RowHolder).bind(item)
            }
        }

        inner class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.settings_header_title)
        }

        inner class RowHolder(view: View) : RecyclerView.ViewHolder(view) {
            private val title: TextView = view.findViewById(R.id.settings_row_title)
            private val summary: TextView = view.findViewById(R.id.settings_row_summary)
            private val toggle: MaterialSwitch = view.findViewById(R.id.settings_row_switch)

            fun bind(item: Entry.Row) {
                title.text = item.title
                summary.text = item.summary
                summary.visibility = if (item.summary.isBlank()) View.GONE else View.VISIBLE
                toggle.setOnCheckedChangeListener(null)
                toggle.visibility = if (item.switch) View.VISIBLE else View.GONE
                toggle.isChecked = item.checked
                if (item.switch) {
                    toggle.setOnCheckedChangeListener { _, checked -> item.onToggle?.invoke(checked) }
                }
                itemView.setOnClickListener { item.onClick?.invoke() }
            }
        }
    }
}
