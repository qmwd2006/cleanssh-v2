package com.cleanssh.app.ssh.v2

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar

/** In-app persistent log for diagnosing SSH disconnects. */
class LogViewerActivity : AppCompatActivity() {
    private lateinit var output: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_log_viewer)
        output = findViewById(R.id.log_view)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.log_actions)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_copy -> {
                    val manager = getSystemService(ClipboardManager::class.java)
                    manager.setPrimaryClip(ClipData.newPlainText(getString(R.string.logs_title), output.text))
                    Toast.makeText(this, R.string.logs_copied, Toast.LENGTH_SHORT).show()
                    true
                }
                R.id.action_clear -> {
                    AppLog.clear()
                    load()
                    true
                }
                else -> false
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        load()
    }

    override fun onResume() {
        super.onResume()
        if (::output.isInitialized) load()
    }

    private fun load() {
        val text = AppLog.read().joinToString("\n")
        output.text = text.ifEmpty { getString(R.string.logs_empty) }
    }
}