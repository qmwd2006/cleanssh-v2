package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.text.method.PasswordTransformationMethod
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.documentfile.provider.DocumentFile
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton
import kotlin.concurrent.thread

/** Clone-style terminal and app settings. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var fontValue: TextView
    private lateinit var fontPreview: TextView
    private lateinit var fontSeek: SeekBar
    private lateinit var downloadDir: TextView
    private lateinit var pinSwitch: MaterialSwitch
    private lateinit var pinTimeoutValue: TextView
    private lateinit var secureSwitch: MaterialSwitch
    private lateinit var marginValue: TextView
    private lateinit var marginSeek: SeekBar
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
            renderDownloadDir()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_settings_clone)
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        fontValue = findViewById(R.id.font_value)
        fontPreview = findViewById(R.id.font_preview)
        fontPreview.typeface = Typeface.MONOSPACE
        fontSeek = findViewById(R.id.font_seek)

        val group = findViewById<RadioGroup>(R.id.theme_group)
        findViewById<MaterialRadioButton>(R.id.theme_system).tag = SshSettings.ThemeMode.SYSTEM
        findViewById<MaterialRadioButton>(R.id.theme_dark).tag = SshSettings.ThemeMode.DARK
        findViewById<MaterialRadioButton>(R.id.theme_light).tag = SshSettings.ThemeMode.LIGHT
        group.check(
            when (SshSettings.themeMode(this)) {
                SshSettings.ThemeMode.SYSTEM -> R.id.theme_system
                SshSettings.ThemeMode.DARK -> R.id.theme_dark
                SshSettings.ThemeMode.LIGHT -> R.id.theme_light
            },
        )
        group.setOnCheckedChangeListener { _, checkedId ->
            val mode = findViewById<MaterialRadioButton>(checkedId)?.tag as? SshSettings.ThemeMode
                ?: return@setOnCheckedChangeListener
            if (mode == SshSettings.themeMode(this)) return@setOnCheckedChangeListener
            SshSettings.setThemeMode(this, mode)
            SshSettings.applyTheme(this)
        }

        fontSeek.min = SshSettings.FONT_SIZE_MIN_DP
        fontSeek.max = SshSettings.FONT_SIZE_MAX_DP
        fontSeek.progress = SshSettings.fontSizeDp(this)
        fontSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seek: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser) return
                applyFont(value)
                SshSettings.setFontSizeDp(this@SettingsActivity, value)
            }

            override fun onStartTrackingTouch(seek: SeekBar) = Unit
            override fun onStopTrackingTouch(seek: SeekBar) = Unit
        })
        applyFont(SshSettings.fontSizeDp(this))

        val showKeyboard = findViewById<MaterialSwitch>(R.id.show_keyboard)
        showKeyboard.isChecked = SshSettings.showKeyboardOnResume(this)
        showKeyboard.setOnCheckedChangeListener { _, checked ->
            SshSettings.setShowKeyboardOnResume(this, checked)
        }
        val bell = findViewById<MaterialSwitch>(R.id.bell)
        bell.isChecked = SshSettings.bellEnabled(this)
        bell.setOnCheckedChangeListener { _, checked -> SshSettings.setBellEnabled(this, checked) }
        marginValue = findViewById(R.id.margin_value)
        marginSeek = findViewById(R.id.margin_seek)
        marginSeek.progress = SshSettings.terminalMarginDp(this)
        updateMargin(marginSeek.progress)
        marginSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seek: SeekBar, value: Int, fromUser: Boolean) {
                updateMargin(value)
                if (fromUser) SshSettings.setTerminalMarginDp(this@SettingsActivity, value)
            }

            override fun onStartTrackingTouch(seek: SeekBar) = Unit
            override fun onStopTrackingTouch(seek: SeekBar) = Unit
        })

        val keyboardGroup = findViewById<RadioGroup>(R.id.keyboard_group)
        findViewById<MaterialRadioButton>(R.id.keyboard_auto).tag = SshSettings.KeyboardLayout.AUTO
        findViewById<MaterialRadioButton>(R.id.keyboard_two_rows).tag = SshSettings.KeyboardLayout.TWO_ROWS
        findViewById<MaterialRadioButton>(R.id.keyboard_single_row).tag = SshSettings.KeyboardLayout.SINGLE_ROW
        keyboardGroup.check(
            when (SshSettings.keyboardLayout(this)) {
                SshSettings.KeyboardLayout.AUTO -> R.id.keyboard_auto
                SshSettings.KeyboardLayout.TWO_ROWS -> R.id.keyboard_two_rows
                SshSettings.KeyboardLayout.SINGLE_ROW -> R.id.keyboard_single_row
            },
        )
        keyboardGroup.setOnCheckedChangeListener { _, checkedId ->
            val layout = findViewById<MaterialRadioButton>(checkedId)?.tag as? SshSettings.KeyboardLayout
                ?: return@setOnCheckedChangeListener
            SshSettings.setKeyboardLayout(this, layout)
        }

        val keepOn = findViewById<MaterialSwitch>(R.id.keep_screen_on)
        keepOn.isChecked = SshSettings.keepScreenOn(this)
        keepOn.setOnCheckedChangeListener { _, checked ->
            SshSettings.setKeepScreenOn(this, checked)
        }

        downloadDir = findViewById(R.id.download_dir)
        findViewById<MaterialButton>(R.id.choose_download_dir).setOnClickListener {
            chooseDownloadDir.launch(null)
        }
        renderDownloadDir()

        pinSwitch = findViewById(R.id.pin_lock)
        pinTimeoutValue = findViewById(R.id.pin_timeout_value)
        secureSwitch = findViewById(R.id.secure_screen)
        pinSwitch.isChecked = PinLockManager.isEnabled(this)
        pinSwitch.setOnCheckedChangeListener { _, checked ->
            if (checked && !PinLockManager.isEnabled(this)) {
                pinSwitch.isChecked = false
                promptSetPin()
            } else if (!checked && PinLockManager.isEnabled(this)) {
                PinLockManager.clear(this)
                renderSecurity()
            }
        }
        findViewById<LinearLayout>(R.id.pin_timeout_row).setOnClickListener { choosePinTimeout() }
        secureSwitch.isChecked = PinLockManager.secureScreen(this)
        secureSwitch.setOnCheckedChangeListener { _, checked ->
            PinLockManager.setSecureScreen(this, checked)
            if (checked) {
                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
        renderSecurity()

        findViewById<MaterialButton>(R.id.backup).setOnClickListener {
            promptBackupPassword(backup = true)
        }
        findViewById<MaterialButton>(R.id.restore).setOnClickListener {
            restoreFile.launch(arrayOf("*/*"))
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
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
                        pinSwitch.isChecked = true
                        renderSecurity()
                    }
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun pinField(hint: Int): EditText = EditText(this).apply {
        this.hint = getString(hint)
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        transformationMethod = PasswordTransformationMethod.getInstance()
        importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
        setSingleLine()
    }

    private fun choosePinTimeout() {
        val values = intArrayOf(0, 30, 60, 300)
        val labels = values.map { timeoutLabel(it) }.toTypedArray()
        val checked = values.indexOf(PinLockManager.timeoutSeconds(this)).coerceAtLeast(0)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.pin_timeout)
            .setSingleChoiceItems(labels, checked) { dialog, which ->
                PinLockManager.setTimeoutSeconds(this, values[which])
                renderSecurity()
                dialog.dismiss()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun timeoutLabel(seconds: Int): String = when (seconds) {
        0 -> getString(R.string.pin_timeout_immediate)
        30 -> getString(R.string.pin_timeout_30)
        60 -> getString(R.string.pin_timeout_60)
        else -> getString(R.string.pin_timeout_300)
    }

    private fun updateMargin(value: Int) {
        val dp = value.coerceIn(0, 16)
        marginValue.text = getString(R.string.terminal_margin_value, dp)
    }

    private fun renderSecurity() {
        pinTimeoutValue.text = timeoutLabel(PinLockManager.timeoutSeconds(this))
        val enabled = PinLockManager.isEnabled(this)
        pinTimeoutValue.alpha = if (enabled) 1f else 0.4f
        pinTimeoutValue.isEnabled = enabled
    }

    private fun promptBackupPassword(backup: Boolean) {
        val input = EditText(this).apply {
            hint = getString(R.string.backup_password)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            transformationMethod = PasswordTransformationMethod.getInstance()
            importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_NO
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
                if (password.length < 6) {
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
            }
        }
    }

    private fun renderDownloadDir() {
        downloadDir.text = SshSettings.downloadTreeName(this)
            .ifBlank { getString(R.string.download_folder_default) }
    }

    private fun applyFont(value: Int) {
        val size = value.coerceIn(SshSettings.FONT_SIZE_MIN_DP, SshSettings.FONT_SIZE_MAX_DP)
        fontValue.text = getString(R.string.settings_font_size_value, size)
        fontPreview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size.toFloat())
        if (fontSeek.progress != size) fontSeek.progress = size
    }
}