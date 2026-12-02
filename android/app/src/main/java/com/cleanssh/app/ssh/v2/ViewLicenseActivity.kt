package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import kotlin.concurrent.thread

/** Shows one open-source license text as monospace output. */
class ViewLicenseActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_LICENSE_RESOURCE = "LICENSE_RESOURCE"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_view_license)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(R.string.view_license)
        toolbar.setNavigationOnClickListener { finish() }
        val text = findViewById<TextView>(R.id.license_text)
        val resourceId = (intent ?: Intent()).getIntExtra(EXTRA_LICENSE_RESOURCE, 0)
        if (resourceId == 0) {
            text.setText(R.string.could_not_load_license)
            return
        }
        thread(isDaemon = true, name = "cleanssh-license") {
            val value = runCatching {
                resources.openRawResource(resourceId)
                    .bufferedReader(Charsets.UTF_8)
                    .use { it.readText() }
            }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                text.text = value ?: getString(R.string.could_not_load_license)
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }
}
