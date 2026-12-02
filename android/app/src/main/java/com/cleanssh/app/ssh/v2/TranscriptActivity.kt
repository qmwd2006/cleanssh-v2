package com.cleanssh.app.ssh.v2

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import java.io.File

/** Read-only terminal transcript with save-to-file. */
class TranscriptActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_PATH = "transcript_path"
        const val EXTRA_NAME = "transcript_name"
    }

    private var content = ""

    private val save = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri -> uri?.let(::write) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val launchIntent = intent ?: Intent()
        val path = launchIntent.getStringExtra(EXTRA_PATH)
        val name = launchIntent.getStringExtra(EXTRA_NAME) ?: "transcript.txt"
        val source = path?.let(::File)
        if (source == null || !source.exists()) {
            finish()
            return
        }
        content = source.readText()
        source.delete()
        setContentView(R.layout.activity_transcript)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.transcript_actions)
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_save -> {
                    save.launch(name)
                    true
                }
                R.id.action_copy -> {
                    copy()
                    true
                }
                else -> false
            }
        }
        findViewById<TextView>(R.id.transcript_content).text = content.ifEmpty { getString(R.string.transcript_empty) }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun copy() {
        val view = findViewById<TextView>(R.id.transcript_content)
        val start = view.selectionStart
        val end = view.selectionEnd
        val text = if (start in 0..end && end <= content.length && start != end) {
            content.substring(start, end)
        } else {
            content
        }
        val manager = getSystemService(ClipboardManager::class.java)
        manager.setPrimaryClip(ClipData.newPlainText(getString(R.string.transcript_title), text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    private fun write(uri: Uri) {
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                ?: error("cannot open destination")
        }.isSuccess
        Toast.makeText(
            this,
            if (ok) R.string.transcript_saved else R.string.transcript_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }
}