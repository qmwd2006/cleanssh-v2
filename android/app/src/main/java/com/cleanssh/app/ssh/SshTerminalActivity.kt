package com.cleanssh.app.ssh

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsAnimationCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * The terminal UI. SSH chains, native tabs and retries live in [SshSessionHub], so recreating
 * this Activity (theme, locale, configuration) only re-attaches the existing sessions.
 */
class SshTerminalActivity : AppCompatActivity() {
    companion object {
        const val EXTRA_HOST = "host"
    }

    private var currentId: Long? = null
    private var destroyed = false
    private var service: SshSessionService? = null
    private var bound = false
    private var requestedHost: SshHost? = null
    private val hub get() = service?.hub
    private lateinit var status: TextView
    private lateinit var terminal: VtView
    private lateinit var tabBar: SshTabBar
    private lateinit var extraKeys: ExtraKeysView

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            AppLog.i("ssh-ui", "service connected")
            if (destroyed || isFinishing) return
            val connected = (binder as SshSessionService.LocalBinder).service
            service = connected
            bound = true
            connected.hub.setLightTheme(isLightTheme())
            connected.hub.addListener(hubListener)
            adopt(requestedHost)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            AppLog.w("ssh-ui", "service disconnected")
            service = null
            bound = false
        }
    }

    private val requestNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) startForegroundService(Intent(this, SshSessionService::class.java))
        }

    private val hubListener = object : SshSessionHub.Listener {
        override fun onSessionsChanged() {
            if (!destroyed) render()
        }

        override fun onTitle(id: Long, title: String) {
            if (!destroyed) tabBar.updateTitle(id, title)
        }

        override fun onOutput(id: Long) {
            if (!destroyed) tabBar.output(id)
        }

        override fun onNotice(text: String) {
            if (!destroyed && !isFinishing) {
                Toast.makeText(this@SshTerminalActivity, text, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = isLightTheme()
            isAppearanceLightNavigationBars = isLightTheme()
        }
        val requestedId = intent.getStringExtra(EXTRA_HOST)
        requestedHost = requestedId?.let { SshHostStore.find(this, it) }
        buildUi()
        requestNotificationPermission()
        val serviceIntent = Intent(this, SshSessionService::class.java)
        startForegroundService(serviceIntent)
        bound = bindService(serviceIntent, connection, BIND_AUTO_CREATE)
        if (!bound) finish()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val requestedId = intent.getStringExtra(EXTRA_HOST)
        requestedHost = requestedId?.let { SshHostStore.find(this, it) }
        adopt(requestedHost)
    }

    override fun onResume() {
        super.onResume()
        if (!::terminal.isInitialized) return
        terminal.setFontSize(fontSizePx())
        hub?.setLightTheme(isLightTheme())
        render()
    }

    private fun fontSizePx(): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        SshSettings.fontSizeDp(this).toFloat(),
        resources.displayMetrics,
    )

    private fun buildUi() {
        tabBar = SshTabBar(this, Tabs())
        status = TextView(this).apply {
            setText(R.string.ssh_demo_connecting)
            setTextColor(themeColor(com.google.android.material.R.attr.colorOnSurfaceVariant))
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(4))
            isClickable = true
            isFocusable = true
            background = touchFeedback()
            contentDescription = getString(R.string.ssh_demo_reconnect)
            setOnClickListener { reconnectCurrent() }
        }
        extraKeys = ExtraKeysView(this, Keys())
        terminal = VtView(this, Host()).apply {
            setBackgroundColor(getColor(R.color.terminal_background))
            setFontSize(fontSizePx())
            isFocusable = true
            isFocusableInTouchMode = true
        }
        val terminalBody = FrameLayout(this).apply {
            setBackgroundColor(getColor(R.color.terminal_background))
            addView(
                terminal,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM,
                ),
            )
            addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                if ((right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) &&
                    right > left && bottom > top
                ) {
                    // Let the view measure the body's full size so regrid can choose the new
                    // columns and rows, then onGrid returns it to the exact bottom-aligned grid.
                    val params = terminal.layoutParams as? FrameLayout.LayoutParams
                    if (params != null &&
                        (params.width != ViewGroup.LayoutParams.MATCH_PARENT ||
                            params.height != ViewGroup.LayoutParams.MATCH_PARENT)
                    ) {
                        terminal.layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM,
                        )
                        terminal.requestLayout()
                    }
                }
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.terminal_background))
            addView(tabBar, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(status, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(terminalBody, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(extraKeys, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            applyTerminalInsets(view, insets)
            WindowInsetsCompat.CONSUMED
        }
        ViewCompat.setWindowInsetsAnimationCallback(
            root,
            object : WindowInsetsAnimationCompat.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                override fun onProgress(
                    insets: WindowInsetsCompat,
                    runningAnimations: MutableList<WindowInsetsAnimationCompat>,
                ): WindowInsetsCompat {
                    applyTerminalInsets(root, insets)
                    return insets
                }
            },
        )
        terminal.post { terminal.requestFocus() }
    }

    /**
     * The keyboard changes the terminal height, but its animation must drive the layout every
     * frame; applying the final inset only at the end makes the terminal jump.
     */
    private fun applyTerminalInsets(view: View, insets: WindowInsetsCompat) {
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
        view.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime))
    }

    private fun adopt(host: SshHost?) {
        val h = hub ?: return
        if (destroyed || isFinishing) return
        if (currentId == null) currentId = h.current()
        val entries = h.entries()
        if (entries.isEmpty()) {
            if (host == null) {
                finish()
                return
            }
            currentId = h.open(host)
        } else {
            val existing = host?.let { requested -> entries.firstOrNull { it.host.id == requested.id } }
            if (existing != null) {
                currentId = existing.id
            } else if (host != null) {
                currentId = h.open(host)
            }
        }
        render()
    }

    private fun render() {
        if (destroyed || isFinishing) return
        val h = hub ?: return
        val entries = h.entries()
        if (entries.isEmpty()) {
            finish()
            return
        }
        val entry = entries.firstOrNull { it.id == currentId } ?: entries.last()
        currentId = entry.id
        h.setCurrent(entry.id)
        tabBar.render(entries.map { SshTabBar.Entry(it.id, it.title) }, currentId)
        terminal.attach(h.session(entry.id))
        status.text = entry.state
        status.isVisible = entry.state != getString(R.string.ssh_demo_connected)
    }

    private fun openTab(host: SshHost) {
        val h = hub ?: return
        currentId = h.open(host)
        render()
    }

    private fun selectTab(id: Long) {
        currentId = id
        render()
    }

    private fun closeTab(id: Long) {
        val h = hub ?: return
        h.close(id)
        if (h.entries().isEmpty()) {
            finish()
            return
        }
        if (currentId == id) currentId = null
        render()
    }

    private fun reconnectCurrent() {
        currentId?.let { hub?.reconnect(it) }
    }

    private fun chooseHost() {
        val hosts = SshHostStore.load(this)
        if (hosts.isEmpty()) {
            Toast.makeText(this, R.string.ssh_demo_empty, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ssh_demo_hosts)
            .setItems(hosts.map { "${it.name}  ${it.user}@${it.host}:${it.port}" }.toTypedArray()) { _, which ->
                openTab(hosts[which])
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun listTabs() {
        val entries = hub?.entries() ?: return
        if (entries.isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.ssh_demo_tabs)
            .setItems(entries.map { it.title }.toTypedArray()) { _, which ->
                selectTab(entries[which].id)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showMenu(anchor: View) {
        val id = currentId ?: return
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, getString(R.string.ssh_demo_reconnect))
            menu.add(0, 2, 1, getString(R.string.ssh_demo_hosts))
            menu.add(0, 4, 2, getString(R.string.settings_title))
            menu.add(0, 6, 3, getString(R.string.nav_snippets))
            menu.add(0, 5, 4, getString(R.string.logs_title))
            menu.add(0, 3, 5, getString(R.string.ssh_demo_close_tab))
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> hub?.reconnect(id)
                    2 -> startActivity(
                        Intent(this@SshTerminalActivity, SshDemoActivity::class.java)
                            .putExtra(SshDemoActivity.EXTRA_KEEP_LIST, true),
                    )
                    3 -> closeTab(id)
                    4 -> startActivity(Intent(this@SshTerminalActivity, SettingsActivity::class.java))
                    5 -> startActivity(Intent(this@SshTerminalActivity, LogActivity::class.java))
                    6 -> showSnippets(id)
                }
                true
            }
            show()
        }
    }

    private fun showSnippets(id: Long) {
        val entry = hub?.entries()?.firstOrNull { it.id == id }
        val snippets = SshSnippetStore.selected(this, entry?.host?.snippetIds.orEmpty())
        if (snippets.isEmpty()) {
            Toast.makeText(this, R.string.snippet_host_none, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.snippets_title)
            .setItems(snippets.map { it.name }.toTypedArray()) { _, which ->
                val snippet = snippets[which]
                hub?.session(id)?.write((snippet.command.trimEnd() + "\r").toByteArray())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onDestroy() {
        AppLog.i("ssh-ui", "onDestroy finishing=$isFinishing changing=$isChangingConfigurations")
        destroyed = true
        val h = hub
        h?.removeListener(hubListener)
        if (::terminal.isInitialized) terminal.attach(null)
        // Only stop the service when this activity actually holds the hub and it is empty.
        // A null hub means binding was not established yet; stopping there can kill a live session.
        if (h != null && h.entries().isEmpty()) {
            stopService(Intent(this, SshSessionService::class.java))
        }
        if (bound) {
            unbindService(connection)
            bound = false
        }
        service = null
        super.onDestroy()
    }

    private inner class Tabs : SshTabBar.Target {
        override fun listTabs() = this@SshTerminalActivity.listTabs()

        override fun select(id: Long) = selectTab(id)

        override fun closeCurrent() {
            currentId?.let(::closeTab)
        }

        override fun newTab() = chooseHost()

        override fun hosts() {
            startActivity(
                Intent(this@SshTerminalActivity, SshDemoActivity::class.java)
                    .putExtra(SshDemoActivity.EXTRA_KEEP_LIST, true),
            )
        }

        override fun menu(anchor: View) = showMenu(anchor)
    }

    private inner class Keys : ExtraKeysView.Target {
        override fun key(keyCode: Int) {
            terminal.press(keyCode)
            terminal.requestFocus()
        }

        override fun text(text: String) {
            terminal.type(text)
            terminal.requestFocus()
        }

        override fun notice(text: String) {
            Toast.makeText(this@SshTerminalActivity, text, Toast.LENGTH_SHORT).show()
        }
    }

    private inner class Host : VtView.Host {
        override fun onGrid(cols: Int, rows: Int, cellWidth: Int, cellHeight: Int) {
            val exactWidth = cols * cellWidth
            val exactHeight = rows * cellHeight
            val params = terminal.layoutParams as? FrameLayout.LayoutParams
            if (params == null || params.width != exactWidth || params.height != exactHeight) {
                terminal.layoutParams = FrameLayout.LayoutParams(
                    exactWidth,
                    exactHeight,
                    Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM,
                )
            }
            currentId?.let { hub?.resize(it, cols, rows, cellWidth, cellHeight) }
        }

        override fun onInput(data: ByteArray) {
            currentId?.let { hub?.session(it)?.write(data) }
        }

        override fun onFocus(session: TerminalSession, data: ByteArray) {
            session.write(data)
        }

        override fun onZoom(fontPx: Int) = Unit

        override val ctrl: Boolean get() = extraKeys.ctrl
        override val alt: Boolean get() = extraKeys.alt
        override val shift: Boolean get() = extraKeys.shift

        override fun modifiersUsed() = extraKeys.modifiersUsed()

        override fun onLink(uri: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, uri.toUri()))
            } catch (_: ActivityNotFoundException) {
                // No browser
            }
        }

        override fun onSearchCount(total: Int, selected: Int) = Unit
    }
}