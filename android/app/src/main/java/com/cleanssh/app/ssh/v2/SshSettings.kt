package com.cleanssh.app.ssh.v2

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

    enum class KeyboardLayout(val key: String) {
        AUTO("auto"),
        TWO_ROWS("two_rows"),
        SINGLE_ROW("single_row"),
    }

    enum class BellMode(val value: Int) {
        DISABLED(0),
        VIBRATE(1),
        NOTIFICATION(2),
    }

    enum class HorizontalSwipeMode(val value: Int) {
        IRSSI(0),
        WEECHAT(1),
        TMUX(2),
        SCREEN(3),
        DISABLED(4),
    }

    private const val PREFS = "cleanssh_v2_settings"
    private const val THEME = "theme"
    private const val FONT_SIZE = "font_size_dp"
    private const val KEEP_SCREEN_ON = "keep_screen_on"
    private const val DOWNLOAD_TREE = "download_tree"
    private const val DOWNLOAD_NAME = "download_tree_name"
    private const val SHOW_KEYBOARD = "show_keyboard_on_resume"
    private const val BELL = "bell_enabled"
    private const val BELL_MODE = "bell_mode"
    private const val MARGIN = "terminal_margin_dp"
    private const val KEYBOARD = "keyboard_layout"
    private const val TERMINAL_TYPE = "terminal_type"
    private const val HORIZONTAL_SWIPE = "horizontal_swipe_mode"
    private const val TERMINAL_THEME = "terminal_theme"
    private const val FAB_EXPAND = "fab_expand"
    private const val SWITCHER_X = "switcher_x"
    private const val SWITCHER_Y = "switcher_y"
    private const val TAP_KEYBOARD = "tap_terminal_keyboard"
    private const val LOCK_HEIGHT = "lock_terminal_height"

    const val FONT_SIZE_MIN_DP = 1
    const val FONT_SIZE_MAX_DP = 30
    const val FONT_SIZE_DEFAULT_DP = 8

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

    fun showKeyboardOnResume(context: Context): Boolean =
        prefs(context).getBoolean(SHOW_KEYBOARD, false)

    fun setShowKeyboardOnResume(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(SHOW_KEYBOARD, on) }
    }

    fun bellMode(context: Context): BellMode {
        val stored = prefs(context).getInt(BELL_MODE, -1)
        if (stored >= 0) {
            return BellMode.entries.firstOrNull { it.value == stored } ?: BellMode.DISABLED
        }
        return if (prefs(context).getBoolean(BELL, false)) BellMode.VIBRATE else BellMode.DISABLED
    }

    fun setBellMode(context: Context, mode: BellMode) {
        prefs(context).edit { putInt(BELL_MODE, mode.value) }
    }

    fun terminalMarginDp(context: Context): Int =
        prefs(context).getInt(MARGIN, 0).coerceIn(0, 128)

    fun setTerminalMarginDp(context: Context, dp: Int) {
        prefs(context).edit { putInt(MARGIN, dp.coerceIn(0, 128)) }
    }

    fun keyboardLayout(context: Context): KeyboardLayout {
        val stored = prefs(context).getString(KEYBOARD, null)
        return KeyboardLayout.entries.firstOrNull { it.key == stored } ?: KeyboardLayout.AUTO
    }

    fun setKeyboardLayout(context: Context, layout: KeyboardLayout) {
        prefs(context).edit { putString(KEYBOARD, layout.key) }
    }

    fun terminalType(context: Context): String =
        prefs(context).getString(TERMINAL_TYPE, "xterm-256color") ?: "xterm-256color"

    fun setTerminalType(context: Context, value: String) {
        prefs(context).edit { putString(TERMINAL_TYPE, value) }
    }

    fun horizontalSwipeMode(context: Context): HorizontalSwipeMode {
        val stored = prefs(context).getInt(HORIZONTAL_SWIPE, HorizontalSwipeMode.DISABLED.value)
        return HorizontalSwipeMode.entries.firstOrNull { it.value == stored }
            ?: HorizontalSwipeMode.DISABLED
    }

    fun setHorizontalSwipeMode(context: Context, mode: HorizontalSwipeMode) {
        prefs(context).edit { putInt(HORIZONTAL_SWIPE, mode.value) }
    }

    fun fabExpand(context: Context): Boolean =
        prefs(context).getBoolean(FAB_EXPAND, false)

    fun setFabExpand(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(FAB_EXPAND, on) }
    }

    fun switcherX(context: Context): Int = prefs(context).getInt(SWITCHER_X, -1)

    fun switcherY(context: Context): Int = prefs(context).getInt(SWITCHER_Y, -1)

    fun setSwitcherPosition(context: Context, x: Int, y: Int) {
        prefs(context).edit {
            putInt(SWITCHER_X, x)
            putInt(SWITCHER_Y, y)
        }
    }

    fun tapTerminalShowsKeyboard(context: Context): Boolean =
        prefs(context).getBoolean(TAP_KEYBOARD, true)

    fun setTapTerminalShowsKeyboard(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(TAP_KEYBOARD, on) }
    }

    fun lockTerminalHeight(context: Context): Boolean =
        prefs(context).getBoolean(LOCK_HEIGHT, false)

    fun setLockTerminalHeight(context: Context, on: Boolean) {
        prefs(context).edit { putBoolean(LOCK_HEIGHT, on) }
    }

    /** -1 follows the app theme, 0 forces light, 1 forces dark. */
    fun terminalThemeIndex(context: Context): Int =
        prefs(context).getInt(TERMINAL_THEME, -1).coerceIn(-1, 1)

    fun setTerminalThemeIndex(context: Context, index: Int) {
        prefs(context).edit { putInt(TERMINAL_THEME, index.coerceIn(-1, 1)) }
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