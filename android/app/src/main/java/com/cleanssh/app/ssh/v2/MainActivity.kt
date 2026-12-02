package com.cleanssh.app.ssh.v2

import android.content.Intent
import android.content.res.ColorStateList
import androidx.core.net.toUri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.documentfile.provider.DocumentFile
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton

/** Phase 1 clone-style shell: toolbar, four bottom tabs and card lists. */
class MainActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_KEEP_LIST = "keep_list"
        const val EXTRA_PAGE = "main_page_extra"
        private const val STATE_PAGE = "main_page"
        private const val STATE_IDENTITY_TAB = "identity_tab"
    }

    private enum class Page(val title: Int, val tabId: Int) {
        CONNECTIONS(R.string.tab_frequent_connections, R.id.tab_connections),
        FORWARDS(R.string.port_forwards, R.id.tab_forwards),
        IDENTITIES(R.string.tab_manage, R.id.tab_identities),
        ME(R.string.tab_me, R.id.tab_profile),
    }

    private lateinit var toolbar: MaterialToolbar
    private lateinit var content: FrameLayout
    private lateinit var bottomNav: BottomNavigationView
    private var page = Page.CONNECTIONS
    private var identityTab = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        page = savedInstanceState?.getString(STATE_PAGE)
            ?.let { name -> Page.entries.firstOrNull { it.name == name } }
            ?: Page.CONNECTIONS
        identityTab = savedInstanceState?.getInt(STATE_IDENTITY_TAB, 0) ?: 0
        page = intent?.getStringExtra(EXTRA_PAGE)
            ?.let { name -> Page.entries.firstOrNull { it.name == name } }
            ?: page
        val launchIntent = intent ?: Intent()
        if (intent == null) {
            AppLog.w("main", "null launch intent; savedState=${savedInstanceState != null}")
        }
        if (handleShortcut(launchIntent)) return
        if (handleDeepLink(launchIntent)) return
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        setContentView(R.layout.activity_main_clone)
        toolbar = findViewById(R.id.toolbar)
        content = findViewById(R.id.content)
        bottomNav = findViewById(R.id.bottom_nav)
        bottomNav.selectedItemId = page.tabId
        bottomNav.setOnItemSelectedListener { item ->
            val next = Page.entries.firstOrNull { it.tabId == item.itemId } ?: return@setOnItemSelectedListener false
            page = next
            renderPage()
            true
        }
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
            )
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
        renderPage()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent == null) return
        setIntent(intent)
        if (handleShortcut(intent)) return
        if (handleDeepLink(intent)) return
        val target = intent.getStringExtra(EXTRA_PAGE)
            ?.let { name -> Page.entries.firstOrNull { it.name == name } }
        if (target != null) {
            bottomNav.selectedItemId = target.tabId
        }
    }

    private fun handleShortcut(intent: Intent): Boolean {
        when (intent.action) {
            "com.cleanssh.app.ssh.v2.QUICK_CONNECT" -> {
                startActivity(Intent(this, QuickConnectActivity::class.java))
                finish()
                return true
            }
            "com.cleanssh.app.ssh.v2.NEW_CONNECTION" -> {
                startActivity(Intent(this, ManageConnectionActivity::class.java))
                finish()
                return true
            }
            HostShortcuts.ACTION_OPEN_HOST -> {
                intent.getStringExtra(HostShortcuts.EXTRA_HOST_ID)?.let { id ->
                    startActivity(
                        Intent(this, SessionActivity::class.java)
                            .putExtra(SessionActivity.EXTRA_HOST, id),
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

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PAGE, page.name)
        outState.putInt(STATE_IDENTITY_TAB, identityTab)
    }

    private fun renderPage() {
        toolbar.title = getString(page.title)
        content.removeAllViews()
        when (page) {
            Page.CONNECTIONS -> content.addView(connectionsPage())
            Page.FORWARDS -> content.addView(forwardsPage())
            Page.IDENTITIES -> content.addView(identitiesPage())
            Page.ME -> content.addView(mePage())
        }
    }

    private fun connectionsPage(): android.view.View {
        val used = SshUsageStore.recent(this, SshHostStore.load(this))
        val adapter = FrequentHostAdapter(
            this,
            onOpen = ::openHost,
            onLongPress = ::showHostSheet,
        )
        adapter.submit(used)
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            this.adapter = adapter
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(88))
        }
        val empty = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.no_frequent_connections)
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
                gravity = Gravity.CENTER
            })
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.no_frequent_connections_hint)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, 0)
            })
            isVisible = used.isEmpty()
        }
        val fab = FloatingActionButton(this).apply {
            setImageResource(R.drawable.ic_add)
            contentDescription = getString(R.string.new_connection)
            backgroundTintList = ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest),
            )
            imageTintList = ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorOnSurface),
            )
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            }
            setOnClickListener { startActivity(Intent(this@MainActivity, QuickConnectActivity::class.java)) }
        }
        return FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
            addView(fab)
        }
    }

    private fun openHost(host: SshHost) {
        startActivity(
            Intent(this, SessionActivity::class.java)
                .putExtra(SessionActivity.EXTRA_HOST, host.id),
        )
    }

    private fun showHostSheet(host: SshHost) {
        MenuSheet.show(
            this,
            host.name,
            listOf(
                MenuSheet.Item(R.drawable.ic_enter, R.string.connect) { openHost(host) },
                MenuSheet.Item(R.drawable.ic_edit, R.string.ssh_edit) { editHost(host) },
                MenuSheet.Item(R.drawable.ic_copy, R.string.duplicate) { duplicateHost(host) },
                MenuSheet.Item(R.drawable.ic_delete, R.string.clear_history) {
                    SshUsageStore.clear(this, host.id)
                    renderPage()
                },
                MenuSheet.Item(R.drawable.ic_delete, R.string.ssh_delete) { confirmDelete(host) },
            ),
        )
    }

    private fun editHost(host: SshHost) {
        startActivity(
            Intent(this, ManageConnectionActivity::class.java)
                .putExtra(ManageConnectionActivity.EXTRA_HOST, host.id),
        )
    }

    private fun duplicateHost(host: SshHost) {
        startActivity(
            Intent(this, ManageConnectionActivity::class.java)
                .putExtra(ManageConnectionActivity.EXTRA_HOST, host.id)
                .putExtra(ManageConnectionActivity.EXTRA_DUPLICATE, true),
        )
    }

    private fun showIdentitySheet(credential: SshCredential) {
        val items = mutableListOf(
            MenuSheet.Item(R.drawable.ic_edit, R.string.ssh_edit) { editIdentity(credential) },
            MenuSheet.Item(R.drawable.ic_copy, R.string.duplicate) { duplicateIdentity(credential) },
        )
        if (credential.keyAuth) {
            items += MenuSheet.Item(R.drawable.ic_share, R.string.credential_export_public) {
                exportIdentityKey(credential, public = true)
            }
            items += MenuSheet.Item(R.drawable.ic_share, R.string.credential_export_private) {
                exportIdentityKey(credential, public = false)
            }
        }
        items += MenuSheet.Item(R.drawable.ic_delete, R.string.ssh_delete) {
            confirmDeleteCredential(credential)
        }
        MenuSheet.show(this, credential.name, items)
    }

    private fun editIdentity(credential: SshCredential) {
        startActivity(
            Intent(this, ManageIdentityActivity::class.java)
                .putExtra(ManageIdentityActivity.EXTRA_CREDENTIAL, credential.id),
        )
    }

    private fun duplicateIdentity(credential: SshCredential) {
        startActivity(
            Intent(this, ManageIdentityActivity::class.java)
                .putExtra(ManageIdentityActivity.EXTRA_CREDENTIAL, credential.id)
                .putExtra(ManageIdentityActivity.EXTRA_DUPLICATE, true),
        )
    }

    private fun showForwardSheet(forward: SshForwardProfile) {
        MenuSheet.show(
            this,
            forward.name.ifBlank { forward.summary() },
            listOf(
                MenuSheet.Item(R.drawable.ic_edit, R.string.forward_edit) { editForward(forward) },
                MenuSheet.Item(R.drawable.ic_copy, R.string.duplicate) { duplicateForward(forward) },
                MenuSheet.Item(R.drawable.ic_delete, R.string.ssh_delete) {
                    confirmDeleteForward(forward)
                },
            ),
        )
    }

    private fun editForward(forward: SshForwardProfile) {
        startActivity(
            Intent(this, ManagePortForwardActivity::class.java)
                .putExtra(ManagePortForwardActivity.EXTRA_FORWARD, forward.id),
        )
    }

    private fun duplicateForward(forward: SshForwardProfile) {
        startActivity(
            Intent(this, ManagePortForwardActivity::class.java)
                .putExtra(ManagePortForwardActivity.EXTRA_FORWARD, forward.id)
                .putExtra(ManagePortForwardActivity.EXTRA_DUPLICATE, true),
        )
    }

    private var pendingExport = ""

    private val exportKeyFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        val text = pendingExport
        pendingExport = ""
        if (uri == null) return@registerForActivityResult
        val ok = runCatching {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(text) }
                ?: error("cannot open output")
        }.isSuccess
        Toast.makeText(
            this,
            if (ok) R.string.credential_exported else R.string.credential_export_failed,
            Toast.LENGTH_SHORT,
        ).show()
    }

    private fun exportIdentityKey(credential: SshCredential, public: Boolean) {
        val text = if (public) {
            credential.publicKey
        } else {
            SshSecretStore.get(this, credential.id, "key")
        }
        if (text.isNullOrEmpty()) {
            Toast.makeText(
                this,
                if (public) {
                    R.string.credential_export_public_empty
                } else {
                    R.string.credential_export_private_empty
                },
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        pendingExport = text + if (text.endsWith("\n")) "" else "\n"
        val base = credential.name.trim().ifEmpty { "credential" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        exportKeyFile.launch(if (public) "$base-public.pub" else "$base-private.key")
    }

    private fun forwardsPage(): FrameLayout {
        val forwards = SshForwardStore.load(this)
        val adapter = ForwardRowAdapter(
            this,
            onOpen = { forward ->
                startActivity(
                    Intent(this, ManagePortForwardActivity::class.java)
                        .putExtra(ManagePortForwardActivity.EXTRA_FORWARD, forward.id),
                )
            },
            onToggle = { forward, checked ->
                SshForwardStore.upsert(this, forward.copy(enabled = checked))
                SshSessionService.active?.hub?.setForwardEnabled(forward.id, checked)
            },
            onLongPress = ::showForwardSheet,
        )
        adapter.submit(forwards)
        val list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            this.adapter = adapter
            clipToPadding = false
            setPadding(0, dp(8), 0, dp(88))
        }
        val empty = emptyState(
            getString(R.string.no_port_forwards),
            getString(R.string.you_do_not_have_any_port_forwards),
            forwards.isEmpty(),
        )
        val fab = fab(R.string.new_port_forward) {
            startActivity(Intent(this, ManagePortForwardActivity::class.java))
        }
        return FrameLayout(this).apply {
            addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(empty)
            addView(fab)
        }
    }

    private fun identitiesPage(): FrameLayout {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val tabs = com.google.android.material.tabs.TabLayout(this).apply {
            addTab(newTab().setText(R.string.connections_capital_c))
            addTab(newTab().setText(R.string.identities))
        }
        val body = FrameLayout(this)
        val fab = fab(R.string.new_identity) {
            startActivity(Intent(this, ManageConnectionActivity::class.java))
        }
        fun render(index: Int) {
            body.removeAllViews()
            if (index == 0) {
                val hosts = SshHostStore.load(this)
                val adapter = HostRowAdapter(
                    this,
                    onOpen = { host ->
                        startActivity(
                            Intent(this, ManageConnectionActivity::class.java)
                                .putExtra(ManageConnectionActivity.EXTRA_HOST, host.id),
                        )
                    },
                    onLongPress = ::showHostSheet,
                )
                adapter.submit(hosts)
                val list = RecyclerView(this).apply {
                    layoutManager = LinearLayoutManager(this@MainActivity)
                    this.adapter = adapter
                    clipToPadding = false
                    setPadding(0, dp(8), 0, dp(88))
                }
                body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                body.addView(emptyState(getString(R.string.ssh_empty), "", hosts.isEmpty()))
                fab.setOnClickListener { startActivity(Intent(this, ManageConnectionActivity::class.java)) }
            } else {
                val credentials = SshCredentialStore.load(this)
                val adapter = IdentityRowAdapter(
                    this,
                    onOpen = { credential ->
                        startActivity(
                            Intent(this, ManageIdentityActivity::class.java)
                                .putExtra(ManageIdentityActivity.EXTRA_CREDENTIAL, credential.id),
                        )
                    },
                    onLongPress = ::showIdentitySheet,
                )
                adapter.submit(credentials)
                val list = RecyclerView(this).apply {
                    layoutManager = LinearLayoutManager(this@MainActivity)
                    this.adapter = adapter
                    clipToPadding = false
                    setPadding(0, dp(8), 0, dp(88))
                }
                body.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                body.addView(emptyState(getString(R.string.empty_identities), "", credentials.isEmpty()))
                fab.setOnClickListener { startActivity(Intent(this, ManageIdentityActivity::class.java)) }
            }
            body.addView(fab)
        }
        tabs.addOnTabSelectedListener(object : com.google.android.material.tabs.TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: com.google.android.material.tabs.TabLayout.Tab) {
                identityTab = tab.position
                render(tab.position)
            }
            override fun onTabUnselected(tab: com.google.android.material.tabs.TabLayout.Tab) = Unit
            override fun onTabReselected(tab: com.google.android.material.tabs.TabLayout.Tab) = Unit
        })
        root.addView(tabs)
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (tabs.selectedTabPosition != identityTab) {
            tabs.getTabAt(identityTab)?.select()
        } else {
            render(identityTab)
        }
        return FrameLayout(this).apply { addView(root, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)) }
    }

    private fun emptyState(title: String, subtitle: String, visible: Boolean): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(TextView(this@MainActivity).apply {
                text = title
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 24f)
                setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurface))
                gravity = Gravity.CENTER
            })
            if (subtitle.isNotBlank()) {
                addView(TextView(this@MainActivity).apply {
                    text = subtitle
                    setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8), 0, 0)
                })
            }
            visibility = if (visible) android.view.View.VISIBLE else android.view.View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
        }

    private fun fab(label: Int, action: () -> Unit): FloatingActionButton =
        FloatingActionButton(this).apply {
            setImageResource(R.drawable.ic_add)
            contentDescription = getString(label)
            backgroundTintList = ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorSurfaceContainerHighest),
            )
            imageTintList = ColorStateList.valueOf(
                themeColor(com.google.android.material.R.attr.colorOnSurface),
            )
            layoutParams = FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM or Gravity.END).apply {
                setMargins(dp(16), dp(16), dp(16), dp(16))
            }
            setOnClickListener { action() }
        }

    private fun mePage(): ScrollView {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(16))
        }
        val downloadLabel = SshSettings.downloadTreeName(this)
            .ifBlank { getString(R.string.download_folder_default) }
        column.addView(
            meRow(
                R.drawable.ic_folder,
                getString(R.string.download_directory),
                downloadLabel,
                onLongClick = { openDownloadDir() },
            ) { showDownloadDir() },
        )
        column.addView(meRow(R.drawable.ic_cogs, getString(R.string.settings_title), getString(R.string.me_settings_summary)) {
            startActivity(Intent(this, SettingsActivity::class.java))
        })
        column.addView(meRow(R.drawable.ic_code, getString(R.string.manage_snippets), getString(R.string.me_snippets_summary)) {
            startActivity(Intent(this, ManageSnippetsActivity::class.java))
        })
        column.addView(meRow(R.drawable.ic_shield, getString(R.string.authenticator_title), getString(R.string.me_authenticator_summary)) {
            startActivity(Intent(this, AuthenticatorActivity::class.java))
        })
        column.addView(meRow(R.drawable.ic_log, getString(R.string.log_viewer), getString(R.string.me_logs_summary)) {
            startActivity(Intent(this, LogViewerActivity::class.java))
        })
        column.addView(meRow(R.drawable.ic_info, getString(R.string.components_and_licenses), getString(R.string.licenses_summary)) {
            startActivity(Intent(this, SoftwareLicensesActivity::class.java))
        })
        return ScrollView(this).apply { addView(column) }
    }

    private val downloadDirPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { contentResolver.takePersistableUriPermission(uri, flags) }
        val name = DocumentFile.fromTreeUri(this, uri)?.name ?: uri.lastPathSegment.orEmpty()
        SshSettings.setDownloadTree(this, uri.toString(), name)
        renderPage()
    }

    private fun showDownloadDir() {
        val tree = SshSettings.downloadTreeUri(this)
        if (tree.isBlank()) {
            downloadDirPicker.launch(null)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.download_folder)
            .setMessage(
                SshSettings.downloadTreeName(this).ifBlank {
                    getString(R.string.download_folder_default)
                },
            )
            .setPositiveButton(R.string.change_download_folder) { _, _ ->
                downloadDirPicker.launch(null)
            }
            .setNeutralButton(R.string.reset_to_default) { _, _ ->
                SshSettings.setDownloadTree(this, "", "")
                Toast.makeText(this, R.string.download_dir_reset, Toast.LENGTH_SHORT).show()
                renderPage()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openDownloadDir() {
        val tree = SshSettings.downloadTreeUri(this)
        val parsed = tree.takeIf { it.isNotBlank() }?.toUri()
        val granted = parsed != null && runCatching {
            contentResolver.persistedUriPermissions.any{ it.uri == parsed && it.isReadPermission }
        }.getOrDefault(false)
        if (parsed != null && !granted) {
            Toast.makeText(this, R.string.download_access_revoked, Toast.LENGTH_SHORT).show()
        }
        val uri = if (parsed != null && granted) {
            DocumentsContract.buildDocumentUriUsingTree(
                parsed,
                DocumentsContract.getTreeDocumentId(parsed),
            )
        } else {
            "content://com.android.externalstorage.documents/document/primary%3ADownload".toUri()
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
        if (parsed != null && granted) {
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { startActivity(intent) }.onFailure {
            Toast.makeText(this, R.string.no_capable_apps_found, Toast.LENGTH_SHORT).show()
        }
    }

    private fun meRow(
        icon: Int,
        title: String,
        subtitle: String,
        onLongClick: (() -> Unit)? = null,
        action: () -> Unit,
    ): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            setPadding(0, dp(14), 0, dp(14))
            addView(ImageView(this@MainActivity).apply {
                setImageResource(icon)
                imageTintList = ColorStateList.valueOf(
                    themeColor(androidx.appcompat.R.attr.colorPrimary),
                )
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                    marginEnd = dp(16)
                }
            })
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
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
            })
            setOnClickListener { action() }
            if (onLongClick != null) {
                isLongClickable = true
                setOnLongClickListener {
                    onLongClick()
                    true
                }
            }
        }

    private fun confirmDeleteForward(forward: SshForwardProfile) {
        MaterialAlertDialogBuilder(this)
            .setTitle(forward.name.ifBlank { forward.summary() })
            .setMessage(R.string.forward_delete_confirm)
            .setPositiveButton(R.string.forward_delete) { _, _ ->
                SshSessionService.active?.hub?.setForwardEnabled(forward.id, false)
                SshForwardStore.delete(this, forward.id)
                renderPage()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDeleteCredential(credential: SshCredential) {
        val linked = SshHostStore.load(this).count { it.credentialId == credential.id }
        MaterialAlertDialogBuilder(this)
            .setTitle(credential.name)
            .setMessage(
                if (linked > 0) {
                    resources.getQuantityString(
                        R.plurals.credential_delete_confirm_linked,
                        linked,
                        linked,
                    )
                } else {
                    getString(R.string.credential_delete_confirm)
                },
            )
            .setPositiveButton(R.string.credential_delete) { _, _ ->
                SshCredentialStore.delete(this, credential.id)
                credential.snippetId.takeIf { it.isNotBlank() }?.let { SshSnippetStore.delete(this, it) }
                renderPage()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun confirmDelete(host: SshHost) {
        MaterialAlertDialogBuilder(this)
            .setTitle(host.name)
            .setMessage(R.string.ssh_delete)
            .setPositiveButton(R.string.ssh_delete) { _, _ ->
                SshSessionService.active?.hub?.closeHost(host.id)
                SshHostStore.delete(this, host)
                SshUsageStore.clear(this, host.id)
                renderPage()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }
}