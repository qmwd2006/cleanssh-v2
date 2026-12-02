package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar

/** In-app persistent log for diagnosing SSH disconnects. */
class LogViewerActivity : AppCompatActivity() {
    private lateinit var output: TextView
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_log_viewer)
        output = findViewById(R.id.log_view)
        scroll = findViewById(R.id.log_scroll_view)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(R.string.log_viewer)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.log_actions)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_refresh -> {
                    load()
                    true
                }
                R.id.action_share -> {
                    share()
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
        val lines = AppLog.read()
        if (lines.isEmpty()) {
            output.text = getString(R.string.logs_empty)
            return
        }
        val builder = SpannableStringBuilder()
        val light = isLightTheme()
        val error = if (light) 0xFFCC0000.toInt() else 0xFFFF4444.toInt()
        val warn = if (light) 0xFF8A5200.toInt() else 0xFFFFB300.toInt()
        val info = if (light) 0xFF0B8A0B.toInt() else 0xFF44BB44.toInt()
        val version = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull().orEmpty()
        val header = listOf(
            "CleanSSH-V2 $version",
            "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · " +
                "Android ${android.os.Build.VERSION.RELEASE} (${android.os.Build.VERSION.SDK_INT})",
            "",
        )
        header.forEach { line ->
            val start = builder.length
            builder.append(line).append('\n')
            builder.setSpan(
                ForegroundColorSpan(info),
                start,
                builder.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        lines.forEachIndexed { index, line ->
            val start = builder.length
            builder.append(line)
            val color = when {
                line.contains(" E/") -> error
                line.contains(" W/") -> warn
                else -> info
            }
            builder.setSpan(
                ForegroundColorSpan(color),
                start,
                builder.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            if (index != lines.lastIndex) builder.append('\n')
        }
        output.text = builder
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun share() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, getString(R.string.logs_title))
            putExtra(Intent.EXTRA_TEXT, output.text.toString())
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share)))
    }
}