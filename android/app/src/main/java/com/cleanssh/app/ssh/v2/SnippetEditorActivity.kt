package com.cleanssh.app.ssh.v2

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText

/** Clone-style editor for a shared command snippet. */
class SnippetEditorActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_SNIPPET = "snippet_id"
    }

    private var existing: SshSnippet? = null
    private lateinit var nameField: TextInputEditText
    private lateinit var commandField: TextInputEditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        existing = intent.getStringExtra(EXTRA_SNIPPET)?.let { id ->
            SshSnippetStore.load(this).firstOrNull { it.id == id }
        }
        setContentView(R.layout.activity_snippet_edit_clone)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.title = getString(if (existing == null) R.string.snippet_new else R.string.snippet_edit)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.host_edit)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_save) {
                if (save()) finish()
                true
            } else {
                false
            }
        }
        nameField = findViewById(R.id.name)
        commandField = findViewById(R.id.command)
        nameField.setText(existing?.name.orEmpty())
        commandField.setText(existing?.command.orEmpty())
        val delete = findViewById<MaterialButton>(R.id.delete)
        delete.visibility = if (existing == null) android.view.View.GONE else android.view.View.VISIBLE
        delete.setOnClickListener {
            existing?.let { SshSnippetStore.delete(this, it.id) }
            finish()
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun save(): Boolean {
        val name = nameField.text.toString().trim()
        val command = commandField.text.toString().trim()
        if (name.isEmpty() || command.isEmpty()) {
            Toast.makeText(this, R.string.snippet_required, Toast.LENGTH_SHORT).show()
            return false
        }
        val snippet = existing?.copy(name = name, command = command)
            ?: SshSnippet.new(name, command)
        SshSnippetStore.upsert(this, snippet)
        return true
    }
}