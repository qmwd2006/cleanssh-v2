package com.cleanssh.app.ssh

import android.graphics.Typeface
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** Terminal appearance settings: theme mode and font size. */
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
        val content = buildContent()
        val scroll = ScrollView(this).apply {
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
            addView(content)
        }
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        applyFont(SshSettings.fontSizeDp(this))
    }

    private fun buildContent(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(24), dp(24), dp(24))

        addView(TextView(this@SettingsActivity).apply {
            setText(R.string.settings_title)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setPadding(0, 0, 0, dp(24))
        })

        addView(section(R.string.settings_theme))
        val group = RadioGroup(this@SettingsActivity).apply {
            orientation = RadioGroup.VERTICAL
            addView(themeRadio(R.string.settings_theme_system, SshSettings.ThemeMode.SYSTEM))
            addView(themeRadio(R.string.settings_theme_dark, SshSettings.ThemeMode.DARK))
            addView(themeRadio(R.string.settings_theme_light, SshSettings.ThemeMode.LIGHT))
            check(selectedThemeId(this))
            setOnCheckedChangeListener { _, checkedId ->
                val mode = findViewById<RadioButton>(checkedId)?.tag as? SshSettings.ThemeMode
                    ?: return@setOnCheckedChangeListener
                if (mode == SshSettings.themeMode(this@SettingsActivity)) return@setOnCheckedChangeListener
                SshSettings.setThemeMode(this@SettingsActivity, mode)
                SshSettings.applyTheme(this@SettingsActivity)
            }
        }
        addView(group)

        addView(section(R.string.settings_font_size).apply {
            setPadding(0, dp(24), 0, dp(4))
        })
        fontValue = TextView(this@SettingsActivity).apply {
            setPadding(0, 0, 0, dp(4))
        }
        addView(fontValue)
        fontPreview = TextView(this@SettingsActivity).apply {
            typeface = Typeface.MONOSPACE
            setText(R.string.settings_font_preview)
            setPadding(0, dp(4), 0, dp(12))
        }
        addView(fontPreview)
        fontSeek = SeekBar(this@SettingsActivity).apply {
            min = SshSettings.FONT_SIZE_MIN_DP
            max = SshSettings.FONT_SIZE_MAX_DP
            progress = SshSettings.fontSizeDp(this@SettingsActivity)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seek: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    applyFont(value)
                    SshSettings.setFontSizeDp(this@SettingsActivity, value)
                }

                override fun onStartTrackingTouch(seek: SeekBar) = Unit
                override fun onStopTrackingTouch(seek: SeekBar) = Unit
            })
        }
        addView(fontSeek)
    }

    private fun themeRadio(label: Int, mode: SshSettings.ThemeMode): RadioButton =
        RadioButton(this).apply {
            id = android.view.View.generateViewId()
            setText(label)
            tag = mode
            setPadding(0, dp(4), 0, dp(4))
        }

    private fun selectedThemeId(group: RadioGroup): Int =
        (0 until group.childCount)
            .map { group.getChildAt(it) }
            .filterIsInstance<RadioButton>()
            .firstOrNull { it.tag == SshSettings.themeMode(this) }
            ?.id ?: android.view.View.generateViewId()

    private fun section(label: Int): TextView = TextView(this).apply {
        setText(label)
        setTypeface(Typeface.DEFAULT_BOLD)
        setPadding(0, dp(12), 0, dp(8))
    }

    private fun applyFont(value: Int) {
        val size = value.coerceIn(SshSettings.FONT_SIZE_MIN_DP, SshSettings.FONT_SIZE_MAX_DP)
        fontValue.text = getString(R.string.settings_font_size_value, size)
        fontPreview.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, size.toFloat())
        if (::fontSeek.isInitialized && fontSeek.progress != size) fontSeek.progress = size
    }
}