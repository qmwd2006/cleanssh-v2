package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton

/** Snippet library reached from Me in the clone-style shell. */
class ManageSnippetsActivity : AppCompatActivity() {
    private lateinit var content: FrameLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_snippet_list)
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        content = findViewById(R.id.content)
        toolbar.title = getString(R.string.snippets_title)
        toolbar.setNavigationOnClickListener { finish() }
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
        val adapter = SnippetRowAdapter(
            this,
            snippets,
            onOpen = { snippet ->
                startActivity(
                    Intent(this, SnippetEditorActivity::class.java)
                        .putExtra(SnippetEditorActivity.EXTRA_SNIPPET, snippet.id),
                )
            },
            onLongPress = ::showSnippetSheet,
        )
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@ManageSnippetsActivity)
            this.adapter = adapter
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(88))
        }
        val empty = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(TextView(this@ManageSnippetsActivity).apply {
                text = getString(R.string.snippet_empty)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
                gravity = Gravity.CENTER
            })
            addView(TextView(this@ManageSnippetsActivity).apply {
                text = getString(R.string.snippet_selected_empty)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, 0)
            })
            visibility = if (snippets.isEmpty()) View.VISIBLE else View.GONE
        }
        val fab = FloatingActionButton(this).apply {
            setImageResource(R.drawable.ic_add)
            contentDescription = getString(R.string.snippet_new)
            backgroundTintList = ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest),
            )
            imageTintList = ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorOnSurface),
            )
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            }
            setOnClickListener { startActivity(Intent(this@ManageSnippetsActivity, SnippetEditorActivity::class.java)) }
        }
        content.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        content.addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        content.addView(fab)
    }

    private fun showSnippetSheet(snippet: SshSnippet) {
        val dialog = BottomSheetDialog(this)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(16))
        }
        column.addView(TextView(this).apply {
            text = snippet.name
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            setPadding(dp(16), dp(16), dp(16), dp(16))
        })
        fun action(label: Int, run: () -> Unit) {
            column.addView(TextView(this).apply {
                text = getString(label)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
                gravity = Gravity.CENTER_VERTICAL
                minHeight = dp(56)
                setPadding(dp(16), 0, dp(16), 0)
                background = touchFeedback()
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    dialog.dismiss()
                    run()
                }
            })
        }
        action(R.string.ssh_edit) {
            startActivity(
                Intent(this, SnippetEditorActivity::class.java)
                    .putExtra(SnippetEditorActivity.EXTRA_SNIPPET, snippet.id),
            )
        }
        action(R.string.ssh_delete) { confirmDelete(snippet) }
        dialog.setContentView(column)
        dialog.show()
    }

    private fun confirmDelete(snippet: SshSnippet) {
        if (snippetInUse(snippet.id)) {
            Toast.makeText(this, R.string.snippet_in_use, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.snippet_delete)
            .setMessage(snippet.name)
            .setPositiveButton(R.string.ssh_delete) { _, _ ->
                SshSnippetStore.delete(this, snippet.id)
                render()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun snippetInUse(id: String): Boolean =
        SshHostStore.load(this).any { id in it.snippetIds } ||
            SshCredentialStore.load(this).any { it.snippetId == id }

    private class SnippetRowAdapter(
        private val context: android.content.Context,
        private val items: List<SshSnippet>,
        private val onOpen: (SshSnippet) -> Unit,
        private val onLongPress: (SshSnippet) -> Unit,
    ) : RecyclerView.Adapter<SnippetRowAdapter.Holder>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder =
            Holder(LayoutInflater.from(context).inflate(R.layout.item_frequent_host, parent, false))

        override fun getItemCount() = items.size

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val snippet = items[position]
            holder.title.text = snippet.name
            holder.subtitle.text = snippet.command
            holder.itemView.setOnClickListener { onOpen(snippet) }
            holder.itemView.setOnLongClickListener {
                onLongPress(snippet)
                true
            }
        }

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val title: TextView = view.findViewById(R.id.item_title)
            val subtitle: TextView = view.findViewById(R.id.item_subtitle)
        }
    }
}
