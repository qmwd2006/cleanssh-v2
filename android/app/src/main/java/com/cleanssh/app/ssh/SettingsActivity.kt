package com.cleanssh.app.ssh

import android.graphics.Typeface
import android.os.Bundle
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.radiobutton.MaterialRadioButton

/** Clone-style terminal and app settings. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var fontValue: TextView
    private lateinit var fontPreview: TextView
    private lateinit var fontSeek: SeekBar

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

        val keepOn = findViewById<MaterialSwitch>(R.id.keep_screen_on)
        keepOn.isChecked = SshSettings.keepScreenOn(this)
        keepOn.setOnCheckedChangeListener { _, checked ->
            SshSettings.setKeepScreenOn(this, checked)
        }

        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun applyFont(value: Int) {
        val size = value.coerceIn(SshSettings.FONT_SIZE_MIN_DP, SshSettings.FONT_SIZE_MAX_DP)
        fontValue.text = getString(R.string.settings_font_size_value, size)
        fontPreview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size.toFloat())
        if (fontSeek.progress != size) fontSeek.progress = size
    }
}