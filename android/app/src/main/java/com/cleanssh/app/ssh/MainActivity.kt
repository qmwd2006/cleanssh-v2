package com.cleanssh.app.ssh

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/** Phase 1 clone-style shell: toolbar, four bottom tabs and card lists. */
class MainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_KEEP_LIST = "keep_list"
    }

    private enum class Page(val title: Int, val tabId: Int) {
        CONNECTIONS(R.string.nav_connections, R.id.tab_connections),
        FORWARDS(R.string.nav_forwards, R.id.tab_forwards),
        IDENTITIES(R.string.nav_identities, R.id.tab_identities),
        ME(R.string.nav_me, R.id.tab_me),
    }

    private lateinit var toolbar: MaterialToolbar
    private lateinit var content: FrameLayout
    private lateinit var bottomNav: BottomNavigationView
    private var page = Page.CONNECTIONS

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (handleShortcut(intent)) return
        if (handleDeepLink(intent)) return
        if (openTerminalIfActive()) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_main_clone)
        toolbar = findViewById(R.id.toolbar)
        content = findViewById(R.id.content)
        bottomNav = findViewById(R.id.bottom_nav)
        toolbar.inflateMenu(R.menu.main_actions)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_add) {
                addCurrent()
                true
            } else {
                false
            }
        }
        bottomNav.setOnItemSelectedListener { item ->
            val next = Page.entries.firstOrNull { it.tabId == item.itemId } ?: return@setOnItemSelectedListener false
            page = next
            renderPage()
            true
        }
        bottomNav.selectedItemId = page.tabId
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        renderPage()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (handleShortcut(intent)) return
        if (handleDeepLink(intent)) return
        openTerminalIfActive()
    }

    private fun handleShortcut(intent: Intent): Boolean {
        when (intent.action) {
            "com.cleanssh.app.ssh.QUICK_CONNECT" -> {
                startActivity(Intent(this, QuickConnectActivity::class.java))
                finish()
                return true
            }
            "com.cleanssh.app.ssh.NEW_CONNECTION" -> {
                startActivity(Intent(this, HostEditActivity::class.java))
                finish()
                return true
            }
            HostShortcuts.ACTION_OPEN_HOST -> {
                intent.getStringExtra(HostShortcuts.EXTRA_HOST_ID)?.let { id ->
                    startActivity(
                        Intent(this, SshTerminalActivity::class.java)
                            .putExtra(SshTerminalActivity.EXTRA_HOST, id),
                    )
                }
                finish()
                return true
            }
        }
        return false
    }

    private fun handleDeepLink(intent: Intent): Boolean {
        if (intent.action != Intent.ACTION_VIEW) return false
        val data = intent.data ?: return false
        if (data.scheme != "ssh" && data.scheme != "sftp") return false
        val host = data.host ?: return false
        val port = if (data.port > 0) data.port else 22
        startActivity(
            Intent(this, QuickConnectActivity::class.java)
                .putExtra(QuickConnectActivity.EXTRA_HOST, host)
                .putExtra(QuickConnectActivity.EXTRA_PORT, port)
                .putExtra(QuickConnectActivity.EXTRA_USER, data.userInfo.orEmpty()),
        )
        finish()
        return true
    }

    override fun onResume() {
        super.onResume()
        HostShortcuts.publish(this)
        if (::content.isInitialized) renderPage()
    }

    private fun openTerminalIfActive(): Boolean {
        if (intent.getBooleanExtra(EXTRA_KEEP_LIST, false)) return false
        if (intent.action != Intent.ACTION_MAIN) return false
        val active = SshSessionService.active
        val hasActive = active?.hub?.entries()?.isNotEmpty() == true
        // A live service with no tabs means the user closed them all; open the list even if
        // saved-tab preferences have not been flushed yet.
        if (active != null && !hasActive) return false
        if (!hasActive && !hasSavedSshSessions(this)) return false
        startActivity(Intent(this, SshTerminalActivity::class.java))
        finish()
        return true
    }

    private fun addCurrent() {
        when (page) {
            Page.CONNECTIONS -> startActivity(Intent(this, HostEditActivity::class.java))
            Page.FORWARDS -> startActivity(Intent(this, ForwardEditActivity::class.java))
            Page.IDENTITIES -> startActivity(Intent(this, CredentialEditActivity::class.java))
            Page.ME -> Unit
        }
    }

    private fun renderPage() {
        toolbar.title = getString(page.title)
        toolbar.menu.findItem(R.id.action_add).isVisible = page != Page.ME
        bottomNav.selectedItemId = page.tabId
        content.removeAllViews()
        when (page) {
            Page.CONNECTIONS -> content.addView(connectionsPage())
            Page.FORWARDS -> content.addView(forwardsPage())
            Page.IDENTITIES -> content.addView(identitiesPage())
            Page.ME -> content.addView(mePage())
        }
    }

    private fun connectionsPage(): android.view.View {
        val hosts = SshHostStore.load(this)
        val adapter = HostCardAdapter(
            this,
            onOpen = { host ->
                startActivity(
                    Intent(this, SshTerminalActivity::class.java)
                        .putExtra(SshTerminalActivity.EXTRA_HOST, host.id),
                )
            },
            onMenu = { host, anchor -> hostMenu(host, anchor) },
        )
        adapter.submit(hosts)
        val frame = listFrame(adapter, getString(R.string.ssh_demo_empty), hosts.isEmpty())
        val empty = frame.getChildAt(1) as TextView
        val searchLayout = TextInputLayout(this).apply {
            hint = getString(R.string.search_connections)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            setPadding(0, dp(8), 0, dp(4))
        }
        val search = TextInputEditText(this).apply {
            setSingleLine()
        }
        searchLayout.addView(search)
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString().orEmpty().trim().lowercase()
                val filtered = if (query.isEmpty()) {
                    hosts
                } else {
                    hosts.filter { host ->
                        val credential = SshCredentialStore.find(this@MainActivity, host.credentialId)
                        host.name.lowercase().contains(query) ||
                            host.host.lowercase().contains(query) ||
                            host.user.lowercase().contains(query) ||
                            credential?.username?.lowercase()?.contains(query) == true
                    }
                }
                adapter.submit(filtered)
                empty.isVisible = filtered.isEmpty()
            }
        })
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        page.addView(searchLayout, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        page.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return page
    }

    private fun forwardsPage(): FrameLayout {
        val forwards = SshForwardStore.load(this)
        val adapter = ForwardCardAdapter(
            this,
            onOpen = { forward ->
                startActivity(
                    Intent(this, ForwardEditActivity::class.java)
                        .putExtra(ForwardEditActivity.EXTRA_FORWARD, forward.id),
                )
            },
            onToggle = { forward, checked ->
                SshForwardStore.upsert(this, forward.copy(enabled = checked))
                SshSessionService.active?.hub?.setForwardEnabled(forward.id, checked)
            },
        )
        adapter.submit(forwards)
        return listFrame(adapter, getString(R.string.empty_forwards), forwards.isEmpty())
    }

    private fun identitiesPage(): FrameLayout {
        val credentials = SshCredentialStore.load(this)
        val adapter = CredentialCardAdapter(this) { credential ->
            startActivity(
                Intent(this, CredentialEditActivity::class.java)
                    .putExtra(CredentialEditActivity.EXTRA_CREDENTIAL, credential.id),
            )
        }
        adapter.submit(credentials)
        return listFrame(adapter, getString(R.string.empty_identities), credentials.isEmpty())
    }

    private fun listFrame(adapter: RecyclerView.Adapter<*>, emptyText: String, empty: Boolean): FrameLayout {
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            this.adapter = adapter
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(16))
        }
        val message = TextView(this).apply {
            text = emptyText
            gravity = Gravity.CENTER
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            visibility = if (empty) android.view.View.VISIBLE else android.view.View.GONE
        }
        return FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(message, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        }
    }

    private fun mePage(): ScrollView {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        column.addView(meRow(getString(R.string.quick_connect), getString(R.string.me_quick_summary)) {
            startActivity(Intent(this, QuickConnectActivity::class.java))
        })
        column.addView(meRow(getString(R.string.settings_title), getString(R.string.me_settings_summary)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        column.addView(meRow(getString(R.string.nav_snippets), getString(R.string.me_snippets_summary)) {
            startActivity(Intent(this, SnippetListActivity::class.java))
        })
        column.addView(meRow(getString(R.string.authenticator_title), getString(R.string.me_authenticator_summary)) {
            startActivity(Intent(this, AuthenticatorActivity::class.java))
        })
        column.addView(meRow(getString(R.string.logs_title), getString(R.string.me_logs_summary)) {
            startActivity(Intent(this, LogActivity::class.java))
        })
        column.addView(meRow(getString(R.string.about_title), getString(R.string.me_about_summary)) {
            startActivity(Intent(this, AboutActivity::class.java))
        })
        column.addView(meRow(getString(R.string.me_version), "CleanSSH-V2") {
            Toast.makeText(this, R.string.me_version, Toast.LENGTH_SHORT).show()
        })
        return ScrollView(this).apply { addView(column) }
    }

    private fun meRow(title: String, subtitle: String, action: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            setPadding(0, dp(14), 0, dp(14))
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
            })
            addView(TextView(this@MainActivity).apply {
                text = subtitle
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                setPadding(0, dp(2), 0, 0)
            })
            setOnClickListener { action() }
        }

    private fun hostMenu(host: SshHost, anchor: TextView) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, getString(R.string.ssh_demo_edit))
            menu.add(0, 3, 1, getString(R.string.sftp_title))
            menu.add(0, 4, 2, getString(R.string.ssh_demo_forget_key))
            menu.add(0, 2, 3, getString(R.string.ssh_demo_delete))
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> startActivity(
                        Intent(this@MainActivity, HostEditActivity::class.java)
                            .putExtra(HostEditActivity.EXTRA_HOST, host.id),
                    )
                    2 -> confirmDelete(host)
                    3 -> startActivity(
                        Intent(this@MainActivity, SftpBrowserActivity::class.java)
                            .putExtra(SftpBrowserActivity.EXTRA_HOST, host.id),
                    )
                    4 -> {
                        SshHostStore.forgetHostKey(this@MainActivity, host.id)
                        Toast.makeText(this@MainActivity, R.string.ssh_demo_forgotten, Toast.LENGTH_SHORT).show()
                    }
                }
                true
            }
            show()
        }
    }

    private fun confirmDelete(host: SshHost) {
        MaterialAlertDialogBuilder(this)
            .setTitle(host.name)
            .setMessage(R.string.ssh_demo_delete)
            .setPositiveButton(R.string.ssh_demo_delete) { _, _ ->
                SshHostStore.delete(this, host)
                renderPage()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}