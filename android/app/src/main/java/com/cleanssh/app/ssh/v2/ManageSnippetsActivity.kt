package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar

/** Snippet library reached from Me in the clone-style shell. */
class ManageSnippetsActivity : AppCompatActivity() {
    private lateinit var content: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_snippet_list)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        content = findViewById(R.id.content)
        toolbar.title = getString(R.string.nav_snippets)
        toolbar.setNavigationOnClickListener { finish() }
        toolbar.inflateMenu(R.menu.main_actions)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_add) {
                startActivity(Intent(this, SnippetEditorActivity::class.java))
                true
            } else {
                false
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) render()
    }

    private fun render() {
        content.removeAllViews()
        val snippets = SshSnippetStore.load(this)
        val adapter = SnippetCardAdapter(this) { snippet ->
            startActivity(
                Intent(this, SnippetEditorActivity::class.java)
                    .putExtra(SnippetEditorActivity.EXTRA_SNIPPET, snippet.id),
            )
        }
        adapter.submit(snippets)
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ManageSnippetsActivity)
            this.adapter = adapter
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(16))
        }
        val empty = TextView(this).apply {
            setText(R.string.snippet_empty)
            gravity = Gravity.CENTER
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            visibility = if (snippets.isEmpty()) android.view.View.VISIBLE else android.view.View.GONE
        }
        content.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
    }
}
