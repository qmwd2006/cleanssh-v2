package com.cleanssh.app.ssh

import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit

/** Persisted terminal appearance: app/terminal theme mode and terminal font size in dp. */
internal object SshSettings {
    enum class ThemeMode(val key: String) {
        SYSTEM("system"),
        DARK("dark"),
        LIGHT("light"),
    }

    private const val PREFS = "cleanssh_v2_settings"
    private const val THEME = "theme"
    private const val FONT_SIZE = "font_size_dp"
    private const val KEEP_SCREEN_ON = "keep_screen_on"
    private const val DOWNLOAD_TREE = "download_tree"
    private const val DOWNLOAD_NAME = "download_tree_name"

    const val FONT_SIZE_MIN_DP = 8
    const val FONT_SIZE_MAX_DP = 24
    const val FONT_SIZE_DEFAULT_DP = 12

    fun themeMode(context: Context): ThemeMode {
        val stored = prefs(context).getString(THEME, null)
        return ThemeMode.entries.firstOrNull { it.key == stored } ?: ThemeMode.SYSTEM
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit { putString(THEME, mode.key) }
    }

    fun fontSizeDp(context: Context): Int =
        prefs(context).getInt(FONT_SIZE, FONT_SIZE_DEFAULT_DP)
            .coerceIn(FONT_SIZE_MIN_DP, FONT_SIZE_MAX_DP)

    fun setFontSizeDp(context: Context, dp: Int) {
        prefs(context).edit { putInt(FONT_SIZE, dp.coerceIn(FONT_SIZE_MIN_DP, FONT_SIZE_MAX_DP)) }
    }

    fun keepScreenOn(context: Context): Boolean =
        prefs(context).getBoolean(KEEP_SCREEN_ON, false)

    fun setKeepScreenOn(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(KEEP_SCREEN_ON, on) }
    }

    fun downloadTreeUri(context: Context): String =
        prefs(context).getString(DOWNLOAD_TREE, "").orEmpty()

    fun downloadTreeName(context: Context): String =
        prefs(context).getString(DOWNLOAD_NAME, "").orEmpty()

    fun setDownloadTree(context: Context, uri: String, name: String) {
        prefs(context).edit {
            putString(DOWNLOAD_TREE, uri)
            putString(DOWNLOAD_NAME, name)
        }
    }

    /** Applies the persisted mode process-wide; call before activities are created. */
    fun applyTheme(context: Context) {
        val nightMode = when (themeMode(context)) {
            ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
            ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
        }
        if (AppCompatDelegate.getDefaultNightMode() != nightMode) {
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}