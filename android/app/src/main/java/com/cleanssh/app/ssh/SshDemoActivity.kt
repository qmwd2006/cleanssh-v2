package com.cleanssh.app.ssh

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.drawable.toDrawable
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Connection manager: custom flat UI matching the terminal, not a Material 3 navigation shell. */
class SshDemoActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_KEEP_LIST = "keep_list"
    }

    private enum class Page(val icon: String, val label: Int) {
        CONNECTIONS("▤", R.string.nav_connections),
        FORWARDS("⇄", R.string.nav_forwards),
        IDENTITIES("◇", R.string.nav_identities),
        SNIPPETS("⌘", R.string.nav_snippets),
        ME("☰", R.string.nav_me),
    }

    private class NavItem(val page: Page, val icon: TextView, val label: TextView, val root: LinearLayout)

    private lateinit var content: FrameLayout
    private lateinit var nav: LinearLayout
    private val navItems = mutableListOf<NavItem>()
    private var currentPage = Page.CONNECTIONS
    private var hosts: List<SshHost> = emptyList()
    private var query = ""
    private var connectionsAdapter: HostAdapter? = null
    private var connectionsList: ListView? = null
    private var connectionsEmpty: TextView? = null

    private val requestLocalNetwork =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (openTerminalIfActive()) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        buildShell()
        requestLocalNetworkAccess()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openTerminalIfActive()
    }

    private fun openTerminalIfActive(): Boolean {
        if (intent.getBooleanExtra(EXTRA_KEEP_LIST, false)) return false
        if (intent.action != Intent.ACTION_MAIN) return false
        val active = SshSessionService.active
        val hasActive = active?.hub?.entries()?.isNotEmpty() == true
        if (!hasActive && !hasSavedSshSessions(this)) return false
        AppLog.i("ssh-ui", "launcher: active sessions, opening terminal")
        startActivity(Intent(this, SshTerminalActivity::class.java))
        finish()
        return true
    }

    private fun buildShell() {
        content = FrameLayout(this).apply {
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
        }
        Page.entries.forEach { page ->
            val icon = TextView(this).apply {
                text = page.icon
                gravity = Gravity.CENTER
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 19f)
            }
            val label = TextView(this).apply {
                setText(page.label)
                gravity = Gravity.CENTER
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 11f)
            }
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = touchFeedback()
                addView(icon, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                setOnClickListener { selectPage(page) }
            }
            nav.addView(item, LinearLayout.LayoutParams(0, dp(56), 1f))
            navItems += NavItem(page, icon, label, item)
        }
        val divider = View(this).apply {
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorOutlineVariant))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(themeColor(com.google.android.material.R.attr.colorSurface))
            addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(divider, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, line()))
            addView(nav, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        updateNav()
        renderPage()
    }

    private fun selectPage(page: Page) {
        if (currentPage == page) return
        currentPage = page
        updateNav()
        renderPage()
    }

    private fun updateNav() {
        navItems.forEach { item ->
            val selected = item.page == currentPage
            val color = item.icon.terminalControlColor(selected)
            item.icon.setTextColor(color)
            item.label.setTextColor(color)
            item.root.isSelected = selected
        }
    }

    private fun renderPage() {
        content.removeAllViews()
        val page = when (currentPage) {
            Page.CONNECTIONS -> connectionsPage()
            Page.FORWARDS -> forwardsPage()
            Page.IDENTITIES -> identitiesPage()
            Page.SNIPPETS -> snippetsPage()
            Page.ME -> mePage()
        }
        content.addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun connectionsPage(): View {
        hosts = SshHostStore.load(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(title(R.string.nav_connections), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(textButton("+") { startActivity(Intent(this@SshDemoActivity, HostEditActivity::class.java)) })
        page.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        page.addView(searchField(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val empty = TextView(this).apply {
            setText(R.string.ssh_demo_empty)
            gravity = Gravity.CENTER
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        val list = ListView(this).apply {
            divider = themeColor(com.google.android.material.R.attr.colorOutlineVariant).toDrawable()
            dividerHeight = line()
            adapter = HostAdapter()
        }
        connectionsAdapter = list.adapter as HostAdapter
        connectionsList = list
        connectionsEmpty = empty
        page.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        page.addView(empty, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        refreshConnections()
        return page
    }

    private fun searchField(): EditText = EditText(this).apply {
        setHint(R.string.search_connections)
        setSingleLine(true)
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        setText(query)
        setSelection(text.length)
        setPadding(0, dp(8), 0, dp(8))
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                query = s?.toString().orEmpty()
                refreshConnections()
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    private fun refreshConnections() {
        val filtered = filteredHosts()
        connectionsAdapter?.submit(filtered)
        connectionsEmpty?.isVisible = filtered.isEmpty()
        connectionsList?.isVisible = filtered.isNotEmpty()
    }

    private fun filteredHosts(): List<SshHost> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return hosts
        return hosts.filter {
            it.name.lowercase().contains(q) ||
                it.host.lowercase().contains(q) ||
                it.user.lowercase().contains(q) ||
                it.jumps.lowercase().contains(q)
        }
    }

    private fun forwardsPage(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            title(R.string.nav_forwards),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        header.addView(textButton("+") {
            startActivity(Intent(this, ForwardEditActivity::class.java))
        })
        page.addView(header)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val forwards = SshForwardStore.load(this)
        if (forwards.isEmpty()) {
            list.addView(emptyText(R.string.empty_forwards))
        } else {
            val hosts = SshHostStore.load(this).associateBy { it.id }
            forwards.forEach { forward ->
                val hostName = hosts[forward.hostId]?.name ?: getString(R.string.forward_no_hosts)
                list.addView(forwardRow(forward, hostName))
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return page
    }

    private fun forwardRow(forward: SshForwardProfile, hostName: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            setPadding(dp(4), dp(10), dp(4), dp(10))
            setOnClickListener {
                startActivity(
                    Intent(this@SshDemoActivity, ForwardEditActivity::class.java)
                        .putExtra(ForwardEditActivity.EXTRA_FORWARD, forward.id),
                )
            }
        }
        val icon = TextView(this).apply {
            setText("⇄")
            gravity = Gravity.CENTER
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 20f)
            setTextColor(terminalControlColor(true))
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
        }
        val primary = forward.name.ifBlank { forward.summary() }
        val secondary = if (forward.name.isBlank()) {
            getString(R.string.forward_via, hostName)
        } else {
            getString(R.string.forward_via_summary, forward.summary(), hostName)
        }
        val text = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(this@SshDemoActivity).apply {
                text = primary
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            })
            addView(TextView(this@SshDemoActivity).apply {
                text = secondary
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                setPadding(0, dp(2), 0, 0)
            })
        }
        val toggle = SwitchCompat(this).apply {
            isChecked = forward.enabled
            setOnCheckedChangeListener { _, checked ->
                SshForwardStore.upsert(this@SshDemoActivity, forward.copy(enabled = checked))
                SshSessionService.active?.hub?.setForwardEnabled(forward.id, checked)
            }
        }
        row.addView(icon)
        row.addView(text)
        row.addView(toggle)
        return row
    }

    private fun identitiesPage(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            title(R.string.nav_identities),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        header.addView(textButton("+") {
            startActivity(Intent(this, CredentialEditActivity::class.java))
        })
        page.addView(header)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val credentials = SshCredentialStore.load(this)
        if (credentials.isEmpty()) {
            list.addView(emptyText(R.string.empty_identities))
        } else {
            val hosts = SshHostStore.load(this)
            credentials.forEach { credential ->
                val count = hosts.count { it.credentialId == credential.id }
                val usage = if (count == 0) {
                    getString(R.string.credential_unused)
                } else {
                    resources.getQuantityString(R.plurals.credential_used, count, count)
                }
                list.addView(row(credential.name, usage) { editCredential(credential) })
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return page
    }

    private fun snippetsPage(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            title(R.string.nav_snippets),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )
        header.addView(textButton("+") {
            startActivity(Intent(this, SnippetEditActivity::class.java))
        })
        page.addView(header)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val snippets = SshSnippetStore.load(this)
        if (snippets.isEmpty()) {
            list.addView(emptyText(R.string.snippet_empty))
        } else {
            snippets.forEach { snippet ->
                list.addView(row(snippet.name, snippet.command) {
                    startActivity(
                        Intent(this, SnippetEditActivity::class.java)
                            .putExtra(SnippetEditActivity.EXTRA_SNIPPET, snippet.id),
                    )
                })
            }
        }
        val scroll = ScrollView(this).apply { addView(list) }
        page.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return page
    }

    private fun mePage(): View {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), 0)
        }
        page.addView(title(R.string.nav_me), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        page.addView(row(getString(R.string.settings_title), getString(R.string.me_settings_summary)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        page.addView(row(getString(R.string.me_version), "CleanSSH-V2") {
            Toast.makeText(this, R.string.me_version, Toast.LENGTH_SHORT).show()
        })
        page.addView(row(getString(R.string.logs_title), getString(R.string.me_logs_summary)) {
            startActivity(Intent(this, LogActivity::class.java))
        })
        return page
    }

    private fun title(id: Int): TextView = TextView(this).apply {
        setText(id)
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 26f)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun textButton(label: String, action: () -> Unit): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 28f)
        setTextColor(terminalControlColor(true))
        isClickable = true
        isFocusable = true
        background = touchFeedback()
        setPadding(dp(12), 0, dp(4), 0)
        setOnClickListener { action() }
    }

    private fun sectionHeader(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
        setTypeface(typeface, android.graphics.Typeface.BOLD)
        setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        setPadding(0, dp(16), 0, dp(6))
        isClickable = true
        setOnClickListener { onClick() }
    }

    private fun row(title: String, subtitle: String, onClick: () -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            setPadding(0, dp(12), 0, dp(12))
            addView(TextView(this@SshDemoActivity).apply {
                text = title
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
            })
            addView(TextView(this@SshDemoActivity).apply {
                text = subtitle
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                setPadding(0, dp(2), 0, 0)
            })
            setOnClickListener { onClick() }
        }
        return row
    }

    private fun emptyText(id: Int): TextView = TextView(this).apply {
        setText(id)
        gravity = Gravity.CENTER
        setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
        setPadding(dp(16), dp(32), dp(16), dp(32))
    }

    private fun connect(host: SshHost) {
        startActivity(
            Intent(this, SshTerminalActivity::class.java)
                .putExtra(SshTerminalActivity.EXTRA_HOST, host.id),
        )
    }

    private fun edit(host: SshHost) {
        startActivity(
            Intent(this, HostEditActivity::class.java)
                .putExtra(HostEditActivity.EXTRA_HOST, host.id),
        )
    }

    private fun editCredential(credential: SshCredential) {
        startActivity(
            Intent(this, CredentialEditActivity::class.java)
                .putExtra(CredentialEditActivity.EXTRA_CREDENTIAL, credential.id),
        )
    }

    private fun hostMenu(host: SshHost) {
        MaterialAlertDialogBuilder(this)
            .setTitle(host.name)
            .setItems(
                arrayOf(
                    getString(R.string.ssh_demo_edit),
                    getString(R.string.ssh_demo_forget_key),
                    getString(R.string.ssh_demo_delete),
                ),
            ) { _, which ->
                when (which) {
                    0 -> edit(host)
                    1 -> {
                        SshHostStore.forgetHostKey(this, host.id)
                        Toast.makeText(this, R.string.ssh_demo_forgotten, Toast.LENGTH_SHORT).show()
                    }
                    2 -> confirmDelete(host)
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(host: SshHost) {
        MaterialAlertDialogBuilder(this)
            .setTitle(host.name)
            .setMessage(R.string.ssh_demo_delete)
            .setPositiveButton(R.string.ssh_demo_delete) { _, _ ->
                SshHostStore.delete(this, host)
                reload()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun reload() {
        hosts = SshHostStore.load(this)
        if (currentPage == Page.CONNECTIONS) refreshConnections() else renderPage()
    }

    private fun requestLocalNetworkAccess() {
        if (Build.VERSION.SDK_INT < 37) return
        val permission = "android.permission.ACCESS_LOCAL_NETWORK"
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            requestLocalNetwork.launch(permission)
        }
    }

    override fun onResume() {
        super.onResume()
        if (::content.isInitialized) reload()
    }

    private inner class HostAdapter : BaseAdapter() {
        private var items: List<SshHost> = emptyList()

        fun submit(values: List<SshHost>) {
            items = values
            notifyDataSetChanged()
        }

        override fun getCount() = items.size
        override fun getItem(position: Int): SshHost = items[position]
        override fun getItemId(position: Int) = items[position].id.hashCode().toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val host = getItem(position)
            val row = LinearLayout(this@SshDemoActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = touchFeedback()
                isClickable = true
                isFocusable = true
                setPadding(dp(4), dp(10), dp(4), dp(10))
                setOnClickListener { connect(host) }
                setOnLongClickListener {
                    hostMenu(host)
                    true
                }
            }
            val avatar = TextView(this@SshDemoActivity).apply {
                text = host.name.take(1).uppercase()
                gravity = Gravity.CENTER
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(terminalControlColor(true))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(themeColor(com.google.android.material.R.attr.colorSurfaceVariant))
                }
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginEnd = dp(12) }
            }
            val text = LinearLayout(this@SshDemoActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(this@SshDemoActivity).apply {
                    text = host.name
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                })
                val endpointUser = SshCredentialStore.find(this@SshDemoActivity, host.credentialId)
                    ?.username?.takeIf { it.isNotBlank() } ?: host.user
                addView(TextView(this@SshDemoActivity).apply {
                    setText(getString(R.string.connection_endpoint, endpointUser, host.host, host.port))
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                })
            }
            val more = TextView(this@SshDemoActivity).apply {
                setText("⋮")
                gravity = Gravity.CENTER
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 22f)
                isClickable = true
                isFocusable = true
                background = touchFeedback()
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener { hostMenu(host) }
            }
            row.addView(avatar)
            row.addView(text)
            row.addView(more)
            return row
        }
    }
}